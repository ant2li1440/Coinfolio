#!/usr/bin/env bash
set -euo pipefail

fail() {
    printf '::error::%s\n' "$1" >&2
    exit 1
}

for name in COINFOLIO_GOOGLE_SERVICES_JSON_BASE64 COINFOLIO_DEBUG_KEYSTORE_BASE64 COINFOLIO_DEBUG_KEYSTORE_PASSWORD; do
    [[ -n "${!name:-}" ]] || fail "Set the $name repository secret. See docs/ci-debug-signing.md."
done
pin=${COINFOLIO_DEBUG_CERT_SHA256:-}
pin=${pin//:/}
[[ "$pin" =~ ^[0-9a-fA-F]{64}$ ]] || fail 'Set the COINFOLIO_DEBUG_CERT_SHA256 repository variable to the signing certificate SHA-256.'
tasks=(:app:ktlintCheck :app:detektCheck :app:testDebugUnitTest :app:jacocoModelVerification :app:lintDebug :app:assembleDebug :app:assembleRelease)
case "${1:-}" in
    --check-config) exit 0 ;;
    --with-android-test) tasks+=(:app:assembleDebugAndroidTest) ;;
    '') ;;
    *) fail 'Unknown build option.' ;;
esac

umask 077
config=app/src/debug/google-services.json
release_config=app/src/release/google-services.json
if [[ -e "$config" || -L "$config" || -e "$release_config" || -L "$release_config" ]]; then
    fail 'Expected a clean checkout without google-services.json in app/src/debug or app/src/release.'
fi
mkdir -p "$(dirname "$config")" "$(dirname "$release_config")"
signing_dir=$(mktemp -d "${RUNNER_TEMP:?RUNNER_TEMP is required}/coinfolio-signing.XXXXXX")
export COINFOLIO_DEBUG_KEYSTORE_PATH="$signing_dir/debug.p12"
certificate="$signing_dir/cert.der"
cleanup() {
    rm -f -- "$config" "$release_config" "$COINFOLIO_DEBUG_KEYSTORE_PATH" "$certificate"
    rmdir -- "$signing_dir"
}
trap cleanup EXIT

if ! printf '%s' "$COINFOLIO_GOOGLE_SERVICES_JSON_BASE64" | base64 --decode > "$config" 2>/dev/null \
        || [[ ! -s "$config" ]] || ! python3 -m json.tool "$config" >/dev/null 2>&1; then
    fail 'COINFOLIO_GOOGLE_SERVICES_JSON_BASE64 must decode to a valid google-services.json file.'
fi
if ! printf '%s' "$COINFOLIO_DEBUG_KEYSTORE_BASE64" | base64 --decode > "$COINFOLIO_DEBUG_KEYSTORE_PATH" 2>/dev/null \
        || [[ ! -s "$COINFOLIO_DEBUG_KEYSTORE_PATH" ]]; then
    fail 'COINFOLIO_DEBUG_KEYSTORE_BASE64 must decode to a nonempty PKCS#12 keystore.'
fi
cp -- "$config" "$release_config"
unset COINFOLIO_GOOGLE_SERVICES_JSON_BASE64 COINFOLIO_DEBUG_KEYSTORE_BASE64

if ! keytool -exportcert -alias androiddebugkey -storetype PKCS12 \
        -keystore "$COINFOLIO_DEBUG_KEYSTORE_PATH" -storepass:env COINFOLIO_DEBUG_KEYSTORE_PASSWORD \
        > "$certificate"; then
    fail 'Could not read androiddebugkey. Check the keystore, alias and password.'
fi
expected_sha1=$(sha1sum "$certificate" | cut -d ' ' -f 1)
expected_sha256=$(sha256sum "$certificate" | cut -d ' ' -f 1)
[[ "$expected_sha256" == "${pin,,}" ]] || fail 'The keystore certificate does not match COINFOLIO_DEBUG_CERT_SHA256.'

sh ./gradlew --no-daemon "${tasks[@]}"
unset COINFOLIO_DEBUG_KEYSTORE_PASSWORD
for apk in app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/release/app-release.apk; do
    if ! signer_info=$("$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --print-certs "$apk"); then
        fail "Android rejected the signature of $apk."
    fi
    signers=$(awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {n++} END {print n+0}' <<< "$signer_info")
    apk_sha1=$(awk '/^Signer #1 certificate SHA-1 digest:/ {print $NF}' <<< "$signer_info")
    apk_sha256=$(awk '/^Signer #1 certificate SHA-256 digest:/ {print $NF}' <<< "$signer_info")
    if [[ "$signers" != 1 || "${apk_sha1,,}" != "$expected_sha1" || "${apk_sha256,,}" != "$expected_sha256" ]]; then
        fail "Signer fingerprints of $apk differ from the configured keystore. The APK will not be uploaded."
    fi
done

fingerprint() {
    printf '%s\n' "${1^^}" | sed -E 's/(..)/\1:/g; s/:$//'
}
{
    printf 'APK signing certificate (verified)\n'
    printf 'SHA-1: %s\n' "$(fingerprint "$expected_sha1")"
    printf 'SHA-256: %s\n' "$(fingerprint "$expected_sha256")"
} | tee -a "${GITHUB_STEP_SUMMARY:?GITHUB_STEP_SUMMARY is required}"
