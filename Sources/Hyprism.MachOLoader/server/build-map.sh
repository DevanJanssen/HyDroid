#!/bin/sh
# Copyright (C) 2026 Hyprism Launcher
# SPDX-License-Identifier: GPL-3.0-only
#
# Builds out/map.jar, the server plugin behind the second screen (map/). It is compiled against
# HytaleServer.jar: pass one as the first argument, or it is fetched from Hytale's Maven repository.
# Needs JDK 25, which the server's classes are built for.
set -eu
cd "$(dirname "$0")"
version=0.8.3
jar="${1:-build/HytaleServer-$version.jar}"
javac="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
mkdir -p build out
if [ ! -f "$jar" ]; then
    curl -fsS "https://maven.hytale.com/release/com/hypixel/hytale/Server/$version/Server-$version.jar" -o "$jar.tmp"
    mv "$jar.tmp" "$jar"
fi
rm -rf build/map && mkdir -p build/map
"$javac" --release 25 -classpath "$jar" -d build/map $(find map -name '*.java')
cp map/manifest.json build/map/
rm -f out/map.jar
(cd build/map && zip -qr ../../out/map.jar .)
echo "built $(pwd)/out/map.jar"
