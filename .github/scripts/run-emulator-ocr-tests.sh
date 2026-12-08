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

# Always pull the full 22-lesson OCR diagnostic report & logcat tag (on both pass and failure)
adb pull /sdcard/Android/data/com.para.schedule/files/ocr_diagnostic_report.txt ci-diagnostics/ocr_diagnostic_report.txt 2>/dev/null || \
  adb exec-out run-as com.para.schedule cat files/ocr_diagnostic_report.txt > ci-diagnostics/ocr_diagnostic_report.txt 2>/dev/null || true

adb logcat -d -s ParaOcrDiagnostic:I > ci-diagnostics/ocr_diagnostic_logcat.txt || true

if [ -s ci-diagnostics/ocr_diagnostic_report.txt ]; then
  echo "=== OCR 22-Lesson Diagnostic Report ==="
  cat ci-diagnostics/ocr_diagnostic_report.txt
fi

if [ "$TEST_EXIT" -ne 0 ]; then
  echo "OCR integration test failed with exit code $TEST_EXIT; saving diagnostics..." >&2
  adb logcat -d -t 800 > ci-diagnostics/logcat.txt || true
  adb shell df -h > ci-diagnostics/emulator_df_after_failure.txt || true
  df -h / "$HOME" > ci-diagnostics/runner_df_after_failure.txt || true
  exit "$TEST_EXIT"
fi
