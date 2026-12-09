import sys, time
sys.path.insert(0, "/home/nick/Projects/sketch-pipeline/scripts")
import sketch as sk
from pathlib import Path
from PIL import Image
src = Path(sys.argv[1]); out = Path(sys.argv[2]); out.mkdir(parents=True, exist_ok=True)
STYLE = ("painted game concept art of a single isolated stone architecture piece, soft natural lighting with "
         "form shading, realistic stone texture, NO outlines, NO line art, NO ink lines, no cel shading, "
         "plain light grey background, no text")
BASE = ("Repaint this 3D render as finished {style}. Subject: one modular piece of an ancient stone pillar, "
        "a 'sleeping machine' megastructure built by a lost civilisation: grey weathered stone blocks with "
        "chamfered corners. Keep the exact shape, silhouette, proportions, camera angle and every major part. {cond}")
COND = {
 "worn": ("Make it WORN OUT: centuries of erosion, softened and rounded edges and corners, rain streaks and "
          "water stains running down the faces, shallow pitting, faded patchy lichen, smoothed surfaces, "
          "fine hairline cracks, but still whole with no missing pieces."),
 "broken": ("Make it BROKEN AND CHIPPED: sharp chunks knocked out of the corners and edges, deep chips "
            "and spalls exposing rougher lighter stone inside, jagged fractures and long cracks across the "
            "faces, a missing corner chunk, small rubble fragments, still standing and recognisably the same piece."),
}
for p in sorted(src.glob("*.png")):
    name = sk.upload(Image.open(p).convert("RGB"), f"pillar_{p.stem}.png")
    for cond, txt in COND.items():
        for seed in (1, 2):
            t = time.time()
            r = sk.run(sk.g_flux2_edit(name, BASE.format(style=STYLE, cond=txt), seed, f"pillars/{p.stem}_{cond}_s{seed}"))
            r["save"][0].save(out / f"{p.stem}_{cond}_s{seed}.png")
            print(p.stem, cond, seed, f"{time.time()-t:.1f}s", flush=True)
