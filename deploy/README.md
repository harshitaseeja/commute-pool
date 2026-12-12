# Deploying the demo

Everything here is free and can't bill (framing §11). Sign-ups are Harshit's to do; nothing has
been deployed yet. Two ways to host it, which share the same API image (`Dockerfile`):

| | Primary: one VM | Fallback: Render + Neon |
|---|---|---|
| Where | Oracle Cloud Always Free, Arm (4 cores, 24 GB) | Render free web service + Neon free Postgres |
| Walking | real footpaths (GraphHopper on the VM) | straight line × 1.3 |
| Always on | yes | sleeps after 15 min idle (~1 min to wake) |
| Files | `deploy/vm/` | `deploy/render/render.yaml` |

The map page can be served by the API itself (`/`), or hosted on Cloudflare Pages
(`deploy/pages/build.sh`).

## Primary: Oracle Always Free VM

1. **Account and VM** (Harshit): an Oracle Cloud account (card for verification only; stay on
   Always Free, never upgrade). Create an Ampere A1 instance (Ubuntu 24.04, up to 4 OCPU / 24 GB),
   open ports 80 and 443 in its security list, and install Docker.
2. **Domain:** point a hostname (e.g. `commute-pool.<your-domain>`) at the VM's public IP. Any free
   DNS works; Cloudflare's is fine.
3. **The OSM extract:** copy `data/raw/bengaluru.osm.pbf` (~130 MB, made as in
   `routing/README.md`) to the VM, e.g. `~/osm/`.
4. **Configure:** on the VM, `git clone` the repository, then
   `cp deploy/vm/.env.example deploy/vm/.env` and fill it in (`OSM_DIR=/home/ubuntu/osm`).
5. **Start:** `docker compose -f deploy/vm/compose.yaml --env-file deploy/vm/.env up -d --build`.
   GraphHopper builds its graph on first start (about 5 minutes, 2–3 GB of memory); the API waits
   for it. Caddy fetches the HTTPS certificate by itself.
6. **Seed tomorrow:** from the laptop (which has the routes file),
   `SIMULATOR_API_URL=https://<host> SIMULATOR_ADMIN_TOKEN=<DEMO_ADMIN_TOKEN> simulator/sim.sh tier_a publish`.
   The demo is rider-only: publishing and driving need the admin token.
7. **Nightly reset:** copy the routes file to the VM and add the same line to its crontab at
   22:00 IST (`30 16 * * *` UTC), so the next "tomorrow" exists before midnight. This is the
   primary scheduler; the GitHub workflow below is a backup.
8. **Check:** `curl https://<host>/actuator/health` says `UP`; open `https://<host>/`.

## Fallback: Render + Neon

1. **Neon** (Harshit): create a project (region Singapore), database `commutepool`. Run
   `create extension postgis; create extension btree_gist;` once in its SQL editor (Flyway also
   tries, but the extensions need the owner role). Note the JDBC URL, user and password.
2. **Render** (Harshit): "New → Blueprint", point it at the repository; it reads
   `deploy/render/render.yaml`. Fill in `DATABASE_URL`
   (`jdbc:postgresql://<host>/commutepool?sslmode=require`), `DATABASE_USER`, `DATABASE_PASSWORD`,
   `DEMO_ADMIN_TOKEN` (`openssl rand -hex 32`), and `CORS_ALLOWED_ORIGINS` if the page is on Pages.
3. **Seed** as in step 6 above, with the Render URL.

On 512 MB the API runs with half the memory as heap, capped metaspace and code cache, a 15% heap
share for routes (~2k routes) and 5 database connections. That's enough for Tier A demo volume,
and far from Tier B. Not measured on Render itself.

## The map page on Cloudflare Pages (optional)

`deploy/pages/build.sh https://<api-host>` writes `deploy/pages/dist/` (the page plus a
`config.js` with the API's URL). Upload that folder as a Pages project. Set the API's
`CORS_ALLOWED_ORIGINS` to the Pages URL.

## The nightly reset (framing §10)

The API deletes trips that departed more than a day ago (the `demo` profile's retention job).
Publishing the next "tomorrow" is the VM's cron line (above). For the Render fallback, which has
no cron, use `.github/workflows/demo-day.yml`, which is off until:
1. a release named `demo-data` exists with the asset `tier_a.jsonl.gz`
   (`gzip -k data/routes/tier_a.jsonl`, then `gh release create demo-data data/routes/tier_a.jsonl.gz`);
2. the repository secrets `DEMO_API_URL` and `DEMO_ADMIN_TOKEN`, and the variable
   `DEMO_ENABLED=true`, are set.

GitHub switches scheduled workflows off after 60 days without repository activity, so check it
now and then.

## Abuse limits on the public demo

- **Rider-only:** every driver-side write (publish, start, positions, boarding) needs the
  `X-Demo-Admin-Token` header.
- **Trip dates:** trips are accepted at most 7 days ahead, so retention reaches every trip.
- **Booking cap:** 3 active bookings per rider id. Rider ids are made up by the browser, so…
- **Rate limit:** …booking and replay writes are also limited to 20 a minute per client IP (the
  first `X-Forwarded-For` address, set by Caddy or Render).
- **Replays:** at most 20 at once, and one per rider.

## Checked locally

- The API image builds (2 min 17 s, 568 MB) and runs as a non-root user. Against the local
  Postgres, `/actuator/health` says `UP` and a search returns offers.
- The GraphHopper image builds, its download matches the pinned SHA-256, and it serves walking
  trees from the local graph. The compose health-check commands work in both containers.
- `docker compose -f deploy/vm/compose.yaml config` validates.

**Not tested:** the real VM, Render, Neon, Pages, Let's Encrypt, the GitHub workflows. They need
the accounts above.
