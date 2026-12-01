#!/usr/bin/env bash
# Checks the test-first order of a branch: every `feat(scope)` or `fix(scope)` commit between BASE
# and HEAD must come after a `test(scope)` commit with the same scope. feat and fix commits must
# have a scope. Squash merges keep `main` linear, so the order is checked on the pull request.
#
# Usage: scripts/check-tdd.sh BASE HEAD

set -euo pipefail

if [[ $# -ne 2 ]]; then
  echo "usage: $0 BASE HEAD" >&2
  exit 2
fi

base=$1
head=$2
# Scopes that already have a test commit earlier on the branch, as " scope1 scope2 ".
tested=" "
violations=0

while IFS= read -r subject; do
  if [[ ${subject} =~ ^test\(([a-z0-9-]+)\)!?: ]]; then
    tested+="${BASH_REMATCH[1]} "
  elif [[ ${subject} =~ ^(feat|fix)\(([a-z0-9-]+)\)!?: ]]; then
    scope=${BASH_REMATCH[2]}
    if [[ ${tested} != *" ${scope} "* ]]; then
      echo "no earlier test(${scope}) commit for: ${subject}" >&2
      violations=$((violations + 1))
    fi
  elif [[ ${subject} =~ ^(feat|fix)!?: ]]; then
    echo "feat and fix commits need a scope: ${subject}" >&2
    violations=$((violations + 1))
  fi
done < <(git log --reverse --format=%s "${base}..${head}")

if [[ ${violations} -gt 0 ]]; then
  echo "TDD order check failed: ${violations} commit(s) without a preceding test commit." >&2
  exit 1
fi
echo "TDD order check passed."
