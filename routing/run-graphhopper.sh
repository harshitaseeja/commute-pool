#!/usr/bin/env bash
# Starts GraphHopper on http://localhost:8989 for route generation (ADR-0006).
# Needs data/raw/graphhopper-web-11.1.jar and data/raw/bengaluru.osm.pbf (see routing/README.md).
set -euo pipefail
cd "$(dirname "$0")/.."
exec java -Xmx2g -jar data/raw/graphhopper-web-11.1.jar server routing/graphhopper.yml
