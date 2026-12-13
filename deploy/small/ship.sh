#!/usr/bin/env bash
# Builds the API and Postgres images on this machine for linux/arm64 and copies them to the VM
# over SSH (no registry). An Apple Silicon Mac builds arm64 natively.
#   deploy/small/ship.sh ubuntu@<vm-ip> [ssh options...]
set -euo pipefail
cd "$(dirname "$0")/../.."
target="${1:?usage: deploy/small/ship.sh <user@host> [ssh options...]}"
shift
docker build --platform linux/arm64 -t commute-pool-api:latest .
docker build --platform linux/arm64 -t commute-pool-postgres:18-postgis postgres
docker save commute-pool-api:latest commute-pool-postgres:18-postgis | gzip | ssh "$@" "$target" 'gunzip | docker load'
