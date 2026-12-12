"""Share of Tier B route length by OSM road environment and class, via GraphHopper path details.

Usage: python3 -I docs/experiments/005-results/road_tags.py data/routes/tier_b.jsonl 300
Re-routes a seeded sample of trips (first to last vertex, car profile) and sums segment lengths.
"""
import json, random, sys, urllib.request
from collections import Counter

path, n = sys.argv[1], int(sys.argv[2])
trips = [json.loads(l) for l in open(path)]
random.Random(42).shuffle(trips)
env, cls, total = Counter(), Counter(), 0.0
for t in trips[:n]:
    a, b = t["route"][0], t["route"][-1]
    url = ("http://localhost:8989/route?profile=car&points_encoded=false&instructions=false"
           f"&point={a[0]},{a[1]}&point={b[0]},{b[1]}&details=road_environment&details=road_class&details=distance")
    p = json.load(urllib.request.urlopen(url))["paths"][0]
    coords = p["points"]["coordinates"]
    # per-point segment lengths from the distance detail intervals
    seglen = [0.0] * len(coords)
    for s, e, d in p["details"]["distance"]:
        for i in range(s, e):
            seglen[i] = d / max(1, e - s)
    for key, counter in (("road_environment", env), ("road_class", cls)):
        for s, e, v in p["details"][key]:
            counter[v] += sum(seglen[s:e])
    total += p["distance"]
print(f"{n} trips, {total/1000:.0f} km")
for name, c in (("road_environment", env), ("road_class", cls)):
    print(name, {k: f"{v/total*100:.1f}%" for k, v in c.most_common()})
