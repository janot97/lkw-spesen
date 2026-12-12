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
  grep -q 'LKW  •  SPESEN' screen.xml
done
