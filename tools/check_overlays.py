#!/usr/bin/env python3
"""静态检查 App.kt 手写弹层清单：state / modalUpNow / dispatchKey / BackHandler / overlaysGone。

dispatchKey 独占块已抽到 AppKeyHandler.kt，其余四张清单仍在 App.kt；
新增弹层时请同步更新这 5 处，并把状态名加入本脚本的 OVERLAYS / SEALED_OVERLAYS。
用法：python3 tools/check_overlays.py [App.kt 路径]
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent
APP_KT = REPO / "app/src/main/java/app/droidhand/launcher/ui/App.kt"
STATE_KT = APP_KT.with_name("AppUiState.kt")
# 按键分发已抽到 AppKeyHandler.dispatchKey；5 张清单依然以 App.kt 的四张 + 该函数为准。
KEY_KT = APP_KT.with_name("AppKeyHandler.kt")

# 保留在各自 holder、不进 OverlayState.modal 的状态（仍逐一核对 5 张清单）：
#   lockOpen                  独立最顶层（锁屏可盖在任何弹层之上）
#   launchOverlay             启动遮罩（顶层拦截按键，先于普通弹层消费）
#   libSelect                 资料库页内多选模式（页面态，不阻止根布局拿焦点）
#   pinItem                   Page.PIN 主页管理页的页面态（见 Page.PIN 与 BackHandler）
OVERLAYS = [
    "lockOpen",
    "launchOverlay",
    "libSelect",
    "albumSelect",
    "pinItem",
]

# 已收敛到 OverlayUiState.modal（sealed OverlayState）的叶子弹层变体：
# 每个变体必须在 dispatchKey 独占块里有自己的 `is OverlayState.<Variant>` 分支；
# slot 本身（modal）必须出现在 modalUpNow / BackHandler / overlaysGone。
# 新增变体必须在这里登记，否则判失败。
SEALED_OVERLAYS = [
    "CloseConfirm",
    "ClearData",
    "Uninstall",
    "SwitchAsk",
    "LaunchFail",
    "SaveRestore",
    "Diag",
    "About",
    "ComboCapture",
    "Setup",
    "Manual",
    "Stats",
    "Storage",
    "Power",
    "UserProfile",
    "UserAvatar",
    "Update",
    "Pick",
    "Rename",
    "AlbumPickAvatar",
    "AlbumSelect",
    "AlbumViewing",
    "AlbumMenu",
    "QuickLayout",
    "WallpaperPick",
    "ColorPicker",
    "ActionPicker",
    "KeyMap",
    "InfoGame",
    "InfoApp",
]
SEALED_SLOT = "modal"

# libSelect 是资料库页内的多选模式，不是覆盖页面的弹层；它只参与 modalUpNow，
# 不阻止根布局拿焦点，所以有意不列入 overlaysGone。
OVERLAYS_GONE_EXEMPT = {"libSelect", "albumSelect"}

IDENT_RE = re.compile(r"\b[a-z][A-Za-z0-9_]*\b")


def read(path: Path) -> list[str]:
    return path.read_text(encoding="utf-8").splitlines()


def extract_assignment_block(lines: list[str], pattern: str) -> str:
    """提取 `val xxx = ...` 或 `xxx = fun` 开头、缩进续行的表达式。"""
    for i, line in enumerate(lines):
        if re.search(pattern, line):
            indent = len(line) - len(line.lstrip())
            block = [line]
            for j in range(i + 1, len(lines)):
                nxt = lines[j]
                if not nxt.strip():
                    break
                ni = len(nxt) - len(nxt.lstrip())
                if ni <= indent:
                    break
                block.append(nxt)
            return "\n".join(block)
    return ""


def extract_indented_block(lines: list[str], pattern: str) -> str:
    """提取以 pattern 开头、花括号结束的函数块（BackHandler）。"""
    for i, line in enumerate(lines):
        if re.search(pattern, line):
            indent = len(line) - len(line.lstrip())
            block = [line]
            for j in range(i + 1, len(lines)):
                nxt = lines[j]
                block.append(nxt)
                if nxt.strip() == "}" and len(nxt) - len(nxt.lstrip()) <= indent:
                    break
            return "\n".join(block)
    return ""


def extract_between(lines: list[str], start_pattern: str, end_pattern: str) -> str:
    """提取从 start_pattern 行到 end_pattern 行之前（dispatchKey lambda 很长且含空行）。"""
    start = next((i for i, l in enumerate(lines) if re.search(start_pattern, l)), None)
    if start is None:
        return ""
    end = next((j for j in range(start + 1, len(lines)) if re.search(end_pattern, lines[j])), None)
    if end is None:
        return ""
    return "\n".join(lines[start:end])


def has_ident(text: str, name: str) -> bool:
    return re.search(rf"\b{re.escape(name)}\b", text) is not None


def main() -> int:
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else APP_KT
    if not path.is_file():
        print(f"FAIL 找不到 App.kt：{path}", file=sys.stderr)
        return 1
    lines = read(path)
    source = "\n".join(lines)
    state_path = path.with_name("AppUiState.kt")
    state_source = "\n".join(read(state_path)) if state_path.is_file() else ""
    key_path = path.with_name("AppKeyHandler.kt")

    # 状态可以继续写成 App.kt 里的 `var x by remember { mutableStateOf(...) }`，
    # 也可以收进 AppUiState.kt 的域 holder（`val x = mutableStateOf(...)`），
    # 并在 App.kt 用同名局部委托（`var x by holder.x` / `val x = holder.x`）绑定。
    declared_in_app = set(re.findall(r"\bvar\s+(\w+)\s+by\s+remember\s*\{", source))
    declared_in_holder = set(re.findall(r"\bval\s+(\w+)\s*=\s*mutableState(?:Of|MapOf)\b", state_source))
    bound_in_app = set(re.findall(r"\b(?:var|val)\s+(\w+)\s+(?:by|=)\s+\w+\.\w+\b", source))
    state_vars = declared_in_app | declared_in_holder
    modal_block = extract_assignment_block(lines, r"^\s*val\s+modalUpNow\s*=")
    key_lines = read(key_path) if key_path.is_file() else lines
    dispatch_block = ""
    for i, l in enumerate(key_lines):
        if re.search(r"^\s*fun\s+dispatchKey\s*\(", l):
            end = next(
                (j for j in range(i + 1, len(key_lines)) if "dispatchKey-end" in key_lines[j]),
                len(key_lines),
            )
            dispatch_block = "\n".join(key_lines[i:end])
            break
    back_block = extract_indented_block(lines, r"^\s*BackHandler\s*\(enabled\s*=\s*true\)\s*\{")
    gone_block = extract_assignment_block(lines, r"^\s*val\s+overlaysGone\s*=")

    missing_blocks = [
        name
        for name, block in (
            ("modalUpNow", modal_block),
            ("dispatchKey", dispatch_block),
            ("BackHandler", back_block),
            ("overlaysGone", gone_block),
        )
        if not block
    ]
    if missing_blocks:
        print(f"FAIL 无法解析 App.kt 清单块：{', '.join(missing_blocks)}", file=sys.stderr)
        return 1

    errors: list[str] = []
    for name in OVERLAYS:
        if name not in state_vars:
            errors.append(f"{name}: 找不到状态声明（App.kt `var {name} by remember {{ ... }}` 或 AppUiState.kt `val {name} = mutableStateOf(...)`）")
        elif name not in declared_in_app and name not in bound_in_app:
            errors.append(f"{name}: 已在 AppUiState.kt 声明，但 App.kt 未用同名局部委托绑定（`var {name} by <holder>.{name}`）")
        if not has_ident(modal_block, name):
            errors.append(f"{name}: 未出现在 modalUpNow")
        if not has_ident(dispatch_block, name):
            errors.append(f"{name}: 未出现在 dispatchKey 独占块")
        if not has_ident(back_block, name):
            errors.append(f"{name}: 未出现在 BackHandler")
        if name not in OVERLAYS_GONE_EXEMPT and not has_ident(gone_block, name):
            errors.append(f"{name}: 未出现在 overlaysGone")

    # modalUpNow 里出现的新状态必须登记到 OVERLAYS / SEALED_SLOT，避免新增弹层漏检。
    modal_rhs = modal_block.split("=", 1)[1] if "=" in modal_block else modal_block
    # 判定可以收进共享函数（如 topOverlayUp(...)）：只核对作为参数传入的状态名，忽略函数名。
    modal_rhs = re.sub(r"\b[a-z][A-Za-z0-9_]*(?=\s*\()", "", modal_rhs)
    modal_names = set(IDENT_RE.findall(modal_rhs))
    modal_names.discard("null")
    unknown = sorted(n for n in modal_names if n not in OVERLAYS and n != SEALED_SLOT)
    if unknown:
        errors.append("modalUpNow 有未登记到 OVERLAYS 的状态：" + ", ".join(unknown))

    # sealed OverlayState：变体声明与登记一致、dispatchKey 有独占分支、slot 进 5 张清单。
    sealed_body = extract_between(
        state_source.splitlines(),
        r"sealed\s+interface\s+OverlayState\s*\{",
        r"^\s*\}",
    )
    declared_variants = set(
        re.findall(r"\b(?:data\s+)?(?:class|object)\s+(\w+)\b", sealed_body)
    )
    for name in SEALED_OVERLAYS:
        if name not in declared_variants:
            errors.append(f"OverlayState.{name}: 在 AppUiState.kt 的 sealed OverlayState 中找不到声明")
        if not re.search(rf"\bis\s+(?:OverlayState\.)?{re.escape(name)}\b", dispatch_block):
            errors.append(f"OverlayState.{name}: 未出现在 dispatchKey 独占块（`is OverlayState.{name}`）")
    for name in sorted(declared_variants - set(SEALED_OVERLAYS)):
        errors.append(f"OverlayState.{name}: 未登记到 check_overlays.py 的 SEALED_OVERLAYS")
    if SEALED_SLOT not in state_vars:
        errors.append(f"{SEALED_SLOT}: 找不到 sealed OverlayState 的 slot 声明（OverlayUiState.modal = mutableStateOf(...)）")
    elif SEALED_SLOT not in declared_in_app and SEALED_SLOT not in bound_in_app:
        errors.append(f"{SEALED_SLOT}: 已在 AppUiState.kt 声明，但 App.kt 未用同名局部委托绑定")
    if not has_ident(modal_block, SEALED_SLOT):
        errors.append(f"{SEALED_SLOT}: 未出现在 modalUpNow")
    if not has_ident(back_block, SEALED_SLOT):
        errors.append(f"{SEALED_SLOT}: 未出现在 BackHandler")
    if not has_ident(gone_block, SEALED_SLOT):
        errors.append(f"{SEALED_SLOT}: 未出现在 overlaysGone")

    if errors:
        print("FAIL 弹层清单检查未通过：", file=sys.stderr)
        for e in errors:
            print(f" - {e}", file=sys.stderr)
        return 1
    print(
        f"RESULT: OVERLAYS OK（{len(OVERLAYS)} 个散落弹层 + sealed OverlayState {len(SEALED_OVERLAYS)} 个变体，5 张清单一致）"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())