#!/usr/bin/env bash
# Tests for scripts/check-migration-header.sh: every Flyway migration is named V<version>__<what>.sql,
# starts with the documentation header and documents every table it creates.

set -euo pipefail

TESTS_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
SCRIPT="${TESTS_DIR}/../check-migration-header.sh"
# shellcheck source=scripts/tests/lib.sh
source "${TESTS_DIR}/lib.sh"

WORK=$(mktemp -d)
trap 'rm -rf "${WORK}"' EXIT

HEADER='-- Migration:   NAME
-- Service:     ledger-service
-- Purpose:     Create the chart of accounts.
-- Objects:     + table ledger_account
-- Normal form: BCNF. Key: id.
-- Invariants:  none beyond the keys.
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new table).
-- Rollback:    forward only.'

# Writes a migration named $1 whose header is the default one with NAME replaced by the file name,
# followed by the body in $2; prints its path.
migration() {
  local file="${WORK}/$1"
  printf '%s\n\n%s\n' "${HEADER//NAME/$1}" "$2" >"${file}"
  echo "${file}"
}

TABLE='CREATE TABLE ledger_account (id uuid PRIMARY KEY);
COMMENT ON TABLE ledger_account IS '"'"'Accounts of the chart.'"'"';'

assert_succeeds "a documented migration" \
  "${SCRIPT}" "$(migration V0001__create_ledger_account.sql "${TABLE}")"
assert_succeeds "a shared migration with a minor version" \
  "${SCRIPT}" "$(migration V0_1__create_outbox.sql "${TABLE}")"
assert_succeeds "a repeatable migration needs no header" \
  "${SCRIPT}" "$(printf 'GRANT SELECT ON x TO y;\n' >"${WORK}/R__grants.sql" && echo "${WORK}/R__grants.sql")"

assert_fails "a name without a version" \
  "${SCRIPT}" "$(migration create_ledger_account.sql "${TABLE}")"
assert_fails "a name in camel case" \
  "${SCRIPT}" "$(migration V0002__CreateLedgerAccount.sql "${TABLE}")"
assert_fails "a header naming another file" \
  "${SCRIPT}" "$(migration V0003__create_ledger_account.sql "${TABLE}" | xargs -I{} sh -c 'sed -i "s/V0003__/V0009__/" {} && echo {}')"
assert_fails "a table without COMMENT ON TABLE" \
  "${SCRIPT}" "$(migration V0004__create_ledger_account.sql 'CREATE TABLE ledger_account (id uuid PRIMARY KEY);')"
assert_fails "an unknown phase" \
  "${SCRIPT}" "$(migration V0005__create_ledger_account.sql "${TABLE}" | xargs -I{} sh -c 'sed -i "s/Phase:       expand./Phase:       whenever./" {} && echo {}')"

for line in Purpose Objects 'Normal form' Invariants Locks Phase 'Compatible with the previous application version' Rollback; do
  name=${line// /_}
  file=$(migration "V0006__without_${name,,}.sql" "${TABLE}")
  sed -i "/^-- ${line}:/d" "${file}"
  assert_fails "a header without ${line}" "${SCRIPT}" "${file}"
done

finish
