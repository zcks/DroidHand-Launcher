#!/usr/bin/env bash
# 本机（Linux）构建入口，替代作者的 Windows build.cmd。
#   ./build.sh assembleRelease    -> app/build/outputs/apk/release/app-release.apk（正式版）
#   ./build.sh assembleDebug      -> app/build/outputs/apk/debug/app-debug.apk（仅开发调试）
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
if [ -f "$HERE/../toolchain/env.sh" ]; then
  source "$HERE/../toolchain/env.sh"
fi
cd "$HERE"
exec gradle "$@"
