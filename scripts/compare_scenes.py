#!/usr/bin/env python3
"""Compare two folders of scripts/capture_scenes.sh frames, pixel by pixel.

Usage: python3 scripts/compare_scenes.py <before-dir> <after-dir> [diff-dir]
Prints, per scene, how many pixels differ (by more than 2 levels in any channel) and their bounding box;
with diff-dir, writes each differing scene as before | after | difference (amplified) for a look.
Exit code 1 if any scene differs or is missing.
"""
import os
import sys

from PIL import Image, ImageChops

before, after = sys.argv[1], sys.argv[2]
diff_dir = sys.argv[3] if len(sys.argv) > 3 else None
if diff_dir:
    os.makedirs(diff_dir, exist_ok=True)
bad = 0
for name in sorted(f for f in os.listdir(before) if f.endswith('.png')):
    b_path, a_path = os.path.join(before, name), os.path.join(after, name)
    if not os.path.exists(a_path):
        print(f'{name}: missing after')
        bad += 1
        continue
    b, a = Image.open(b_path).convert('RGB'), Image.open(a_path).convert('RGB')
    if b.size != a.size:
        print(f'{name}: size {b.size} -> {a.size}')
        bad += 1
        continue
    d = ImageChops.difference(b, a)
    mask = d.convert('L').point(lambda v: 255 if v > 2 else 0)
    n = mask.histogram()[255]
    if n == 0:
        print(f'{name}: identical')
        continue
    bad += 1
    print(f'{name}: {n} px differ, box {mask.getbbox()}')
    if diff_dir:
        w, h = b.size
        sheet = Image.new('RGB', (w * 3, h))
        sheet.paste(b, (0, 0))
        sheet.paste(a, (w, 0))
        sheet.paste(d.point(lambda v: min(255, v * 8)), (w * 2, 0))
        sheet.resize((w * 3 // 2, h // 2)).save(os.path.join(diff_dir, name))
sys.exit(1 if bad else 0)
