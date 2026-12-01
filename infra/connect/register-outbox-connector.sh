#!/usr/bin/env bash
# Creates or updates the Debezium connector that streams a service's outbox table to Kafka, from
# the template in outbox-connector.json. Idempotent: PUT replaces the configuration.
#
# Usage: register-outbox-connector.sh SERVICE
# Environment:
#   CONNECT_URL          Kafka Connect REST API (default http://localhost:8083)
#   DATABASE_HOST        host Debezium reaches PostgreSQL at (default postgres)
#   CDC_PASSWORD         password of <service>_cdc (default the role name, local development only)
#   REPLICATION_FACTOR   replication of topics Connect creates (default 1)

set -euo pipefail

service=${1:-}
if [[ ! ${service} =~ ^[a-z][a-z0-9_]{0,40}$ ]]; then
  echo "usage: $0 SERVICE" >&2
  exit 2
fi

template="$(dirname "${BASH_SOURCE[0]}")/outbox-connector.json"
connect_url=${CONNECT_URL:-http://localhost:8083}

config=$(sed \
  -e "s/{{SERVICE}}/${service}/g" \
  -e "s/{{DATABASE_HOST}}/${DATABASE_HOST:-postgres}/g" \
  -e "s/{{CDC_PASSWORD}}/${CDC_PASSWORD:-${service}_cdc}/g" \
  -e "s/{{REPLICATION_FACTOR}}/${REPLICATION_FACTOR:-1}/g" \
  "${template}")

curl --silent --show-error --fail \
  --request PUT \
  --header "Content-Type: application/json" \
  --data "${config}" \
  "${connect_url}/connectors/${service}-outbox/config" >/dev/null

echo "Connector ${service}-outbox registered."
