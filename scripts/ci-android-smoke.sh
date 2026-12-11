#!/usr/bin/env bash
# Run as one command: emulator-runner executes each configured script line separately.
set -eu
mkdir -p artifacts
collect() {
    timeout 15s adb pull /sdcard/Download/ artifacts/screenshots || true
    timeout 10s adb logcat -d -s AndroidRuntime > artifacts/android-runtime.log || true
}
trap collect EXIT
if [ "${1:-false}" = true ]; then
    gradle --no-daemon connectedDebugAndroidTest
    exit
fi
gradle --no-daemon connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.notClass=dev.kalane.maganghub.StableUpgradeInstrumentationTest,dev.kalane.maganghub.UiLayoutEvidenceInstrumentationTest
for variant in debug release; do
    timeout 30s adb install -r "app/build/outputs/apk/$variant/app-$variant.apk"
    timeout 30s adb install -r "app/build/outputs/apk/androidTest/$variant/app-$variant-androidTest.apk"
    phase=seed
    [ "$variant" = debug ] || phase=verify
    timeout 60s adb shell am instrument -w -e class dev.kalane.maganghub.StableUpgradeInstrumentationTest -e upgrade_phase "$phase" dev.kalane.maganghub.test/androidx.test.runner.AndroidJUnitRunner > "artifacts/upgrade-$phase.txt"
    python3 -c 'from pathlib import Path; import sys; assert "OK (1 test)" in Path(sys.argv[1]).read_text(), "Encrypted upgrade fixture failed"' "artifacts/upgrade-$phase.txt"
done
# Exercise the actual non-debuggable release after the preservation fixture is cleaned up.
timeout 240s adb shell am instrument -w -e class dev.kalane.maganghub.PriorityAccountIntegrationTest,dev.kalane.maganghub.DiagnosticsActivityInstrumentationTest,dev.kalane.maganghub.AttendanceDraftStoreInstrumentationTest,dev.kalane.maganghub.TemplateBackupInstrumentationTest,dev.kalane.maganghub.LeaveConfirmationInstrumentationTest dev.kalane.maganghub.test/androidx.test.runner.AndroidJUnitRunner > artifacts/release-native-smoke.txt
python3 -c 'from pathlib import Path; import re; text=Path("artifacts/release-native-smoke.txt").read_text(); assert re.search(r"OK \([1-9][0-9]* tests?\)",text) and "FAILURES!!!" not in text, "Published release native smoke failed"'
