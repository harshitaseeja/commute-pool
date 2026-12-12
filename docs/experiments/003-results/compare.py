"""Ask two APIs the same searches and compare their offers exactly (trip, pickup, drop, order)."""
import json, random, sys, time, urllib.request, urllib.error
from datetime import datetime, timedelta, timezone

old, new, queries_file, day, n, seed = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4], int(sys.argv[5]), int(sys.argv[6])
rng = random.Random(seed)
lines = open(queries_file).read().splitlines()
SETTINGS = [{}, {"radiusMeters": 2000, "minMatchPercent": 20, "laterMinutes": 60},
            {"radiusMeters": 500, "minMatchPercent": 80}, {"minMatchPercent": 0, "earlierMinutes": 60}]
IST = timezone(timedelta(hours=5, minutes=30))

def search(base, q, extra):
    h, m = map(int, q["leave"].split(":"))
    y, mo, d = map(int, day.split("-"))
    leave = datetime(y, mo, d, h, m, tzinfo=IST).astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    params = f"fromLat={q['fromLat']}&fromLon={q['fromLon']}&toLat={q['toLat']}&toLon={q['toLon']}&leaveAt={leave}"
    params += "".join(f"&{k}={v}" for k, v in extra.items())
    t = time.time()
    with urllib.request.urlopen(f"{base}/rides?{params}", timeout=600) as r:
        body = json.load(r)
    return body, time.time() - t

same = differ = 0
considered_old = considered_new = offers = 0
t_old = t_new = 0.0
for i in range(n):
    q = json.loads(rng.choice(lines))
    extra = SETTINGS[i % len(SETTINGS)]
    a, ta = search(old, q, extra)
    b, tb = search(new, q, extra)
    t_old += ta; t_new += tb
    def key(body):
        """Scores in order, and the exact offers for every score above the last (tied at the cut-off)."""
        offers_ = [(round(o["score"], 12), o["tripId"], o["pickup"]["index"], o["drop"]["index"]) for o in body["offers"]]
        scores = [x[0] for x in offers_]
        last = scores[-1] if scores else None
        return scores, sorted(x for x in offers_ if x[0] != last)
    considered_old += a["tripsConsidered"]; considered_new += b["tripsConsidered"]; offers += len(a["offers"])
    if key(a) == key(b):
        same += 1
    else:
        differ += 1
        print("DIFFER", json.dumps(q), extra, "old", key(a)[0][:5], "new", key(b)[0][:5], flush=True)
print(f"searches={n} identical={same} different={differ} offers_compared={offers} "
      f"avg_considered old={considered_old/n:.0f} new={considered_new/n:.0f} "
      f"avg_seconds old={t_old/n:.3f} new={t_new/n:.3f}")
