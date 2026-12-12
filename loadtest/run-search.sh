#!/usr/bin/env bash
# Runs the search load test at one or more rates, after a discarded warm-up. k6 runs in Docker on
# CPUs 6-9 (Postgres is on 0-2; the API on the host JVM shares all cores: see compose.yaml).
#   loadtest/run-search.sh <tier> <day> <seconds per rate> <rate>...
#   loadtest/run-search.sh tier_b 2026-12-13 60 1 2 5
# Each run's full k6 summary lands in data/results/<timestamp>-<tier>-r<rate>.json.
set -euo pipefail
cd "$(dirname "$0")/.."
tier="$1"; day="$2"; seconds="$3"; shift 3
mkdir -p data/results
stamp=$(date +%Y%m%dT%H%M%S)

k6() {  # $1 = rate, $2 = seconds, $3 = tag
  local out
  if ! out=$(docker run --rm -i --cpuset-cpus=6-9 \
      -v "$PWD/loadtest:/scripts:ro" -v "$PWD/data/queries:/data/queries:ro" -v "$PWD/data/results:/results" \
      -e RATE="$1" -e DURATION_S="$2" -e DAY="$day" -e QUERIES="/data/queries/${tier}.jsonl" -e TAG="$3" \
      grafana/k6:2.4.0 run --quiet /scripts/search.js 2>&1); then
    echo "$out" >&2; return 1
  fi
  echo "$out" | grep -v '^time=' | tail -1
}

echo "warm-up (discarded): $(k6 "$1" 20 "${stamp}-${tier}-warmup")"
for rate in "$@"; do
  k6 "$rate" "$seconds" "${stamp}-${tier}-r${rate}"
done
