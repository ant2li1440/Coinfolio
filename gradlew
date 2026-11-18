#!/usr/bin/env sh
# Pinned distribution bootstrap; a standard wrapper JAR is not bundled.
set -eu
PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
GRADLE_VERSION=8.10.2
TOOLS_DIR=${COINFOLIO_TOOLS_DIR:-"$PROJECT_DIR/.tools"}
GRADLE_HOME="$TOOLS_DIR/gradle-$GRADLE_VERSION"
if [ ! -x "$GRADLE_HOME/bin/gradle" ]; then
    command -v curl >/dev/null 2>&1 || { echo 'Install curl and unzip, or use Android Studio with Gradle 8.10.2.' >&2; exit 1; }
    command -v unzip >/dev/null 2>&1 || { echo 'Install unzip.' >&2; exit 1; }
    mkdir -p "$TOOLS_DIR"
    ARCHIVE="$TOOLS_DIR/gradle-$GRADLE_VERSION-bin.zip"
    DIST_URL="https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip"
    curl --fail --location --retry 2 --connect-timeout 20 "$DIST_URL" -o "$ARCHIVE"
    curl --fail --location --retry 2 --connect-timeout 20 "$DIST_URL.sha256" -o "$ARCHIVE.sha256"
    EXPECTED_SHA=$(tr -d '\r\n ' < "$ARCHIVE.sha256")
    ACTUAL_SHA=$(sha256sum "$ARCHIVE")
    ACTUAL_SHA=${ACTUAL_SHA%% *}
    [ "$ACTUAL_SHA" = "$EXPECTED_SHA" ] || { echo 'Gradle checksum mismatch; refusing to execute.' >&2; exit 1; }
    unzip -q -o "$ARCHIVE" -d "$TOOLS_DIR"
    rm -f "$ARCHIVE" "$ARCHIVE.sha256"
fi
exec "$GRADLE_HOME/bin/gradle" -p "$PROJECT_DIR" "$@"
