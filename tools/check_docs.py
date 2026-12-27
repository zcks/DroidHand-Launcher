#!/usr/bin/env python3
"""发版前文档一致性检查：版本号、已删除功能词、本地文档链接。

用法：python3 tools/check_docs.py
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent
WORKSPACE = REPO.parent

# 这些旧说法在 0.4.5 删除标题 ID 启动后不应再出现在用户文档里。
FORBIDDEN = [
    ("README.md", "把游戏文件或标题 ID"),
    ("README.md", "-e title_id"),
    ("NOTICE.md", "-e title_id"),
    ("NOTICE.md", "底栏 6 个图标"),
    ("NOTICE.md", "底部 Dock（6 键）"),
]


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def main() -> int:
    errors: list[str] = []

    try:
        gradle = read(REPO / "app/build.gradle.kts")
    except OSError as e:
        print(f"FAIL 无法读取 app/build.gradle.kts：{e}", file=sys.stderr)
        return 1
    m = re.search(r'appVersion\s*=\s*"(\d+\.\d+\.\d+)"', gradle)
    if not m:
        print("FAIL 无法从 app/build.gradle.kts 读取 appVersion", file=sys.stderr)
        return 1
    version = m.group(1)
    print(f"OK   当前 appVersion = {version}")

    readme_path = REPO / "README.md"
    notice_path = REPO / "NOTICE.md"
    try:
        readme = read(readme_path)
        notice = read(notice_path)
    except OSError as e:
        print(f"FAIL 无法读取 README/NOTICE：{e}", file=sys.stderr)
        return 1

    rm = re.search(r"当前版本\s*\*\*(\d+\.\d+\.\d+)\*\*", readme)
    if not rm:
        errors.append("README.md 缺少「当前版本 **x.y.z**」")
    elif rm.group(1) != version:
        errors.append(f"README.md 当前版本 {rm.group(1)} != appVersion {version}")
    else:
        print(f"OK   README.md 当前版本 = {version}")

    for filename, needle in FORBIDDEN:
        text = readme if filename == "README.md" else notice
        if needle in text:
            errors.append(f"{filename} 仍包含已过时描述：{needle!r}")
    if not any("已过时描述" in e for e in errors):
        print("OK   README/NOTICE 无已删除功能残留描述")

    # 检查 Markdown 本地链接 / 图片引用路径是否存在（跳过 http、锚点和模板）。
    link_re = re.compile(r"!?\[[^\]]*\]\(([^)]+)\)|<img[^>]+src=\"([^\"]+)\"")
    for path, text in ((readme_path, readme), (notice_path, notice)):
        checked = 0
        for match in link_re.finditer(text):
            target = (match.group(1) or match.group(2) or "").strip().split()[0]
            target = target.split("#", 1)[0]
            if not target or re.match(r"^[a-z][a-z0-9+.-]*:", target, re.I):
                continue
            checked += 1
            if not (REPO / target).exists():
                errors.append(f"{path.name} 引用的本地文件不存在：{target}")
        print(f"OK   {path.name} 本地引用检查 {checked} 条")

    # 外层 CLAUDE.md 也记录当前版本，一并校验（不存在于仓库时跳过）。
    claude = WORKSPACE / "CLAUDE.md"
    if claude.is_file():
        try:
            claude_text = read(claude)
        except OSError as e:
            errors.append(f"无法读取 CLAUDE.md：{e}")
            claude_text = ""
        cm = re.search(r"当前版本：\*\*([0-9]+\.[0-9]+\.[0-9]+)\*\*", claude_text)
        if cm is None:
            errors.append("CLAUDE.md 缺少「当前版本：**x.y.z**（versionCode N）」")
        elif cm.group(1) != version:
            errors.append(f"CLAUDE.md 当前版本 {cm.group(1)} != appVersion {version}")
        else:
            print("OK   CLAUDE.md 当前版本与 appVersion 一致")

    if errors:
        print("\nFAIL 文档一致性检查未通过：", file=sys.stderr)
        for e in errors:
            print(f" - {e}", file=sys.stderr)
        return 1
    print("RESULT: DOCS OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())