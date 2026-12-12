#!/usr/bin/env bash
# Usage: simulator/sim.sh <scenario> <routes|publish|queries> [--option=value ...]
# Runs from the repo root, so relative paths (scenarios, data/) work. Build first: ./mvnw -pl simulator -am package -DskipTests
set -euo pipefail
cd "$(dirname "$0")/.."
scenario="$1"; shift
exec java -jar simulator/target/simulator-0.1.0-SNAPSHOT.jar \
  --spring.config.import="file:simulator/scenarios/${scenario}.yaml" "$@"
