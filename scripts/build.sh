#!/usr/bin/env bash
# 构建 APK。用法: scripts/build.sh [debug|release|both]   (默认 both)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"

if [ -f "$SCRIPT_DIR/local.env" ]; then
    # shellcheck disable=SC1091
    source "$SCRIPT_DIR/local.env"
else
    echo "缺少 $SCRIPT_DIR/local.env，请参考 local.env.example 创建" >&2
    exit 1
fi

export JAVA_HOME ANDROID_HOME GRADLE_USER_HOME
export PATH="${JAVA_HOME:-}/bin:$PATH"
GRADLE="${GRADLE_BIN:-gradle}"

case "${1:-both}" in
    debug)   TASKS=":app:assembleDebug" ;;
    release) TASKS=":app:assembleRelease" ;;
    both)    TASKS=":app:assembleDebug :app:assembleRelease" ;;
    *) echo "用法: $0 [debug|release|both]" >&2; exit 1 ;;
esac

port_open() {
    python3.12 -c "import socket,sys; s=socket.socket(); s.settimeout(0.5); \
sys.exit(0 if s.connect_ex(('127.0.0.1',int(sys.argv[1])))==0 else 1)" "$1"
}

# 依赖仓库被墙时，按需自动起代理桥（构建结束自动关掉本脚本起的那个）
BRIDGE_PID=""
if [ -n "${BRIDGE_PORT:-}" ] && ! port_open "$BRIDGE_PORT"; then
    echo "启动依赖代理桥 127.0.0.1:${BRIDGE_PORT} -> ${SOCKS_HOST:-127.0.0.1}:${SOCKS_PORT:-1081}"
    python3.12 "$SCRIPT_DIR/bridge.py" "$BRIDGE_PORT" "${SOCKS_HOST:-127.0.0.1}" "${SOCKS_PORT:-1081}" \
        >/tmp/altimeter-bridge.log 2>&1 &
    BRIDGE_PID=$!
    for _ in 1 2 3 4 5 6 7 8 9 10; do port_open "$BRIDGE_PORT" && break; sleep 0.3; done
fi
cleanup() { [ -n "$BRIDGE_PID" ] && kill "$BRIDGE_PID" 2>/dev/null || true; }
trap cleanup EXIT

cd "$PROJECT_DIR"
# 内联清掉 socks5h 形式的 *_PROXY（Java 不认 socks5h）；真正代理走 GRADLE_USER_HOME 的 systemProp
# shellcheck disable=SC2086
env ALL_PROXY= all_proxy= HTTP_PROXY= HTTPS_PROXY= http_proxy= https_proxy= \
    "$GRADLE" $TASKS --no-daemon --stacktrace

echo ""
echo "=== APK ==="
find "$PROJECT_DIR/app/build/outputs/apk" -name '*.apk' -exec ls -lh {} \;
