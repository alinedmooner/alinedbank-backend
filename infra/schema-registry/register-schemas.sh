#!/bin/sh
# Registers every event schema of schemas/ in Schema Registry, under its topic's subject:
# schemas/<domain>/<event>.v<N>.avsc goes to <domain>.<event>.v<N>-value. Services never register
# schemas themselves (they only look up their ids at start-up), so this runs before them.
#
# Registering an identical schema again returns its existing id, so the script can be rerun. A
# schema that is not compatible with the versions already registered is refused, and the script
# fails.
#
# Usage: register-schemas.sh SCHEMAS_DIRECTORY REGISTRY_URL
# The image it runs in (curlimages/curl) has a POSIX shell, sed and tr, but no jq.

set -eu

schemas=${1:?schemas directory}
registry=${2:?Schema Registry URL}

find "${schemas}" -name '*.avsc' | sort | while read -r file; do
  topic=$(printf '%s' "${file#"${schemas}"/}" | sed -e 's/\.avsc$//' -e 's#/#.#g')
  # The schema travels as a JSON string: escape backslashes and quotes, drop line breaks.
  escaped=$(sed -e 's/\\/\\\\/g' -e 's/"/\\"/g' "${file}" | tr -d '\n')
  printf '%s-value: ' "${topic}"
  curl --fail-with-body --silent --show-error \
    --header 'Content-Type: application/vnd.schemaregistry.v1+json' \
    --data "{\"schemaType\": \"AVRO\", \"schema\": \"${escaped}\"}" \
    "${registry}/subjects/${topic}-value/versions"
  printf '\n'
done
