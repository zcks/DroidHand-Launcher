#!/usr/bin/env bash
# RP6 真机快速冒烟：安装/启动 → 检查主页 → M2 全局面板 → 设置/返回 → 资料库/返回 → 查 FATAL。
# 依赖同目录 rp6.sh（本地开发工具）。用法：
#   tools/rp6_smoke.sh                 # 安装 release 包并冒烟
#   tools/rp6_smoke.sh --debug         # 安装 debug 包
#   tools/rp6_smoke.sh --no-install    # 不安装，直接跑当前已装版本
#   tools/rp6_smoke.sh --game          # 额外验证从主页点磁贴启动真实宿主
#   tools/rp6_smoke.sh --shots         # 每步保存截图到 /tmp/rp6-smoke-<时间>/
#   tools/rp6_smoke.sh --visual        # 保存截图并与 previews/rp6-baseline 对比
set -u

HERE="$(cd "$(dirname "$0")" && pwd)"
R="$HERE/rp6.sh"
EV="${RP6_EVDEV:-/dev/input/event7}"
SHOT_DIR="/tmp/rp6-smoke-$(date +%H%M%S)"
ROOT="$(cd "$HERE/../.." && pwd)"
DO_INSTALL=1
INSTALL_ARGS=()
CHECK_GAME=0
TAKE_SHOTS=0
DO_VISUAL=0
for arg in "$@"; do
  case "$arg" in
    --debug) INSTALL_ARGS+=(--debug) ;;
    --no-install) DO_INSTALL=0 ;;
    --game) CHECK_GAME=1 ;;
    --shots) TAKE_SHOTS=1 ;;
    --visual) DO_VISUAL=1; TAKE_SHOTS=1 ;;
    -h|--help) sed -n '2,8p' "$0"; exit 0 ;;
    *) echo "rp6_smoke: 未知参数 $arg" >&2; exit 2 ;;
  esac
done

[ -x "$R" ] || { echo "rp6_smoke: 找不到 $R" >&2; exit 1; }
FAILS=0
step() { echo "== $*"; }
fail() { echo "FAIL $*" >&2; FAILS=$((FAILS + 1)); }

shot() {
  [ "$TAKE_SHOTS" = 1 ] || return 0
  local p
  p="$("$R" shot "$SHOT_DIR/$1.png" 2>/dev/null | tail -1)"
  [ -n "$p" ] && echo "    截图：$p"
}

focus_now() {
  "$R" shell dumpsys window 2>/dev/null | grep -m1 -E 'mCurrentFocus' | sed 's/^[[:space:]]*//'
}

expect_focus() {
  local want="$1" desc="$2" f
  f="$(focus_now)"
  if echo "$f" | grep -qE -- "$want"; then
    echo "OK   $desc"
  else
    fail "$desc（当前焦点：${f:-空}）"
    shot "fail-$desc"
  fi
}

send_m2() {
  "$R" shell "sendevent $EV 1 309 1; sendevent $EV 0 0 0; sendevent $EV 1 309 0; sendevent $EV 0 0 0" >/dev/null 2>&1
}

if [ "$DO_INSTALL" = 1 ]; then
  step "安装（${INSTALL_ARGS[*]:-release}）"
  "$R" install "${INSTALL_ARGS[@]}" || exit 1
fi

step "版本校验"
gradle_file="$HERE/../app/build.gradle.kts"
want_ver="$(python3 - "$gradle_file" <<'PY'
import re,sys
s=open(sys.argv[1],encoding='utf-8').read()
m=re.search(r'appVersion\s*=\s*"(\d+)\.(\d+)\.(\d+)"', s)
if not m: raise SystemExit(1)
print(m.group(0).split('"')[1])
PY
)" || want_ver=""
if [ -n "$want_ver" ]; then
  want_code="$(python3 -c "import sys; a,b,c=map(int,sys.argv[1].split('.')); print(a*10000+b*100+c)" "$want_ver")"
  pkg_info="$("$R" shell dumpsys package app.droidhand.launcher 2>/dev/null | grep -E 'versionCode=|versionName=' | head -4 || true)"
  if printf '%s\n' "$pkg_info" | grep -q "versionCode=$want_code\b" && printf '%s\n' "$pkg_info" | grep -q "versionName=$want_ver\b"; then
    echo "OK   已装版本 = $want_ver (versionCode $want_code)"
  else
    fail "已装版本与 appVersion 不一致（期望 $want_ver / $want_code，实际：${pkg_info:-空}）"
  fi
else
  fail "无法从 app/build.gradle.kts 读取 appVersion"
fi

step "唤醒/冷启动"
# 息屏状态下先亮屏并解锁（解锁次数默认按 3 次；如改过解锁次数可先手动解锁再跑 --no-install）。
if "$R" shell dumpsys power 2>/dev/null | grep -qE 'mWakefulness=(Asleep|Dozing)'; then
  "$R" key wake >/dev/null 2>&1 || true
  sleep 1
  "$R" unlock 3 >/dev/null 2>&1 || true
fi
"$R" stop >/dev/null 2>&1 || true
"$R" logcat --clear >/dev/null 2>&1 || true
"$R" launch >/dev/null 2>&1 || { echo "FAIL 启动失败" >&2; exit 1; }
sleep 2.5
expect_focus 'app\.droidhand\.launcher.*MainActivity' "主页启动"
shot "01-home"

step "扫描日志检查"
scan_ok=0
for _ in 1 2 3 4 5; do
  if "$R" logcat --lines 400 --grep 'DHSCAN.*matched=' 2>/dev/null | grep -q 'matched='; then
    scan_ok=1
    break
  fi
  sleep 1
done
if [ "$scan_ok" = 1 ]; then
  echo "OK   scan.log 已记录 matched="
else
  fail "scan.log 未出现 matched= 记录"
fi

step "M2 全局面板打开/关闭"
send_m2
sleep 1
expect_focus 'app\.droidhand\.launcher.*QuickPanelActivity' "M2 打开全局面板"
shot "02-quick-panel"
send_m2
sleep 0.8
expect_focus 'app\.droidhand\.launcher.*MainActivity' "M2 关闭全局面板"

step "设置页进出"
"$R" key menu >/dev/null 2>&1 || true
sleep 0.8
shot "03-settings"
"$R" key back >/dev/null 2>&1 || true
sleep 0.6
expect_focus 'app\.droidhand\.launcher.*MainActivity' "设置返回主页"

step "资料库进出"
"$R" tap 594 806 >/dev/null 2>&1 || true
sleep 1
shot "04-library"
"$R" key back >/dev/null 2>&1 || true
sleep 0.6
expect_focus 'app\.droidhand\.launcher.*MainActivity' "资料库返回主页"

if [ "$CHECK_GAME" = 1 ]; then
  step "真实宿主启动"
  # 用按键回到主页最左本地游戏，避免依赖当前轮播滚动位置/坐标。
  "$R" key home >/dev/null 2>&1 || true
  sleep 0.6
  "$R" key left left left left left left left left left left >/dev/null 2>&1 || true
  sleep 0.4
  "$R" key A >/dev/null 2>&1 || true
  sleep 4.0
  f="$(focus_now)"
  if echo "$f" | grep -qE 'dev\.nxnative\.android|dev\.bananative\.android|GameActivity'; then
    echo "OK   已进入宿主：$f"
    shot "05-game"
  else
    fail "未进入宿主（当前焦点：${f:-空}）"
  fi
  "$R" key home >/dev/null 2>&1 || true
  sleep 0.8
fi

step "检查崩溃日志"
crash_log="$("$R" logcat --lines 600 --grep 'FATAL EXCEPTION|Fatal signal' 2>/dev/null | tail -20 || true)"
if [ -n "$crash_log" ]; then
  fail "日志出现 FATAL："
  printf '%s\n' "$crash_log" >&2
else
  echo "OK   无 FATAL"
fi

if [ "$DO_VISUAL" = 1 ] && [ "$FAILS" -eq 0 ]; then
  step "截图基线对比"
  base="$ROOT/previews/rp6-baseline"
  if [ -d "$base" ]; then
    if ! python3 "$HERE/rp6_visual.py" compare "$SHOT_DIR" "$base" --diff-dir "$SHOT_DIR/diff"; then
      fail "截图基线对比未通过"
    fi
  else
    echo "    跳过：基线目录不存在（$base）；可用 python3 tools/rp6_visual.py record 建立）"
  fi
fi
if [ "$FAILS" -gt 0 ]; then
  echo "SMOKE FAIL（$FAILS 项）" >&2
  [ -d "$SHOT_DIR" ] && echo "截图目录：$SHOT_DIR" >&2
  exit 1
fi
[ -d "$SHOT_DIR" ] && echo "SMOKE OK（截图：$SHOT_DIR）" || echo "SMOKE OK"