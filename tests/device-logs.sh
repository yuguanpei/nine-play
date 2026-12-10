#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
task_sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
task_jdk="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
adb="$task_sdk/platform-tools/adb"
serial="${1:?Usage: bash tests/device-logs.sh DEVICE_SERIAL OUTPUT_DIRECTORY}"
evidence="${2:?Evidence output directory required}"
tools="$task_sdk/build-tools/${ANDROID_BUILD_TOOLS:-36.0.0}"
android_jar="$task_sdk/platforms/${ANDROID_PLATFORM:-android-37.0}/android.jar"
stage="$(mktemp -d "${TMPDIR:-/tmp}/nineplay-device-logs.XXXXXX")"
test_installed=false
mkdir -p "$evidence"
export JAVA_HOME="$task_jdk"
cleanup() {
    if $test_installed; then
        "$adb" -s "$serial" shell am force-stop com.nova5bike.dashboard
        "$adb" -s "$serial" uninstall com.nova5bike.dashboard.qa.tests > "$evidence/test-package-cleanup.txt" || true
        "$adb" -s "$serial" shell am start -n com.nova5bike.dashboard/.DashboardActivity > "$evidence/restored-app.txt" || true
    fi
    rm -rf "$stage"
}
trap cleanup EXIT
cat > "$stage/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.nova5bike.dashboard.qa.tests">
    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35" />
    <application android:label="NinePlay QA" android:debuggable="true" />
    <instrumentation android:name="com.nova5bike.dashboard.qa.LogStorageDeviceTest" android:targetPackage="com.nova5bike.dashboard" />
</manifest>
XML
mkdir -p "$stage/classes" "$stage/dex"
"$tools/aapt2" link -I "$android_jar" --manifest "$stage/AndroidManifest.xml" -o "$stage/unsigned.apk"
"$task_jdk/bin/javac" -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
    -classpath "$android_jar" -d "$stage/classes" "$root/tests/LogStorageDeviceTest.java"
"$task_jdk/bin/jar" cf "$stage/classes.jar" -C "$stage/classes" .
"$tools/d8" --min-api 26 --lib "$android_jar" --output "$stage/dex" "$stage/classes.jar"
(cd "$stage/dex" && zip -q "$stage/unsigned.apk" classes.dex)
"$tools/zipalign" -p 4 "$stage/unsigned.apk" "$stage/aligned.apk"
"$tools/apksigner" sign --ks "${NINEPLAY_KEYSTORE:-${NOVA_BIKE_KEYSTORE:-$HOME/.android/debug.keystore}}" \
    --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android \
    --out "$stage/test.apk" "$stage/aligned.apk"
"$adb" -s "$serial" install -r "$stage/test.apk"
test_installed=true
"$adb" -s "$serial" shell am instrument -w com.nova5bike.dashboard.qa.tests/com.nova5bike.dashboard.qa.LogStorageDeviceTest \
    > "$evidence/instrumentation.txt"
"$adb" -s "$serial" pull /sdcard/Android/data/com.nova5bike.dashboard/files/qa-log-settings "$evidence/"
"$adb" -s "$serial" shell rm -r /sdcard/Android/data/com.nova5bike.dashboard/files/qa-log-settings
python3 - "$evidence/instrumentation.txt" <<'PY'
from pathlib import Path
import re, sys
text=Path(sys.argv[1]).read_text()
assert re.search(r'Passed \d+ checks; original logs preserved and logger restored', text), text
print(text)
PY
