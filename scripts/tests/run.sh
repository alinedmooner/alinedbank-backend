#!/usr/bin/env bash
# Runs every shell test suite in this directory (files named *_test.sh) and fails if any fails.

set -euo pipefail

TESTS_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
status=0
for suite in "${TESTS_DIR}"/*_test.sh; do
  echo "== $(basename "${suite}")"
  if ! bash "${suite}"; then
    status=1
  fi
done
exit "${status}"
