# Postgres 18 with PostGIS 3 (ADR-0003, ADR-0007).
# The postgis/postgis images are amd64-only, so on an arm64 Mac they run under emulation, which
# would distort every load test. The official Debian postgres image already trusts the PostgreSQL
# project's apt repository (apt.postgresql.org), which builds PostGIS for both architectures.
# Pinned to the versions experiment 003 measured (Postgres 18.7, PostGIS 3.7). The apt repository
# keeps only recent builds, so when 3.7 leaves it the build fails loudly: re-measure, then bump.
FROM postgres:18.7

RUN apt-get update \
 && apt-get install -y --no-install-recommends 'postgresql-18-postgis-3=3.7.*' \
 && rm -rf /var/lib/apt/lists/*
