"""Cut the generated swatches into a stamp library: RGBA PNGs per style/kind."""
import numpy as np, os, random, json
from PIL import Image, ImageFilter
from scipy import ndimage as nd
P = "/home/nick/Projects/sky-surf/shots/art/comfy/pillars/"
OUT = P + "stamps/"; random.seed(4)
lib = {}
def save(style, kind, rgba):
    a = rgba[..., 3]
    ys, xs = np.where(a > 8)
    if len(ys) < 40: return
    rgba = rgba[ys.min():ys.max()+1, xs.min():xs.max()+1]
    h, w = rgba.shape[:2]; s = max(h, w)
    pad = np.zeros((s + 8, s + 8, 4), np.uint8); oy, ox = (s + 8 - h)//2, (s + 8 - w)//2
    pad[oy:oy+h, ox:ox+w] = rgba
    d = f"{OUT}{style}/{kind}/"; os.makedirs(d, exist_ok=True)
    n = len(lib.setdefault(style, {}).setdefault(kind, []))
    f = f"{d}{n:02d}.png"; Image.fromarray(pad).save(f); lib[style][kind].append(f)
def load(f): return np.asarray(Image.open(P + f).convert("RGB")).astype(float) / 255
def white_key(rgb, lo=0.80, hi=0.95):
    return np.clip((hi - rgb.min(axis=2)) / (hi - lo), 0, 1)
def rgba(rgb, a): return np.dstack([(rgb * 255).astype(np.uint8), (a * 255).astype(np.uint8)])
def crops(style, kind, rgb, a, n, size, min_cov=0.03):
    H, W = a.shape; got = 0; tries = 0
    yy, xx = np.mgrid[0:size, 0:size]; r = np.hypot(yy - size/2, xx - size/2) / (size/2)
    fade = np.clip((1 - r) / 0.35, 0, 1)   # round brush: features fade out before the crop's edge
    while got < n and tries < 400:
        tries += 1; y, x = random.randrange(H - size), random.randrange(W - size)
        aa = a[y:y+size, x:x+size] * fade
        if aa.mean() < min_cov: continue
        save(style, kind, rgba(rgb[y:y+size, x:x+size], aa)); got += 1
def components(style, kind, rgb, a, n, min_px=300, grow=0):
    lab, k = nd.label(a > 0.3)
    sizes = nd.sum(np.ones_like(a), lab, range(1, k + 1))
    order = [i + 1 for i in np.argsort(-sizes) if sizes[i] >= min_px][:n]
    for i in order:
        m = lab == i
        if grow: m = nd.binary_dilation(m, iterations=grow)
        save(style, kind, rgba(rgb, a * m))

# ---------- toon
t = P + "toon/"
c = load("toon/cracks_worn_s5.png"); crops("toon", "crack", c * 0 + c, white_key(c), 14, 420, 0.02)
c3 = load("toon/cracks_worn_s3.png"); crops("toon", "crack", c3, white_key(c3), 8, 420, 0.02)
# fractures for broken: the worn cracks drawn bolder and darker
for f in ("toon/cracks_worn_s5.png", "toon/cracks_worn_s1.png", "toon/cracks_worn_s3.png"):
    c = load(f); a = white_key(c)
    a = np.asarray(Image.fromarray((a * 255).astype(np.uint8)).filter(ImageFilter.MaxFilter(7))).astype(float) / 255
    crops("toon", "fracture", np.full_like(c, 0.26) * [1, 1, 1.05], a, 8, 520, 0.03)
# chips: the tan flakes of the broken stone, with a darker stone rim (the hole's lip)
sb = load("toon/stone_broken_s5.png"); sb3 = load("toon/stone_broken_s3.png")
for s in (sb, sb3):
    tan = (s[..., 0] - s[..., 2] > 0.08).astype(float)
    rim = nd.binary_dilation(tan > 0, iterations=6) & ~(tan > 0)
    col = s.copy(); col[rim] = [0.30, 0.30, 0.33]
    components("toon", "chip", col, np.clip(tan + rim, 0, 1), 12, 400)
# stone patches and streaks: shapes that differ from the stone's median grey
sw = load("toon/stone_worn_s1.png"); lum = sw.mean(axis=2); med = np.median(lum)
components("toon", "patch", sw, (np.abs(lum - med) > 0.06).astype(float), 14, 500)
lab, k = nd.label(lum < med - 0.06)
for i in range(1, k + 1):
    ys, xs = np.where(lab == i)
    if len(ys) > 200 and (ys.max() - ys.min()) > 2.2 * (xs.max() - xs.min() + 1):
        save("toon", "streak", rgba(sw, (lab == i).astype(float)))
mp = load("toon/moss_patches_s3.png"); components("toon", "moss", mp, white_key(mp), 30, 600)
mp1 = load("toon/moss_patches_s1.png"); components("toon", "moss", mp1, white_key(mp1), 20, 600)

# ---------- photo (previous set)
w = P + "swatches/"
c = load("swatches/worn_cracks_s1.png"); crops("photo", "crack", c, white_key(c, 0.6, 0.9), 18, 420, 0.02)
c = load("swatches/broken_cracks_s1.png"); crops("photo", "fracture", c, white_key(c, 0.5, 0.85), 14, 480, 0.04)
bs = load("swatches/broken_stone_s5.png"); bs3 = load("swatches/broken_stone_s3.png")
for s in (bs, bs3):
    tan = ((s[..., 0] - s[..., 2] > 0.06) & (s.mean(axis=2) > 0.45)).astype(float)
    tan = nd.binary_opening(tan, iterations=2).astype(float)
    rim = nd.binary_dilation(tan > 0, iterations=4) & ~(tan > 0)
    col = s.copy(); col[rim] = col[rim] * 0.55
    components("photo", "chip", col, np.clip(tan + rim * 0.8, 0, 1), 14, 150)
# stone: soft round crops of the photo stone (overlapping, they make a base with no tile)
for s in (bs, bs3, load("swatches/broken_stone_s4.png")):
    crops("photo", "stone", s, np.ones(s.shape[:2]), 8, 380, 0.0)
wm = load("swatches/worn_stone_s5.png"); crops("photo", "stone_worn", wm, np.ones(wm.shape[:2]), 10, 380, 0.0)
ms = load("swatches/worn_moss_s1.png"); components("photo", "moss", ms, white_key(ms), 30, 500)
mc = load("swatches/moss_s5.png"); crops("photo", "moss_fill", mc, np.ones(mc.shape[:2]), 8, 380, 0.0)
mt = load("toon/moss_fill_s3.png"); crops("toon", "moss_fill", mt, np.ones(mt.shape[:2]), 8, 380, 0.0)
json.dump(lib, open(OUT + "lib.json", "w"), indent=1)
for st, ks in lib.items(): print(st, {k: len(v) for k, v in ks.items()})
