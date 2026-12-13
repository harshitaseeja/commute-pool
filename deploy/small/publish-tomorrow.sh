#!/usr/bin/env bash
# Publishes the demo's "tomorrow" (Tier A trips for the next Bengaluru day) through the API, from
# the VM itself: the simulator runs in a throwaway Java container on the stack's network and talks
# to the API directly, with the admin token from deploy/small/.env. Publishing a day twice is
# harmless (trip ids are per route and day). The VM's crontab runs it at 22:00 IST:
#   30 16 * * * /home/ubuntu/commute-pool/deploy/small/publish-tomorrow.sh >> /home/ubuntu/publish.log 2>&1
# Needs simulator/target/simulator-0.1.0-SNAPSHOT.jar and data/routes/tier_a.jsonl (copied from a
# laptop: they're built there).
set -euo pipefail
cd "$(dirname "$0")/../.."
token="$(grep '^DEMO_ADMIN_TOKEN=' deploy/small/.env | cut -d= -f2-)"
echo "$(date -u +%FT%TZ) publishing tomorrow"
docker run --rm --network commute-pool-demo_default -v "$PWD:/repo:ro" -w /repo \
    -e SIMULATOR_API_URL=http://api:8081 -e SIMULATOR_ADMIN_TOKEN="$token" -e SIMULATOR_PARALLELISM=4 \
    -e JAVA_TOOL_OPTIONS="-Xmx256m -XX:+UseSerialGC" \
    eclipse-temurin:25-jre \
    java -jar simulator/target/simulator-0.1.0-SNAPSHOT.jar \
    --spring.config.import=file:simulator/scenarios/tier_a.yaml publish
