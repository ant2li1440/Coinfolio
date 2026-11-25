#!/usr/bin/env bash
set -euo pipefail

pkg=com.coinfolio.portfolio
runner=com.coinfolio.portfolio.test/androidx.test.runner.AndroidJUnitRunner
result_dir=native-visual-results
upgrade=com.coinfolio.portfolio.Upgrade208Test
regression=com.coinfolio.portfolio.AnalyticsScrollRegressionTest
trigger=rebuildsAnalyticsWhileItsHeaderIsOffscreen

run_test() {
  adb shell am instrument -w -r -e class "$1" "$runner" | tee "$result_dir/$2.txt"
  grep -Fq 'OK (1 test)' "$result_dir/$2.txt"
}

adb install -r native-apks/baseline/app-debug.apk
adb install -r native-apks/test/app-debug-androidTest.apk
run_test "$upgrade#writeOnBaseline" upgrade-baseline

adb install -r native-apks/app/app-debug.apk
adb install -r native-apks/test/app-debug-androidTest.apk
run_test "$upgrade#readAfterUpdate" upgrade-app
adb logcat -b crash -c
run_test "$regression#$trigger" analytics-rebuild
run_test "$regression#reachesTheLastAssetAndReopensChartsInBothThemes" analytics-scroll
adb logcat -b crash -d > "$result_dir/analytics-208-crash.txt"
if grep -Fq "Process: $pkg," "$result_dir/analytics-208-crash.txt"; then
  cat "$result_dir/analytics-208-crash.txt" >&2
  exit 1
fi
