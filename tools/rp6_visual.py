#!/usr/bin/env python3
"""RP6 截图基线对比（Pillow）：自动发现布局变化，动态区域先遮罩。

用法：
  python3 tools/rp6_visual.py record <shots-dir> <baseline-dir>
  python3 tools/rp6_visual.py compare <shots-dir> <baseline-dir> [--diff-dir DIR] [--threshold 0.5]

默认忽略顶部 HUD 胶囊（x 300..1620, y 0..75）、右上时钟/电量区（x 1400..1920, y 75..155）；
主页截图（01-home*.png）额外忽略 Moonlight 磁贴动态状态区。
退出码 0 = 全部在阈值内；1 = 有差异或缺少文件；2 = 用法/环境错误。
"""
from __future__ import annotations

import argparse
import shutil
import sys
from pathlib import Path

try:
    from PIL import Image, ImageChops
except Exception as e:  # pragma: no cover
    print(f"rp6_visual: 需要 Pillow：{e}", file=sys.stderr)
    raise SystemExit(2)

DEFAULT_MASKS = [
    (300, 0, 1620, 75),     # 顶部性能 HUD
    (1400, 75, 1920, 155),  # 右上时钟 / 电量
]
# 只对主页截图生效的动态区，避免把设置/资料库等页面的真实差异遮掉。
HOME_MASKS = [
    (1540, 595, 1775, 690), # 主页 Moonlight 设备磁贴：在线状态 / RTT 动态文案
]


def apply_masks(img: Image.Image, masks: list[tuple[int, int, int, int]]) -> Image.Image:
    out = img.convert("RGB").copy()
    px = out.load()
    w, h = out.size
    for x0, y0, x1, y1 in masks:
        for y in range(max(0, y0), min(h, y1)):
            for x in range(max(0, x0), min(w, x1)):
                px[x, y] = (0, 0, 0)
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    r = sub.add_parser("record")
    r.add_argument("shots_dir")
    r.add_argument("baseline_dir")
    c = sub.add_parser("compare")
    c.add_argument("shots_dir")
    c.add_argument("baseline_dir")
    c.add_argument("--diff-dir", default=None)
    c.add_argument("--threshold", type=float, default=0.5, help="允许差异像素百分比")
    c.add_argument("--mask", action="append", default=[], help="x0,y0,x1,y1（可重复）")
    args = ap.parse_args()

    shots = Path(args.shots_dir)
    baseline = Path(args.baseline_dir)
    if not shots.is_dir():
        print(f"rp6_visual: 截图目录不存在：{shots}", file=sys.stderr)
        return 2

    if args.cmd == "record":
        baseline.mkdir(parents=True, exist_ok=True)
        files = sorted(p for p in shots.glob("*.png") if not p.name.startswith("fail-"))
        if not files:
            print(f"rp6_visual: {shots} 里没有 png 截图", file=sys.stderr)
            return 2
        for p in files:
            shutil.copy2(p, baseline / p.name)
        print(f"RP6_VISUAL RECORD OK（{len(files)} 张 → {baseline}）")
        return 0

    masks = list(DEFAULT_MASKS)
    for spec in args.mask:
        try:
            vals = [int(x) for x in spec.split(",")]
            if len(vals) != 4:
                raise ValueError("需要 4 个整数")
            masks.append(tuple(vals))  # type: ignore[arg-type]
        except Exception:
            print(f"rp6_visual: 无效 mask（需要 x0,y0,x1,y1）：{spec}", file=sys.stderr)
            return 2
    if not baseline.is_dir():
        print(f"rp6_visual: 基线目录不存在：{baseline}", file=sys.stderr)
        return 2
    diff_dir = Path(args.diff_dir) if args.diff_dir else None
    if diff_dir:
        diff_dir.mkdir(parents=True, exist_ok=True)

    base_files = sorted(p.name for p in baseline.glob("*.png"))
    bad = 0
    for name in base_files:
        cur_path = shots / name
        if not cur_path.is_file():
            print(f"FAIL 缺少截图：{name}", file=sys.stderr)
            bad += 1
            continue
        base_img = Image.open(baseline / name)
        cur_img = Image.open(cur_path)
        if base_img.size != cur_img.size:
            print(f"FAIL 尺寸不同：{name} {base_img.size} != {cur_img.size}", file=sys.stderr)
            bad += 1
            continue
        masks_now = masks + (HOME_MASKS if name.lower().startswith("01-home") else [])
        a = apply_masks(base_img, masks_now)
        b = apply_masks(cur_img, masks_now)
        diff = ImageChops.difference(a, b)
        # 轻微抗锯齿/压缩差异按阈值归零：任一通道 > 12 才算变化（避免只按亮度漏掉色相差异）。
        r, g, bl = diff.split()
        peak = ImageChops.lighter(ImageChops.lighter(r, g), bl)
        mask = peak.point(lambda v: 255 if v > 12 else 0)
        changed = sum(mask.histogram()[1:])
        ratio = changed * 100.0 / (a.size[0] * a.size[1])
        status = "OK" if ratio <= args.threshold else "FAIL"
        print(f"{status} {name}: diff={ratio:.3f}% (阈值 {args.threshold}%)")
        if ratio > args.threshold:
            bad += 1
            if diff_dir:
                diff.save(diff_dir / name)
    if bad:
        print(f"RP6_VISUAL FAIL（{bad} 张差异/缺失）", file=sys.stderr)
        return 1
    print("RP6_VISUAL OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())