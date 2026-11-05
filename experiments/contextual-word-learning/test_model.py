"""Deterministic synthetic design checks; no device, user data or AI service."""
import copy
import sqlite3
import unittest
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

from model import (Candidate, Graph, Ledger, Observation, Part, coarse_time,
                   compile_snapshot, context_bonus, part_for_hour, rank, reliability)

APPS = {"social_a", "social_b", "work", "unrelated"}
BASE = date(2026, 1, 1)
ZONE = timezone(timedelta(hours=8))


def at(day=0, hour=9):
    return datetime.combine(BASE + timedelta(days=day), datetime.min.time(), ZONE).replace(hour=hour)


def ledger():
    value = Ledger(synthetic_only=True)
    value.grant(APPS)
    return value


def use(store, word, app, day, hour=9, count=4):
    for _ in range(count):
        value = Observation(str(len(store.receipts)), word, app, coarse_time(at(day, hour)), store.epoch)
        assert store.observe(value)


def policy(members=None, edges=None):
    return Graph.validate({"catalog_revision": "fixture-v1", "memberships": members or {},
                           "transfers": edges or []}, APPS, "fixture-v1")


def candidates():
    # Opaque synthetic references standing for two hypothetical whole homophones.
    return (Candidate(0, "word_b", "whole_exact", 0), Candidate(7, "word_a", "whole_exact", 0))


def evaluate(store, *, app="social_a", hour=9, day=20, graph=None, values=None):
    snapshot = compile_snapshot(store, at(day, hour).astimezone(timezone.utc).date())
    return rank(values or candidates(), snapshot, app, part_for_hour(hour), enabled=True,
                epoch=store.epoch, privacy_allowed=True, allowed=store.allowed_apps, graph=graph)


class TimeTests(unittest.TestCase):
    def test_every_hour_has_exactly_the_requested_partition(self):
        expected = [Part.DEEP_NIGHT] * 3 + [Part.DAWN] * 4 + [Part.MORNING] * 4 + [Part.NOON] * 4 + [Part.AFTERNOON] * 4 + [Part.EVENING] * 4 + [Part.DEEP_NIGHT]
        self.assertEqual(expected, [part_for_hour(i) for i in range(24)])
        self.assertEqual(Part.DEEP_NIGHT, part_for_hour(24))

    def test_invalid_or_fractional_hour_is_rejected(self):
        for value in [-1, 25, True, 3.5, "9"]:
            with self.subTest(value=value), self.assertRaises(ValueError):
                part_for_hour(value)

    def test_actual_date_is_not_rewritten_to_the_night_cycle_date(self):
        stamp = coarse_time(at(1, 0))
        self.assertEqual(BASE + timedelta(days=1), stamp.local_day)
        self.assertEqual(BASE, stamp.rhythm_day)
        self.assertEqual(BASE, stamp.utc_day)
        self.assertEqual(Part.DEEP_NIGHT, stamp.part)

    def test_naive_clock_is_rejected(self):
        with self.assertRaises(ValueError):
            coarse_time(datetime(2026, 1, 1))


class ConsentTests(unittest.TestCase):
    def test_prototype_cannot_opt_into_real_data(self):
        with self.assertRaises(ValueError):
            Ledger(synthetic_only=False)

    def test_disabled_by_default(self):
        store = Ledger(synthetic_only=True)
        self.assertFalse(store.observe(Observation("1", "word_a", "social_a", coarse_time(at()), 0)))
        self.assertFalse(store.facts)

    def test_private_rejected_unknown_and_unaccepted_generated_items_are_not_facts(self):
        store = ledger()
        observation = Observation("1", "word_a", "social_a", coarse_time(at()), store.epoch)
        self.assertFalse(store.observe(observation, verified=False))
        self.assertFalse(store.observe(observation, privacy_allowed=False))
        self.assertFalse(store.observe(Observation("2", "word_a", "outside", observation.stamp, store.epoch)))
        self.assertFalse(store.observe(Observation("3", "word_a", "social_a", observation.stamp, store.epoch, "ai_generated")))
        self.assertFalse(store.facts)

    def test_verified_receipt_is_idempotent(self):
        store = ledger()
        value = Observation("same", "word_a", "social_a", coarse_time(at()), store.epoch)
        self.assertTrue(store.observe(value))
        self.assertFalse(store.observe(value))
        self.assertEqual(1, sum(store.facts.values()))

    def test_background_flush_uses_the_captured_app_and_day(self):
        store = ledger()
        value = Observation("same", "word_a", "social_a", coarse_time(at(1, 23)), store.epoch)
        # A later worker must not obtain its own current time or foreground app.
        self.assertTrue(store.observe(value))
        word, app, stamp = next(iter(store.facts))
        self.assertEqual(("word_a", "social_a", BASE + timedelta(days=1), Part.DEEP_NIGHT),
                         (word, app, stamp.local_day, stamp.part))
        self.assertFalse(hasattr(stamp, "timestamp"))

    def test_revocation_purges_facts_and_rejects_an_old_queued_observation(self):
        store = ledger()
        old = Observation("old", "word_a", "social_a", coarse_time(at()), store.epoch)
        store.observe(old)
        store.revoke()
        store.grant(APPS)
        self.assertFalse(store.observe(old))
        self.assertFalse(store.facts)

    def test_removing_an_app_removes_its_contribution(self):
        store = ledger()
        use(store, "word_a", "social_a", 0)
        use(store, "word_b", "work", 0)
        store.grant({"work"})
        self.assertEqual({"work"}, {k[1] for k in store.facts})


class EvidenceTests(unittest.TestCase):
    def test_one_overnight_burst_is_one_active_cycle_despite_two_calendar_dates(self):
        store = ledger()
        use(store, "word_a", "social_a", 10, hour=23, count=200)
        use(store, "word_a", "social_a", 11, hour=1, count=200)
        self.assertEqual(2, len(store.facts))
        snapshot = compile_snapshot(store, at(12).astimezone(timezone.utc).date())
        self.assertLessEqual(snapshot.global_.counts["word_a"], 4)
        self.assertEqual(1, len(snapshot.global_.days["word_a"]))

    def test_utc_date_boundary_does_not_double_a_local_periods_spam_budget(self):
        store = ledger()
        use(store, "word_a", "social_a", 10, hour=7, count=200)
        use(store, "word_a", "social_a", 10, hour=9, count=200)
        self.assertEqual(2, len(store.facts))
        snapshot = compile_snapshot(store, at(10).astimezone(timezone.utc).date())
        self.assertEqual(4, snapshot.global_.counts["word_a"])
        self.assertEqual(1, len(snapshot.global_.days["word_a"]))

    def test_spam_retains_actual_count_but_cannot_create_many_active_days(self):
        store = ledger()
        use(store, "word_a", "social_a", 10, count=200)
        stamp = at(10).astimezone(timezone.utc).date()
        snapshot = compile_snapshot(store, stamp)
        self.assertEqual(200, sum(store.facts.values()))
        self.assertEqual(4, snapshot.global_.counts["word_a"])
        self.assertEqual(1, len(snapshot.global_.days["word_a"]))
        self.assertEqual(0, reliability(1000000, 1))

    def test_old_and_future_cells_do_not_gain_decay_weight(self):
        store = ledger()
        use(store, "old", "social_a", 0)
        use(store, "future", "social_a", 100)
        snapshot = compile_snapshot(store, at(91).astimezone(timezone.utc).date())
        self.assertEqual({}, snapshot.global_.counts)

    def test_day_level_counts_are_sufficient_for_weekday_features(self):
        self.assertEqual(3, coarse_time(at()).local_day.weekday())


class PolicyTests(unittest.TestCase):
    def test_multi_scene_membership_and_direct_edge_do_not_add_the_same_path_twice(self):
        graph = policy({"social_a": {"chat": .6, "work": .4}, "social_b": {"chat": .6, "work": .4}},
                       [{"source": "social_a", "target": "social_b", "confidence": .7}])
        neighbors = dict(graph.neighbors("social_b", frozenset(APPS)))
        self.assertAlmostEqual(.7, neighbors["social_a"])
        self.assertNotIn("social_b", neighbors)

    def test_explicit_transfer_can_be_directional(self):
        graph = policy(edges=[{"source": "social_a", "target": "social_b", "confidence": .6}])
        self.assertEqual((), graph.neighbors("social_a", frozenset(APPS)))
        self.assertEqual((("social_a", .6),), graph.neighbors("social_b", frozenset(APPS)))

    def test_untrusted_policy_shapes_and_values_are_rejected(self):
        bad = [None, {}, {"catalog_revision": "other", "memberships": {}, "transfers": []},
               {"catalog_revision": "fixture-v1", "memberships": {"unknown": {"chat": 1}}, "transfers": []},
               {"catalog_revision": "fixture-v1", "memberships": {"social_a": {"chat": .8, "work": .8}}, "transfers": []},
               {"catalog_revision": "fixture-v1", "memberships": {"social_a": {"chat": float("nan")}}, "transfers": []},
               {"catalog_revision": "fixture-v1", "memberships": {}, "transfers": [{"source": "social_a", "target": "social_a", "confidence": .9}]},
               {"catalog_revision": "fixture-v1", "memberships": {}, "transfers": [{"source": [], "target": "social_a", "confidence": .9}]},
               {"catalog_revision": "fixture-v1", "memberships": {}, "transfers": [None]}]
        for value in bad:
            with self.subTest(value=value), self.assertRaises(ValueError):
                Graph.validate(value, APPS, "fixture-v1")

    def test_neighbors_are_bounded_and_participation_is_rechecked(self):
        apps = {f"app{i}" for i in range(30)}
        graph = Graph.validate({"catalog_revision": "v", "memberships": {a: {"chat": 1} for a in apps}, "transfers": []}, apps, "v")
        self.assertEqual(16, len(graph.neighbors("app0", frozenset(apps))))
        self.assertEqual((), graph.neighbors("app0", frozenset({"app0"})))


class RankingTests(unittest.TestCase):
    def mixed(self):
        store = ledger()
        for day in range(10):
            use(store, "word_a", "social_a", day)
            use(store, "word_b", "work", day)
        return store

    def test_disabled_private_stale_or_unknown_context_preserves_the_exact_input_tuple(self):
        store = self.mixed()
        snapshot = compile_snapshot(store, BASE + timedelta(days=20))
        original = candidates()
        self.assertIs(original, rank(original, snapshot, "social_a", Part.MORNING))
        for overrides in [{"privacy_allowed": False}, {"epoch": -1}, {"app": "outside"}]:
            options = dict(enabled=True, epoch=store.epoch, privacy_allowed=True, allowed=store.allowed_apps, app="social_a")
            options.update(overrides)
            app = options.pop("app")
            self.assertIs(original, rank(original, snapshot, app, Part.MORNING, **options))

    def test_direct_app_preference_differs_between_work_and_social(self):
        store = self.mixed()
        self.assertEqual("word_a", evaluate(store)[0].word)
        self.assertEqual("word_b", evaluate(store, app="work")[0].word)

    def test_time_can_change_preference_without_using_app_identity(self):
        store = ledger()
        for day in range(10):
            use(store, "word_a", "social_a", day, 9)
            use(store, "word_b", "social_a", day, 21)
        self.assertEqual("word_a", evaluate(store, app="unrelated", hour=9)[0].word)
        self.assertEqual("word_b", evaluate(store, app="unrelated", hour=21)[0].word)

    def test_app_time_intersection_works_even_when_both_marginals_are_balanced(self):
        store = ledger()
        for day in range(10):
            for word, app, hour in [("word_a", "social_a", 9), ("word_b", "social_a", 21),
                                    ("word_b", "work", 9), ("word_a", "work", 21)]:
                use(store, word, app, day, hour)
        self.assertEqual("word_a", evaluate(store, hour=9)[0].word)
        self.assertEqual("word_b", evaluate(store, hour=21)[0].word)
        self.assertEqual("word_b", evaluate(store, app="work", hour=9)[0].word)

    def test_related_cold_app_can_transfer_without_touching_real_fact_counts(self):
        store = self.mixed()
        graph = policy({"social_a": {"chat": .9}, "social_b": {"chat": .9}, "work": {"coding": 1}})
        before = copy.deepcopy(store.facts)
        self.assertEqual("word_b", evaluate(store, app="social_b")[0].word)
        self.assertEqual("word_a", evaluate(store, app="social_b", graph=graph)[0].word)
        self.assertEqual("word_b", evaluate(store, app="unrelated", graph=graph)[0].word)
        self.assertEqual(before, store.facts)

    def test_one_day_burst_cannot_enable_cross_app_transfer(self):
        store = ledger()
        use(store, "word_a", "social_a", 10, count=200)
        use(store, "word_b", "work", 10, count=200)
        graph = policy({"social_a": {"chat": 1}, "social_b": {"chat": 1}})
        self.assertEqual("word_b", evaluate(store, app="social_b", day=11, graph=graph)[0].word)

    def test_prefix_and_corrected_spans_never_join_the_whole_exact_competition(self):
        store = self.mixed()
        original = (Candidate(0, "word_b", "whole", 0), Candidate(8, "word_a", "prefix", 0),
                    Candidate(60, "word_a", "whole", 0, eligible=False))
        self.assertEqual(original, evaluate(store, values=original))

    def test_zero_evidence_does_not_reinterpret_native_prior_spacing(self):
        store = ledger()
        original = (Candidate(0, "a", "same", 0), Candidate(1, "b", "same", 100))
        self.assertEqual(original, evaluate(store, values=original))

    def test_changed_habit_can_reverse_context_preference(self):
        store = ledger()
        for day in range(10):
            use(store, "word_a", "social_a", day)
            use(store, "word_b", "work", day)
        self.assertEqual("word_a", evaluate(store, day=10)[0].word)
        for day in range(60, 70):
            use(store, "word_b", "social_a", day)
            use(store, "word_a", "work", day)
        self.assertEqual("word_b", evaluate(store, day=71)[0].word)

    def test_bonus_is_bounded_and_all_candidate_objects_keep_their_addresses(self):
        store = self.mixed()
        snapshot = compile_snapshot(store, BASE + timedelta(days=20))
        bonus = context_bonus(snapshot, ("word_a", "word_b"), "social_a", Part.MORNING, None, store.allowed_apps)
        self.assertTrue(all(-.8 <= b <= .8 for b in bonus.values()))
        original = candidates()
        result = evaluate(store, values=original)
        self.assertEqual({id(c) for c in original}, {id(c) for c in result})
        self.assertEqual({0, 7}, {c.address for c in result})


class SchemaTests(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.executescript(Path(__file__).with_name("schema.sql").read_text(encoding="utf-8"))
        self.db.execute("INSERT INTO lexeme VALUES('w','zh',?)", (b"synthetic-encryption-placeholder",))
        self.db.execute("INSERT INTO app VALUES('a',?,1)", (b"synthetic-encryption-placeholder",))

    def tearDown(self):
        self.db.close()

    def insert(self, count=1):
        self.db.execute("INSERT INTO daily_fact VALUES('w','a','2026-01-01','2026-01-01','2026-01-01','fixture',0,'native',?)", (count,))

    def test_sql_denies_facts_before_explicit_consent(self):
        with self.assertRaises(sqlite3.IntegrityError):
            self.insert()

    def test_sql_cascade_removes_app_facts(self):
        self.db.execute("UPDATE consent_state SET local_enabled=1")
        self.insert()
        self.db.execute("DELETE FROM app WHERE app_ref='a'")
        self.assertEqual(0, self.db.execute("SELECT count(*) FROM daily_fact").fetchone()[0])

    def test_invalid_count_is_rejected(self):
        self.db.execute("UPDATE consent_state SET local_enabled=1")
        with self.assertRaises(sqlite3.IntegrityError):
            self.insert(0)


if __name__ == "__main__":
    unittest.main()
