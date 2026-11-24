#!/usr/bin/env bash
set -euo pipefail

pkg=com.coinfolio.portfolio
runner=com.coinfolio.portfolio.test/androidx.test.runner.AndroidJUnitRunner
result_dir=native-visual-results
upgrade=com.coinfolio.portfolio.Upgrade205Test
regression=com.coinfolio.portfolio.AnalyticsScrollRegressionTest
trigger=rebuildsAnalyticsWhileItsHeaderIsOffscreen

run_test() {
  adb shell am instrument -w -r -e class "$1" "$runner" | tee "$result_dir/$2.txt"
  grep -Fq 'OK (1 test)' "$result_dir/$2.txt"
}

adb install -r native-apks/baseline/app-debug.apk
adb install -r native-apks/test/app-debug-androidTest.apk
adb logcat -b crash -c
# Instrumentation loses its target process on the known-bad APK.
adb shell am instrument -w -r -e class "$regression#$trigger" "$runner" \
  | tee "$result_dir/analytics-204-instrumentation.txt" || true
adb logcat -b crash -d > "$result_dir/analytics-204-crash.txt"
grep -Fq 'android.widget.FrameLayout$LayoutParams cannot be cast to android.widget.AbsListView$LayoutParams' \
  "$result_dir/analytics-204-crash.txt"
grep -Fq 'at android.widget.ListView.removeUnusedFixedViews' "$result_dir/analytics-204-crash.txt"
if grep -Fq 'OK (1 test)' "$result_dir/analytics-204-instrumentation.txt"; then
  echo 'The baseline unexpectedly passed the crash reproduction.' >&2
  exit 1
fi

# Seed preferences after the crash scenario, which switches the app to light theme.
run_test "$upgrade#writeOnBaseline" upgrade-baseline

adb install -r native-apks/app/app-debug.apk
adb install -r native-apks/test/app-debug-androidTest.apk
run_test "$upgrade#readAfterUpdate" upgrade-app
adb logcat -b crash -c
run_test "$regression#$trigger" analytics-rebuild
run_test "$regression#reachesTheLastAssetAndReopensChartsInBothThemes" analytics-scroll
adb logcat -b crash -d > "$result_dir/analytics-205-crash.txt"
if grep -Fq "Process: $pkg," "$result_dir/analytics-205-crash.txt"; then
  cat "$result_dir/analytics-205-crash.txt" >&2
  exit 1
fi
