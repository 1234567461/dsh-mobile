#!/usr/bin/env bash
set -e
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
GRADLE_BIN="${GRADLE_BIN:-gradle}"

echo "==> JDK: $JAVA_HOME"
echo "==> SDK: $ANDROID_HOME"
$GRADLE_BIN :app:assembleRelease
echo "==> APK: app/build/outputs/apk/release/app-release.apk"
