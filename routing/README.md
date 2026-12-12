# Routing data

GraphHopper and the OpenStreetMap extract are not in git (`data/` is ignored). To rebuild them:

1. **GraphHopper 11.1:** download `graphhopper-web-11.1.jar` from the
   [GraphHopper releases](https://github.com/graphhopper/graphhopper/releases/tag/11.1) into
   `data/raw/`, and check its SHA-256 against the release page.
2. **OSM data** (© OpenStreetMap contributors, ODbL): download `southern-zone-latest.osm.pbf` from
   [Geofabrik's India pages](https://download.geofabrik.de/asia/india.html) into `data/raw/`, check the
   `.md5`, then clip Bengaluru with osmium:
   ```bash
   osmium extract --bbox 77.35,12.75,77.90,13.25 --strategy smart data/raw/southern-zone-latest.osm.pbf -o data/raw/bengaluru.osm.pbf
   ```
3. Start GraphHopper with `routing/run-graphhopper.sh`. The first start builds `data/graphs/bengaluru/`.

## The exact data our routes and experiments used

Geofabrik's `-latest` file changes every day, and routes (so the load-test data) change with it.
Same scenario + seed reproduce the same files only with the same extract:

| File | Data as of | Checksum |
|---|---|---|
| `southern-zone-latest.osm.pbf` | 2026-12-10T21:21:06Z (OSM replication timestamp) | MD5 `28fa3611816ec14e98a7efdbc5d5ea10` |
| `bengaluru.osm.pbf` (clipped as above) | same | SHA-256 `4278a624a1ab65f959c4cf6ad90c10d3cdec993e409323ca9cbcdfaf7499a8cf` |

To reproduce on a later day, keep a copy of these two files; Geofabrik only serves the latest.
