#!/usr/bin/env bash
# Lints every tracked Flyway migration:
#   1. scripts/check-migration-header.sh: names, documentation header, table comments;
#   2. Squawk: migrations that would lock tables, rewrite them or break running code;
#   3. SQLFluff: SQL style (PostgreSQL dialect).
#
# Flyway placeholders such as ${flyway:defaultSchema} are not SQL, so Squawk and SQLFluff read a
# copy in which each placeholder is replaced by a sample value.
#
# Usage: scripts/lint-sql.sh

set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "${ROOT}"

mapfile -t migrations < <(git ls-files '*/db/*.sql' '*/db/**/*.sql')
if [[ ${#migrations[@]} -eq 0 ]]; then
  echo "no migrations"
  exit 0
fi

scripts/check-migration-header.sh "${migrations[@]}"

rendered=$(mktemp -d)
trap 'rm -rf "${rendered}"' EXIT
for migration in "${migrations[@]}"; do
  target="${rendered}/${migration}"
  mkdir -p "$(dirname "${target}")"
  # The ${flyway:...} placeholders are literal text to replace, not shell expansions.
  # shellcheck disable=SC2016
  sed -e 's/\${flyway:defaultSchema}/service/g' -e 's/\${flyway:[A-Za-z]*}/placeholder/g' \
    "${migration}" >"${target}"
done

(cd "${rendered}" && "${ROOT}/node_modules/.bin/squawk" --config "${ROOT}/.squawk.toml" "${migrations[@]}")
uvx --quiet sqlfluff==4.5.0 lint --config "${ROOT}/.sqlfluff" "${rendered}"
