#!/usr/bin/env bash
# 一次性引导：在 DEST 目录安装 JDK17 + Android SDK(platform-34/build-tools34) + Gradle 8.7。
# 适用于本机无 Java/SDK 的环境；被墙时经 SOCKS5 下载、并起 HTTP 桥给 sdkmanager 用（远程 DNS）。
# 用法: scripts/setup-toolchain.sh [DEST=$HOME/data]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEST="${1:-$HOME/data}"
SOCKS="${SOCKS_HOST:-127.0.0.1}:${SOCKS_PORT:-1081}"
BRIDGE_PORT="${BRIDGE_PORT:-18080}"

JDK_URL="https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.12%2B7/OpenJDK17U-jdk_x64_linux_hotspot_17.0.12_7.tar.gz"
CLT_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
GRADLE_URL="https://services.gradle.org/distributions/gradle-8.7-bin.zip"

mkdir -p "$DEST/dl" "$DEST/android/cmdline-tools"
echo ">> 下载（socks5h 远程 DNS）"
curl -fL --retry 3 -x "socks5h://$SOCKS" -o "$DEST/dl/jdk17.tar.gz" "$JDK_URL"
curl -fL --retry 3 -x "socks5h://$SOCKS" -o "$DEST/dl/cmdline-tools.zip" "$CLT_URL"
curl -fL --retry 3 -x "socks5h://$SOCKS" -o "$DEST/dl/gradle-8.7-bin.zip" "$GRADLE_URL"

echo ">> 解压"
tar -xzf "$DEST/dl/jdk17.tar.gz" -C "$DEST/"
rm -rf "$DEST/android/cmdline-tools/latest"
unzip -q "$DEST/dl/cmdline-tools.zip" -d "$DEST/android/cmdline-tools"
mv "$DEST/android/cmdline-tools/cmdline-tools" "$DEST/android/cmdline-tools/latest"
unzip -q -o "$DEST/dl/gradle-8.7-bin.zip" -d "$DEST/"

export JAVA_HOME="$(ls -d "$DEST"/jdk-17* | head -1)"
export PATH="$JAVA_HOME/bin:$PATH"
SM="$DEST/android/cmdline-tools/latest/bin/sdkmanager"

echo ">> 起 HTTP 桥并用 sdkmanager 安装 SDK 包"
python3.12 "$SCRIPT_DIR/bridge.py" "$BRIDGE_PORT" "${SOCKS_HOST:-127.0.0.1}" "${SOCKS_PORT:-1081}" \
    >/tmp/altimeter-bridge.log 2>&1 &
BRIDGE_PID=$!
trap 'kill "$BRIDGE_PID" 2>/dev/null || true' EXIT
sleep 1
# sdkmanager 会去解析 *_PROXY；本机被设成 socks5h:// 而 Java 不认，故内联覆盖为 HTTP 桥
PXY="http://127.0.0.1:$BRIDGE_PORT"
PENV=(HTTP_PROXY="$PXY" HTTPS_PROXY="$PXY" http_proxy="$PXY" https_proxy="$PXY" ALL_PROXY= all_proxy=)
yes | env "${PENV[@]}" "$SM" --sdk_root="$DEST/android" --licenses
env "${PENV[@]}" "$SM" --sdk_root="$DEST/android" "platform-tools" "platforms;android-34" "build-tools;34.0.0"

echo ">> 完成。请据此填写 scripts/local.env："
echo "   JAVA_HOME=$JAVA_HOME"
echo "   ANDROID_HOME=$DEST/android"
echo "   GRADLE_BIN=$DEST/gradle-8.7/bin/gradle"
