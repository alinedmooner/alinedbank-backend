#!/usr/bin/env bash
# Tests for commitlint.config.mjs: Conventional Commits with a known scope and bodies of at most
# 100 characters per line.

set -euo pipefail

TESTS_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
ROOT="${TESTS_DIR}/../.."
# shellcheck source=scripts/tests/lib.sh
source "${TESTS_DIR}/lib.sh"

# Lints the message given as the only argument with the repository's commitlint configuration.
lint() {
  (cd "${ROOT}" && printf '%s\n' "$1" | pnpm exec commitlint)
}

assert_succeeds "conventional commit with a known scope" \
  lint "feat(ledger): post balanced transactions"
assert_succeeds "conventional commit without a scope" \
  lint "chore: initial commit"
assert_succeeds "body with short lines" \
  lint "$(printf 'fix(money): round half even\n\nBanker rounding avoids a bias in totals.')"

assert_fails "subject that is not conventional" \
  lint "Add the ledger"
assert_fails "unknown scope" \
  lint "feat(banana): add the ledger"
assert_fails "body line over 100 characters" \
  lint "$(printf 'feat(ledger): post\n\n%0101d' 0)"

finish
