#!/usr/bin/env bash
# check-one-signer.sh <apk>...: every APK is signed once, with the certificate of COINFOLIO_DEBUG_CERT_SHA256.
# The emulator installs these over one another, and Android refuses that between different signers.
set -euo pipefail

fail() {
    printf '::error::%s\n' "$1" >&2
    exit 1
}

pin=${COINFOLIO_DEBUG_CERT_SHA256:-}
pin=${pin//:/}
[[ "$pin" =~ ^[0-9a-fA-F]{64}$ ]] || fail 'Set the COINFOLIO_DEBUG_CERT_SHA256 repository variable to the signing certificate SHA-256.'
(($# > 0)) || fail 'Name the APKs to check.'
apksigner=$(find "${ANDROID_HOME:?ANDROID_HOME is required}/build-tools" -maxdepth 2 -name apksigner | sort -V | tail -n 1)
[[ -n "$apksigner" ]] || fail 'No apksigner in the Android SDK build-tools.'
printf 'apksigner: %s\n' "$apksigner"

for apk in "$@"; do
    [[ -f "$apk" ]] || fail "$apk is missing."
    if ! signer_info=$("$apksigner" verify --print-certs "$apk"); then
        fail "Android rejected the signature of $apk."
    fi
    # apksigner of build-tools 34.0.0 and 36.1.0 writes "Signer #1 certificate SHA-256 digest: …", that of
    # 37.0.0 "V2 Signer: certificate SHA-256 digest: …". However the line begins, every certificate named
    # must be the pinned one.
    seen=$(awk '/certificate SHA-256 digest:/ {print tolower($NF)}' <<< "$signer_info" | sort -u)
    if [[ "$seen" != "${pin,,}" ]]; then
        seen=${seen//$'\n'/, }
        fail "$apk is not signed with the key of COINFOLIO_DEBUG_CERT_SHA256 alone (certificate SHA-256: ${seen:-none read})."
    fi
    printf 'signed with the pinned key: %s\n' "$apk"
done
