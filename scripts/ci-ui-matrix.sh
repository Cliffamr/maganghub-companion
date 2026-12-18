#!/usr/bin/env bash
set -eu
mkdir -p artifacts/ui-matrix
original_ime=$(timeout 10s adb shell settings get secure show_ime_with_hard_keyboard | tr -d '\r')
restore() {
    if [ "$original_ime" = null ]; then
        timeout 10s adb shell settings delete secure show_ime_with_hard_keyboard || true
    else
        timeout 10s adb shell settings put secure show_ime_with_hard_keyboard "$original_ime" || true
    fi
    timeout 10s adb shell settings put system font_scale 1.0 || true
    timeout 10s adb shell wm size reset || true
    timeout 10s adb shell wm density reset || true
    timeout 20s adb pull /sdcard/Download/ artifacts/screenshots || true
    timeout 10s adb logcat -d > artifacts/ui-logcat.txt || true
    timeout 10s adb shell dumpsys window > artifacts/ui-windows.txt || true
    timeout 10s adb logcat -d -s AndroidRuntime > artifacts/android-runtime.log || true
}
trap restore EXIT
# Actual display changes occur outside instrumentation; no test fakes a screen-width assertion.
timeout 10s adb shell wm density 320
timeout 10s adb shell settings put secure show_ime_with_hard_keyboard 1
for theme in light dark; do
for item in 320:1.0 360:1.0 411:1.0 320:2.0 600:1.0; do
    width=${item%:*}
    scale=${item#*:}
    timeout 10s adb shell wm size "$((width * 2))x$((width * 4))"
    timeout 10s adb shell settings put system font_scale "$scale"
    timeout 10s adb shell am force-stop dev.kalane.maganghub
    timeout 180s adb shell am instrument -w -e class dev.kalane.maganghub.UiLayoutEvidenceInstrumentationTest -e ui_matrix true -e layout_width "$width" -e layout_font "$scale" -e layout_theme "$theme" dev.kalane.maganghub.test/dev.kalane.maganghub.AppTestRunner > "artifacts/ui-matrix/${width}-${scale}-${theme}.txt"
    python3 -c 'from pathlib import Path; import sys; text=Path(sys.argv[1]).read_text(); assert "OK (1 test)" in text and "FAILURES!!!" not in text, text' "artifacts/ui-matrix/${width}-${scale}-${theme}.txt"
done
done
# "Kaca monokrom" style: one common width in both themes, captured with a -mono suffix.
for theme in light dark; do
    timeout 10s adb shell wm size 720x1440
    timeout 10s adb shell settings put system font_scale 1.0
    timeout 10s adb shell am force-stop dev.kalane.maganghub
    timeout 180s adb shell am instrument -w -e class dev.kalane.maganghub.UiLayoutEvidenceInstrumentationTest -e ui_matrix true -e layout_width 360 -e layout_font 1.0 -e layout_theme "$theme" -e layout_style mono dev.kalane.maganghub.test/dev.kalane.maganghub.AppTestRunner > "artifacts/ui-matrix/360-1.0-${theme}-mono.txt"
    python3 -c 'from pathlib import Path; import sys; text=Path(sys.argv[1]).read_text(); assert "OK (1 test)" in text and "FAILURES!!!" not in text, text' "artifacts/ui-matrix/360-1.0-${theme}-mono.txt"
done
