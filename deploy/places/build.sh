#!/usr/bin/env bash
# Rebuilds the map page's place list (static/data/places.json) from the Bengaluru OSM extract
# (routing/README.md says how to get data/raw/bengaluru.osm.pbf). Needs osmium and python3.
#   deploy/places/build.sh
set -euo pipefail
cd "$(dirname "$0")/../.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
osmium tags-filter -O -o "$work/places.osm.pbf" data/raw/bengaluru.osm.pbf \
    n/place=suburb,neighbourhood,quarter,locality n/railway=station n/station=subway \
    wa/place=suburb,neighbourhood,quarter wa/landuse=commercial wa/office wa/amenity=university wa/shop=mall
osmium export -O -f geojsonseq --geometry-types=point,polygon -o "$work/places.geojsonseq" "$work/places.osm.pbf"
mkdir -p app/src/main/resources/static/data
python3 deploy/places/places.py "$work/places.geojsonseq" app/src/main/resources/static/data/places.json
