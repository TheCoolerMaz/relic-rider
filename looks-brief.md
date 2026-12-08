# Looks brief: darker themes for the jam theme "ancient technology"

Three specs for further `Theme`s next to Day and Ember. Each says "ancient technology" through the
scenery the game already has, recoloured and lit: no new geometry (rings and gates later took a
shape per look, below), and every pillar is still drawn exactly at its hitbox, every gate inside it. Gate state colours (next green, start yellow, ahead white, done
grey) stay as they are in every look: they are gameplay.

Status 2026-12-07: all three built (`Theme.RELIC`, `BRONZE`, `ECLIPSE`). Changed from the spec after
captures:
- **Relic.** Bands every 20 m, 1.4 m thick, runes 0.35, and traces sparser. At 9 m with runes 0.5,
  the pillars read as office towers at night.
- **Bronze.** Bands every 14 m, 1.2 m thick, darker stones, verdigris (0.18, 0.55, 0.45) streaking
  6 m. Sun strength 0.95 and rock highlight 0.3: on a box's flat face the highlight lights the
  whole face at once, and at 1.2 the faces blew out.
- **Eclipse.** Seams every 18 m, 0.6 m thick. Water glint 0.25 instead of 1.5: an eclipsed sun
  shouldn't glint.
- **All three.** Beyond ~220-600 m, the bands blend to their average glow, or the thin lines break
  into dots that read as lit windows.
- **Left out.** Rivets on Bronze's bands: they're under a pixel at flying distance and would
  shimmer.

## Ring shapes and pass juice (2026-12-07)

Each look gives its rings and race gates a shape (`Theme.ringSides`, built by `RingShape` and
`Meshes.ring`, tested in `RingShapeTest`):

| Look | Shape | Bar | Moves |
|---|---|---|---|
| Day | circle (the old torus, unchanged) | round | still |
| Ember | hexagon, point up: a basalt column | 6 facets | glow smoulders (flicker 0.45) |
| Relic | square, flat at the bottom: the obelisks' section | square | glow pulses every 3 s, like the glyph bands |
| Bronze | hexagon, flat top: a hex nut | square | ticks round one side every 1.5 s, overshooting as it lands |
| Eclipse | circle: the eclipse itself | 8 facets, cut gold | glow breathes every 6 s |

- Passes count in a circle, the same in every look (the sim never reads the look): a scenery ring's
  boost within `RING_INNER` 9 m of its centre in its plane, a gate within `raceGateRadius` 15 m. So
  each shape is drawn inside that circle: a scenery opening's corners sit on the 9 m circle (square
  apothem 6.4 m, hexagon 7.8, circle 9), a whole gate inside 15 m (opening apothem: square 9.1,
  hexagon 11.5, circle 13.5). Flying through any part of what you see counts; through a polygon's
  bar just past a flat side counts too.
- A scenery ring lights up (half its pass flash) while the board's line is set to go through it
  within 0.4 s. Flying through a ring or gate, on top of the ring boost's FOV kick, halo and whoosh:
  it flashes in `ringSpark` (gates: their green, the start gate yellow) and pops 18 % bigger for
  0.6 s, its outline in light launches ahead of the board (1.25x its velocity) and widens, so the
  chase camera, which is passing the ring itself just then, sees the shape fly off in front, and a
  polygon's corners throw sparks. No shake or hit-stop (`scripts/feel-plan.json`).

The story they share: the pillars are the pylons of a machine older than anyone remembers, the
rings are its relays, and the board rides the field it still gives off.

## Relic: a buried machine waking at night

- **Mood.** Moonlit teal night. A huge pale moon low ahead of the spawn heading, stars, thin blue
  mist. Calm, cold, then the glyphs pulse.
- **Where the ancient tech shows.**
  - Pillars are dark weathered obelisks. Glyph bands glow cyan and pulse slowly, with blocky runes
    inside each band.
  - Faint circuit traces run across the ground and brighten near the pillars, as if power runs to
    them.
  - Rings are stone hoops with a cyan glow.
- **Sky.** Zenith (0.01, 0.02, 0.04), horizon (0.06, 0.12, 0.15), haze (0.03, 0.05, 0.06), no hot
  band. Moon disc (0.85, 0.92, 0.95) about 3x the sun's size (discFrom 0.9975, discTo 0.9985),
  with a soft halo: glowWide 0.12 at pow 6. Stars: sparse points, more of them near the zenith.
- **Light.**
  - Moon from about 25 degrees up, moonlight (0.55, 0.70, 0.85) at strength 0.6.
  - Ambient: up (0.10, 0.16, 0.20), down (0.04, 0.06, 0.06).
  - Rim: (0.3, 0.9, 0.85) at 0.30. rimSun 0.4.
- **Ground.**
  - Ground colours: grass (0.07, 0.10, 0.09), grass2 (0.10, 0.13, 0.11), woods (0.03, 0.05, 0.05),
    dry (0.14, 0.15, 0.14).
  - Water is a dark mirror for the moon: waterDeep (0.01, 0.03, 0.04), shore (0.12, 0.14, 0.13).
  - Circuit traces (0.2, 0.9, 0.85): 0.35 glow in general, 1.0 within 25 m of a pillar base.
- **Pillars.**
  - Stone palette: (0.16, 0.18, 0.18), (0.13, 0.15, 0.16), (0.20, 0.20, 0.18), (0.11, 0.13, 0.13).
  - Moss becomes lichen (0.10, 0.16, 0.13).
  - Glyph bands: colour (0.25, 1.0, 0.92), every 9 m of height, 0.9 m thick, pulsing between 0.5
    and 1.0 over 3 s.
- **Rings.** Diffuse (0.14, 0.17, 0.17), emissive (0.15, 0.75, 0.70).
- **Clouds:** lo (0.05, 0.07, 0.09), hi (0.30, 0.38, 0.45).
- **Trails** (cyan, additive): trail (0.3, 1.0, 0.9), streak (0.6, 0.9, 1.0).
- **Dust and screen:** dust (0.10, 0.12, 0.12), veil (0.10, 0.14, 0.16), flash (0.8, 1.0, 1.0),
  vignette (0, 0.02, 0.03) at 0.65.
- **Board:** deck (0.75, 0.80, 0.80), accent (0.25, 0.95, 0.88), suit (0.08, 0.10, 0.12). A light
  deck is the brightest thing in a night scene.
- **Grade:** saturation 1.0, curve 0.3, shadow tint (-0.01, 0.01, 0.02). fogScale 0.9.
- **HUD:** text (0.90, 0.97, 0.97), muted (0.58, 0.70, 0.72), accent (0.35, 0.95, 0.88), panel
  (0.03, 0.06, 0.07), row (0.06, 0.16, 0.17), corner 0.3. Contrast: text 17.5:1, muted 8.6:1,
  accent 14:1 on the panel and 11:1 on the selected row.
- **Risk.** The darkest of the three. The glowing glyphs are what make pillars visible at
  distance, so check that a pillar 300 m away still reads against the night ground.

## Bronze: a clockwork forge under amber smog

- **Mood.** Dusk under industrial haze. The sun is a dim copper disc you can look at. Warm, heavy,
  metallic.
- **Where the ancient tech shows.**
  - Pillars are bronze pylons. Riveted plate bands catch the light, and green verdigris streaks run
    down from each band.
  - The ground is a slag plain with copper veins.
  - The pools are black oil reflecting the sun.
  - Rings are polished brass that flashes when it faces the sun.
- **Sky.** Zenith (0.10, 0.07, 0.05), horizon (0.42, 0.28, 0.15), haze (0.22, 0.15, 0.09). Hot
  band (0.70, 0.42, 0.18) at 0.6. Sun disc (1.0, 0.75, 0.45) about 2x the size, glowWide 0.25 at
  pow 3: the haze swallows the edges.
- **Light.**
  - Sun about 15 degrees up, behind-left of the spawn heading, so you fly away from it toward lit
    pillar faces.
  - sunCol (1.0, 0.70, 0.40) at strength 1.2.
  - Ambient: up (0.30, 0.24, 0.18), down (0.16, 0.10, 0.06).
  - Rim: (0.9, 0.6, 0.3) at 0.2.
- **Ground.**
  - Ground colours: grass (0.16, 0.12, 0.09), grass2 (0.22, 0.16, 0.10), woods (0.08, 0.06, 0.05),
    dry (0.30, 0.20, 0.10).
  - Copper veins (0.85, 0.45, 0.20) at 0.4: Ember's crack pattern, not glowing, catching the sun
    instead.
  - Oil pools: waterDeep (0.01, 0.01, 0.01) reflecting the sky, shore (0.10, 0.07, 0.05).
- **Pillars.**
  - Bronze palette: (0.55, 0.36, 0.18), (0.48, 0.30, 0.15), (0.60, 0.42, 0.22), (0.42, 0.28, 0.16).
  - Moss becomes verdigris (0.20, 0.50, 0.42), streaking down from each band.
  - A metal highlight from the sun (sharp, about pow 40).
- **Rings.** Diffuse (0.95, 0.70, 0.30), no emissive, the same metal highlight.
- **Clouds:** lo (0.18, 0.12, 0.08), hi (0.55, 0.38, 0.22). Thicker: about 1.5x the clusters.
- **Trails** (blended, not glowing): trail (1.0, 0.85, 0.55) like steam with gold in it, streak
  (0.9, 0.8, 0.6).
- **Dust and screen:** dust (0.30, 0.22, 0.14), veil (0.35, 0.25, 0.15), flash (1.0, 0.9, 0.7),
  vignette (0.05, 0.02, 0) at 0.6.
- **Board:** deck (0.20, 0.14, 0.10), accent (0.95, 0.72, 0.35), suit (0.12, 0.10, 0.08).
- **Grade:** saturation 0.9, curve 0.4, shadow tint (0.01, 0, -0.01). fogScale 0.75 (it's smog).
- **HUD:** text (0.98, 0.94, 0.86), muted (0.72, 0.64, 0.52), accent (0.95, 0.72, 0.35), panel
  (0.08, 0.06, 0.04), row (0.20, 0.14, 0.07), corner 0.4. Contrast: text 16.8:1, muted 7.8:1,
  accent 10.6:1 on the panel and 8.4:1 on the selected row.
- **Risk.** It's one hue family, so the gates and turret markers must still pop: they're green,
  yellow and red on brown. fogScale 0.75 is the shortest view of any look; check turret spotting
  in dogfight.

## Eclipse: the dead star's observatory

- **Mood.** An eclipse that never ends. A black disc with a white-gold corona hangs ahead, the sky
  is violet-black, and the ground is pale bone sand. It's Ember inverted: light ground under a dark
  sky, which reads well for flying low.
- **Where the ancient tech shows.**
  - Pillars are black glass monoliths with gold glyph seams. They are the observatory's
    instruments.
  - The rings are gold and glow faintly, like they're still tracking the dead star.
  - The pools are dark glass, not water.
- **Sky.**
  - Zenith (0.02, 0.01, 0.04), horizon (0.16, 0.10, 0.20), haze (0.10, 0.08, 0.10).
  - Eclipse: a black disc (discFrom 0.9990) with a corona ring outside it, bright gold-white
    (1.0, 0.92, 0.70), falling off over about 4 degrees. A faint violet hot band (0.35, 0.18, 0.40)
    at 0.5.
  - Stars as in Relic, fewer.
- **Light.**
  - The eclipsed sun gives little: sunCol (1.0, 0.88, 0.70) at strength 0.35, from 20 degrees up.
  - Ambient: up (0.30, 0.26, 0.38), the violet sky; down (0.30, 0.27, 0.24), bounce off the pale
    sand.
  - Rim lit by the corona: rim (0.6, 0.5, 0.8) at 0.3, rimSun 1.4.
- **Ground.**
  - Sand: grass (0.62, 0.57, 0.50), grass2 (0.70, 0.64, 0.55), woods (0.48, 0.44, 0.40), dry
    (0.75, 0.70, 0.62).
  - Glass pools: waterDeep (0.02, 0.01, 0.03) reflecting the sky, shore (0.40, 0.36, 0.33).
  - No cracks.
- **Pillars.**
  - Black glass: (0.05, 0.04, 0.06), (0.07, 0.06, 0.08), (0.04, 0.04, 0.05), (0.09, 0.07, 0.10).
  - No moss.
  - Glyph seams in gold (1.0, 0.78, 0.35), thinner than Relic's (0.4 m), every 13 m, steady (no
    pulse).
  - A strong highlight from the corona on the glass.
- **Rings.** Diffuse (1.0, 0.80, 0.40), emissive (0.35, 0.25, 0.08).
- **Clouds:** lo (0.10, 0.07, 0.13), hi (0.45, 0.38, 0.50). Sparse: about 0.5x the clusters.
- **Trails** (additive): trail (1.0, 0.85, 0.5), streak (0.9, 0.85, 1.0).
- **Dust and screen:** dust (0.70, 0.64, 0.56), veil (0.12, 0.09, 0.15), flash (1.0, 0.95, 0.85),
  vignette (0.02, 0, 0.04) at 0.7.
- **Board:** deck (0.95, 0.92, 0.85), accent (1.0, 0.78, 0.35), suit (0.10, 0.08, 0.14).
- **Grade:** saturation 1.0, curve 0.45, shadow tint (0.01, -0.01, 0.03). fogScale 1.0.
- **HUD:** text (0.97, 0.95, 0.90), muted (0.66, 0.62, 0.70), accent (1.0, 0.82, 0.42), panel
  (0.04, 0.03, 0.06), row (0.14, 0.10, 0.18), corner 0.
- Contrast: text 17.9:1, muted 7.8:1, accent 13.9:1 on the panel and 11.6:1 on the selected row.
- **Risk.**
  - The black monoliths against the dark sky. Their glyph seams and rims must carry the
    silhouette at range.
  - The corona ring is a bright, steady edge, not a flash, but keep it off the screen centre at
    spawn, so the reticle never sits on it.

## New shader features they need

Everything else is numbers for fields `Theme` already has.

| Feature | Used by | What it is | Globe note |
|---|---|---|---|
| Glyph bands | Relic, Eclipse | rock shader: emissive band every N m of height (`hg`), blocky runes inside it from a cell hash of `v_pos`, optional pulse | height is already globe-correct (`hg`) |
| `u_time` uniform | Relic (pulse) | wrapped on the CPU (`time % period`), per the shader skill | none |
| Circuit traces | Relic | ground: Manhattan line segments and nodes from a cell hash, brighter near pillar bases, faded with distance like Ember's cracks | grid on the dominant axis of local up (triplanar), or the lines bend over the globe |
| Stars | Relic, Eclipse | sky: sparse points from a hash of the view direction, faded toward the horizon | none (direction only) |
| Eclipse disc and corona | Eclipse | sky: dark disc inside discFrom, bright ring just outside it | none |
| Metal highlight | Bronze, Eclipse | world shader: Blinn sun highlight per material (rings, bronze or glass pillars), strength and sharpness from the theme | none |
| Patina streaks | Bronze | rock: moss colour stretched down from each band (noise squashed along local up) | uses `hg` |
| Cloud count per theme | Bronze, Eclipse | `Clouds` takes a density factor | none |

## How to check each one when built

1. **Day unchanged.** Diff a Day capture against an earlier one; only the wind streaks may
   differ.
2. **Captures.** `-Plook=<name>` captures of free flight (globe and flat), race, dogfight,
   pursuers and the menu.
3. **Distance.** A pillar at 300 m and a turret at 1 km must still be visible in each look.
4. **Tests.** `LookTest` covers every theme's contrast and sun height automatically through
   `Theme.ALL`.
5. **Web.** The web build must compile the shaders, checked in Chrome with no console errors.
