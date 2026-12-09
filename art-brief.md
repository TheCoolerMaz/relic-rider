# Art pass: the sleeping machine (proposal, 2026-12-08)

Scope: the nine pillar kinds (plus the arch's lintel), flak turrets and barrels, balloons, and the
core set (core, shield, gyroscope rings, beam, home beacon). The board, the rider (`art/surfer`), rings,
gates, ground, tracers and shadow stay as they are.

## Shared rules (every model)

**Distances, in pixels.** The view is 70 deg tall (up to 82 at speed). At 1080p one pixel covers
d x 0.0013: 1.3 m at 1 km, 0.39 m at 300 m, 0.065 m at 50 m. So a feature must be at least 5 m to
change the silhouette at 1 km, at least 1.2 m to read as a shape at 300 m, and at least 0.25 m to
show under 50 m. Nothing smaller than 0.25 m gets modelled. Each piece has three LODs:

| LOD | Drawn | Keeps |
|-----|-------|-------|
| 0 | under ~150 m | everything: seams cut 0.3-0.6 m deep, inset panels, chips, socket rims |
| 1 | 150-700 m | the blocks, collars and caps with their chamfers (>= 1.2 m); seams become a vertex mask, no cuts |
| 2 | past 700 m | the silhouette: the stack as chamfered prisms, its necks and cap |

**Hitbox.** Every piece is modelled inside its box. Collars, feet and capstones touch the box faces,
so the outline fills the box. The shaft between collars sits in from the faces by at most 1.5 m, or
8% of the half width when that is smaller. A crash then always lands within 1.5 m of stone you can
see. Corner chamfers are at most 1 m (0.4 m on needles and grove rods). **Nothing sticks out (0 m).**
I don't plan to use the 0.5 m allowance. If a piece ends up needing it I'll name the piece and the spot.

**Fitting a piece to its box (no visible stretch).**
- Across (X/Z): each kind has 2-3 reference widths (spires 10, 18 and 30 m, for example). The
  nearest one is scaled uniformly by 0.85-1.2. The rest is taken up nine-slice style: the corners,
  chamfers and collar ends keep their size, and only the flat middle of each face widens. Mesa and
  stepped-tower walls repeat a bay module along the face instead of widening.
- Along the shaft: whole sections are stacked, and the remainder is spread over the shaft sections
  only (at most +/-12%). Feet, collars and caps never stretch.
- Leaning spires and arch legs use the same stack in their own tilted box.

**Hand-made wear (in the Blender scripts, seeded per variant).** Each piece gets a weather side:
bevels are wider and chips deeper there, and narrower on the lee side. Each block in a course is
turned 0.3-1 deg out of true and then clamped back inside its envelope. No two collar variants share
a profile. Vertex jitter is low-frequency (2-5 m), so faces stay flat enough to shade cleanly. The
.blend files are kept, and a vertex you push by hand survives a re-export as long as you don't
re-run that piece's build step.

**What the shader gets.** The "rock" id stays. Every vertex carries three masks: *band* (collar
faces), *metal* (inset panels, sockets, cap rims) and *wear* (chipped edges, the weather side), plus
its height above the pillar's foot. That height replaces today's `v_hb`, which only works on a unit
box. Glyph bands, runes and the pulse then sit on the collars, patina streaks down from each
collar, and the metal highlight lands on the panels and sockets. This is a shader change for Relic,
Bronze and Eclipse, which have bands today; Day and Ember draw no bands, so only the geometry
changes there. **Decided (designer, 2026-12-08): bands go on the collars, drawn by the shader from the
band mask** (go given for the whole plan the same day).

**Seeds.** A pillar picks its pieces from a hash of (world seed, pillar index, slot), so every run
builds the same world.

**Pipeline.**
- `art/<model>/build.py` (headless: `blender -b -P art/pillars/build.py`) writes `<model>.blend` and
  exports libGDX's own G3DB (binary UBJSON) straight from Python, plus a .g3dj twin for reading. No
  fbx-conv.
- The game loads the kits with `G3dModelLoader` (pure Java: desktop and TeaVM both use it).
- At world build the pieces are copied into merged static meshes per ~600 m cell. LOD2 cells are
  built at load. LOD1 and LOD0 cells are built as you fly, a few per frame, and dropped behind you.
  Today every visible pillar is its own draw call; afterwards it is one per cell and LOD, so draw
  calls should go down.
- The budget on screen is about 250k triangles: ~15 pillars at LOD0 (~4.5k each), ~120 at LOD1
  (~900 each) and ~400 at LOD2 (~60 each). Frame time gets measured on the F3 HUD before and after,
  on desktop and in the web build.

## Pillars: the machine's frame

**Spire (8-33 m wide, 30-290 m tall, perch): the standard pylon.** It's the conductor column the
machine was strung on, and the most common piece. Its silhouette is a square shaft in plain
courses, with necks between collars every 25-45 m and a flat capstone. At 300 m you read the collars
(two or three stacked rings of different depth), the foot plinth with its chamfered step, and the
capstone's overhang line, cut back into the shaft below it. Under 50 m you see seams between
courses, blocks a little out of true, a recessed socket in the capstone (flat around it: turrets
stand there), and an inset panel on one face per section where a fitting has been torn off.
Kit: foot x3, shaft section x3 (one with the panel), collar x3, capstone x3. LOD0 ~350-600 per piece
(~4k for a 150 m spire), LOD1 ~80-150, LOD2 ~50 per pillar.

**Needle (5-10 m wide, 140-340 m tall, perch): the antenna mast.** It's thin and tall, so it reads
as a line at 1 km: its corners are chamfered hard enough to read as octagonal, and it has a
thickened head. At 300 m it shows collars spaced close (every ~15 m) like the joints of a mast. Under
50 m you see shallow flutes running up each face, a seam at every collar, and a flat cap with a ring
socket. Kit: foot x2, shaft x2, collar x3, head x2. LOD0 ~200-350 per piece, LOD1 ~50, LOD2 ~30 per
pillar.

**Stump (28-60 m wide, 12-42 m tall, perch): a bearing housing.** It's the squat drum a great axle
once turned in. Its silhouette is a low block with a heavy rim and corners worn round on the
weather side. At 300 m you read the rim, and on top a turntable seat: concentric rings cut in
(1-1.5 m deep) around a flat middle where a turret can sit. Under 50 m you see bay panels round the
sides, sheared bolt sockets and the seams of the rim stones. Kit: body x3, rim x3, top plate x2 (with
the bearing seat). LOD0 ~500-900 per piece, LOD1 ~150, LOD2 ~40 per pillar.

**Leaning spire (10-24 m wide, 70-220 m, tilted 8-20 deg): a pylon that slipped.** It uses the
spire's shaft and collars, with two pieces of its own. Its foot is a tilted plinth whose low edge
sinks into the ground. Its head is a sheared crown: the capstone is gone and the top course is
broken, the break kept within 2 m of the box top so the top still reads as full. It isn't a perch,
so the top doesn't have to be flat. Kit: the spire's shaft and collars, plus foot x2 and sheared
head x2. LOD as the spire.

**Grove (4-10 m wide, 40-170 m, in clusters): a conductor array.** These are the rods of a
capacitor bank, standing in a field. Each rod is octagonal-cornered, with a ribbed band of three
rings near the top and a flat emitter cap. A cluster reads as a comb at 1 km, the ribs read at 300 m,
and the seams and a socket at the foot read close in. Kit: foot x2, rod x2, rib band x3, cap x2.
LOD0 ~200-300 per piece, LOD1 ~50, LOD2 ~30 per rod.

**Arch, legs and lintel (gap 30-70 m, legs 12-24 m wide): a gate of the machine.** The legs are
buttresses with a vertical slot down their inner faces, the track something used to run on. The
lintel is a beam made of end blocks, mid sections and a keystone block at the centre, with a
channel along its underside that lines up with the slots. At 1 km you read the opening and the
keystone step; at 300 m the slots, the capitals where the lintel rests and the keystone; under
50 m the seams, the worn channel and the chips. Kit: leg foot x2, leg section x3, capital x2, lintel
end x2, lintel section x3, keystone x2. LOD0 ~400-700 per piece, LOD1 ~120, LOD2 ~60 per arch.

**Stepped tower (48-96 m base, 3-5 tiers, top tier perch or obelisk): a housing for something
large.** It's a ziggurat of machine casings. Each tier carries a cornice band at its top edge, set
inside its box: the tier's walls sit in from the cornice, not the cornice out from the walls. The
tiers step back, and the obelisk on some is a small needle. At 300 m you read the cornices and big
recessed door panels, one per face per tier. Under 50 m you see the wall-block coursing, the panel
frames and the worn corners. Kit: wall bay x3 (one with a door panel), corner x2, cornice x3,
obelisk (the needle's pieces, smaller). LOD0 ~300-500 per bay (a tier is 8-16 bays), LOD1 ~100,
LOD2 ~30 per tier.

**Mesa (60-220 m wide, 35-110 m tall, perch unless crowned): a foundation slab.** It's the platform
of a structure long gone, half-buried, with the land climbing its lower courses. Its silhouette is
a flat table with buttressed walls; the buttresses fill the box, the walls between them sit 1.5 m
in. At 300 m you read the buttresses and the huge courses. Under 50 m the deck shows a worn grid of
trench seams and sockets cut in 0.5-1 m, with a flat ring around each socket, and the low courses
go rough and patinated. The crowned ones carry a spire's pieces on top. Kit: wall bay x3, buttress
x2, corner x2, deck tile x3 (repeated across the top), parapet x2. LOD0 ~300-500 per bay or tile,
LOD1 ~80, LOD2 ~40 per mesa.

**Monolith (28-52 by 12-24 m, 300-500 m tall): the master pylon.** It's the one you steer by from
5 km away. A slab with one tall vertical channel cut 1.5 m deep down each broad face reads at 1 km
as a dark line on the light face. A crown block sits on top, its top edge chamfered (not a perch).
There are only two or three collars, very deep and far apart. At 300 m you read the channel's
stepped edges and the collars; under 50 m the seams, a column of inset panels in the channel and the
weathering. Kit: foot x2, shaft section x3, collar x2, crown x2. LOD0 ~400-700 per piece, LOD1 ~150,
LOD2 ~60 per pillar.

## Defences, buoys and the core

**Flak turret and barrel (6 m hit radius, on perch tops): the machine's own guns, still running.**
Unlike the stone, they are bronze-dark metal (material "metal", lit by the plain path, with the
look's metal highlight). The silhouette is a squat round drum fixed into the capstone socket, with
a faceted head that turns to face its aim and a single heavy barrel with a muzzle cowl that pitches
in it. It stays as wide and tall as today's 7 m base and dome, so the 6 m hitbox still looks right.
At 300 m you read the head facets and the barrel. Under 50 m you see the drum's ribs, a vision slit,
and vent rings on the barrel. The warn and burst glow moves from the whole model onto the slit and
vents (a glow part, like the hunter's). When a turret dies its head darkens and the barrel slumps.
Parts: base, head, barrel, glow. ~1,200 triangles at LOD0 and ~300 at LOD1; there are 30 at most, so
it costs nothing.

**Balloons (6 m spheres floating on the spawn run): the machine's drift-lanterns.** They are survey
buoys still hanging where they were left. Each is a lantern-shaped float of curved shell plates
around a glowing seed, closed with a ring at each pole, turning slowly. The outline fills the 6 m
sphere, because a hit has to look fair here too. The shell keeps today's red, and the seed glows
in it, so a balloon reads as a target from 800 m (the gun's reach). It pops as now. ~700 triangles
at LOD0 and ~150 at LOD1.

**Core, shield, gyroscope, beam and beacon: the machine's heart.**

Shield, toon (designer, 2026-12-08: "the same toon shader and gradient mentality as the balloon, a greenish
hue to the outside of the hexagons like emerald", then "more gradient, too sharp a hue"): each cell is
eight rings out from its middle (`SHIELD_FRACS`) with an RGBA tint each (`shield_tint_at`): pale mint and
nearly clear (alpha 0.08) in the middle, eased to emerald (0.2, 0.85, 0.5, 0.75) over 0.1-0.85 of the way
out, then eased on into a darker emerald (0.08, 0.42, 0.24, 0.95) at the edge, its toon line, over 0.8-1:
one colour at every point, no hard step (the first version's crisp band had its own vertices). WorldShader multiplies opacity by the tint's alpha (toon kinds); the game
draws it white, an emerald glow (`SHIELD_GLOW`) so it reads at night, opacity 0.62 +- 0.08. Tested in
`PropsTest.shieldCellsAreClearInTheMiddleAndEmeraldAtTheEdge`. 12480 triangles (was 636).
Gyro (designer's edit, `art/backup/showcase_your_save_2040.blend`): inner lip's inner edges and the outer
rim's outer edges chamfered 0.16, a groove 0.23 deep round the rim's outer face (`revolve`); the second
ring at 0.511 (was 0.8, as big as the first) in the game and the showcase.
- *Core* (4.5 m): a faceted heart crystal, held by four bronze clamps (cut in, not sticking out).
- *Gyroscope rings* (8.4 m, two, turning): the plain tori become flat bronze bands, segmented and
  notched with glyph slots that glow the accent colour.
- *Shield* (12 m): a geodesic shell of hex cells instead of a smooth sphere. The cell edges glow,
  the faces are faint, and rounds that strike it spark on a cell.
- *Beam* (4-9 m wide, 400 m tall): two nested hexagonal columns, a narrow bright core and a wide
  faint sleeve, fading out at the top by vertex alpha. Its width is unchanged.
- *Home beacon* (22 m pass radius): a stone-and-bronze ring the size of today's, built like a
  collar from the pillars, with the gyroscope pair turning inside it. Its opening stays clear for
  the whole pass circle.

About 3k triangles for the whole set.

## Tests (step 5)

- Every stacked pillar's vertices lie inside its hitbox, and nothing more than 1.5 m (or 8% of the
  half width) in from a face over more than 15% of its height.
- Perch tops are flat within 0.05 m across the turret's 7 m footprint.
- The same seed builds the same pieces, vertex for vertex.
- Each piece and LOD stays within its triangle budget.
- No feature in LOD1 is smaller than 1.2 m, and none in LOD2 smaller than 5 m (measured as edge
  length).

## Order

1. Your go on this proposal, and the bands decision.
2. Loader spike: one test mesh, exported as G3DB, loaded and drawn through WorldShader "rock" on
   desktop and in the TeaVM build. If the web build can't load it, stop and report.
3. The spire kit: a Blender turnaround, then captures in all five looks (`capture_looks.sh`) and a
   close `-Pshot` pass.
4. The other kinds, then turrets, balloons and the core set, each with captures. Day captures before
   and after, and frame times before and after.

## As built: the spire kit (2026-12-08, step 3)

What changed from the plan above, and why:
- **No uniform scale.** Pieces come in three width classes (R 4, 7, 11 m half width). A pillar takes
  the largest that fits, turns every piece by one quarter turn, and widens each piece to its box by
  zones: the middle (panels) keeps its size, a stretch zone widens, and the corner zone (chamfers,
  piers) shifts out unchanged. Detail keeps its size in metres. `Kit.remap`.
- **Shafts** are whole 6, 9 or 12 m sections stretched by one factor, at most 12% (`KitTest`).
- **LODs:** LOD 0 (full detail, under 150 m) and LOD 1 (150-700 m: the same blocks without the
  small cuts, a run of shaft sections merged into one prism) come from Blender. LOD 2 (past 700 m)
  is the box with the kit's corner chamfers, 22 triangles, built in Java (`Kit.box`).
- **Every piece is closed at both ends.** Sections turn up to 1 degree against each other, and open
  ends showed the sky through the slivers.
- **Drawing:** `KitScenery` merges pillars into static meshes per 800 m cell and LOD. A pillar
  within 150 m draws on its own at LOD 0, and its cell skips its index range. Building happens on
  the fly within 3 ms a frame.
- **Shader:** a fourth `WorldShader` kind (`kitFlag`: material "rock" on a mesh with `a_mask`).
  Stone comes per pillar by the box pillars' own rule (`Kit.stonePick`, so pillars keep their
  colours). Wear lightens and metal darkens; bands come from the collars' band faces; patina from
  the metres to the collar above; the metal shines. Moss fades on ledges past 80-250 m and stays on
  tops.
- **Silhouette:** nothing sticks out (0 m). The shafts stand in by at most min(1.5 m, 8% of the half
  width), and the outline fills the box over at least 85% of every spire's height (`KitTest`).

**Fixed on the way:** rings with no field folded back round a sharp corner (their sides ran to the
  corner, past the chamfer), so collars, feet and caps were not watertight and had no real
  chamfers. Fixed in `kitlib.ring_points`.

Triangles per piece (all classes alike within ~10%):

| Piece | LOD 0 | LOD 1 |
|-------|------:|------:|
| Foot | 180-212 | 148 |
| Shaft section (6/9/12 m) | 288-588 | 92 (a whole run) |
| Collar | 348-476 | 156 |
| Capstone | 132-252 | 100 |

Per pillar: a mean of 4,700 at LOD 0 (worst 15,300, the 290 m spires), 795 at LOD 1, 22 at LOD 2.
The kit is 1.8 MB (`assets/models/spire.g3db`).

Measured (same flight both ways, `-Pkit=false` for the boxes; web is the release build in headless
Chromium):

| | Boxes | Spire kit |
|---|---|---|
| Desktop frame (no vsync) | 0.71-0.72 ms | 0.72 ms |
| Desktop draw calls / triangles | 670 / 253k | 452 / 261k |
| Web CPU in render | 8.35-8.41 ms | 7.12-7.53 ms |
| Web frames over 20 ms | 0-0.08% | 0% |
| Kit build at load | | 28 ms desktop, 60 ms web |
| Full-detail build of a tall spire | | 4-9 ms web (one a frame at most) |

A wear pass (chunks knocked off by boolean, shader cracks and grime) was tried on 2026-12-08 and
taken back at the designer's call ("didn't like it"). Kept from it: the full-detail pillar is built
a few pieces a frame within the 3 ms budget, so no frame waits on a whole tall spire.

## As built: every kind, turrets, balloons and the core set (2026-12-08, steps 4-5)

The designer asked for the rest after the spire ("finish the rest of the models"), in the spire's
clean style (no wear). Pipeline: `art/pillars/column.py` holds the shared pieces, the zone rules
and straight box cuts (an exact boolean on axis-aligned boxes, which stay boxes under the zone
widening); `art/pillars/kinds.py` holds one config per kit; `build.py` and `export.py` build and
export them all (or the kits named). The props are `art/props/build.py` -> `props.blend` and one
`assets/models/<prop>.g3db` each.

Which kit draws which box (`KitSet`): leaning spires and the spire on a mesa use the spire kit, a
stepped tower's obelisk the needle kit. A lintel is stacked along its length (end blocks, sections,
a keystone collar halfway: `KitSet.frame` turns its box); an arch leg stops 0.5 m inside its
lintel. A structure (arch, tower, mesa and its spire, grove) is one stone (`KitSet.stoneIndex`).

| Kit | Classes (R) | What it adds | Pillars (seed 7) | LOD 0 mean / worst | LOD 1 mean / worst |
|-----|-------------|--------------|-----:|------:|------:|
| spire (and leaning, mesa crowns) | 4 7 11 | | 1597 | 4,516 / 14,456 | 725 / 2,236 |
| needle (and obelisks) | 1.5 2.5 3.5 | 8-16 m sections, a collar every 20-28 m, plain far | 386 | 8,634 / 15,576 | 869 / 1,540 |
| stump | 14 20 | low drum, 1.5 m unit, a bay up each face, socket seat | 313 | 4,308 / 12,092 | 356 / 356 |
| grove | 2 3 4 | octagonal fluted rods, no collars, a banded or pointed head | 343 | 3,538 / 5,940 | 148 / 148 |
| leg (arch) | 6 9 | a metal track up the faces toward the span | 78 | 3,913 / 7,204 | 659 / 1,380 |
| lintel | 4 6 | a metal groove along both faces, a keystone | 39 | 4,264 / 5,908 | 572 / 572 |
| tier | 5 10 18 30 | no collars, a cornice; the top tier a perch | 83 | 1,341 / 2,152 | 292 / 292 |
| mesa | 25 45 70 | three tall bays a face at both LODs (seen at LOD 1 from 150 m), no gouges | 31 | 5,469 / 11,604 | 760 / 1,708 |
| monolith | 6 9 | 9-18 m sections, a metal channel up both broad faces | 12 | 11,763 / 15,004 | 808 / 1,116 |

`KitTest` holds every one of them to the hitbox, the outline (85% of the height), flat perch tops
at every LOD, the 12% stretch and the budgets (per piece 900 / 400, per pillar 16,000 / 3,000).
Budget trips on the way: monoliths and needles were cut into fewer, taller sections, needle and
grove LOD 1 lost the field recess (`lod1_field`), mesas their corner gouges (`gouges`).

Props, redrawn after the designer picked seed 3 of a ComfyUI refine of each render (2026-12-08,
`shots/art/comfy/`): its shapes. Then its surfaces ("use the textures from the generated image", after plain crack strips
looked too plain): FLUX.2 flattened each seed-3 image into a swatch (`shots/art/comfy/tex/`: stone 1,
panels 1, ring 2 picked), `art/props/tile.py` makes them seamless (minimum-error cuts, no ghosted
lines) and grey detail maps at 0.5 = no change (`assets/models/stone|panels|ring.png`, 512 px RGB: a
one-channel PNG loads alpha-only and draws black). Then ("it still missing the details, have you run
the 3d pipeline"): the sketch pipeline's `to3d.py` (Pixal3D + TRELLIS.2, `--shade --paint` the seed-3
image) made textured high-poly turret and balloon models (`shots/art/comfy/bake/*.glb`); `art/props/bake.py`
fits each onto the prop (rotation grid + ICP with scale: turret 2.9%, balloon 1.3% of its size, two-way
mean gap) and Cycles bakes its paint onto the main part's own UV layout (`build.py` "atlas": smart UV
project) as `turret_detail.png` / `balloon_detail.png` (1024, contrast 1.6). Rerun it after changing
either shape. The core's run produced no model (out of VRAM, then nothing): the gyro keeps the tiled
`ring.png` on polar UVs (6 tiles round). `WorldShader` multiplies a textured plain material's colour, and its glow, by 2 x the map, so
every look keeps its colours.

The balloon, toon (designer, 2026-12-08: "make the gem yellow reflective, a toon shader but lines a
darker version of the colours not black, brighter red for the paper, more old copper for the steel,
flat, no normal map or reflection"): `BALLOON` 1.0/0.2/0.13; straps, crown and neck `copper`
0.5/0.27/0.15, portholes and grille `copperDark`; `WorldShader` kinds TOON (sun in three flat bands, one
ambient, no rim or highlight, the detail map floored at `TOON_LINE` 0.42 of the colour) and GEM (toon
plus the sky mirrored in its facets, bright where they face the sky, and a facet glint); the gem is
yellow with 8 sides in four facet rings. Outlines: an inverted hull per part (`build.py outline`),
unlit at 0.4 x the part's colour (the envelope's follows `BALLOON`). `PropsTest` holds the lines'
colours and which materials are toon.

Then (designer, 2026-12-08): their own showcase edits to the gem (twice as long, 0.77 as wide, its top at
the neck; `art/backup/`), carried into `build.py`, so its tip hangs 1.29 below the centre and a balloon is
hit within `targetHitRadius` x `Dogfight.BALLOON_REACH` 1.31 (they chose a bigger hit area over a smaller
balloon; turrets keep 6 m). "More papery texture and dark gradient for bottom and top": `bake.py paper`
bakes fibre grain, mottling and faint creases into the balloon map's R, and a shade into its G (full round
the middle, 0.38 at the crown and the neck); the toon shader multiplies G in after the line floor.
Their strap edit (bevelled outer edges, a recessed panel; `art/backup/showcase_your_save_1927_bevel.blend`)
is `build.py strap_segment` on every segment of all six straps, the recess floor in `copperDark` so it
reads under flat toon light. Then "a dark rusty gradient from parts touching the balloon outwards" and
"an orange gradient in every flat plane of the gem, like light reflecting differently in every part":
a per-corner `tint` (exported COLOR, multiplied in by the toon kinds only): `rust` darkens the copper to
dark rust (x 0.5/0.37/0.27) at the envelope, clean 0.05 out; `facets` runs each gem facet from yellow to
orange in its own direction and strength. `PropsTest` holds both.
Then they moved the portholes and grilles by hand (five portholes, one smaller, two grilles;
`art/backup/showcase_your_save_1946_decor.blend`) and asked for "a silverish metal colour with some dark
oxidation": the pieces are now their own mesh, `art/props/balloon_decor.blend` (mesh `balloon_decor`,
model space; move them there), drawn in `silver` (0.6, 0.62, 0.65, toon). "Still too shiny: add a noise
dirt on top and a gradient like the copper's": `oxidise` tarnishes each piece (x 0.3/0.33/0.33) darkest
where it sits on the paper, fading over the piece's whole height to clean metal at its outermost faces,
some faces more; `dirt_map` writes `silver_detail.png` (atlas UVs, R = dirt: grime patches from 3D fractal
noise and fine specks, the toon detail map) so the dirt runs across the seams.
"Bevel on the rings, the holes the same texture as the balloon": `porthole_split` bevels each porthole's
two top rims (a fifth of its ring's width, two segments) and moves its recessed disc into a `balloon`
part (no outline) whose UVs are the envelope's under it (`paper_uvs`), so the hole shows the paper map.
"A little darker grey, and align the rings where the rings are on the balloon texture": silver (0.48, 0.5,
0.53); each porthole moved (rotated about the balloon's centre, in `balloon_decor.blend`; the designer's
placement before it: `art/backup/balloon_decor_1946.blend`) onto the centre of a painted porthole in
`balloon_detail.png`, fitted from the painted rim: (az, el) B (33.6, -12.8), D (153.7, -13.7), C (94.0,
11.6), F (-89.4, 13.7), and the one at (-60, -14), which had none, to A (30.4, 39.4) at 0.62 like the
designer's small one. E (148.9, 14.2) and G (60.6, -33.2) are painted only. **Rebaking the balloon refits
the GLB (its fit samples the decor too) and can move the painted portholes off the rings**: check the
fit stays yaw 330 / pitch -20, or realign. The showcase raises every tint to 2.2 so Blender's sRGB view darkens it by the game's ratio. Mipmapped, repeating (`prop` loader) (`PropsTest` keeps each inside the plain shape it replaces, so hits still land on what is
drawn, and keeps the material order the game recolours):

| Prop | Triangles | Notes |
|------|------:|-------|
| turret | 1,180 | two-step octagonal plinth inside the old 7 x 7 m base, a dome laid in courses, iron fins with bolt plates, rivets, a brass lens; the vent strip and eight square windows are `turretGlow` (a dim ember at rest, full on the flak warning) |
| barrel | 604 | 6 m, dark breech and band, ribbed brass muzzle; the bore glows with the warning |
| balloon | 1,340 | 12-gore envelope in 8 rows of panels (the game's red), flat bronze straps, portholes and a vent grille, a big amber crystal hanging under it |
| core | 136 | an uneven 80-facet gem (the game's accent) with two dark clamps |
| gyro | 1,404 | the core's and beacon's rings: a wide band between an inner lip and an outer rim, plates on both faces, tabs, and a bar across (the gem hangs on it) |
| shield | 636 | 162 hexagon and pentagon cells with gaps, translucent |
| beam | 20 | a hexagonal column |

`-Pkit=false` brings back the boxes and the plain shapes together.

Measured (same flights, `-Pkit=false` for the boxes):

| | Boxes | All kits |
|---|---|---|
| Desktop frame, spawn | 0.71 ms, 677 calls, 253k tris | 0.71 ms, 161 calls, 284k tris |
| Desktop frame, by a mesa | 0.75 ms, 643 calls | 0.98 ms, 157 calls |
| Web CPU in render (headless Chromium) | 3.64 ms | 2.08 ms |
| Web frames over 20 ms | 0% | 0% |
| Kit build at load | | 41-59 ms desktop, 138-146 ms web |

Download: the nine kits are 12.8 MB raw, 1.8 MB gzipped. The files carry flat normals that
`Kit` never reads (it recomputes them) and a spare mask channel: dropping both would cut ~40%.

