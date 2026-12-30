#!/usr/bin/env bash
# The app on an Android 16 emulator, the version it is built for (targetSdk 36): its pages light and dark, the bar of
# tabs, the screen that scans an address with the emulator's camera, and the start of the release build. Everything it
# saw goes to android-16-results; anything wrong is listed in failures.txt there and fails the job. Run by
# android-debug.yml with the emulator already started.
set -uo pipefail

out=android-16-results
app=com.coinfolio.portfolio
runner=$app.test/$app.RussianTestRunner
mkdir -p "$out"

fail() { printf '%s\n' "$1" | tee -a "$out/failures.txt"; }

# check <name> <expected tests> <seconds> <test>: runs a device test and keeps what it said.
check() {
    timeout "$3s" adb shell am instrument -w -r -e class "$4" "$runner" > "$out/$1.txt"
    cat "$out/$1.txt"
    grep -Eq "OK \($2 tests?\)" "$out/$1.txt" || fail "$1: not OK ($2)"
}

# keep <folder>: copies the pictures a test left in the app's own folder.
keep() { adb exec-out run-as "$app" tar -C files -cf - "$1" | tar -xf - -C "$out" || fail "no pictures: $1"; }

version=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
[[ "$version" == 36 ]] || fail "the emulator runs API $version, not 36"
adb shell svc wifi disable
adb shell svc data disable
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb install -r native-apks/app/app-debug.apk || fail 'app: not installed'
adb install -r native-apks/test/app-debug-androidTest.apk || fail 'tests: not installed'

check pages 1 300 "$app.AuroraScreenshotTest#capturesNativeScreensInLightAndDark"
keep aurora-screenshots
pages=$(find "$out/aurora-screenshots" -name '*.png' | wc -l)
[[ "$pages" == 24 ]] || fail "pages: $pages pictures, not 24"
tabs=$app.BottomNavigationAndroidTest
check tabs 2 240 "$tabs#fourTabsKeepTheSameBarAndOpenPurchasesInBothThemes,$tabs#landscapeKeepsTheBarOutsideScrollableContent"
keep aurora-navigation
check camera 1 120 "$app.ScanCameraTest"
keep aurora-scan
adb logcat -d > "$out/logcat.txt"

# The build people install, started as they start it.
adb install -r native-apks/release/app-release.apk || fail 'release: not installed'
adb logcat -c
adb shell am start -W -n "$app/.MainActivity" | tee "$out/release-start.txt"
sleep 15
adb shell pidof "$app" > /dev/null || fail 'release: not running 15 s after start'
adb logcat -d -s AndroidRuntime:E > "$out/release-crash.txt"
if grep -q 'FATAL EXCEPTION' "$out/release-crash.txt"; then fail 'release: crashed at start, see release-crash.txt'; fi
adb exec-out screencap -p > "$out/release-start.png" || true

[[ ! -s "$out/failures.txt" ]]
