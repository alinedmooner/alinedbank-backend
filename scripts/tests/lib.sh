#!/usr/bin/env bash
# Shared helpers for the shell test suites in scripts/tests.
#
# Each suite sources this file, calls the assert_* functions and ends with `finish`, which prints a
# summary and exits non-zero if any assertion failed.

set -euo pipefail

# Number of failed assertions in the current suite.
FAILURES=0
# Number of assertions run in the current suite.
ASSERTIONS=0

# Runs a command and expects it to succeed.
#   $1      description shown on failure
#   $2...   command and arguments
assert_succeeds() {
  local description=$1
  shift
  ASSERTIONS=$((ASSERTIONS + 1))
  if ! "$@" >/dev/null 2>&1; then
    FAILURES=$((FAILURES + 1))
    echo "FAIL: ${description} (expected success)"
  fi
}

# Runs a command and expects it to fail.
#   $1      description shown on failure
#   $2...   command and arguments
assert_fails() {
  local description=$1
  shift
  ASSERTIONS=$((ASSERTIONS + 1))
  if "$@" >/dev/null 2>&1; then
    FAILURES=$((FAILURES + 1))
    echo "FAIL: ${description} (expected failure)"
  fi
}

# Prints the summary of the suite and exits with its status.
finish() {
  echo "${ASSERTIONS} assertions, ${FAILURES} failures"
  if [[ ${FAILURES} -gt 0 ]]; then
    exit 1
  fi
}
