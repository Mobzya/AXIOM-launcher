#!/usr/bin/env bash
set -uo pipefail
mkdir -p ui-artifacts
if [[ ${AXIOM_VERIFY_ONLY:-false} != true ]]; then
    adb shell setprop log.tag.AXIOM_SIM DEBUG
    gradle --no-daemon :app:connectedDebugAndroidTest
    ui_result=$?
    adb pull /sdcard/Download/axiom-ui ui-artifacts/ || true
    adb logcat -d -s AndroidRuntime:E AXIOM_UI:I AXIOM_SIM:D > ui-artifacts/android-runtime.log || true
    if (( ui_result != 0 )); then exit "$ui_result"; fi
fi
if [[ $# == 0 ]]; then exit 0; fi

# The optimized artifact and debug instrumentation can have different test keys.
set -e
if adb shell pm path dev.axiom.launcher | grep -q '^package:'; then
    adb uninstall dev.axiom.launcher
fi
adb install "$1"
adb logcat -c
adb shell setprop log.tag.AXIOM_SIM DEBUG
adb shell am start -W -n dev.axiom.launcher/.MainActivity | tee ui-artifacts/optimized-start.txt
grep -q '^Status: ok' ui-artifacts/optimized-start.txt
sleep 3
adb shell pidof dev.axiom.launcher
adb exec-out screencap -p > ui-artifacts/optimized-home.png
adb shell dumpsys gfxinfo dev.axiom.launcher > ui-artifacts/optimized-frame-timing.txt
adb logcat -d -s AndroidRuntime:E > ui-artifacts/optimized-runtime.log
if grep -q 'FATAL EXCEPTION' ui-artifacts/optimized-runtime.log; then
    cat ui-artifacts/optimized-runtime.log
    exit 1
fi

# Measure a short interval after startup before video capture adds work.
adb shell dumpsys gfxinfo dev.axiom.launcher reset > /dev/null
sleep 10
adb shell dumpsys gfxinfo dev.axiom.launcher > ui-artifacts/optimized-warm-frame-timing.txt
adb logcat -d -s AndroidRuntime:E AXIOM_SIM:D > ui-artifacts/optimized-runtime.log

# Optional evidence from the running optimized APK.
if timeout 40s adb shell screenrecord --time-limit 30 /sdcard/axiom-smoke.mp4; then
    adb pull /sdcard/axiom-smoke.mp4 ui-artifacts/optimized-motion.mp4 || true
fi
