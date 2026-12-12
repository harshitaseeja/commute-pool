"""Runs a seeded sample of rider searches against the API and records what each found.

Usage: python3 -I searches.py <queries.jsonl> <day YYYY-MM-DD> <n> <label> <out-dir> [extra query string]
Writes <out-dir>/<label>.jsonl: one line per search with the offer count, the top offer's walk,
match, pickup ETA and trip, and the rejection counts. Run once per API configuration, then
../005-results/summarise.py compares the files.
"""
import json, random, sys, urllib.request, datetime

queries_path, day, n, label, out_dir = sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4], sys.argv[5]
extra = sys.argv[6] if len(sys.argv) > 6 else ""
queries = [json.loads(l) for l in open(queries_path)]
random.Random(5).shuffle(queries)
ist = datetime.timezone(datetime.timedelta(hours=5, minutes=30))
y, m, d = map(int, day.split("-"))
with open(f"{out_dir}/{label}.jsonl", "w") as out:
    for i, q in enumerate(queries[:n]):
        hh, mm = map(int, q["leave"].split(":"))
        leave = datetime.datetime(y, m, d, hh, mm, tzinfo=ist).astimezone(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        url = (f"http://localhost:8081/rides?fromLat={q['fromLat']}&fromLon={q['fromLon']}"
               f"&toLat={q['toLat']}&toLon={q['toLon']}&leaveAt={leave}{extra}")
        try:
            r = json.load(urllib.request.urlopen(url, timeout=30))
        except Exception as e:
            out.write(json.dumps({"i": i, "error": str(e)}) + "\n")
            continue
        best = r["offers"][0] if r["offers"] else None
        out.write(json.dumps({"i": i, "offers": len(r["offers"]), "rejections": r["rejections"],
                              "best": None if best is None else {
                                  "trip": best["tripId"], "walk": best["walkMeters"], "match": best["matchPercent"],
                                  "eta": best["pickup"]["eta"], "score": best["score"],
                                  "pickup": [best["pickup"]["lat"], best["pickup"]["lon"]],
                                  "start": [q["fromLat"], q["fromLon"]]},
                              "walks": [[o["walkMeters"], o["pickup"]["lat"], o["pickup"]["lon"]] for o in r["offers"]]}) + "\n")
