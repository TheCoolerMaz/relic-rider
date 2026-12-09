# Design prototypes, 2026-12-09 (not wired into the game)

Outputs live under `shots/art/comfy/` (gitignored); `art/showcase.blend` collection "New models (2026-12-09)"
holds one of each, textures packed.

- `render_pieces.py`, `pillar_refine.py`: spire kit renders -> FLUX.2 (sketch-pipeline) worn / broken, no line art.
- `swatches.py`: flatten the picked s2 images into stone / crack / moss swatches.
- `stamps.py`: cut swatches into a stamp library (`shots/art/comfy/pillars/stamps/lib.json`).
- `stamp_photo.py`: stamp-paint a stacked spire (worn, broken; no moss, designer's pick) in Blender:
  `blender -b art/pillars/pillars.blend -P stamp_photo.py -- <out dir>`.
- `render_needle.py`, `needle_refine.py`: needle kit -> copper, plates, big geometric holes (designer picked seed 1).
- `needle_holes.py`: the copper needle prototype (hexagon holes through a hollow shell, riveted frames and seams):
  `blender -b art/pillars/pillars.blend -P needle_holes.py -- <out dir>`.
- `showcase_add.py`, `fix_add.py`: append the above and the skinned surfer into `art/showcase.blend`
  (back it up first; backup of the pre-addition file: `art/backup/showcase_before_additions_1209_1046.blend`).
The toon set was dropped by the designer.
- `toon_add.py`: toon copies (art/showcase.py's toon() + line(), colours raised to 2.2 so they show as the game draws them) in collection "New models, toon (balloon shader)"; `drop_toon.py` removes them, `replace_needle.py` swaps in a rebuilt needle.
- `copper.py`: the copper (colour network + the collar oxidation gradient), shared by `needle_holes.py` and
  `balloon_copper.py` (puts it on the showcase balloon's toon "copper": straps, crown, neck; before:
  `art/backup/showcase_balloon_copper_before.blend`). Oxidation per piece from object props z_lo / z_hi / ox_lo / ox_hi
  (set by `needle_holes.py`: a shaft end next to a collar): verdigris at the collar, dark oxide, fading straight into the copper over ~0.9 m (designer: no dark band, thinner).
- Collar oxidation dropped (designer); instead `needle_holes.py bake_edges` unwraps every copper piece and frame and
  bakes an edge map (1 at a sharp edge: faces > 25 deg, edges over 0.15 m; falling to 0 at EDGE_W 0.35 m, squared),
  which darkens the copper by EDGE_DARK 0.75 toward dark brown. Maps in `shots/.../needle/proto/edges/`, packed.
  Only texels within EDGE_W of each edge are measured (~30 s for the mast; brute force took over 20 min).
- In the game (2026-12-09): `blender -b art/showcase.blend -P art/proto_1209/export_game.py` writes
  `assets/models/proto/` (pillar.g3db: the worn stamped pillar, its painted images; needle.g3db: the toon copper
  needle, the copper baked to a texture per piece, outline shells), each stacked to game height (needle 148 m,
  pillar 78 m). They stood 300 m ahead of every free-flight start until they were taken out of the game
  (2026-12-09): the exported files were deleted and the game no longer loads `assets/models/proto/`.
