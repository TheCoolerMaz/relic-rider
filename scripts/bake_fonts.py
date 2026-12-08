#!/usr/bin/env python3
"""Bake the HUD fonts into signed-distance-field BMFont files (assets/fonts/*.fnt + .png).

A distance field stays sharp at any size, so one bake serves the HUD at 720p and the menu at 4K,
on desktop and in the browser (no FreeType needed at run time). Each glyph is drawn at RES times
its size, its signed distance computed there and sampled back down; alpha 0.5 is the outline,
+-SPREAD pixels map to 1 and 0. The game's SDF shader (Fonts.java) reads the alpha.

Font: Inter (SIL Open Font License 1.1, copy in assets/fonts/OFL.txt), from the system's
/usr/share/fonts/inter/Inter.ttc. Re-run after changing a size or the character set:
    python3 scripts/bake_fonts.py
Needs Pillow (with raqm for kerning) and SciPy.
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy.ndimage import distance_transform_edt

TTC = "/usr/share/fonts/inter/Inter.ttc"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "assets", "fonts")
CHARS = "".join(chr(c) for c in range(32, 127)) + "°×·–—…←→↑↓"
RES = 8
# name, face index in the .ttc, size in px, spread in px
FACES = [("ui", 12, 40, 8), ("display", 35, 64, 8)]   # Inter SemiBold; Inter Display ExtraBold Italic


def bake(name, index, size, spread):
    lo = ImageFont.truetype(TTC, size, index=index)
    hi = ImageFont.truetype(TTC, size * RES, index=index)
    ascent, descent = lo.getmetrics()
    glyphs = []
    for ch in CHARS:
        adv = lo.getlength(ch)
        box = hi.getbbox(ch, anchor="ls")   # relative to the baseline origin
        if ch == " " or box[2] <= box[0]:
            glyphs.append((ch, None, 0, 0, 0, 0, adv))
            continue
        lx0 = box[0] // RES - spread
        ly0 = box[1] // RES - spread
        lx1 = -(-box[2] // RES) + spread
        ly1 = -(-box[3] // RES) + spread
        w, h = lx1 - lx0, ly1 - ly0
        img = Image.new("L", (w * RES, h * RES), 0)
        ImageDraw.Draw(img).text((-lx0 * RES, -ly0 * RES), ch, font=hi, fill=255, anchor="ls")
        inside = np.asarray(img) > 127
        d_out = distance_transform_edt(~inside)
        d_in = distance_transform_edt(inside)
        sd = (d_in - d_out) / RES   # in output pixels, + inside
        sd = sd[RES // 2::RES, RES // 2::RES][:h, :w]
        alpha = np.clip(0.5 + sd / (2.0 * spread), 0.0, 1.0)
        glyphs.append((ch, (alpha * 255 + 0.5).astype(np.uint8), lx0, ly0, w, h, adv))

    # Shelf-pack into the narrowest power-of-two square that fits.
    for side in (256, 512, 1024, 2048):
        x = y = shelf = 0
        placed, ok = [], True
        for g in sorted(glyphs, key=lambda g: -g[5]):
            if g[1] is None:
                placed.append((g, 0, 0))
                continue
            if x + g[4] + 1 > side:
                x, y, shelf = 0, y + shelf + 1, 0
            if y + g[5] > side:
                ok = False
                break
            placed.append((g, x, y))
            x += g[4] + 1
            shelf = max(shelf, g[5])
        if ok:
            break
    atlas = np.zeros((side, side), np.uint8)
    for g, x, y in placed:
        if g[1] is not None:
            atlas[y:y + g[5], x:x + g[4]] = g[1]
    rgba = np.zeros((side, side, 4), np.uint8)
    rgba[..., :3] = 255
    rgba[..., 3] = atlas
    Image.fromarray(rgba, "RGBA").save(os.path.join(OUT, name + ".png"))

    line_h = ascent + descent
    lines = [
        f'info face="{name}" size={size} bold=0 italic=0 charset="" unicode=1 stretchH=100 smooth=1 aa=1 '
        f'padding=0,0,0,0 spacing=1,1',
        f"common lineHeight={line_h} base={ascent} scaleW={side} scaleH={side} pages=1 packed=0",
        f'page id=0 file="{name}.png"',
        f"chars count={len(placed)}",
    ]
    for g, x, y in sorted(placed, key=lambda p: ord(p[0][0])):
        ch, _, lx0, ly0, w, h, adv = g
        lines.append(f"char id={ord(ch)} x={x} y={y} width={w} height={h} xoffset={lx0} "
                     f"yoffset={ly0 + ascent} xadvance={round(adv)} page=0 chnl=15")
    kerns = []
    for a in CHARS[1:95]:
        for b in CHARS[1:95]:
            k = round(lo.getlength(a + b) - lo.getlength(a) - lo.getlength(b))
            if k:
                kerns.append(f"kerning first={ord(a)} second={ord(b)} amount={k}")
    lines.append(f"kernings count={len(kerns)}")
    lines += kerns
    with open(os.path.join(OUT, name + ".fnt"), "w") as f:
        f.write("\n".join(lines) + "\n")
    print(f"{name}: {len(placed)} glyphs, {side}x{side} atlas, {len(kerns)} kerning pairs, spread {spread}")


def main():
    if not os.path.exists(TTC):
        sys.exit("Inter not found at " + TTC)
    os.makedirs(OUT, exist_ok=True)
    for face in FACES:
        bake(*face)


if __name__ == "__main__":
    main()
