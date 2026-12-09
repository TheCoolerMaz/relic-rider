"""Turn the designer's picked ComfyUI swatches (shots/art/comfy/tex/, made with FLUX.2 from the seed-3
images, 2026-12-08) into the props' seamless detail maps in assets/models/.

Seamless: the swatch and its copy rolled by half (whose edges wrap) are joined along minimum-error cuts in
a band at each edge (image quilting), so no line is ghosted the way a crossfade would. Detail: luminance
over the flat base's (the median), stored at half (base 0.5), so WorldShader multiplies the material's
own colour by 2 x the texel: every look keeps its colour, the lines, cracks and rivets darken it.

    python3 art/props/tile.py
"""
import os
import numpy as np
from PIL import Image, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = os.path.join(ROOT, "shots", "art", "comfy", "tex")
OUT = os.path.join(ROOT, "assets", "models")
PICKS = {"ring": "ring_2.png"}   # the turret and the balloon moved to baked maps (bake.py); stone_1, panels_1 kept in tex/
THICKEN = {"panels": 5}   # its seams and cracks are thin in the swatch and vanish on the balloon: a min filter widens them
SIZE, BAND = 512, 0.12


def cut(err):
    """Min-cost top-to-bottom path through err (h, w), one column per row, steps of at most one."""
    h, w = err.shape
    cost = err.copy()
    for y in range(1, h):
        prev = cost[y - 1]
        best = np.minimum(prev, np.minimum(np.r_[np.inf, prev[:-1]], np.r_[prev[1:], np.inf]))
        cost[y] += best
    path = np.zeros(h, int)
    path[-1] = int(np.argmin(cost[-1]))
    for y in range(h - 2, -1, -1):
        x = path[y + 1]
        lo, hi = max(0, x - 1), min(w, x + 2)
        path[y] = lo + int(np.argmin(cost[y, lo:hi]))
    return path


def seamless(a):
    h, w = a.shape[:2]
    b = np.roll(a, (h // 2, w // 2), axis=(0, 1))
    err = ((a - b) ** 2).sum(axis=2)
    use_b = np.zeros((h, w), bool)
    bw, bh = int(w * BAND), int(h * BAND)
    # Left and right bands: B outside the cut (column 0 and w-1 are always B, which wraps).
    p = cut(err[:, 1:bw]) + 1
    q = cut(err[:, w - bw:w - 1]) + w - bw
    xs = np.arange(w)[None, :]
    use_b |= xs < p[:, None]
    use_b |= xs > q[:, None]
    # Top and bottom: the same on the transpose.
    p = cut(err[1:bh, :].T) + 1
    q = cut(err[h - bh:h - 1, :].T) + h - bh
    ys = np.arange(h)[:, None]
    use_b |= ys < p[None, :]
    use_b |= ys > q[None, :]
    return np.where(use_b[..., None], b, a)


def main():
    for name, f in PICKS.items():
        src = Image.open(os.path.join(SRC, f)).convert("RGB")
        if name in THICKEN:
            src = src.filter(ImageFilter.MinFilter(THICKEN[name]))
        a = np.asarray(src, float) / 255.0
        a = seamless(a)
        lum = a @ np.array([0.2126, 0.7152, 0.0722])
        detail = np.clip(lum / np.median(lum) * 0.5, 0, 1)
        # RGB, not one channel: libGDX loads a grey PNG as an alpha-only texture (.r reads 0).
        im = Image.fromarray((detail * 255 + 0.5).astype(np.uint8), "L").resize((SIZE, SIZE), Image.LANCZOS).convert("RGB")
        im.save(os.path.join(OUT, name + ".png"), optimize=True)
        print("TILE", name, os.path.getsize(os.path.join(OUT, name + ".png")) // 1024, "KB")


main()
