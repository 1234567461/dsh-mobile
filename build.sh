#!/usr/bin/env bash
set -e
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
GRADLE_BIN="${GRADLE_BIN:-gradle}"

# 首次构建前先取 proot 二进制
if [ ! -f app/src/main/assets/rt/arm64/proot ]; then
  echo "==> assets/rt 缺少 proot，自动拉取"
  ./tools/fetch-proot.sh
fi

$GRADLE_BIN :app:assembleRelease
echo "==> APK: app/build/outputs/apk/release/app-release.apk"
