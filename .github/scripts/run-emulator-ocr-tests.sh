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

# Note: AGP connectedDebugAndroidTest automatically uninstalls com.para.schedule and
# com.para.schedule.test after test execution, which wipes /data/data/com.para.schedule
# and /sdcard/Android/data/com.para.schedule. Therefore, do NOT rely on run-as after Gradle;
# pull external file only if package still exists, otherwise extract cleanly from logcat and XML.
if adb shell pm list packages 2>/dev/null | grep -q "package:com.para.schedule$"; then
  adb pull /sdcard/Android/data/com.para.schedule/files/ocr_diagnostic_report.txt ci-diagnostics/ocr_diagnostic_report.txt 2>/dev/null || true
fi

adb logcat -d -s ParaOcrDiagnostic:I > ci-diagnostics/ocr_diagnostic_logcat.txt || true

if [ ! -s ci-diagnostics/ocr_diagnostic_report.txt ]; then
  adb logcat -d -v raw -s ParaOcrDiagnostic:I > ci-diagnostics/ocr_diagnostic_report.txt || true
fi

# Fallback: extract full diagnostic report from JUnit XML output if logcat was empty or truncated
if [ ! -s ci-diagnostics/ocr_diagnostic_report.txt ]; then
  python3 - <<'PY' > ci-diagnostics/ocr_diagnostic_report.txt || true
import glob, xml.etree.ElementTree as ET
for xml_path in sorted(glob.glob("app/build/outputs/androidTest-results/connected/**/TEST-*.xml", recursive=True)):
    try:
        tree = ET.parse(xml_path)
        for elem in tree.iter():
            text = (elem.text or "") + "\n" + (elem.attrib.get("message", "") or "")
            if "PARA OCR 22-LESSON DIAGNOSTIC REPORT" in text:
                idx = text.find("=== PARA OCR 22-LESSON DIAGNOSTIC REPORT ===")
                print(text[idx:].strip() if idx >= 0 else text.strip())
                raise SystemExit(0)
    except ET.ParseError:
        pass
PY
fi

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
