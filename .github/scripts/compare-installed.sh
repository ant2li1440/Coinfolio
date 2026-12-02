#!/usr/bin/env bash
set -euo pipefail

pkg=com.coinfolio.portfolio
runner=com.coinfolio.portfolio.test/com.coinfolio.portfolio.RussianTestRunner
result_dir=native-visual-results
upgrade=com.coinfolio.portfolio.Upgrade210Test
regression=com.coinfolio.portfolio.AnalyticsScrollRegressionTest
trigger=rebuildsAnalyticsAtTheBottomWithoutJumping

failed=0
# Run every check, record what failed, and fail at the end, so one CI run shows all problems.
run_test() {
  adb shell am instrument -w -r -e class "$1" "$runner" | tee "$result_dir/$2.txt"
  if ! grep -Fq 'OK (1 test)' "$result_dir/$2.txt"; then
    adb logcat -d -s AuroraHistory:V AndroidRuntime:E > "$result_dir/$2-device.txt"
    echo "failed: $2" >> "$result_dir/failures.txt"
    failed=1
  fi
}

adb install -r native-apks/baseline/app-debug.apk
adb install -r native-apks/test/app-debug-androidTest.apk
run_test "$upgrade#writeOnBaseline" upgrade-baseline

adb install -r native-apks/app/app-debug.apk
adb install -r native-apks/test/app-debug-androidTest.apk
run_test "$upgrade#readAfterUpdate" upgrade-app
adb logcat -b crash -c
run_test "$regression#$trigger" analytics-rebuild
run_test "$regression#reachesTheBottomAndReturnsThereFromACoinInBothThemes" analytics-scroll
adb logcat -b crash -d > "$result_dir/analytics-210-crash.txt"
if grep -Fq "Process: $pkg," "$result_dir/analytics-210-crash.txt"; then
  cat "$result_dir/analytics-210-crash.txt" >&2
  failed=1
fi
exit $failed
