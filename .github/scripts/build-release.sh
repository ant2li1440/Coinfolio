#!/usr/bin/env bash
# The release build (docs/release.md): the AAB for Google Play and the APK people install, signed with the release key,
# its version code 35 + the workflow's run number; with --publish, the AAB is then sent to Google Play's internal
# testing track when the Play key is set. With --check, the same build is signed with a throwaway key made here, to
# check the workflow itself: nothing is sent anywhere and no secret is read but google-services.json.
set -euo pipefail

fail() {
    printf '::error::%s\n' "$1" >&2
    exit 1
}

mode=${1:-}
case "$mode" in
    --publish | --check) ;;
    *) fail 'Use --publish or --check.' ;;
esac
[[ -n "${COINFOLIO_GOOGLE_SERVICES_JSON_BASE64:-}" ]] \
    || fail 'Set the COINFOLIO_GOOGLE_SERVICES_JSON_BASE64 repository secret. See docs/ci-debug-signing.md.'
[[ "${GITHUB_RUN_NUMBER:-}" =~ ^[1-9][0-9]{0,6}$ ]] || fail 'GITHUB_RUN_NUMBER must be the run number.'
if [[ "$mode" == --publish ]]; then
    for name in COINFOLIO_RELEASE_KEYSTORE_BASE64 COINFOLIO_RELEASE_KEYSTORE_PASSWORD COINFOLIO_RELEASE_KEY_ALIAS \
            COINFOLIO_RELEASE_KEY_PASSWORD; do
        [[ -n "${!name:-}" ]] || fail "Set the $name repository secret. See docs/release.md."
    done
    pin=${COINFOLIO_RELEASE_CERT_SHA256:-}
    pin=${pin//:/}
    [[ "$pin" =~ ^[0-9a-fA-F]{64}$ ]] \
        || fail 'Set the COINFOLIO_RELEASE_CERT_SHA256 repository variable to the release certificate SHA-256.'
fi
base=$(sed -n 's/^def lastHandVersionCode = \([0-9][0-9]*\)$/\1/p' app/build.gradle)
[[ -n "$base" ]] || fail 'app/build.gradle has no lastHandVersionCode.'
export COINFOLIO_BUILD_NUMBER=$GITHUB_RUN_NUMBER
version_code=$((base + GITHUB_RUN_NUMBER))
tools="$ANDROID_HOME/build-tools/34.0.0"

umask 077
configs=(app/src/debug/google-services.json app/src/release/google-services.json)
for config in "${configs[@]}"; do
    [[ ! -e "$config" && ! -L "$config" ]] || fail "Expected a clean checkout without $config."
done
mkdir -p app/src/debug app/src/release
signing_dir=$(mktemp -d "${RUNNER_TEMP:?RUNNER_TEMP is required}/coinfolio-release.XXXXXX")
export COINFOLIO_RELEASE_KEYSTORE_PATH="$signing_dir/release.p12"
certificate="$signing_dir/cert.der"
play_key="$signing_dir/play.json"
cleanup() {
    rm -f -- "${configs[@]}" "$COINFOLIO_RELEASE_KEYSTORE_PATH" "$certificate" "$play_key"
    rmdir -- "$signing_dir"
}
trap cleanup EXIT

if ! printf '%s' "$COINFOLIO_GOOGLE_SERVICES_JSON_BASE64" | base64 --decode > "${configs[0]}" 2>/dev/null \
        || [[ ! -s "${configs[0]}" ]] || ! python3 -m json.tool "${configs[0]}" >/dev/null 2>&1; then
    fail 'COINFOLIO_GOOGLE_SERVICES_JSON_BASE64 must decode to a valid google-services.json file.'
fi
cp -- "${configs[0]}" "${configs[1]}"
unset COINFOLIO_GOOGLE_SERVICES_JSON_BASE64

if [[ "$mode" == --publish ]]; then
    if ! printf '%s' "$COINFOLIO_RELEASE_KEYSTORE_BASE64" | base64 --decode > "$COINFOLIO_RELEASE_KEYSTORE_PATH" \
            2>/dev/null || [[ ! -s "$COINFOLIO_RELEASE_KEYSTORE_PATH" ]]; then
        fail 'COINFOLIO_RELEASE_KEYSTORE_BASE64 must decode to a nonempty PKCS#12 keystore.'
    fi
    unset COINFOLIO_RELEASE_KEYSTORE_BASE64
else
    # A key for this run only: it is deleted with the folder when the script ends.
    COINFOLIO_RELEASE_KEYSTORE_PASSWORD=$(openssl rand -hex 24)
    export COINFOLIO_RELEASE_KEYSTORE_PASSWORD COINFOLIO_RELEASE_KEY_PASSWORD=$COINFOLIO_RELEASE_KEYSTORE_PASSWORD
    export COINFOLIO_RELEASE_KEY_ALIAS=check
    keytool -genkeypair -keystore "$COINFOLIO_RELEASE_KEYSTORE_PATH" -storetype PKCS12 \
        -storepass:env COINFOLIO_RELEASE_KEYSTORE_PASSWORD -keypass:env COINFOLIO_RELEASE_KEY_PASSWORD \
        -alias check -keyalg RSA -keysize 2048 -validity 1 -dname 'CN=Coinfolio release check (throwaway)' \
        >/dev/null 2>&1 || fail 'Could not make the throwaway key.'
fi

if ! keytool -exportcert -alias "$COINFOLIO_RELEASE_KEY_ALIAS" -storetype PKCS12 \
        -keystore "$COINFOLIO_RELEASE_KEYSTORE_PATH" -storepass:env COINFOLIO_RELEASE_KEYSTORE_PASSWORD \
        > "$certificate"; then
    fail 'Could not read the release key. Check the keystore, alias and password.'
fi
expected_sha256=$(sha256sum "$certificate" | cut -d ' ' -f 1)
if [[ "$mode" == --publish ]]; then
    [[ "$expected_sha256" == "${pin,,}" ]] || fail 'The keystore certificate does not match COINFOLIO_RELEASE_CERT_SHA256.'
fi

sh ./gradlew --no-daemon :app:bundleRelease :app:assembleRelease

apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
signer_info=$("$tools/apksigner" verify --print-certs "$apk") || fail "Android rejected the signature of $apk."
signers=$(awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {n++} END {print n+0}' <<< "$signer_info")
apk_sha256=$(awk '/^Signer #1 certificate SHA-256 digest:/ {print $NF}' <<< "$signer_info")
[[ "$signers" == 1 && "${apk_sha256,,}" == "$expected_sha256" ]] || fail "$apk is not signed with the release key."
aab_sha256=$(keytool -printcert -jarfile "$aab" | awk '/SHA256:/ {print $2; exit}')
aab_sha256=${aab_sha256//:/}
[[ "${aab_sha256,,}" == "$expected_sha256" ]] || fail "$aab is not signed with the release key."
apk_code=$("$tools/aapt2" dump badging "$apk" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p")
[[ "$apk_code" == "$version_code" ]] || fail "$apk has version code $apk_code, not $version_code."

sent='no: checked only'
if [[ "$mode" == --publish ]]; then
    sent='no: the COINFOLIO_PLAY_SERVICE_ACCOUNT_JSON secret is not set'
    if [[ -n "${COINFOLIO_PLAY_SERVICE_ACCOUNT_JSON:-}" ]]; then
        printf '%s' "$COINFOLIO_PLAY_SERVICE_ACCOUNT_JSON" > "$play_key"
        python3 -m json.tool "$play_key" >/dev/null 2>&1 \
            || fail 'COINFOLIO_PLAY_SERVICE_ACCOUNT_JSON must be the JSON key of the Play service account.'
        unset COINFOLIO_PLAY_SERVICE_ACCOUNT_JSON
        COINFOLIO_PLAY_SERVICE_ACCOUNT_PATH=$play_key sh ./gradlew --no-daemon :app:publishReleaseBundle
        sent="yes: internal testing, ${COINFOLIO_PLAY_RELEASE_STATUS:-completed}"
    fi
fi

fingerprint() {
    printf '%s\n' "${1^^}" | sed -E 's/(..)/\1:/g; s/:$//'
}
{
    printf 'Release build (%s)\n\n' "${mode#--}"
    printf -- '- Version code: %s\n' "$version_code"
    printf -- '- Signing certificate SHA-256 (APK and AAB, verified): %s\n' "$(fingerprint "$expected_sha256")"
    printf -- '- Sent to Google Play: %s\n' "$sent"
} | tee -a "${GITHUB_STEP_SUMMARY:?GITHUB_STEP_SUMMARY is required}"
