#!/usr/bin/env bash
set -euo pipefail

mkdir -p ci-diagnostics
{
  echo "=== Connected ADB devices ==="
  adb devices -l || true
  echo "=== Emulator storage (df -h) ==="
  adb shell df -h || true
  echo "=== Runner storage before androidTest ==="
  df -h / "$HOME" || true
} > ci-diagnostics/emulator_pre_test.txt

set +e
./gradlew connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.para.schedule.ocr.ScheduleOcrIntegrationTest \
  --stacktrace
TEST_EXIT=$?
set -e

if [ "$TEST_EXIT" -ne 0 ]; then
  echo "OCR integration test failed with exit code $TEST_EXIT; saving diagnostics..." >&2
  adb logcat -d -t 800 > ci-diagnostics/logcat.txt || true
  adb shell df -h > ci-diagnostics/emulator_df_after_failure.txt || true
  df -h / "$HOME" > ci-diagnostics/runner_df_after_failure.txt || true
  exit "$TEST_EXIT"
fi
