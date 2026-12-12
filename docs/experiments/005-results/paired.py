"""Paired comparison of two compare_modes.py runs on the same searches.

Usage: python3 -I paired.py <dir> <baseline> <other>
"""
import json, math, sys, statistics as st, datetime

d, a_label, b_label = sys.argv[1:4]
a = [json.loads(x) for x in open(f"{d}/{a_label}.jsonl")]
b = [json.loads(x) for x in open(f"{d}/{b_label}.jsonl")]

def meters(p, q):
    dy = math.radians(q[0] - p[0]); dx = math.radians(q[1] - p[1]) * math.cos(math.radians((p[0] + q[0]) / 2))
    return 6371008.8 * math.hypot(dx, dy)

pairs = [(x, y) for x, y in zip(a, b) if x.get("best") and y.get("best")]
same = [(x, y) for x, y in pairs if x["best"]["trip"] == y["best"]["trip"]]
print(f"{b_label} vs {a_label}: {len(pairs)} searches with offers in both; best offer is the same trip in {len(same)/len(pairs)*100:.0f}%")
eta_shift = [(datetime.datetime.fromisoformat(y["best"]["eta"].replace("Z", "+00:00"))
              - datetime.datetime.fromisoformat(x["best"]["eta"].replace("Z", "+00:00"))).total_seconds() / 60 for x, y in same]
print(f"  same trip: pickup ETA moves by median {st.median(eta_shift):+.1f} min (p10 {sorted(eta_shift)[len(eta_shift)//10]:+.1f}, p90 {sorted(eta_shift)[len(eta_shift)*9//10]:+.1f})")
ratios = []
for y in b:
    if "walks" not in y or not y.get("best"):
        continue
    start = y["best"]["start"]
    for walk, lat, lon in y["walks"]:
        straight = meters(start, [lat, lon])
        if straight > 50:
            ratios.append(walk / straight)
if ratios:
    r = sorted(ratios)
    print(f"  {b_label} walk / straight line over {len(r)} offers: p10 {r[len(r)//10]:.2f}, median {st.median(r):.2f}, "
          f"p90 {r[len(r)*9//10]:.2f}, share above 1.3: {sum(1 for v in r if v > 1.3)/len(r)*100:.0f}%")
