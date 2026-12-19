#!/bin/sh
# Copyright (C) 2026 Hyprism Launcher
# SPDX-License-Identifier: GPL-3.0-only
#
# Tests a change to the loader (src/), the game's Java side (android/java/) or the world server's
# launcher and plugin (server/java, server/map/) on a device without a release: rebuilds them, puts them in the installed app, signs that with the release key and
# installs it. Game files and worlds stay. Changes to the launcher need a full build.
#   [KEYSTORE=<file>] [ANDROID_SERIAL=<serial>] android/quick-install.sh
set -eu
cd "$(dirname "$0")/.."
app=org.hyprism.game
keystore="${KEYSTORE:-$HOME/hydroid-release.keystore}"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
[ -d "$sdk" ] || sdk="$HOME/Android/Sdk"
adb="$sdk/platform-tools/adb"
tools="$(ls -d "$sdk/build-tools/"* | sort -V | tail -1)"

fail() { echo "error: $*" >&2; exit 1; }
# The option silences Java 25's warnings about apksigner itself.
apksigner() { "$tools/apksigner" -J-enable-native-access=ALL-UNNAMED "$@"; }
certificate() { apksigner verify --print-certs "$1" | grep -m1 'SHA-256' | sed 's/.*: //'; }
check_closed() {
    # Android keeps the empty game process after the game quits, so look for its window and world server.
    if "$adb" shell "dumpsys activity activities; ps -A -o ARGS" </dev/null |
        grep -E "ActivityRecord.*$app/\.HytaleActivity|HytaleServer\.jar" >/dev/null; then
        fail "Hytale is still open. Quit it and swipe the app away, then run this again."
    fi
}

[ -f "$keystore" ] || fail "no keystore at $keystore (set KEYSTORE)"
[ "$("$adb" get-state 2>/dev/null)" = device ] || fail "connect one device with USB debugging on, or set ANDROID_SERIAL"
installed="$("$adb" shell pm path "$app" </dev/null | tr -d '\r' | sed -n 's/^package://p' | head -1)"
[ -n "$installed" ] || fail "the app is not installed on the device"
check_closed

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
echo "Copying the installed app..."
"$adb" pull "$installed" "$work/installed.apk" >/dev/null

# build.sh links against SDL. Without a deps.sh build, the headers and the app's own library do.
[ -d deps/SDL ] || git -c advice.detachedHead=false clone -q --depth 1 --branch release-3.2.26 https://github.com/libsdl-org/SDL.git deps/SDL
if [ ! -f build/sdl/libSDL3.so ]; then
    mkdir -p build/sdl
    unzip -qjo "$work/installed.apk" lib/arm64-v8a/libSDL3.so -d build/sdl
fi
echo "Building..."
./build.sh >/dev/null
server/build-map.sh >/dev/null

mkdir -p "$work/lib/arm64-v8a" "$work/assets"
cp server/java server/out/map.jar "$work/assets/"
cp out/libmain.so "$work/lib/arm64-v8a/"
cp "$work/installed.apk" "$work/new.apk"

# The Java side goes first as classes.dex, and Android takes the first definition of a class. The
# release's own classes.dex moves to the next free number; the marker says that it already has.
jar="$(ls -d "$sdk/platforms/"* | sort -V | tail -1)/android.jar"
mkdir "$work/classes"
javac --release 11 -nowarn -Xlint:-options -classpath "$jar" -d "$work/classes" \
    deps/SDL/android-project/app/src/main/java/org/libsdl/app/*.java android/java/org/hyprism/game/*.java \
    2> "$work/javac.log" || { cat "$work/javac.log" >&2; exit 1; }
if ! unzip -l "$work/installed.apk" assets/quick-install >/dev/null; then
    n=2
    while unzip -l "$work/installed.apk" "classes$n.dex" >/dev/null; do n=$((n + 1)); done
    unzip -p "$work/installed.apk" classes.dex > "$work/classes$n.dex"
    : > "$work/assets/quick-install"
    (cd "$work" && zip -q new.apk "classes$n.dex" assets/quick-install)
fi
"$tools/d8" --release --lib "$jar" --classpath "$work/classes" --min-api 30 --output "$work" \
    "$work"/classes/org/hyprism/game/*.class
(cd "$work" && zip -q new.apk classes.dex assets/java assets/map.jar && zip -q -0 new.apk lib/arm64-v8a/libmain.so)
"$tools/zipalign" -f -p 4 "$work/new.apk" "$work/aligned.apk"
echo "Signing (asks for the keystore password)..."
apksigner sign --ks "$keystore" --out "$work/signed.apk" "$work/aligned.apk"

new="$(certificate "$work/signed.apk")"
[ -n "$new" ] && [ "$new" = "$(certificate "$work/installed.apk")" ] ||
    fail "$keystore is not the key of the installed app. Nothing was installed."
check_closed
echo "Installing..."
"$adb" install -r "$work/signed.apk"
