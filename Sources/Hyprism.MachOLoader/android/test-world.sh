#!/bin/sh

# Copyright (C) 2026 Hyprism Launcher
# SPDX-License-Identifier: GPL-3.0-only

# Automatic test: restarts the game, opens Worlds, taps the world and saves screenshots and logs.
#
#   android/test-world.sh [seconds] [apk]
#
# Coordinates for a Galaxy S23 in landscape (2340x1080). With more than one device,
# set ANDROID_SERIAL. Adjust TAP_* on another device.
set -eu
WAIT=${1:-20}
APK=${2:-}
OUT=${OUT:-$PWD/test-world-out}
TAP_INSTANCE=${TAP_INSTANCE:-"1439 359"}
TAP_LAUNCH=${TAP_LAUNCH:-"1602 327"}
TAP_WORLDS=${TAP_WORLDS:-"147 473"}
TAP_WORLD1=${TAP_WORLD1:-"500 404"}   # first world in the list
mkdir -p "$OUT"

# Only tap while Hyprism is in front, so a crash never sends taps to other apps.
tap() {
    for i in 1 2 3 4 5 6 7 8; do
        adb shell dumpsys window | grep mCurrentFocus | grep -q org.hyprism && break
        [ "$i" = 8 ] && { echo "Hyprism is not in front, stopping" >&2; exit 1; }
        sleep 1
    done
    adb shell input tap "$@"
}

adb shell am force-stop org.hyprism.game
[ -n "$APK" ] && adb install -r "$APK" >/dev/null
adb shell am force-stop org.hyprism.launcher
adb shell input keyevent KEYCODE_WAKEUP
adb shell monkey -p org.hyprism.launcher -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 14
tap $TAP_INSTANCE
sleep 5
adb logcat -c
tap $TAP_LAUNCH
for i in $(seq 1 60); do
    adb logcat -d -s Hytale:V | grep -q "launched by Hyprism" && break
    sleep 1
done
sleep 25                                  # wait for the main menu
adb exec-out screencap -p > "$OUT/1-menu.png"
tap $TAP_WORLDS
sleep 4
adb exec-out screencap -p > "$OUT/2-worlds.png"
tap $TAP_WORLD1
sleep "$WAIT"
adb exec-out screencap -p > "$OUT/3-world.png"
adb shell pidof org.hyprism.game >/dev/null && echo "game running" || echo "game closed"
F=/sdcard/Android/data/org.hyprism.game/files/UserData/Logs
L=$(adb shell run-as org.hyprism.game ls -t $F | head -1 | tr -d '\r')
adb shell run-as org.hyprism.game cat "$F/$L" | sed -E 's/eyJ[A-Za-z0-9._-]+/<token>/g' > "$OUT/client.log"
adb logcat -d -s HytaleLoader:V Hytale:V MobileGlues:V | sed -E 's/eyJ[A-Za-z0-9._-]+/<token>/g' > "$OUT/logcat.log"
echo "output in $OUT"
