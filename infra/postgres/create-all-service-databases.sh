#!/usr/bin/env bash
# Runs create-service-database.sh for every service in $SERVICES (separated by spaces).
#
# Each role's password comes from <SERVICE>_<ROLE>_PASSWORD (for example LEDGER_APP_PASSWORD) and
# defaults to the role name, which is only acceptable for local development.

set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
: "${SERVICES:?SERVICES must list the services, separated by spaces}"

for service in ${SERVICES}; do
  upper=${service^^}
  owner_variable="${upper}_OWNER_PASSWORD"
  app_variable="${upper}_APP_PASSWORD"
  cdc_variable="${upper}_CDC_PASSWORD"
  OWNER_PASSWORD=${!owner_variable:-${service}_owner} \
    APP_PASSWORD=${!app_variable:-${service}_app} \
    CDC_PASSWORD=${!cdc_variable:-${service}_cdc} \
    "${SCRIPT_DIR}/create-service-database.sh" "${service}"
done
