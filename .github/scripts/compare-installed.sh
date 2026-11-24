#!/usr/bin/env bash
set -euo pipefail
pkg=com.coinfolio.portfolio
runner=com.coinfolio.portfolio.test/androidx.test.runner.AndroidJUnitRunner
for variant in baseline app; do
  adb install -r "native-apks/$variant/app-debug.apk"
  adb install -r native-apks/test/app-debug-androidTest.apk
  if [[ $variant == baseline ]]; then
    adb shell run-as "$pkg" mkdir -p files
    adb shell run-as "$pkg" touch files/aurora-upgrade-probe
  else
    adb shell run-as "$pkg" ls files/aurora-upgrade-probe
  fi
  probe=writeOnBaseline
  if [[ $variant == app ]]; then probe=readAfterUpdate; fi
  adb shell am instrument -w -r -e class "com.coinfolio.portfolio.Upgrade204Test#$probe" "$runner" | tee "native-visual-results/upgrade-$variant.txt"
  grep -q 'OK (1 test)' "native-visual-results/upgrade-$variant.txt"
  output="native-visual-results/performance-$variant.txt"
  adb shell dumpsys package "$pkg" | grep versionName | tee "$output"
  # Warm up emulator services and filesystem caches identically for both installs.
  # Each recorded launch still kills the Android app process with -S.
  for warmup in {1..3}; do
    adb shell am start -S -W -n "$pkg/.MainActivity" > /dev/null
    adb shell sleep 1
  done
  for sample in {1..5}; do
    adb shell am start -S -W -n "$pkg/.MainActivity" | grep -E 'LaunchState|TotalTime' | tee -a "$output"
    adb shell sleep 1
  done
  adb logcat -c
  adb shell am instrument -w -r -e class com.coinfolio.portfolio.AuroraScreenshotTest#profileNavigation "$runner" | tee native-visual-results/profile-test.txt
  grep -q 'OK (1 test)' native-visual-results/profile-test.txt
  adb logcat -d -s AuroraPerf:I | tee -a "$output"
  test "$(grep -c display_us "$output")" = 5
  test "$(grep -c warm_activity_ms "$output")" = 5
done
