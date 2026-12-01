#!/usr/bin/env bash
# Starts the local stack and waits until it is ready, in three phases:
#
#   1. infrastructure: long-lived services without the dev.alinedbank.kind=app label;
#   2. one-shot *-init services, run to completion (they are idempotent);
#   3. back-end services (label dev.alinedbank.kind=app), once their databases exist.
#
# `docker compose up --wait` reports a one-shot container that finished as a failure, which is why
# the phases are started separately.
#
# Usage: scripts/stack-up.sh [compose options such as --profile cdc --profile apps]

set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

config=$(docker compose "$@" config --format json)
mapfile -t infrastructure < <(jq -r '.services | to_entries[]
  | select((.key | endswith("-init") | not) and (.value.labels["dev.alinedbank.kind"] != "app"))
  | .key' <<<"${config}")
mapfile -t one_shot < <(jq -r '.services | keys[] | select(endswith("-init"))' <<<"${config}")
mapfile -t apps < <(jq -r '.services | to_entries[]
  | select(.value.labels["dev.alinedbank.kind"] == "app") | .key' <<<"${config}")

docker compose "$@" up --detach --wait --wait-timeout 300 --no-deps "${infrastructure[@]}"
for service in "${one_shot[@]}"; do
  docker compose "$@" run --rm --no-deps "${service}"
done
if [[ ${#apps[@]} -gt 0 ]]; then
  docker compose "$@" up --detach --wait --wait-timeout 300 --no-deps --build "${apps[@]}"
fi
