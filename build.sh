#!/usr/bin/env bash
# 本机（Linux）构建入口；Windows 可使用 build.cmd。
#   ./build.sh assembleRelease    -> app/build/outputs/apk/release/app-release.apk（正式版）
#   ./build.sh assembleDebug      -> app/build/outputs/apk/debug/app-debug.apk（仅开发调试）
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
if [ -f "$HERE/../build-env/env.sh" ]; then
  source "$HERE/../build-env/env.sh"
fi
cd "$HERE"
if command -v gradle >/dev/null 2>&1; then
  exec gradle "$@"
else
  exec "$HERE/gradlew" "$@"
fi
