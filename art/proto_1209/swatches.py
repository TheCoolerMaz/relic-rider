import sys, time
sys.path.insert(0, "/home/nick/Projects/sketch-pipeline/scripts")
import sketch as sk
from pathlib import Path
from PIL import Image
P = Path("/home/nick/Projects/sky-surf/shots/art/comfy/pillars"); out = P / "swatches"; out.mkdir(exist_ok=True)
FLAT = ("Flatten it into a square texture swatch: a perfectly flat, front-on, orthographic view filling the whole "
        "frame edge to edge, even shadowless lighting, no perspective, no object edges, no background, "
        "NO outlines, NO line art, seamless tileable, no text. ")
JOBS0 = {
 "worn_stone":   ("shaft9_worn_s2.png", "Image 1 is weathered stone. " + FLAT + "Show ONLY the bare weathered grey stone surface "
                  "from the image: its colour, grain, pitting and rain streaks. No cracks, no moss, no block seams."),
 "worn_cracks":  ("shaft9_worn_s2.png", "Image 1 is weathered cracked stone. " + FLAT + "Show ONLY the crack pattern from the image "
                  "as thin dark grey-black hairline cracks on a pure flat white background. No stone texture, no moss, no colour."),
 "worn_moss":    ("shaft9_worn_s2.png", "Image 1 is mossy stone. " + FLAT + "Show ONLY the moss and lichen patches from the image, "
                  "green and yellow-green, in scattered irregular clumps and streaks, on a pure flat white background. No stone, no cracks."),
 "broken_stone": ("shaft9_broken_s2.png", "Image 1 is chipped stone. " + FLAT + "Show ONLY the bare grey stone surface from the image "
                  "with its grain and a few lighter tan chipped spalls where the surface has flaked off. No long cracks, no rubble."),
 "broken_cracks":("shaft9_broken_s2.png", "Image 1 is broken stone. " + FLAT + "Show ONLY the fracture pattern from the image: "
                  "long jagged dark cracks and chipped-out holes as dark grey-black shapes on a pure flat white background. No stone texture, no colour."),
}
EDGE = "The texture must fill the entire image to all four borders: no tile, no slab, no frame, no border, no background visible. "
JOBS = {
 "moss": ("shaft9_worn_s2.png", "Image 1 shows moss growing on stone. " + FLAT + EDGE + "Show ONLY a dense flat carpet of the same short green moss and yellow-green lichen, seen straight on from close up, covering the whole image, fine fuzzy texture with small colour variation, no stone, no plants, no leaves, no stems."),
}
name = {}
for key, (src, prompt) in JOBS.items():
    if src not in name:
        name[src] = sk.upload(Image.open(P / src).convert("RGB"), "pillar_" + src)
    for seed in (3, 4, 5):
        t = time.time()
        r = sk.run(sk.g_flux2_edit(name[src], prompt, seed, f"pillars/sw_{key}_s{seed}"))
        r["save"][0].save(out / f"{key}_s{seed}.png")
        print(key, seed, f"{time.time()-t:.1f}s", flush=True)
