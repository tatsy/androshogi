#!/usr/bin/env bash
set -euo pipefail
: "${KEY_BASE64:?KEY_BASE64 is missing}"
: "${KEY_SHA256:?KEY_SHA256 is missing}"

umask 077
keystore="${RUNNER_TEMP:?}/androshogi-release.jks"
printf '%s' "$KEY_BASE64" | base64 --decode > "$keystore"

if ! printf '%s  %s\n' "$KEY_SHA256" "$keystore" |
    sha256sum --check --status; then
  echo "::error::Restored keystore SHA-256 does not match KEY_SHA256"
  exit 1
fi
