#!/usr/bin/env python3
"""静态检查 App.kt 手写弹层清单：state / modalUpNow / dispatchKey / BackHandler / overlaysGone。

新增弹层时请同步更新 App.kt 的 5 处清单，并把状态名加入本脚本的 OVERLAYS。
用法：python3 tools/check_overlays.py [App.kt 路径]
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent
APP_KT = REPO / "app/src/main/java/app/droidhand/launcher/ui/App.kt"

# 弹层状态（与 App.kt 的 modalUpNow 保持一致）。
OVERLAYS = [
    "setupOpen",
    "lockOpen",
    "idleSaverOpen",
    "batchUninstallAsk",
    "updOpen",
    "storageOpen",
    "manualOpen",
    "statsOpen",
    "userPickOpen",
    "userDelAsk",
    "userProfileOpen",
    "avatarPickOpen",
    "powerOpen",
    "renameOpen",
    "pickOpen",
    "showAbout",
    "launchOverlay",
    "albumSelOpen",
    "albumMenu",
    "albumViewing",
    "albumPickAvatar",
    "libSelect",
    "infoGame",
    "infoApp",
    "menuGame",
    "menuApp",
    "pinItem",
    "switchAsk",
    "launchFailInfo",
    "saveRestoreAsk",
    "diagText",
    "closeOpen",
    "clearDataOpen",
    "uninstallOpen",
]

# libSelect 是资料库页内的多选模式，不是覆盖页面的弹层；它只参与 modalUpNow，
# 不阻止根布局拿焦点，所以有意不列入 overlaysGone。
OVERLAYS_GONE_EXEMPT = {"libSelect"}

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

    state_vars = set(re.findall(r"\bvar\s+(\w+)\s+by\s+remember\s*\{", source))
    modal_block = extract_assignment_block(lines, r"^\s*val\s+modalUpNow\s*=")
    dispatch_block = extract_between(
        lines,
        r"^\s*dispatchKey\s*=\s*fun\b",
        r"^\s*BackHandler\s*\(enabled\s*=\s*true\)",
    )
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
            errors.append(f"{name}: 找不到 `var {name} by remember {{ ... }}` 状态声明")
        if not has_ident(modal_block, name):
            errors.append(f"{name}: 未出现在 modalUpNow")
        if not has_ident(dispatch_block, name):
            errors.append(f"{name}: 未出现在 dispatchKey 独占块")
        if not has_ident(back_block, name):
            errors.append(f"{name}: 未出现在 BackHandler")
        if name not in OVERLAYS_GONE_EXEMPT and not has_ident(gone_block, name):
            errors.append(f"{name}: 未出现在 overlaysGone")

    # modalUpNow 里出现的新状态必须登记到 OVERLAYS，避免新增弹层漏检。
    modal_rhs = modal_block.split("=", 1)[1] if "=" in modal_block else modal_block
    modal_names = set(IDENT_RE.findall(modal_rhs))
    modal_names.discard("null")
    unknown = sorted(n for n in modal_names if n not in OVERLAYS)
    if unknown:
        errors.append("modalUpNow 有未登记到 OVERLAYS 的状态：" + ", ".join(unknown))

    if errors:
        print("FAIL 弹层清单检查未通过：", file=sys.stderr)
        for e in errors:
            print(f" - {e}", file=sys.stderr)
        return 1
    print(f"RESULT: OVERLAYS OK（{len(OVERLAYS)} 个弹层，5 张清单一致）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())