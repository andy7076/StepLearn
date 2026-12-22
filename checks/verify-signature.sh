#!/usr/bin/env bash
# Build Tools 37 changed the signer prefix. Compare every distinct certificate fingerprint.
set -euo pipefail
expected='a1760b75e19890ef35bd3d167504532354464f21822f9bfd92ab0dc8151f4ed6'
certs="$("$1" verify --print-certs "$2")"
actual="$(printf '%s\n' "$certs" | sed -n 's/^.*certificate SHA-256 digest: \([a-f0-9]\{64\}\)$/\1/p' | sort -u)"
if [[ "$actual" != "$expected" ]]; then
    echo "Unexpected or missing signing certificate" >&2
    exit 1
fi
echo "Verified APK signing certificate $actual"
