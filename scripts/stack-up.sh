#!/usr/bin/env bash
# Starts the local stack and waits until it is ready.
#
# `docker compose up --wait` reports a one-shot container that finished as a failure, so the
# long-lived services are started and awaited first, and then every one-shot *-init service runs to
# completion. The init services are idempotent, so running them on every start is safe.
#
# Usage: scripts/stack-up.sh [compose options such as --profile cdc]

set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

mapfile -t services < <(docker compose "$@" config --services)
long_lived=()
one_shot=()
for service in "${services[@]}"; do
  if [[ ${service} == *-init ]]; then
    one_shot+=("${service}")
  else
    long_lived+=("${service}")
  fi
done

docker compose "$@" up --detach --wait --wait-timeout 300 --no-deps "${long_lived[@]}"
for service in "${one_shot[@]}"; do
  docker compose "$@" run --rm --no-deps "${service}"
done
