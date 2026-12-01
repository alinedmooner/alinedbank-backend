#!/usr/bin/env bash
# Tests for scripts/check-tdd.sh: every feat or fix commit on a branch must come after a test commit
# with the same scope.

set -euo pipefail

TESTS_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
SCRIPT="${TESTS_DIR}/../check-tdd.sh"
# shellcheck source=scripts/tests/lib.sh
source "${TESTS_DIR}/lib.sh"

# Creates a throwaway repository whose branch holds one empty commit per subject given, and prints
# its path. The base of the branch is tagged `base`.
make_repo() {
  local repo
  repo=$(mktemp -d)
  git -C "${repo}" init -q -b main
  git -C "${repo}" -c user.name=t -c user.email=t@example.com commit -q --allow-empty -m "chore: base"
  git -C "${repo}" tag base
  local subject
  for subject in "$@"; do
    git -C "${repo}" -c user.name=t -c user.email=t@example.com commit -q --allow-empty -m "${subject}"
  done
  echo "${repo}"
}

# Runs check-tdd.sh against the branch of a repository built from the given subjects.
check() {
  local repo
  repo=$(make_repo "$@")
  (cd "${repo}" && "${SCRIPT}" base HEAD)
}

assert_succeeds "test before feat with the same scope" \
  check "test(ledger): post balanced transactions" "feat(ledger): post balanced transactions"
assert_succeeds "test before fix with the same scope" \
  check "test(money): reject negative amounts" "fix(money): reject negative amounts"
assert_succeeds "branch without feat or fix commits" \
  check "docs: explain the ledger" "chore(deps): bump spring boot" "build: add checkstyle"
assert_succeeds "one test covers several feat commits of its scope" \
  check "test(web): problem details" "feat(web): problem details" "feat(web): cursor pagination"
assert_succeeds "breaking change marker keeps the scope" \
  check "test(ledger): new posting api" "feat(ledger)!: new posting api"

assert_fails "feat without any test commit" \
  check "feat(ledger): post balanced transactions"
assert_fails "test commit with another scope" \
  check "test(money): iban" "feat(ledger): post balanced transactions"
assert_fails "test commit after the feat commit" \
  check "feat(ledger): post balanced transactions" "test(ledger): post balanced transactions"
assert_fails "feat without a scope" \
  check "test(ledger): post" "feat: post"
assert_fails "usage error without arguments" "${SCRIPT}"

finish
