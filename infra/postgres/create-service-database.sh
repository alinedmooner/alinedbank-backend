#!/usr/bin/env bash
# Creates, idempotently, the database of one service and its three roles:
#
#   <service>_owner  owns the database and the schema named after the service. Flyway connects as
#                    this role; nothing else does.
#   <service>_app    the role the running service connects as. It can use the schema but owns
#                    nothing in it: it only gets the privileges the migrations grant it.
#   <service>_cdc    may open a replication connection, so Debezium can stream the outbox. The
#                    migrations grant it SELECT on the outbox table only.
#
# No role can connect to another service's database. Running the script again resets the
# passwords and changes nothing else, so it can run on every `docker compose up`.
#
# Usage: create-service-database.sh SERVICE
# Environment: OWNER_PASSWORD, APP_PASSWORD and CDC_PASSWORD (required). The connection uses the
# libpq variables (PGHOST, PGPORT, PGUSER, PGPASSWORD); inside the PostgreSQL container it defaults
# to the local socket as POSTGRES_USER.
#
# Used by the database init container in docker-compose.yml and by ServicePostgresContainer in
# platform-test-support, so tests run against the same set-up as local development.

set -euo pipefail

service=${1:-}
if [[ ! ${service} =~ ^[a-z][a-z0-9_]{0,40}$ ]]; then
  echo "usage: $0 SERVICE (lower-case letters, digits and underscores)" >&2
  exit 2
fi
: "${OWNER_PASSWORD:?OWNER_PASSWORD is required}"
: "${APP_PASSWORD:?APP_PASSWORD is required}"
: "${CDC_PASSWORD:?CDC_PASSWORD is required}"

export PGUSER=${PGUSER:-${POSTGRES_USER:-postgres}}
admin_database=${PGDATABASE:-${POSTGRES_DB:-postgres}}

# Runs the SQL read from standard input against a database, with the service name and passwords
# available as psql variables. Identifiers and literals are quoted with format(%I, %L).
run_sql() {
  psql --no-psqlrc --quiet --set=ON_ERROR_STOP=1 \
    --set=service="${service}" \
    --set=owner_password="${OWNER_PASSWORD}" \
    --set=app_password="${APP_PASSWORD}" \
    --set=cdc_password="${CDC_PASSWORD}" \
    --dbname="$1"
}

run_sql "${admin_database}" <<'SQL'
SELECT format('CREATE ROLE %I', role)
FROM unnest(ARRAY[:'service' || '_owner', :'service' || '_app', :'service' || '_cdc']) AS role
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = role)
\gexec

SELECT format('ALTER ROLE %I LOGIN NOREPLICATION PASSWORD %L', :'service' || '_owner', :'owner_password')
\gexec
SELECT format('ALTER ROLE %I LOGIN NOREPLICATION PASSWORD %L', :'service' || '_app', :'app_password')
\gexec
SELECT format('ALTER ROLE %I LOGIN REPLICATION PASSWORD %L', :'service' || '_cdc', :'cdc_password')
\gexec

SELECT format('CREATE DATABASE %I OWNER %I', :'service', :'service' || '_owner')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'service')
\gexec

SELECT format('REVOKE ALL ON DATABASE %I FROM PUBLIC', :'service')
\gexec
SELECT format('GRANT CONNECT ON DATABASE %I TO %I, %I', :'service', :'service' || '_app', :'service' || '_cdc')
\gexec
SQL

run_sql "${service}" <<'SQL'
SELECT format('CREATE SCHEMA IF NOT EXISTS %I AUTHORIZATION %I', :'service', :'service' || '_owner')
\gexec

REVOKE ALL ON SCHEMA public FROM PUBLIC;

SELECT format('GRANT USAGE ON SCHEMA %I TO %I, %I', :'service', :'service' || '_app', :'service' || '_cdc')
\gexec

SELECT format('ALTER ROLE %I IN DATABASE %I SET search_path = %I', role, :'service', :'service')
FROM unnest(ARRAY[:'service' || '_owner', :'service' || '_app', :'service' || '_cdc']) AS role
\gexec
SQL

echo "Database ${service} is ready with roles ${service}_owner, ${service}_app and ${service}_cdc."
