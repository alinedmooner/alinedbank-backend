#!/usr/bin/env bash
# Static checks of docker-compose.yml and the Keycloak realm: the local stack must be valid in every
# profile, bounded in memory, observable through health checks, reachable only from this machine,
# and configured with the clients and scopes services rely on.

set -euo pipefail

TESTS_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
ROOT=$(cd "${TESTS_DIR}/../.." && pwd)
REALM="${ROOT}/infra/keycloak/alinedbank-realm.json"
# shellcheck source=scripts/tests/lib.sh
source "${TESTS_DIR}/lib.sh"

PROFILES=(--profile cdc --profile apps)

# Prints the fully resolved Compose configuration, every profile included, as JSON.
config_json() {
  (cd "${ROOT}" && docker compose "${PROFILES[@]}" config --format json 2>/dev/null)
}

# Succeeds when the jq filter given as the only argument prints an empty list for the configuration.
none_of() {
  local found
  found=$(config_json | jq -c "$1")
  if [[ ${found} != "[]" ]]; then
    echo "  offending: ${found}"
    return 1
  fi
}

# Succeeds when the jq expression given as the only argument is true for the configuration.
compose_has() {
  config_json | jq -e "$1" >/dev/null
}

# Succeeds when the jq expression given as the only argument is true for the realm.
realm_has() {
  jq -e "$1" "${REALM}" >/dev/null
}

assert_succeeds "the default configuration is valid" \
  bash -c "cd '${ROOT}' && docker compose config --quiet"
assert_succeeds "every profile is valid" \
  bash -c "cd '${ROOT}' && docker compose ${PROFILES[*]} config --quiet"

# One-shot containers (*-init) run to completion; everything else is long-lived.
assert_succeeds "every long-lived service has a health check" \
  none_of '[.services | to_entries[] | select((.key | endswith("-init")) | not)
            | select(.value.healthcheck == null) | .key]'
assert_succeeds "every service has a memory limit" \
  none_of '[.services | to_entries[] | select(.value.mem_limit == null) | .key]'
assert_succeeds "published ports are bound to 127.0.0.1 only" \
  none_of '[.services[] | (.ports // [])[] | select(.host_ip != "127.0.0.1") | .published]'
assert_succeeds "images are pinned to a version, never latest" \
  none_of '[.services[] | select(.image != null) | .image
            | select(test(":latest$") or (test(":") | not))]'

assert_succeeds "the realm file is valid JSON" jq empty "${REALM}"
assert_succeeds "the realm is alinedbank" realm_has '.realm == "alinedbank"'
assert_succeeds "service clients use client credentials only" \
  realm_has '[.clients[] | select(.clientId | endswith("-service"))
              | select(.serviceAccountsEnabled and (.standardFlowEnabled | not)
                       and (.directAccessGrantsEnabled | not))] | length == 3'
assert_succeeds "ledger scopes put ledger-service in the audience" \
  realm_has '[.clientScopes[] | select(.name | startswith("ledger:"))
              | .protocolMappers[] | select(.protocolMapper == "oidc-audience-mapper")
              | .config."included.custom.audience"] == ["ledger-service", "ledger-service", "ledger-service"]'
assert_succeeds "only payment-service may request ledger:post" \
  realm_has '[.clients[] | select((.optionalClientScopes // []) + (.defaultClientScopes // [])
              | index("ledger:post")) | .clientId] == ["payment-service"]'
assert_succeeds "only the rail simulator may deliver credit transfers, to payment-service" \
  realm_has '([.clients[] | select((.optionalClientScopes // []) | index("rail:inbound")) | .clientId]
              == ["rail-simulator"])
             and ([.clientScopes[] | select(.name == "rail:inbound") | .protocolMappers[]
                   | .config."included.custom.audience"] == ["payment-service"])'
assert_succeeds "the BFF signs customers in with the code flow and PKCE only" \
  realm_has '[.clients[] | select(.clientId == "bff")
              | select(.standardFlowEnabled and (.publicClient | not)
                       and (.directAccessGrantsEnabled | not) and (.implicitFlowEnabled | not)
                       and .attributes."pkce.code.challenge.method" == "S256")] | length == 1'
assert_succeeds "customers can register themselves in the realm" \
  realm_has '.registrationAllowed == true and .registrationEmailAsUsername == true'
assert_succeeds "the BFF accepts its callback on its own port and through the web client's dev servers" \
  realm_has '[.clients[] | select(.clientId == "bff") | .redirectUris[]]
             == ["http://localhost:8080/login/oauth2/code/keycloak",
                 "http://localhost:4200/login/oauth2/code/keycloak",
                 "http://localhost:4400/login/oauth2/code/keycloak"]'
assert_succeeds "the profile scope gives the names and locale the session greets with" \
  realm_has '[.clientScopes[] | select(.name == "profile") | .protocolMappers[] | .config."claim.name"]
             == ["given_name", "family_name", "preferred_username", "locale"]'
assert_succeeds "customer tokens carry the customer id and reach account, customer and payment services" \
  realm_has '[.clients[] | select(.clientId == "bff") | .protocolMappers[]
              | (.config."claim.name" // .config."included.custom.audience")]
             == ["customer_id", "account-service", "customer-service", "payment-service"]'
assert_succeeds "account scopes put account-service in the audience" \
  realm_has '[.clientScopes[] | select(.name | startswith("accounts:"))
              | .protocolMappers[] | select(.protocolMapper == "oidc-audience-mapper")
              | .config."included.custom.audience"] == ["account-service", "account-service"]'
assert_succeeds "only the KYC simulator may decide verifications, at customer-service" \
  realm_has '([.clients[] | select((.optionalClientScopes // []) | index("kyc:decide")) | .clientId]
              == ["kyc-simulator"])
             and ([.clientScopes[] | select(.name == "kyc:decide") | .protocolMappers[]
                   | .config."included.custom.audience"] == ["customer-service"])'
assert_succeeds "customer-service runs internally, reaching account-service and the KYC provider" \
  compose_has '.services."customer-service".ports == null
               and .services."customer-service".environment.ACCOUNT_SERVICE_URL == "http://account-service:8080"
               and .services."customer-service".environment.KYC_PROVIDER_URL == "http://simulators:8080"'
assert_succeeds "the BFF reaches payment-service, which sends codes to the simulated SMS gateway" \
  compose_has '.services.gateway.environment.PAYMENT_SERVICE_URL == "http://payment-service:8080"
               and .services."payment-service".environment.SMS_GATEWAY_URL == "http://simulators:8080"'
assert_succeeds "the BFF and the KYC simulator know where customer-service is" \
  compose_has '.services.gateway.environment.CUSTOMER_SERVICE_URL == "http://customer-service:8080"
               and .services.simulators.environment.CUSTOMER_SERVICE_URL == "http://customer-service:8080"'
assert_succeeds "only customer-service may request accounts:open" \
  realm_has '[.clients[] | select((.optionalClientScopes // []) + (.defaultClientScopes // [])
              | index("accounts:open")) | .clientId] == ["customer-service"]'
assert_succeeds "only account-service may request ledger:accounts" \
  realm_has '[.clients[] | select((.optionalClientScopes // []) + (.defaultClientScopes // [])
              | index("ledger:accounts")) | .clientId] == ["account-service"]'

finish
