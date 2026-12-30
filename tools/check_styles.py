#!/usr/bin/env python3
"""DroidHand 样式硬编码检查：防止主题色 / 字体回退成手写字面量。

规则：
- `app/src/main/java/**/*.kt` 不允许出现 Color(0x...)、Color.White/Black、Color.rgb/parseColor；
  画作 / 预览常量统一放在 `ui/Theme.kt`（DroidHandColors / DArt / TILE_COLORS）。
- 例外：`ui/ControllerLegacy.kt`（手柄示意图机身/按键画作）。
- `res/values*/**.xml` 不允许出现十六进制颜色字面量（主题色统一走代码 Token）。
- `res/values/themes.xml` 的 windowBackground 不允许写死白色（MainActivity 按主题设窗口底色）。
用法：python3 tools/check_styles.py
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent
JAVA = REPO / "app/src/main/java"
RES = REPO / "app/src/main/res"

KOTLIN_ALLOW = {
    "app/src/main/java/app/droidhand/launcher/ui/Theme.kt",
    "app/src/main/java/app/droidhand/launcher/ui/ControllerLegacy.kt",
}

KOTLIN_PATTERNS = [
    (re.compile(r"\bColor\s*\(\s*0x", re.I), "Color(0x...) 硬编码颜色"),
    (re.compile(r"\bColor\.(White|Black)\b"), "Color.White / Color.Black 硬编码颜色"),
    (re.compile(r"\bColor\.(rgb|parseColor)\s*\("), "Color.rgb / parseColor 硬编码颜色"),
]


def main() -> int:
    errors: list[str] = []

    for f in sorted(JAVA.rglob("*.kt")):
        rel = f.relative_to(REPO).as_posix()
        if rel in KOTLIN_ALLOW:
            continue
        for i, line in enumerate(f.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
            # 去掉行注释再检查，避免误报注释里的示例
            code = line.split("//", 1)[0]
            for pat, label in KOTLIN_PATTERNS:
                if pat.search(code):
                    errors.append(f"{rel}:{i}: {label} —— 请改用 Theme.kt 的 Token / DArt")
                    break

    if RES.is_dir():
        hex_color = re.compile(r"#[0-9A-Fa-f]{6,8}\b")
        for folder in sorted(RES.glob("values*")):
            if not folder.is_dir():
                continue
            for f in sorted(folder.glob("*.xml")):
                rel = f.relative_to(REPO).as_posix()
                for i, line in enumerate(f.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
                    if hex_color.search(line):
                        errors.append(f"{rel}:{i}: XML 十六进制颜色字面量 —— 请改用代码 Token")

    themes = RES / "values/themes.xml"
    if themes.is_file():
        txt = themes.read_text(encoding="utf-8", errors="replace")
        if re.search(r'name="android:windowBackground"\s*>\s*@android:color/white\s*<', txt):
            errors.append("app/src/main/res/values/themes.xml: windowBackground 写死白色 —— 深色/纯黑冷启动会闪白")

    if errors:
        print("FAIL 样式硬编码检查未通过：")
        for e in errors[:60]:
            print(" -", e)
        if len(errors) > 60:
            print(f" …共 {len(errors)} 条")
        return 1

    print("RESULT: STYLES OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
