#!/usr/bin/env bash
# Usage: loadtest/run-live.sh <label> <trips> <watchers> <interval> [duration] [speedup] [watch-url]
# Load-tests the live path (experiment 004) against the API on :8081, sampling the API's and
# Redis's CPU every 5 s. Results go to docs/experiments/004-results/<label>.{json,cpu.txt}.
set -euo pipefail
cd "$(dirname "$0")/.."
label="$1"; trips="$2"; watchers="$3"; interval="$4"; duration="${5:-120s}"; speedup="${6:-2}"
watch_url="${7:-http://localhost:8081}"
out=docs/experiments/004-results
mkdir -p "$out"
api_pid=$(lsof -tiTCP:8081 -sTCP:LISTEN)
api2_pid=$(lsof -tiTCP:8082 -sTCP:LISTEN || true)
( while sleep 5; do
    printf '%s api=%s api2=%s redis=%s\n' "$(date +%T)" "$(ps -o %cpu= -p "$api_pid" | tr -d ' ')" \
      "$( [ -n "$api2_pid" ] && ps -o %cpu= -p "$api2_pid" | tr -d ' ' || echo -)" \
      "$(docker stats --no-stream --format '{{.CPUPerc}}' commute-pool-redis-1 2>/dev/null || echo -)"
  done ) > "$out/$label.cpu.txt" &
sampler=$!
trap 'kill $sampler 2>/dev/null' EXIT
simulator/sim.sh tier_b live --trips="$trips" --watchers="$watchers" --interval="$interval" \
  --duration="$duration" --speedup="$speedup" --watch-url="$watch_url" --out="$out/$label.json"
