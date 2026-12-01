#!/usr/bin/env bash
# Starts the core local stack and checks that each piece works, not just that its container runs:
#
#   - PostgreSQL: a service's app role connects to its own database and not to another's.
#   - Kafka: a topic can be created and listed.
#   - Schema Registry: answers its API.
#   - Keycloak: issues a client-credentials token whose audience is the ledger.
#   - Valkey: answers PING.
#
# Usage: scripts/smoke-infra.sh [--keep]   (--keep leaves the stack running)

set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "${ROOT}"

keep=false
if [[ ${1:-} == "--keep" ]]; then
  keep=true
fi

cleanup() {
  if [[ ${keep} == false ]]; then
    docker compose down --volumes --remove-orphans >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

step() { echo "== $*"; }
fail() {
  echo "FAIL: $*" >&2
  exit 1
}

step "starting the core stack"
scripts/stack-up.sh

step "PostgreSQL: ledger_app reaches its database and no other"
docker compose exec -T -e PGPASSWORD=ledger_app postgres \
  psql --host localhost --username ledger_app --dbname ledger --no-psqlrc --quiet \
  --command 'SELECT current_schema()' | grep -q ledger || fail "ledger_app cannot use its schema"
if docker compose exec -T -e PGPASSWORD=ledger_app postgres \
  psql --host localhost --username ledger_app --dbname account --no-psqlrc --quiet \
  --command 'SELECT 1' >/dev/null 2>&1; then
  fail "ledger_app connected to the account database"
fi

step "Kafka: create and list a topic"
docker compose exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 \
  --create --if-not-exists --topic smoke.check.v1 --partitions 1 --replication-factor 1 >/dev/null
docker compose exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 \
  --list | grep -q '^smoke.check.v1$' || fail "topic not listed"

step "Schema Registry: answers"
curl --silent --fail http://127.0.0.1:8085/subjects >/dev/null || fail "schema registry"

step "Keycloak: client-credentials token for the ledger"
token=$(curl --silent --fail \
  --data grant_type=client_credentials \
  --data client_id=payment-service \
  --data client_secret=payment-service-local-secret \
  --data scope=ledger:post \
  http://127.0.0.1:8180/realms/alinedbank/protocol/openid-connect/token | jq -r .access_token)
payload=$(cut -d. -f2 <<<"${token}" | tr '_-' '/+')
while ((${#payload} % 4)); do payload+="="; done
claims=$(base64 --decode <<<"${payload}")
jq -e '(.sub | length > 0) and (.aud == "ledger-service" or (.aud | index("ledger-service"))) and (.scope | split(" ") | index("ledger:post"))' \
  <<<"${claims}" >/dev/null || fail "token without ledger audience or scope: ${claims}"

step "Valkey: PING"
docker compose exec -T valkey valkey-cli ping | grep -q PONG || fail "valkey"

step "memory in use"
mapfile -t containers < <(docker compose ps --quiet)
docker stats --no-stream --format '{{.Name}}\t{{.MemUsage}}' "${containers[@]}"

echo "smoke test passed"
