#!/usr/bin/env bash
# Runs on the CI runner with an emulator already up.
set -uo pipefail
app=com.asoc.picturethis
bad=0
adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb logcat -c

run() { # class, extra args
  local class=$1; shift
  echo "== $class $*"
  local out
  out=$(adb shell am instrument -w -e class "$app.$class" "$@" "$app.test/androidx.test.runner.AndroidJUnitRunner" 2>&1)
  echo "$out" | tail -n 60
  echo "$out" | grep -q "^OK (" || { bad=1; echo "::error::$class failed"; }
}

run JourneyTest
adb shell settings put system font_scale 2.0
run ShapeTest -e shape largetext
adb shell settings put system font_scale 1.0
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 2
run ShapeTest -e shape wide
adb shell settings put system user_rotation 0
sleep 2
run CameraTest

if [ $bad = 1 ]; then echo "== log"; adb logcat -d -v brief "*:E" | grep -E "AndroidRuntime|picturethis|CameraX|Camera2" | tail -n 80; fi

rm -rf shots; mkdir -p shots
adb pull /sdcard/Pictures/shots/. shots/ >/dev/null 2>&1
adb uninstall $app.test >/dev/null; adb uninstall $app >/dev/null

echo "== shrunk release build"
adb install -r app/build/outputs/apk/release/app-release.apk || bad=1
adb logcat -c
adb shell pm grant $app android.permission.CAMERA
adb shell am start -W -n $app/.MainActivity
sleep 8
adb exec-out screencap -p > shots/50-release.png
adb shell pidof $app || { echo "::error::the release build is not running"; adb logcat -d -b crash | tail -n 40; bad=1; }
adb logcat -d -b crash | grep -A 20 "$app" && bad=1
exit $bad
