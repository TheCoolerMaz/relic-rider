import sys, time
sys.path.insert(0, "/home/nick/Projects/sketch-pipeline/scripts")
import sketch as sk
from pathlib import Path
from PIL import Image
src = Path(sys.argv[1]); out = Path(sys.argv[2]); out.mkdir(parents=True, exist_ok=True)
STYLE = ("painted game concept art of a single isolated metal architecture piece, soft natural studio lighting with "
         "form shading and metallic reflections, NO outlines, NO line art, NO ink lines, no cel shading, "
         "plain light grey background, no text")
PROMPT = ("Repaint this 3D render as finished {style}. Subject: one modular section of an ancient antenna mast, part of "
          "a 'sleeping machine' megastructure built by a lost civilisation, made entirely of COPPER: warm metallic "
          "orange-brown copper with a polished sheen on the edges, darker aged copper and brown oxidation in the recesses, "
          "a light touch of verdigris only in the deepest seams. The surface is built from riveted overlapping copper "
          "PLATES with visible plate seams and rivet rows, and it is pierced by a few BIG GEOMETRIC HOLES cut "
          "cleanly through the plates: large squares, hexagons, diamonds, triangles and long rectangular slots with crisp "
          "straight edges and bevelled rims, laid out in neat symmetric patterns centred on each panel, each hole about a "
          "quarter to a third of the panel wide, dark inside with a glimpse of inner framework. No small round dots. Keep the exact shape, silhouette, proportions, "
          "camera angle and every major part (collars, chamfered corners, recessed flutes).")
for p in sorted(src.glob("*.png")):
    name = sk.upload(Image.open(p).convert("RGB"), f"needle_{p.stem}.png")
    for seed in (1, 2, 3):
        t = time.time()
        r = sk.run(sk.g_flux2_edit(name, PROMPT.format(style=STYLE), seed, f"needle/geo_{p.stem}_s{seed}"))
        r["save"][0].save(out / f"geo_{p.stem}_s{seed}.png")
        print(p.stem, seed, f"{time.time()-t:.1f}s", flush=True)
