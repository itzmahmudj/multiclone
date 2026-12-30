#!/usr/bin/env bash
# Run only on a clean test emulator. Installs the sample, Multi Clone and the test runner.
set -euo pipefail
cd "$(dirname "$0")/.."
tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/35.0.0"
adb="$ANDROID_HOME/platform-tools/adb"
if [[ "$("$adb" shell getprop ro.kernel.qemu | tr -d '\r')" != 1 ]]; then
    echo "Select a test emulator with ANDROID_SERIAL first." >&2
    exit 1
fi
bash app/src/test/fixtures/make.sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest
d=app/build/fixtures
"$tools/apksigner" sign --ks "$d/test.p12" --ks-pass pass:testonly --out "$d/source.apk" "$d/single.apk"
"$adb" install -r "$d/source.apk"
"$adb" install -r "$d/dev.echo.singlecopy/base.apk"
"$adb" install-multiple -r "$d/dev.echo.splitcopy/base.apk" "$d/dev.echo.splitcopy/split_1.apk"
"$adb" install -r app/build/outputs/apk/debug/app-debug.apk
"$adb" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
"$adb" shell am instrument -w com.multiclone.app.test/androidx.test.runner.AndroidJUnitRunner | tee "$d/device.log"
grep -q 'OK (1 test)' "$d/device.log"
python3 scripts/check-update-on-emulator.py
"$adb" shell am start -n dev.echo.splitcopy/dev.echo.sample.Hello
