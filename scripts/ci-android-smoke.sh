#!/usr/bin/env bash
# Run as one command: emulator-runner executes each configured script line separately.
set -eu
mkdir -p artifacts
collect() {
    # A failed window-focus test is only explainable if the log names the window that held focus.
    timeout 15s adb shell "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'" || true
    echo "Apps that stopped responding during the run:"
    timeout 15s adb logcat -d -b events -s am_anr:I am_crash:I | grep -E "am_(anr|crash)" | cut -c1-200 || true
    timeout 15s adb pull /sdcard/Download/ artifacts/screenshots || true
    timeout 10s adb logcat -d -s AndroidRuntime > artifacts/android-runtime.log || true
}
trap collect EXIT
# System "isn't responding" dialogs take window focus from the app under test. Hide them; an unresponsive app is still
# killed, so a hang in this app still fails its test. The setting is read on the next configuration change.
timeout 20s adb shell settings put global hide_error_dialogs 1
timeout 20s adb shell "cmd uimode night yes; cmd uimode night no"
if [ "${1:-false}" = true ]; then
    gradle --no-daemon connectedDebugAndroidTest
    exit
fi
gradle --no-daemon connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.notClass=dev.kalane.maganghub.StableUpgradeInstrumentationTest,dev.kalane.maganghub.UiLayoutEvidenceInstrumentationTest
# The full fixture suite has ended. No user data exists on this disposable emulator.
# Uninstall only before seeding, never between the old/new release phases.
timeout 20s adb uninstall dev.kalane.maganghub.test || true
timeout 20s adb uninstall dev.kalane.maganghub || true
for phase in seed verify; do
    apk="$RUNNER_TEMP/magang-0.16.0.apk"
    [ "$phase" = seed ] || apk=app/build/outputs/apk/release/app-release.apk
    timeout 30s adb install -r "$apk"
    timeout 30s adb install -r app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
    timeout 60s adb shell am instrument -w -e class dev.kalane.maganghub.StableUpgradeInstrumentationTest -e upgrade_phase "$phase" dev.kalane.maganghub.test/dev.kalane.maganghub.AppTestRunner > "artifacts/upgrade-$phase.txt"
    python3 -c 'from pathlib import Path; import sys; assert "OK (1 test)" in Path(sys.argv[1]).read_text(), "Encrypted upgrade fixture failed"' "artifacts/upgrade-$phase.txt"
done
# Exercise the actual non-debuggable release after the preservation fixture is cleaned up.
timeout 240s adb shell am instrument -w -e class dev.kalane.maganghub.SessionRenewalInstrumentationTest,dev.kalane.maganghub.PriorityAccountIntegrationTest,dev.kalane.maganghub.DiagnosticsActivityInstrumentationTest,dev.kalane.maganghub.AttendanceDraftStoreInstrumentationTest,dev.kalane.maganghub.TemplateBackupInstrumentationTest,dev.kalane.maganghub.LeaveConfirmationInstrumentationTest,dev.kalane.maganghub.CompactBackInstrumentationTest,dev.kalane.maganghub.NightModeInstrumentationTest,dev.kalane.maganghub.AccountReferenceInstrumentationTest,dev.kalane.maganghub.AllowanceReferenceInstrumentationTest,dev.kalane.maganghub.EvaluationReferenceInstrumentationTest,dev.kalane.maganghub.CurriculumReferenceInstrumentationTest dev.kalane.maganghub.test/dev.kalane.maganghub.AppTestRunner > artifacts/release-native-smoke.txt
python3 -c 'from pathlib import Path; import re; text=Path("artifacts/release-native-smoke.txt").read_text(); assert re.search(r"OK \([1-9][0-9]* tests?\)",text) and "FAILURES!!!" not in text, "Published release native smoke failed"'
