"""Load with a per-second timeline, for failure injection (experiment 006).

Two loads, run together or alone, against one API (or drivers and riders on two):
  searches  rider searches at a fixed rate from a queries file
  live      trips started on real routes, drivers reporting every 2 s, one SSE watcher each

Usage:
  python3 -I timeline.py --seconds 120 --out run.json \\
      [--search-rate 20 --queries data/queries/tier_a.jsonl --day 2026-12-14] \\
      [--live-trips 100 --routes data/routes/tier_a.jsonl --api http://localhost:8081 --watch-api ...]

Prints, every 5 s, what happened in those seconds; writes every second to --out. The failure:
--fail-at S --fail-cmd "docker compose pause redis" --restore-at S2 --restore-cmd "...", run on
this tool's own clock (which starts after trip setup), so the phases line up with the timeline.
"""
import argparse, collections, datetime, json, random, threading, time, urllib.request, uuid

IST = datetime.timezone(datetime.timedelta(hours=5, minutes=30))
lock = threading.Lock()
buckets = collections.defaultdict(lambda: collections.Counter())
latencies = collections.defaultdict(list)
start = time.time()


def record(kind, outcome, millis=None):
    second = int(time.time() - start)
    with lock:
        buckets[second][f"{kind}:{outcome}"] += 1
        if millis is not None:
            latencies[second].append((kind, millis))


def http(method, url, body=None, headers=None, timeout=10):
    req = urllib.request.Request(url, data=None if body is None else json.dumps(body).encode(), method=method,
                                 headers={"Content-Type": "application/json", **(headers or {})})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()
    except Exception:
        return -1, b""


# ---- searches ----
def search_load(api, queries, day, rate, until):
    y, m, d = map(int, day.split("-"))
    def one(q):
        hh, mm = map(int, q["leave"].split(":"))
        leave = datetime.datetime(y, m, d, hh, mm, tzinfo=IST).astimezone(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        t0 = time.time()
        status, _ = http("GET", f"{api}/rides?fromLat={q['fromLat']}&fromLon={q['fromLon']}&toLat={q['toLat']}"
                               f"&toLon={q['toLon']}&leaveAt={leave}")
        record("search", status, (time.time() - t0) * 1000)
    i = 0
    next_at = time.time()
    while time.time() < until:
        threading.Thread(target=one, args=(queries[i % len(queries)],), daemon=True).start()
        i += 1
        next_at += 1 / rate
        time.sleep(max(0, next_at - time.time()))


# ---- live ----
def position_at(route, seconds):
    for a, b in zip(route, route[1:]):
        if b[2] >= seconds:
            f = 0 if b[2] == a[2] else (seconds - a[2]) / (b[2] - a[2])
            return a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f
    return route[-1][0], route[-1][1]


def set_up_trip(api, record_):
    trip, driver, booking, rider = (str(uuid.uuid4()) for _ in range(4))
    departure = (datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(minutes=10)).replace(microsecond=0)
    vertices = [{"lat": v[0], "lon": v[1], "seconds": v[2]} for v in record_["route"]]
    status, body = http("PUT", f"{api}/trips/{trip}", {"driverId": driver, "departure": departure.isoformat(),
                                                      "seats": 2, "route": vertices})
    if status != 201:
        return None
    published = json.loads(body)
    n, offset = published["routePoints"], published["stopNumberOffset"]
    for a, b in ((0.25, 0.75), (0.35, 0.6), (0.5, 0.8)):
        status, _ = http("PUT", f"{api}/trips/{trip}/bookings/{booking}",
                         {"riderId": rider, "pickupIndex": offset + int(n * a), "dropIndex": offset + int(n * b), "seats": 1})
        if status == 201:
            break
    else:
        return None
    if http("POST", f"{api}/trips/{trip}/start", headers={"X-Driver-Id": driver})[0] != 200:
        return None
    return {"trip": trip, "driver": driver, "booking": booking, "rider": rider, "route": record_["route"]}


def drive(api, t, until):
    started = time.time()
    time.sleep(random.random() * 2)
    while time.time() < until:
        lat, lon = position_at(t["route"], (time.time() - started) * 2)
        t0 = time.time()
        at = datetime.datetime.now(datetime.timezone.utc).isoformat()
        status, _ = http("POST", f"{api}/trips/{t['trip']}/positions", {"lat": lat, "lon": lon, "at": at, "accuracyMeters": 10},
                         headers={"X-Driver-Id": t["driver"]}, timeout=5)
        record("report", status, (time.time() - t0) * 1000)
        time.sleep(2)


def watch(api, t, until):
    """One rider's stream; reconnects like EventSource (after 1 s) when it breaks."""
    url = f"{api}/trips/{t['trip']}/bookings/{t['booking']}/live?riderId={t['rider']}"
    while time.time() < until:
        try:
            req = urllib.request.Request(url, headers={"Accept": "text/event-stream"})
            with urllib.request.urlopen(req, timeout=30) as r:
                record("stream", "open")
                for raw in r:
                    if time.time() >= until:
                        return
                    line = raw.decode().strip()
                    if line.startswith("data:"):
                        d = json.loads(line[5:])
                        if d["state"] == "LIVE":
                            lag = (datetime.datetime.now(datetime.timezone.utc)
                                   - datetime.datetime.fromisoformat(d["at"].replace("Z", "+00:00"))).total_seconds() * 1000
                            record("update", "live", lag)
                        else:
                            record("update", d["state"].lower())
                        if d["state"] == "ENDED":
                            return
            record("stream", "closed")
        except urllib.error.HTTPError as e:
            record("stream", e.code)
        except Exception:
            record("stream", "broken")
        time.sleep(1)


def report_progress(until):
    last = 0
    while time.time() < until + 2:
        time.sleep(5)
        now = int(time.time() - start)
        with lock:
            window = collections.Counter()
            for s in range(last, now):
                window.update(buckets[s])
        print(f"t={last:>3}-{now:<3}s " + " ".join(f"{k}={v}" for k, v in sorted(window.items())), flush=True)
        last = now


def inject(fail_at, fail_cmd, restore_at, restore_cmd):
    """Runs the failure and the restore at their seconds on this tool's clock."""
    import subprocess
    time.sleep(max(0, start + fail_at - time.time()))
    subprocess.run(fail_cmd, shell=True, check=False)
    print(f"t={int(time.time() - start)}s injected: {fail_cmd}", flush=True)
    if restore_cmd:
        time.sleep(max(0, start + restore_at - time.time()))
        subprocess.run(restore_cmd, shell=True, check=False)
        print(f"t={int(time.time() - start)}s restored: {restore_cmd}", flush=True)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--api", default="http://localhost:8081")
    p.add_argument("--watch-api")
    p.add_argument("--seconds", type=int, default=120)
    p.add_argument("--search-rate", type=float, default=0)
    p.add_argument("--queries")
    p.add_argument("--day")
    p.add_argument("--live-trips", type=int, default=0)
    p.add_argument("--routes")
    p.add_argument("--out", required=True)
    p.add_argument("--fail-at", type=int)
    p.add_argument("--fail-cmd")
    p.add_argument("--restore-at", type=int)
    p.add_argument("--restore-cmd")
    a = p.parse_args()
    trips = []
    if a.live_trips:
        records = []
        with open(a.routes) as f:
            for line in f:
                r = json.loads(line)
                if r["route"][-1][2] >= 600:
                    records.append(r)
                if len(records) >= a.live_trips * 2:
                    break
        for r in records:
            t = set_up_trip(a.api, r)
            if t:
                trips.append(t)
            if len(trips) == a.live_trips:
                break
        print(f"{len(trips)} live trips started", flush=True)
    global start
    start = time.time()
    until = start + a.seconds
    threads = [threading.Thread(target=report_progress, args=(until,), daemon=True)]
    if a.search_rate:
        queries = [json.loads(l) for l in open(a.queries)]
        random.Random(1).shuffle(queries)
        threads.append(threading.Thread(target=search_load, args=(a.api, queries, a.day, a.search_rate, until)))
    for t in trips:
        threads.append(threading.Thread(target=drive, args=(a.api, t, until), daemon=True))
        threads.append(threading.Thread(target=watch, args=(a.watch_api or a.api, t, until), daemon=True))
    if a.fail_cmd:
        threads.append(threading.Thread(target=inject, args=(a.fail_at, a.fail_cmd, a.restore_at, a.restore_cmd), daemon=True))
    for t in threads:
        t.start()
    time.sleep(a.seconds + 5)
    with lock:
        out = {"seconds": {s: dict(c) for s, c in sorted(buckets.items())},
               "latency_ms": {s: v for s, v in sorted(latencies.items())}}
    with open(a.out, "w") as f:
        json.dump(out, f)


if __name__ == "__main__":
    main()
