"""Offline design prototype. Synthetic fixtures only; never imported by the IME.

No Android integration, network, device inventory, real text capture or disk I/O.
The caller supplies hypothetical candidate priors; these are NOT calibrated Rime scores.
"""
from __future__ import annotations

from collections import defaultdict
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta, timezone
from enum import IntEnum
from math import isfinite, log, tanh
from typing import Mapping


class Part(IntEnum):
    MORNING = 0       # 07..10
    NOON = 1          # 11..14
    AFTERNOON = 2     # 15..18
    EVENING = 3       # 19..22
    DEEP_NIGHT = 4    # 23, 00, 01, 02; user-facing 24 means 00
    DAWN = 5         # 03..06


def part_for_hour(hour: int) -> Part:
    if not isinstance(hour, int) or isinstance(hour, bool) or not 0 <= hour <= 24:
        raise ValueError("Invalid hour")
    hour %= 24
    if 7 <= hour <= 10:
        return Part.MORNING
    if 11 <= hour <= 14:
        return Part.NOON
    if 15 <= hour <= 18:
        return Part.AFTERNOON
    if 19 <= hour <= 22:
        return Part.EVENING
    return Part.DAWN if 3 <= hour <= 6 else Part.DEEP_NIGHT


@dataclass(frozen=True)
class Stamp:
    local_day: date
    rhythm_day: date
    utc_day: date
    part: Part
    zone: str


def coarse_time(at: datetime) -> Stamp:
    if at.tzinfo is None or at.utcoffset() is None:
        raise ValueError("An aware capture time is required")
    day = at.date()
    return Stamp(day, day - timedelta(days=1) if at.hour < 3 else day,
                 at.astimezone(timezone.utc).date(), part_for_hour(at.hour), str(at.tzinfo))


@dataclass(frozen=True)
class Observation:
    receipt: str
    word: str       # opaque word_ref in the proposed Android store
    app: str        # opaque app_ref, not a foreground-process poll
    stamp: Stamp
    epoch: int
    source: str = "native"


class Ledger:
    """In-memory synthetic acceptance/consent oracle, not a production recorder."""
    SOURCES = frozenset({"native", "constructed", "memory", "emoji", "association", "ai_accepted"})

    def __init__(self, *, synthetic_only: bool):
        if not synthetic_only:
            raise ValueError("Only synthetic fixtures are supported")
        self.epoch = 0
        self.allowed_apps: frozenset[str] = frozenset()
        self.enabled = False
        self.receipts: set[str] = set()
        self.facts: dict[tuple[str, str, Stamp], int] = {}

    def grant(self, apps: set[str]) -> None:
        self.epoch += 1
        self.enabled = True
        self.allowed_apps = frozenset(apps)
        self.facts = {k: v for k, v in self.facts.items() if k[1] in apps}

    def revoke(self) -> None:
        self.epoch += 1
        self.enabled = False
        self.allowed_apps = frozenset()
        self.facts.clear()
        self.receipts.clear()

    def observe(self, value: Observation, *, verified: bool = True, privacy_allowed: bool = True) -> bool:
        if not (self.enabled and verified and privacy_allowed and value.epoch == self.epoch
                and value.app in self.allowed_apps and value.source in self.SOURCES):
            return False
        if not value.word or not value.receipt or value.receipt in self.receipts:
            return False
        self.receipts.add(value.receipt)
        key = value.word, value.app, value.stamp
        self.facts[key] = self.facts.get(key, 0) + 1
        return True


@dataclass
class Evidence:
    counts: dict[str, float] = field(default_factory=dict)
    days: dict[str, set[date]] = field(default_factory=dict)

    def add(self, word: str, amount: float, day: date) -> None:
        self.counts[word] = self.counts.get(word, 0.0) + amount
        self.days.setdefault(word, set()).add(day)

    def slice(self, words: tuple[str, ...]) -> tuple[dict[str, float], int]:
        counts = {w: self.counts.get(w, 0.0) for w in words}
        days: set[date] = set()
        for w in words:
            days.update(self.days.get(w, ()))
        return counts, len(days)


@dataclass
class Snapshot:
    epoch: int
    global_: Evidence
    apps: dict[str, Evidence]
    parts: dict[Part, Evidence]
    cells: dict[tuple[str, Part], Evidence]


def compile_snapshot(ledger: Ledger, today_utc: date) -> Snapshot:
    """Worker-side scan only. Daily spam cap precedes aggregation and decay."""
    global_ = Evidence()
    apps: dict[str, Evidence] = defaultdict(Evidence)
    parts: dict[Part, Evidence] = defaultdict(Evidence)
    cells: dict[tuple[str, Part], Evidence] = defaultdict(Evidence)
    daily = {}
    for (word, app, stamp), raw in ledger.facts.items():
        age = (today_utc - stamp.utc_day).days
        if app not in ledger.allowed_apps or age < 0 or age >= 90:
            continue
        # One local period can straddle two UTC dates. Neither those rows nor
        # different acquisition sources may each receive a separate spam budget.
        key = word, app, stamp.rhythm_day, stamp.part, stamp.zone
        prior, latest = daily.get(key, (0, stamp.utc_day))
        daily[key] = prior + raw, max(latest, stamp.utc_day)
    for (word, app, support_day, part, _), (raw, latest) in daily.items():
        age = (today_utc - latest).days
        amount = min(raw, 4) * (0.75 * 2 ** (-age / 14) + 0.25 * 2 ** (-age / 60))
        for destination in (global_, apps[app], parts[part], cells[app, part]):
            destination.add(word, amount, support_day)
    return Snapshot(ledger.epoch, global_, dict(apps), dict(parts), dict(cells))


@dataclass(frozen=True)
class Graph:
    catalog_revision: str
    memberships: Mapping[str, Mapping[str, float]]
    transfers: Mapping[tuple[str, str], float]

    @classmethod
    def validate(cls, value: dict, allowed: set[str], revision: str) -> Graph:
        if not isinstance(value, dict) or set(value) != {"catalog_revision", "memberships", "transfers"} or value["catalog_revision"] != revision:
            raise ValueError("Stale or invalid catalog")
        if not isinstance(value["memberships"], dict) or not isinstance(value["transfers"], list):
            raise ValueError("Invalid policy collections")
        if len(value["memberships"]) > 512 or len(value["transfers"]) > 2048:
            raise ValueError("Oversized policy")
        members = {}
        for app, scenes in value["memberships"].items():
            if app not in allowed or not isinstance(scenes, dict) or not 1 <= len(scenes) <= 4:
                raise ValueError("Unknown app or oversized scene list")
            if any(not isinstance(s, str) or not 1 <= len(s) <= 40 for s in scenes):
                raise ValueError("Invalid scene ID")
            if any(isinstance(w, bool) or not isinstance(w, (int, float)) or not isfinite(w) or not 0 < w <= 1 for w in scenes.values()):
                raise ValueError("Invalid membership weight")
            if sum(scenes.values()) > 1.000001:
                raise ValueError("Membership mass exceeds one")
            members[app] = dict(scenes)
        edges = {}
        for edge in value["transfers"]:
            if not isinstance(edge, dict) or set(edge) != {"source", "target", "confidence"}:
                raise ValueError("Unknown policy field")
            a, b, weight = edge["source"], edge["target"], edge["confidence"]
            if not isinstance(a, str) or not isinstance(b, str) or a not in allowed or b not in allowed or a == b or (a, b) in edges:
                raise ValueError("Unknown, reflexive or duplicated transfer")
            if isinstance(weight, bool) or not isinstance(weight, (int, float)) or not isfinite(weight) or not 0 < weight <= 1:
                raise ValueError("Invalid proposal confidence")
            edges[a, b] = float(weight)
        return cls(revision, members, edges)

    def neighbors(self, target: str, allowed: frozenset[str]) -> tuple[tuple[str, float], ...]:
        result = []
        target_scenes = self.memberships.get(target, {})
        for source in allowed - {target}:
            semantic = sum(w * target_scenes.get(s, 0.0) for s, w in self.memberships.get(source, {}).items())
            # Paths share evidence: max, not addition, and each source occurs once.
            weight = min(0.75, max(semantic, self.transfers.get((source, target), 0.0)))
            if weight > 0:
                result.append((source, weight))
        return tuple(sorted(result, key=lambda x: (-x[1], x[0]))[:16])


def reliability(total: float, days: int) -> float:
    return 0.0 if total < 3 or days < 2 else total / (total + 8) * min(1.0, days / 5)


def posterior(counts: Mapping[str, float], parent: Mapping[str, float], strength: float) -> dict[str, float]:
    total = sum(counts.values())
    return {w: (counts.get(w, 0.0) + strength * p) / (total + strength) for w, p in parent.items()}


def context_bonus(snapshot: Snapshot, words: tuple[str, ...], app: str, part: Part,
                  graph: Graph | None, allowed: frozenset[str]) -> dict[str, float]:
    counts, _ = snapshot.global_.slice(words)
    if sum(counts.values()) == 0:
        return {w: 0.0 for w in words}
    global_p = posterior(counts, {w: 1 / len(words) for w in words}, 2.0)
    local, days_a = snapshot.apps.get(app, Evidence()).slice(words)
    temporal, days_t = snapshot.parts.get(part, Evidence()).slice(words)
    cell, days_at = snapshot.cells.get((app, part), Evidence()).slice(words)
    pa = posterior(local, global_p, 12)
    pt = posterior(temporal, global_p, 16)
    ra = reliability(sum(local.values()), days_a)
    rt = reliability(sum(temporal.values()), days_t)
    cross = {w: 0.0 for w in words}
    cross_days: set[date] = set()
    if graph:
        for source, relation in graph.neighbors(app, allowed):
            source_evidence = snapshot.apps.get(source, Evidence())
            all_counts, days = source_evidence.slice(words)
            same_part, _ = snapshot.cells.get((source, part), Evidence()).slice(words)
            if sum(all_counts.values()) < 5 or days < 3:
                continue
            for w in words:
                cross[w] += relation * (0.6 * all_counts[w] + 0.4 * same_part[w])
                cross_days.update(source_evidence.days.get(w, ()))
    rx = reliability(sum(cross.values()), len(cross_days))
    px = posterior(cross, global_p, 12)
    la, lt, lx = 0.35 * ra, 0.20 * rt, 0.15 * rx
    parent = {w: (1 - la - lt - lx) * global_p[w] + la * pa[w] + lt * pt[w] + lx * px[w] for w in words}
    # The joint cell is another shrinkage layer, not all marginal scores added again.
    if sum(cell.values()) < 3 or days_at < 2:
        cell = {w: 0.0 for w in words}
    final = posterior(cell, parent, 24)
    return {w: 0.8 * tanh(log(final[w] / global_p[w])) for w in words}


@dataclass(frozen=True)
class Candidate:
    address: int
    word: str
    family: str
    base: float     # hypothetical log prior; Android calibration is still required
    eligible: bool = True


def rank(candidates: tuple[Candidate, ...], snapshot: Snapshot, app: str, part: Part,
         *, enabled: bool = False, epoch: int = -1, privacy_allowed: bool = False,
         allowed: frozenset[str] = frozenset(), graph: Graph | None = None) -> tuple[Candidate, ...]:
    if not (enabled and privacy_allowed and epoch == snapshot.epoch and app in allowed):
        return candidates
    groups: dict[str, list[int]] = defaultdict(list)
    for i, candidate in enumerate(candidates):
        if candidate.eligible:
            groups[candidate.family].append(i)
    output = list(candidates)
    for positions in groups.values():
        words = tuple(dict.fromkeys(candidates[i].word for i in positions))
        if len(words) < 2:
            continue
        bonus = context_bonus(snapshot, words, app, part, graph, allowed)
        if all(abs(value) < 1e-12 for value in bonus.values()):
            continue
        reordered = sorted((candidates[i] for i in positions), key=lambda c: -(c.base + bonus[c.word]))
        for i, value in zip(positions, reordered):
            output[i] = value
    return tuple(output)
