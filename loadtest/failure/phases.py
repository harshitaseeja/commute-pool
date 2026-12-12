"""Summarises a timeline.py run into before / during / after a failure.

Usage: python3 -I phases.py run.json <failure-start-s> <failure-end-s> [recovered-after-s]
For each phase: outcomes per kind (counts), and latency p50 / p95 / max per kind. Requests are
counted in the second they finished, not the second they started.
"""
import json, sys, collections

run = json.load(open(sys.argv[1]))
start, end = int(sys.argv[2]), int(sys.argv[3])
phases = [("before", 0, start), ("during", start, end), ("after", end, 10**6)]
for name, lo, hi in phases:
    counts = collections.Counter()
    lat = collections.defaultdict(list)
    seconds = [int(s) for s in run["seconds"] if lo <= int(s) < hi]
    for s in seconds:
        counts.update(run["seconds"][str(s)])
        for kind, ms in run["latency_ms"].get(str(s), []):
            lat[kind].append(ms)
    span = (max(seconds) - min(seconds) + 1) if seconds else 0
    print(f"{name:>6} ({span:>3} s): " + ", ".join(f"{k} {v}" for k, v in sorted(counts.items())))
    for kind, values in sorted(lat.items()):
        values.sort()
        p = lambda q: values[min(len(values) - 1, int(q * len(values)))]
        print(f"         {kind:<7} p50 {p(0.5):7.0f} ms  p95 {p(0.95):7.0f} ms  max {values[-1]:7.0f} ms  (n={len(values)})")
