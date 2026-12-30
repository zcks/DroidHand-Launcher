#!/usr/bin/env bash
# 本地开发快速检查：文档一致性 + 弹层清单 + 样式硬编码 + JVM 单元测试（可选 --release 再编 release）。
# 用法：
#   tools/dev_check.sh              # 静态检查 + JVM 单元测试（不构建 debug 包）
#   tools/dev_check.sh --release    # 额外执行 assembleRelease（含 lintVital）
#   tools/dev_check.sh --checks-only # 只跑文档与弹层静态检查
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
ROOT="$REPO"

DO_RELEASE=0
CHECKS_ONLY=0
for arg in "$@"; do
  case "$arg" in
    --release) DO_RELEASE=1 ;;
    --checks-only) CHECKS_ONLY=1 ;;
    -h|--help) sed -n '2,6p' "$0"; exit 0 ;;
    *) echo "dev_check: 未知参数 $arg" >&2; exit 2 ;;
  esac
done

cd "$REPO"
start=$(date +%s)

echo "== 1/5 文档一致性检查"
python3 "$HERE/check_docs.py"
echo "== 2/5 弹层 5 张清单检查"
python3 "$HERE/check_overlays.py"
echo "== 3/5 样式硬编码检查"
python3 "$HERE/check_styles.py"

if [ "$CHECKS_ONLY" = 1 ]; then
  echo "== 完成（--checks-only，用时 $(( $(date +%s) - start ))s）"
  exit 0
fi

if [ -f "$ROOT/build-env/env.sh" ]; then
  # shellcheck disable=SC1091
  source "$ROOT/build-env/env.sh"
fi

if [ -x "$REPO/build.sh" ]; then GRADLE_CMD=("$REPO/build.sh"); else GRADLE_CMD=(./gradlew); fi

echo "== 4/5 JVM 单元测试"
"${GRADLE_CMD[@]}" testDebugUnitTest

if [ "$DO_RELEASE" = 1 ]; then
  echo "== 5/5 Release 编译 + lintVital"
  "${GRADLE_CMD[@]}" assembleRelease
else
  echo "== 5/5 跳过 Release（需要时加 --release）"
fi

echo "== DEV_CHECK OK（用时 $(( $(date +%s) - start ))s）"