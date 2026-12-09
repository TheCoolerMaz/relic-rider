"""Paints the surfer's jumpsuit onto her baked skin texture.

    python3 paint_suit.py [../../assets/models/surfer.skin] [textures/surfer_skin.png] [../../assets/models/surfer_skin.png]

Reads the exported skin file's "suit" part (everything but the head and hands, export_surfer.py) and its UVs,
fills those triangles in the texture with the suit colour, and writes the result beside the skin file. The
bake (bake_skin.py) stays bare in textures/; export_surfer.py copies it over the game's copy, so rerun this after
every export. The suit keeps a little of the bake's shading (SHADE) so it isn't a flat decal, and spreads
GROW pixels past its triangles into the gutters (never over the head or hands) so mipmaps don't bleed skin in.
"""
import os
import struct
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
args = sys.argv[1:]
skin_path = args[0] if len(args) > 0 else os.path.join(HERE, "..", "..", "assets", "models", "surfer.skin")
bare_path = args[1] if len(args) > 1 else os.path.join(HERE, "textures", "surfer_skin.png")
out_path = args[2] if len(args) > 2 else os.path.join(os.path.dirname(skin_path), "surfer_skin.png")

SUIT = np.array([38, 86, 186], dtype=np.float32)   # the jumpsuit's blue, sRGB
SHADE = 0.35   # how much of the bake's light and dark the suit keeps (0 = flat colour)
GROW = 6       # pixels the suit spreads into the gutters

with open(skin_path, "rb") as fh:
    data = fh.read()
assert data[:4] in (b"SRF2", b"SRF3"), f"{skin_path}: not an SRF2/3 skin with UVs"
o = 4
nv, = struct.unpack_from("<i", data, o); o += 4
o += nv * 3 * 4 * 2          # pos, nrm
o += nv * 4 * 2              # bone indices
o += nv * 4 * 4              # weights
uv = np.frombuffer(data, "<f4", nv * 2, o).reshape(nv, 2); o += nv * 2 * 4
nparts, = struct.unpack_from("<i", data, o); o += 4
parts = {}
for _ in range(nparts):
    ln, = struct.unpack_from("<i", data, o); o += 4
    name = data[o:o + ln].decode("utf-8"); o += ln
    n, = struct.unpack_from("<i", data, o); o += 4
    parts[name] = np.frombuffer(data, "<u2", n, o).reshape(-1, 3); o += n * 2
assert "suit" in parts, f"{skin_path}: no suit part ({list(parts)})"

bare = Image.open(bare_path).convert("RGB")
w, h = bare.size


def mask(tris):
    m = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(m)
    for t in tris:
        # uv is OpenGL's: v up from the bottom row
        d.polygon([(uv[i, 0] * w, (1 - uv[i, 1]) * h) for i in t], fill=255, outline=255)
    return np.asarray(m) > 0


suit = mask(parts["suit"])
other = np.zeros_like(suit)
for name, tris in parts.items():
    if name != "suit":
        other |= mask(tris)
grown = np.asarray(Image.fromarray(suit.astype(np.uint8) * 255).filter(ImageFilter.MaxFilter(2 * GROW + 1))) > 0
paint = (suit | grown) & ~(other & ~suit)

px = np.asarray(bare, dtype=np.float32)
lum = px @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
ref = np.median(lum[suit])
ratio = np.clip(1 + SHADE * (lum / ref - 1), 0.75, 1.15)
out = px.copy()
out[paint] = np.clip(SUIT[None, :] * ratio[paint][:, None], 0, 255)
Image.fromarray(out.astype(np.uint8)).save(out_path)
print(f"[suit] {len(parts['suit'])} triangles, {paint.mean() * 100:.1f}% of the texture painted -> {out_path}")
