"""Fill a baked texture's empty space with the nearest painted colour, so mipmaps don't pull black into the seams.

Usage: python3 fill_texture.py textures/surfer_skin.png [out.png]   (in place without out)
Painted = any channel above 3/255 (the bake leaves the rest exactly black); every other pixel takes the colour
of its nearest painted one (an exact distance transform), so each UV island's edge colour runs out to fill.
"""
import sys
import numpy as np
from PIL import Image
from scipy import ndimage

src = sys.argv[1]
dst = sys.argv[2] if len(sys.argv) > 2 else src
a = np.asarray(Image.open(src).convert("RGB"))
painted = a.max(axis=2) > 3
_, (iy, ix) = ndimage.distance_transform_edt(~painted, return_indices=True)
out = a[iy, ix]
Image.fromarray(out).save(dst, optimize=True)
print(f"[fill] {100 * (1 - painted.mean()):.0f}% of {src} was empty; filled -> {dst}")
