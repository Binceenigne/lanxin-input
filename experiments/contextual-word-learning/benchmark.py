"""Host-only synthetic scalability probe, not an Android typing latency benchmark."""
import json
import platform
import statistics
import sys
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

from model import Candidate, Graph, Ledger, coarse_time, compile_snapshot, rank


def main():
    store = Ledger(synthetic_only=True)
    apps = {f"synthetic_app_{i}" for i in range(12)}
    store.grant(apps)
    baseline = datetime(2026, 1, 1, 9, tzinfo=timezone.utc)
    stamps = [coarse_time(baseline + timedelta(days=i)) for i in range(3)]
    started = time.perf_counter()
    for i in range(50_000):
        for stamp in stamps:
            store.facts[f"synthetic_word_{i}", f"synthetic_app_{i % 12}", stamp] = 4
    build_started = time.perf_counter()
    snapshot = compile_snapshot(store, (baseline + timedelta(days=4)).date())
    compiled = time.perf_counter()
    graph = Graph.validate({"catalog_revision": "synthetic", "memberships": {a: {"chat": .7, "work": .3} for a in apps},
                            "transfers": []}, apps, "synthetic")
    values = []
    for size in (8, 32, 64):
        candidates = tuple(Candidate(i, f"synthetic_word_{i}", "synthetic_family", -.01 * i) for i in range(size))
        durations = []
        for iteration in range(530):
            t = time.perf_counter_ns()
            result = rank(candidates, snapshot, "synthetic_app_0", stamps[0].part,
                          enabled=True, epoch=store.epoch, privacy_allowed=True, allowed=store.allowed_apps, graph=graph)
            dt = (time.perf_counter_ns() - t) / 1e6
            assert {id(c) for c in result} == {id(c) for c in candidates}
            if iteration >= 30:
                durations.append(dt)
        data = sorted(durations)
        values.append({"candidates": size, "samples": len(data), "p50_ms": statistics.median(data),
                       "p95_ms": data[474], "max_ms": max(data)})
    output = {"syntheticOnly": True, "platform": platform.platform(), "python": sys.version.split()[0],
              "vocabulary": 50_000, "aggregateRows": len(store.facts), "apps": len(apps),
              "fixtureBuild_ms": (build_started - started) * 1000,
              "snapshotBuild_ms": (compiled - build_started) * 1000, "warmRank": values,
              "scope": "Python host sanity probe, full in-memory snapshot. No IME, Android, disk, network or physical FPS measurement.",
              "memoryMeasured": False}
    if len(sys.argv) == 2:
        Path(sys.argv[1]).write_text(json.dumps(output, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(output, indent=2))


if __name__ == "__main__":
    main()
