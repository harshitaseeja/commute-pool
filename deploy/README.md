# Deploying the demo

Everything here is free and can't bill (framing §11). Sign-ups are Harshit's to do.

**Live now (13 Dec 2026): https://commute-pool.harshitaseeja.com**, on one AWS t4g.small: see "Current:
AWS Free plan, one small VM" below. The Oracle VM was the plan, but Oracle's sign-up kept
rejecting the address. Three ways to host it, which share the same API image (`Dockerfile`):

| | Primary: one VM | Fallback: Render + Neon |
|---|---|---|
| Where | Oracle Cloud Always Free, Arm (4 cores, 24 GB) | Render free web service + Neon free Postgres |
| Walking | real footpaths (GraphHopper on the VM) | straight line × 1.3 |
| Always on | yes | sleeps after 15 min idle (~1 min to wake) |
| Files | `deploy/vm/` | `deploy/render/render.yaml` |

The map page can be served by the API itself (`/`), or hosted on Cloudflare Pages
(`deploy/pages/build.sh`).

## Current: AWS Free plan, one small VM

AWS's Free plan (accounts opened after 15 July 2025) can't be charged until you upgrade: $100–200
of credits, ending after 6 months or when the credits run out. **Never upgrade, and don't join AWS
Organizations or set up Control Tower** (either switches the account to paid). Accounts made with
the new project-based sign-up get one Region from the contact address: India gets Sydney
(`ap-southeast-2`), about 150 ms from Bengaluru.

| | |
|---|---|
| Machine | t4g.small (2 Arm vCPUs, 2 GB) + 2 GB swap, Ubuntu 24.04, 20 GB gp3, Elastic IP |
| Cost | ~$21 a month from credits in Sydney: t4g.small ~$15.50, the public IPv4 $3.65, 20 GB gp3 ~$1.90. $100 lasts ~4.5 months; the Free plan's activity credits (up to $100 more) stretch it to the full 6 |
| Stack | `deploy/small/compose.yaml`: Caddy, the API (1 GB cap), Postgres (512 MB cap) |
| Walking | straight line × 1.3 (no room for GraphHopper) |
| Hostname | `commute-pool.harshitaseeja.com`: an A record on Cloudflare DNS, **DNS only** (grey cloud), so Caddy gets its own certificate and live updates stream straight through. `13-236-34-24.sslip.io` (a free name for any IP) still works too |
| Free plan ends | ~June 2027, or earlier when the credits run out: move the demo first |
| Budget | `commute-pool monthly`: $25 a month, emailing at 80% actual and 100% forecast. Exclude the charge type "Credit" (Edit → Filter specific AWS cost dimensions) once Cost Explorer has data, a day after the first usage; until then credits cancel the cost out and it reads ~$0 |

Steps, as done:
1. **Account** (Harshit): sign up on the Free plan. In EC2: import the SSH public key as a key
   pair, launch Ubuntu 24.04 **64-bit (Arm)** on t4g.small with a security group allowing SSH from
   your own IP and HTTP + HTTPS from anywhere, 20 GB gp3, then allocate an Elastic IP and
   associate it. If SSH times out, the security group's SSH source isn't the address SSH really
   leaves from (a VPN or a proxy can differ from the browser's "My IP").
2. **The VM:** a 2 GB swap file, Docker Engine + Compose from Docker's apt repository, then
   `git clone` the repository and copy `deploy/small/` if it isn't committed yet.
3. **Secrets** are made on the VM and never leave it:
   `deploy/small/.env` from `.env.example`, with `openssl rand -hex 32` values and
   `DOMAIN=commute-pool.harshitaseeja.com, 13-236-34-24.sslip.io` (Caddy serves every name listed).
4. **Images** are built on the laptop and shipped (a Maven build doesn't fit 2 GB well):
   `deploy/small/ship.sh ubuntu@<ip> -i ~/.ssh/<key>`.
5. **Start:** `docker compose -f deploy/small/compose.yaml --env-file deploy/small/.env up -d`.
   Caddy gets the certificate by itself.
6. **Tomorrow's trips:** copy `simulator/target/simulator-0.1.0-SNAPSHOT.jar` and
   `data/routes/tier_a.jsonl` to the same paths on the VM, then run
   `deploy/small/publish-tomorrow.sh` once and add its crontab line (22:00 IST). It runs the
   simulator in a throwaway container on the stack's network, with the token from `.env`.

Measured on the live box: about 320 MB used by the three containers at rest; 3,632 trips
published in 28 s; a search answers in about 1 s from Bengaluru.

**To update** after a change: run `ship.sh` again, then the `up -d` above (the API restarts; the
database volume stays).

## Plan A (not used): Oracle Always Free VM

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
