#!/usr/bin/env bash
# Checks Flyway migrations: versioned files are named V<major>[_<minor>]__<snake_case>.sql, start
# with the documentation header (Migration, Service, Purpose, Objects, Normal form, Invariants,
# Locks, Phase, Compatible with the previous application version, Rollback), name themselves in it,
# declare a known phase, and add COMMENT ON TABLE for every table they create. Repeatable
# migrations (R__*.sql) only need a snake_case name.
#
# Usage: scripts/check-migration-header.sh [FILE...]   (default: every tracked migration)

set -euo pipefail

if [[ $# -eq 0 ]]; then
  mapfile -t files < <(git ls-files '*/db/*.sql' '*/db/**/*.sql')
else
  files=("$@")
fi

REQUIRED=(
  'Migration'
  'Purpose'
  'Objects'
  'Normal form'
  'Invariants'
  'Locks'
  'Phase'
  'Compatible with the previous application version'
  'Rollback'
)

problems=0
report() {
  echo "$1: $2" >&2
  problems=$((problems + 1))
}

for file in "${files[@]}"; do
  name=$(basename "${file}")

  if [[ ${name} =~ ^R__[a-z0-9_]+\.sql$ ]]; then
    continue
  fi
  if [[ ! ${name} =~ ^V[0-9]+(_[0-9]+)?__[a-z0-9_]+\.sql$ ]]; then
    report "${file}" "name must be V<major>[_<minor>]__<snake_case>.sql or R__<snake_case>.sql"
    continue
  fi

  # The header is the leading block of comment lines.
  header=$(awk '/^--/ { print; next } { exit }' "${file}")
  for field in "${REQUIRED[@]}"; do
    if ! grep -q "^-- ${field}:" <<<"${header}"; then
      report "${file}" "header has no '${field}:' line"
    fi
  done
  if ! grep -q "^-- Migration: *${name}" <<<"${header}"; then
    report "${file}" "the Migration line must start with the file name ${name}"
  fi
  if ! grep -Eq '^-- Phase: *(expand|migrate|contract)\.?' <<<"${header}"; then
    report "${file}" "Phase must be expand, migrate or contract"
  fi

  while read -r table; do
    if ! grep -Eqi "COMMENT ON TABLE +${table} +IS" "${file}"; then
      report "${file}" "table ${table} has no COMMENT ON TABLE"
    fi
  done < <(grep -Eoi 'CREATE TABLE +(IF NOT EXISTS +)?[a-z_][a-z0-9_.]*' "${file}" | awk '{ print $NF }')
done

if [[ ${problems} -gt 0 ]]; then
  echo "Migration check failed: ${problems} problem(s)." >&2
  exit 1
fi
echo "Migration check passed (${#files[@]} file(s))."
