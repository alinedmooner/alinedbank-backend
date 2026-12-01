#!/usr/bin/env bash
# Tests for commitlint.config.mjs: Conventional Commits with a known scope, and no attribution of
# the change to an AI assistant (no Co-Authored-By trailer for an assistant, no "generated with"
# footer).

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
assert_succeeds "human co-author" \
  lint "$(printf 'fix(money): round half even\n\nCo-Authored-By: Jane Doe <jane@example.com>')"

assert_fails "subject that is not conventional" \
  lint "Add the ledger"
assert_fails "unknown scope" \
  lint "feat(banana): add the ledger"
assert_fails "assistant co-author trailer" \
  lint "$(printf 'feat(ledger): post\n\nCo-Authored-By: Claude <noreply@anthropic.com>')"
assert_fails "assistant co-author trailer in lower case" \
  lint "$(printf 'feat(ledger): post\n\nco-authored-by: GitHub Copilot <copilot@github.com>')"
assert_fails "generated-with footer" \
  lint "$(printf 'feat(ledger): post\n\nGenerated with [Claude Code](https://claude.com/claude-code)')"

finish
