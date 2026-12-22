#!/usr/bin/env bash
# Runs on the CI runner with an emulator already up. $1: journey or camera.
set -uo pipefail
app=com.asoc.picturethis
bad=0
adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb logcat -c
adb logcat -v time PT:I AndroidRuntime:E CameraX:W ImageCapture:D Camera2CapturePipeline:D TakePictureManager:D CaptureSession:W Camera2CameraImpl:W TestRunner:E ActivityManager:E ActivityTaskManager:W '*:S' > /tmp/pt-log.txt &

run() { # class, extra args
  local class=$1; shift
  echo "== $class $*"
  local out
  out=$(timeout 420 adb shell am instrument -w -e class "$app.$class" "$@" "$app.test/androidx.test.runner.AndroidJUnitRunner" 2>&1)
  echo "$out" | grep -v glBind | tail -n 60
  echo "$out" | grep -q "^OK (" || { bad=1; echo "::error::$class failed"; }
}
pull() { mkdir -p shots; timeout 60 adb pull /sdcard/Pictures/shots/. shots/ >/dev/null 2>&1; }

rm -rf shots
if [ "${1:-journey}" = camera ]; then
  run CameraTest
  pull
else
  run JourneyTest
  adb shell settings put system font_scale 2.0
  run ShapeTest -e shape largetext
  adb shell settings put system font_scale 1.0
  run ShapeTest -e shape wide
  pull
  adb uninstall $app.test >/dev/null; adb uninstall $app >/dev/null

  echo "== shrunk release build"
  adb install -r app/build/outputs/apk/release/app-release.apk || bad=1
  adb shell am start -W -n $app/.MainActivity
  sleep 6
  adb exec-out screencap -p > shots/50-release.png
  adb shell pidof $app || { echo "::error::the release build is not running"; bad=1; }
  if timeout 20 adb logcat -d -b crash | grep -A 20 "$app"; then bad=1; fi
fi
echo "== drawing times (emulator, software graphics)"; grep -oE "(shot|quick|fine) .*" /tmp/pt-log.txt | tail -n 90
if [ $bad = 1 ]; then echo "== log"; tail -n 120 /tmp/pt-log.txt; fi
exit $bad
