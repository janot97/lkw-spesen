#!/bin/bash
set -eu
pkg=de.janot97.lkwspesen
adb install -r wear/build/outputs/apk/debug/wear-debug.apk
adb shell wm size 454x454
adb shell wm density 320
adb logcat -c
for screen in MainActivity TileEntryActivity; do
  adb shell am start -W -S -n "$pkg/.$screen"
  sleep 3
  adb logcat -b crash -d | tail -50
  adb shell dumpsys activity activities | grep mResumedActivity || true
  adb shell uiautomator dump /sdcard/screen.xml
  adb shell cat /sdcard/screen.xml >screen.xml
  grep -o 'text="[^"]*"' screen.xml | head
  grep -q "SPESEN" screen.xml
done

adb install -r wear/build/outputs/apk/androidTest/debug/wear-debug-androidTest.apk
adb shell am instrument -w de.janot97.lkwspesen.test/androidx.test.runner.AndroidJUnitRunner | tee results.txt
grep -q 'OK (1 test)' results.txt
