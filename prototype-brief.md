# Prototype: Relic Rider

Started: 2026-12-06. Timebox: half a day of building (3D flight model plus chase camera is
more than the usual hour), then the playtest, whatever state it is in.

## The question

Is flying a lift-generating surfboard with W thrust, mouse roll/pitch and A/D tail-swing fun
for two minutes over an empty world with no goal?

## Controls (as built)

| Input | Effect | Axis |
|---|---|---|
| W (hold) | Thrust along the nose | forward |
| Mouse X | Roll the board about its nose-to-tail line (rail up, rail down) | roll |
| Mouse Y | Tip the nose up or down | pitch |
| A / D | Carve: tip the board onto its rail; the gripping rail turns nose and path together (a slow board washes out into a tail skid) | edge + yaw |
| R | Reset to spawn, F5 reload tunables | |

Lift acts along the board's deck normal, so rolling tilts the lift and bends the flight path
like a banked turn; A/D swings the tail for sharp, skiddy "carves" that bleed speed.
One full mouse swipe (~720 px) is a barrel roll.

## Flight model (fixed 60 Hz step, `core/src/main/java/relicrider/FlightModel.java`)

Modelled on Do a Barrel Roll (enjarai, GPL-3.0, source in `reference/do-a-barrel-roll`,
gitignored): its thrust, banking and righting are ported, converted from per-tick blocks to
per-second metres (see `Tunables.java`).

- **Point and thrust (default since round 3):** no lift. The velocity's direction turns toward
  the nose at `headingFollow` (8/s), keeping its speed, so the board goes where it points:
  look up with W to climb, dive to gain speed. That grip fades with speed^2 below
  `followFullSpeed` (30 m/s), so a slow board drops until it has built speed, then pulls out.
  With grip, gravity's sideways pull on the path is cancelled (`sagCancel` 1, since round 6),
  so pointing level flies level; gravity only speeds you up in dives and slows you in climbs.
  Gravity 14 m/s^2, drag 0.1/s.
- **Vanilla elytra glide (round 2, one F5 away; verified line by line against the 1.21.10
  client bytecode):** `liftScale 1, follow3d false, gravity 32,
  headingFollow 2.1, dragH 0.2, dragV 0.4`. Pitch cancels gravity by cos^2, sinking becomes
  forward speed, nosing up spends speed to climb, horizontal velocity blends toward the heading.
- **Thrust (mod):** `thrustAccel * (1 - speed / maxThrust)` along the nose while W is held.
- **Banking (mod):** rolled, the nose turns toward the low rail at 1.5 x `bankingStrength` deg/s
  x sin(roll) and drops by the same rate x (1 - cos(roll)). Pull the mouse back while banked
  to turn without diving. Ours (round 19): banking fades while the board rolls fast, by
  1 / (1 + (roll rate / `bankRollFade`)^2), so a barrel roll keeps its height.
- **Righting (mod, off by default as in the mod):** rolls back to upright inside +-105 deg only.
- **Camera (since round 3):** locked to the board like the mod's: rolls fully with it
  (`camLevelPull 0`), sits behind and above in the board's own frame, barely lags (`camRate 25`).
  Since round 6 it looks along the nose, as the mod's looks along the look vector; aiming at a
  point ahead of the board had tilted the view ~11 deg down, so the board always looked nose-up.
- **Input (ours):** mouse roll/pitch momentum as tuned in round 1. Since round 9 mouse X also
  swings the nose toward the mouse (`mouseYawSens` 0.2 deg/px, same smoothing as roll): a flat
  turn about world up scaled by up.y, so it follows the screen upright or inverted and fades
  out at knife edge instead of pulling the nose up or down.
- **A/D carve (since round 20):** A/D tips the board onto its rail (`edgeMax` 45 deg at `edgeRate`
  150 deg/s, on top of the mouse roll, gone on release) and the rail turns nose and path together
  about the un-edged deck normal: no slip, no nose drop (banking ignores the edge). Rate
  `carveRate` 70 deg/s at 100 m/s x (100/speed)^`carveWiden` 0.38. Limited by the rail's grip,
  `carveGrip` 150 m/s^2 x (speed/100)^2: below ~85 m/s the carve washes out and the share it can't
  hold goes to the tail push below (the skid). Turn drag charges a clean carve `carveDrag` 0.3 of
  its turn. The view rolls with half the lean (`camEdgeFollow` 0.5) and the carving rail draws a
  vapour line. `carveRate` 0 gives the round-13 skid alone.
- **A/D tail push against the airflow (round 13 to 19; the carve's washout since round 20):**
  the push (`tailPush` 300 deg/s^2) is balanced by the airflow turning the nose back into line
  with the travel (`airAlign` 15 at 100 m/s, x (speed/100)^2, per sin(slip)), so the tail holds a
  slip angle instead of spinning; the slipped board's sideways slip decays into a turn of the
  path at `sideGrip` 3/s at 100 m/s (x speed/100). Pivot near the nose (`yawPivot` 0.8). Measured
  holding D: 200 m/s 4 deg slip, 25 deg/s turn; 100 m/s 13 deg, 41 deg/s; 50 m/s 38 deg, 68 deg/s;
  30 m/s 60 deg (slow boards can spin out). Release: under 1 deg slip in 0.2 s at 200 m/s, 0.5 s
  at 100. Mouse yaw and banking turns are coordinated (they turn the path with the nose), so only
  A/D slide. Camera leans toward the travel (`camTravelBlend` 0.6); HUD shows slip.
- **Turn drag (since round 15):** every turn of the path costs speed: speed x e^(-`turnDrag` x
  radians turned), counted from coordinated mouse-yaw and banking turns and from the path
  catching the nose (pitch, A/D slip); gravity's bending is not counted. `turnDrag` 0.25: a 90 deg
  turn sheds ~32%, a 30 deg pull-up at 200 m/s ~25 m/s. Measured at full thrust: held A/D slide
  settles at 182 m/s, held 45 deg bank holding height at 149 m/s (straight: 209).
- **Globe (since round 16):** `planetRadius` 5000 (0 = the flat plane, switchable live with F5).
  Spawn at the north pole; "up" is local (away from the centre) everywhere in the flight model;
  with `followCurve` the board and its path are turned with local up each step and moved along
  the surface, so level flight follows the curve (measured: a full lap in ~152 s at 209 m/s,
  altitude 79.97-80.02 m the whole way). Planet: a 6 x 128 x 128 cube-sphere (~60 m cells, within
  ~0.1 m of the true sphere); ~2800 pillars and ~350 rings spread over it, drawn within 4 km.
- Ground: landing faster than `crashSpeed` vertically resets, slower slides. Pillars reset.

## What yes looks like

Without being told, the tester banks into long turns, dives to gain speed and pulls up, uses
A/D for tight carves around pillars, and asks for another go or tries a trick (loop, barrel
roll, skimming the ground).

## What kill looks like

They only hold W and fly straight, fight the controls (keeps crashing, can't hold level
flight after the tuning round), or stop in under a minute.

## Faked or left out on purpose

Board is a flattened box, rider is a capsule, world is a big checkered plane with scattered
tall pillars and a few rings for speed and depth reference. One wind sound pitched by speed.
No menus, no score, no tricks system, no waves/terrain, no animation, no audio beyond wind.

(Since kept: the visual polish pass of 2026-12-07 replaced the greybox with a shaped board and
rider, meadows, lakes and stone spires (colour only: the ground is still flat and every pillar is
drawn at its hitbox), a sky, clouds, particles, trails and a proper HUD; see CLAUDE.md. A second,
darker visual type, Ember, is on the menu's Look row, with Relic, Bronze and Eclipse for the jam
theme "ancient technology"; Day stays the default.)

## Numbers under test

Live in `assets/tunables.json`, reloaded on F5, all shown on the F3 debug HUD.

| Name | Start | Source / range |
|---|---|---|
| liftScale | 0 | 1 = vanilla elytra lift |
| follow3d | true | false = vanilla horizontal heading blend |
| gravity | 14 | vanilla 32 (0.08 b/t^2) |
| headingFollow | 13.8 | vanilla 2.1 (10% per tick, horizontal only) |
| sagCancel | 1 | round 6; 0 = path sags below the nose |
| followFullSpeed (m/s) | 30 | ours; grip fades with speed^2 below it |
| glideLift / sinkToSpeed / climbCost / climbGain | 0.75 / 2 / 0.8 / 3.2 | vanilla; only act with liftScale > 0 |
| dragH / dragV | 0.1 / 0.1 | vanilla 0.2 / 0.4 (x0.99 / x0.98 per tick) |
| planetRadius / followCurve | 5000 / true | round 16; 0 = flat world; followCurve off = straight flight climbs away |
| turnDrag | 0.25 | round 15; 0 = turns cost no speed |
| maxThrust (m/s) | 240 | mod default 40, mod slider 2–200 (past it since round 7) |
| thrustAccel (m/s^2) | 160 | mod default 40, mod slider 40–400 |
| bankingStrength | 34.5 | mod default 20, slider 0–100 |
| bankRollFade (deg/s) | 90 | round 19; 0 = the mod's full banking during rolls |
| rightingStrength | 0 | mod default off; 50 when on, slider 0–100 |
| mouseRollSens / mousePitchSens (deg/px) | 0.8625 / 0.9 | round 1, x1.15 in round 7, x1.5 in round 8; pitch halved in round 10 |
| mouseYawSens (deg/px) | 0.2 | round 9; about a quarter of the roll |
| rudderRate (deg/s) / rudderSmoothing (s) | 186 / 0.4 | mod's rudder keys 108, x1.15 x1.5; 0 = instant |
| yawPivot | 0.8 | round 12; 0 = centre (mod), 1 = nose (original design) |
| tailPush (deg/s^2) / tailSpinDamping (1/s) | 300 / 2.5 | round 13 |
| airAlign / sideGrip | 15 / 3 | round 13; both quoted at 100 m/s, scale with speed^2 / speed |
| angularDamping | 6 | 2–12 |
| crashSpeed / spawnAltitude / spawnSpeed | 15 / 80 / 50 | |
| camDistance / camHeight / camRate / camLevelPull | 7 / 0.4 / 25 / 0 | round 2 had camRate 8, camLevelPull 1; round 14 lowered the camera |
| camTravelBlend | 0.6 | round 12; 0 = look along the nose |
| fovBase / fovSpeedGain / fovMaxExtra | 70 / 0.06 / 12 | round 17; was 0.35 / 30 (100 deg at speed warped the globe) |

Thrust is raised from the mod's default (still inside its slider) to give the speed asked for
in rounds 1, 6 and 7. Round 7 doubled thrustAccel and maxThrust, which doubles cruise exactly
(cruise = A·M / (A + drag·M)) and keeps the time to reach it: level with W now 209 m/s, ~200
within 4 s. Round 6 figures, before the doubling: level with W 104 m/s, path exactly on
the nose; held 20 deg climb 98 m/s at +34 m/s; 20 deg dive 110 m/s; coasting holds height until
slower than ~30 m/s, then sinks.

## Build order (steps 1–4 done 2026-12-06)

1. Boot straight into flight (launch flag, no menus), board spawned at altitude with forward speed.
2. Flight model + chase camera (behind and above the tail, follows yaw fully, roll partially).
3. Debug HUD + tunables reload. Play two minutes yourself; retune or kill here.
4. Pillars and rings for reference. Only add a goal (fly through rings) if the toy holds.
5. Hand to someone with one sentence of controls; fill in the notes below.

## Playtest notes

**Round 1 (2026-12-06, the designer):** mouse sensitivity too low, A/D felt inverted, could not
barrel roll; wants more control and more speed ("that's what makes this fun").
Retune: mouse 0.15/0.12 → 0.5/0.35 deg/px, D now turns the nose right, self-level works from
any roll angle and the camera no longer flips when inverted, thrust 15 → 30 and drag 0.008 →
0.005 (cruise ~40 → ~77 m/s), fin 3 → 6, tail rate 90 → 120, damping 4 → 6, spawn 30 → 50 m/s.

Follow-up the same day: rider pill 1/4 as tall (0.4 m), board 20% longer and 40% wider
(0.84 × 2.43 m, `boardLength` 2.4), pitch sensitivity tripled to 1.05 deg/px for easier control.

**Round 2 (2026-12-06, the designer):** too much lift, not enough thrust. Replaced the
lift/stall/drag/fin model with the Do a Barrel Roll port above.

**Round 3 (2026-12-06, the designer):** awkward; too close to the first prototype, not close
enough to the mod; suspects lift is in the way and that thrust plus looking up is more
intuitive. Made point-and-thrust the default (no lift, velocity follows the nose in 3D, slow
board drops), locked the camera to the board like the mod's. Vanilla glide kept as tunables.

**Round 4 (2026-12-06, the designer):** point-and-thrust "feels a lot better". A/D rotation too
slow and clunky, pure strafe not enough like flying; wants something between. Chose "slide that
curves" over "lean to turn". Replaced the fixed 108 deg/s tail swing with it.

**Round 5 (2026-12-06, the designer):** the slide felt weird: mouse roll fought A/D and the
board ended up vertically aligned (the slide worked along the board's tilted right side).
Asked how the mod does it: A/D are a smoothed rudder; turning is roll plus pull. Replaced the
slide with the mod's rudder.

**Round 6 (2026-12-06, the designer):** rudder "feels a lot better", but the board always feels
like it's tilting up and fighting for speed. Measured: the camera looked ~11 deg down (so the
board read nose-up), the path sagged 1.3 deg below the nose at cruise (up to 8 deg slow), and
thrust faded out at 73 m/s. Camera now looks along the nose, sag cancelled with grip,
maxThrust 80 -> 120.

**Round 7 (2026-12-06, the designer):** "this feels good"; asked for double top speed and +15%
handling. thrustAccel 80 -> 160 and maxThrust 120 -> 240 (cruise 104 -> 209 m/s); mouse roll/pitch
sensitivity, rudderRate, headingFollow and bankingStrength all x1.15. Wind audio now reaches
full volume at 180 m/s instead of 90.

**Round 8 (2026-12-06, the designer):** asked what "handling" changes and for a further +50% to
feel it. Handling = mouse roll and pitch sensitivity, rudderRate, headingFollow (how fast the
path catches the nose), bankingStrength (how hard a roll turns you). All x1.5.

**Round 9 (2026-12-06, the designer):** horizontal movement too hard; moving the mouse toward
where you want to go should take the nose there a bit too, like a little A/D. Added mouse-X
yaw mixed with the roll. (This turn also overwrote uncommitted tuning in tunables.json by
regenerating it; `scripts/sync_tunables.py` now adds/drops keys without touching values.)

**Round 10 (2026-12-06, the designer):** handling too easy, vertical movement too fast, unsure
which parameter. Cause: mousePitchSens had reached 1.815 deg/px (5x round 1, 2x roll); at 209 m/s
each degree of pitch is ~3.6 m/s of climb, so a 10 px twitch was ~65 m/s vertical. Halved to 0.9.

**Round 11 (2026-12-06, the designer):** wants A/D to feel like drifting rather than steering.
The path had been snapping to the nose (headingFollow 13.8/s); now it follows at 15% of that
while the rudder turns: holding D 1 s swings the nose >30 deg off the path with no speed lost,
and it grips back within ~2.5 s of release.

**Round 12 (2026-12-06, the designer):** the turn still came from the nose, "pulled along by a
string"; wants A/D to push the tail so the back slides and the turn comes softly out of the slide
(their original spec). Replaced the rudder with a tail push: spin with momentum, pivot near the
nose, loose path grip while spinning, camera leaning toward the direction of travel.

**Round 13 (2026-12-06, the designer):** round 12 "misses the vibe": at 100 m/s a tail push
should not spin the board out. Right: the model had no airflow pulling the nose back into line.
Added speed^2 airflow alignment so the push holds a slip angle, slip decaying into a turn of the
path, and coordinated mouse/bank turns; predictions were written first and match the
measurements above. Process change: feel requests are restated as predicted numbers plus the
force that limits them before building (CLAUDE.md).

**Round 14 (2026-12-06, the designer):** tail push "feels a lot better"; the board still looks
tilted up. Perspective: 1.5 m above, looking along the nose, the board's tail was 17.4 deg below
the centre and its nose 11.8 deg, so the deck drew as a stripe rising 5.6 deg toward the
vanishing point. Predicted 1.2 deg at 0.4 m up, 7 m back; camera moved there, and the
before/after frames show a level sliver instead of a climbing trapezoid.

**Round 15 (2026-12-06, the designer):** speed should drop in turns (banking + pitching adding
friction). Added turn drag. Predicted vs measured: 90 deg turn keeps 67.5% (exact); 30 deg pull-up
at 200 m/s ~26 vs 25 m/s lost; held slide ~180 vs 182 m/s; held 45 deg bank ~170 vs 149 m/s (holding
height while banked turns the path more than estimated); 2 s 60 deg bank at 200 m/s lost 80.

**Round 16 (2026-12-06, the designer):** wanted to try flying round a globe instead of the flat
plane. Built behind planetRadius (0 = flat, F5 switches live). Predictions held: level flight
holds altitude (79.97-80.02 m over a lap vs +-5 m predicted), lap ~152 s (~2.5 min), gravity
points at the centre, flat world unchanged (all earlier tests pass with radius 0). Two
precision fixes on the way: Quaternion.setFromCross's acos is too coarse for a 0.04 deg step
(pitch wandered, 40 m climb per minute), and straight steps drift off the curve (~4 m/min).

**Round 17 (2026-12-06, the designer):** the planet looked warped at very high speed (they had
tuned to ~2.8 km/s). The speed FOV widening was pinned at 100 deg vertical (~130 deg horizontal);
now it builds over the whole speed range to 82 deg. Also fixed: at 2.8 km/s a step is 46 m, wider
than a pillar, so pillar collision is now checked every 2 m along each step.

**Round 18 (2026-12-06, the designer):** globe towers stood at odd angles. libGDX's
Matrix4.set(xAxis, yAxis, zAxis, pos) writes rows, not columns, so pillars, rings and the shadow
were drawn with the inverse rotation (invisible on the flat world). Replaced with Basis.set;
tests now check the drawn orientation, not just the stored one.

**Round 19 (2026-12-07, the designer):** asked whether less gravity would stop barrel rolls
diving into the ground. Measured at 320 m/s: no, gravity's pull off the path is cancelled above
30 m/s, so a 1 s roll lost 159 m at gravity 14, 158 at 7 and 157 at 0. The loss was banking's
nose drop (up to 103 deg/s inverted): the roll ended 48 deg nose down and needed 85 m more to pull
out. Added `bankRollFade` 90: a 1 s roll now loses 15 m and ends 4 deg nose down; a 0.5 s roll
3 m (was 76); a held 45 deg bank still turns 76 deg in 2 s (79 before). Tests:
`aBarrelRollKeepsItsHeight`, `aHeldBankStillTurnsAsBefore`.

**Round 20 (2026-12-07, the designer):** A/D should feel like carving (snowboarding, surfing),
not steering. Measured at the 320 m/s cruise, the tail push was a flat rudder: no lean, 3-4 deg
slip, a constant 33 deg/s from the first frame, straight in 0.17 s, 320 -> 272 m/s in 2 s. Chose
"lean plus rail grip" over a lean drawn on top or a ramp alone. Predicted vs measured, holding D:
45 deg lean in 0.3 s (exact); 320 m/s ~45 deg/s with slip under 2 (45-47, 0); 100 m/s ~70 (70);
a 90 deg carve at cruise keeps ~94% (93%: 298 vs the skid's 262 with tailPush 500); height held
(0 m in 2 s); turn unwinds over 0.3 s after release; washes out from ~85 m/s down (50 m/s: 53%
washout, ~30 deg slip). Fixed on the way: slip decayed in the board's tilted frame bent a flat
skid upward (+67 m in 4 s); it now decays in the un-edged frame.

**Round 21:** TODO

## Decision

Decision: keep. Designer, rounds 15-16: "this feels great"; moved on to building race and dogfight modes on top of the flight model (racer brief: race-brief.md).
