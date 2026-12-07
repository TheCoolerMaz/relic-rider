# Prototype: Sky Surf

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
| A / D | Swing the tail out so the nose carves left / right around the nose | yaw, with sideslip |
| R | Reset to spawn, F5 reload tunables | |

Lift acts along the board's deck normal, so rolling tilts the lift and bends the flight path
like a banked turn; A/D swings the tail for sharp, skiddy "carves" that bleed speed.
One full mouse swipe (~720 px) is a barrel roll.

## Flight model (fixed 60 Hz step, `core/src/main/java/skysurf/FlightModel.java`)

- Deck force = `liftCoeff * speed^2 * sin(aoa)` along the deck normal; past `stallAoa` it
  drops to `stallLiftFrac` of peak.
- Drag = `dragCoeff * speed^2` against the velocity, plus `sideslipDrag * vSide^2` against
  rail-to-rail motion (the cost of an A/D slide).
- Fin: the nose swings into the direction of travel at `finStrength`, so banked turns carry
  the board round. Without it the board slid sideways and turns died (found in testing).
- Mouse adds roll/pitch momentum, scaled so one pixel is always `sens` degrees whatever
  `angularDamping` is; `selfLevel` pulls back toward upright from any roll angle, so it
  resists the first half of a barrel roll and helps finish the second.
- A/D swing the board around its nose at `tailYawRate` (D = nose right); the fin pulls back,
  so holding D gives a steady ~20 degree slide that bleeds speed.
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

## Numbers under test

Live in `assets/tunables.json`, reloaded on F5, all shown on the HUD (bottom-left).

| Name | Start | Range to try |
|---|---|---|
| thrust | 30 | 15–60 |
| liftCoeff | 0.15 | 0.05–0.4 |
| dragCoeff | 0.005 | 0.002–0.02 |
| sideslipDrag | 0.3 | 0–1.0 |
| finStrength | 6 | 0–12 |
| stallAoa (deg) / stallLiftFrac | 18 / 0.4 | 10–30 / 0–1 |
| gravity | 9.8 | 6–20 |
| mouseRollSens / mousePitchSens (deg/px) | 0.5 / 1.05 | 0.2–2.0 |
| tailYawRate (deg/s, D = nose right; negative flips) | 120 | 60–240 |
| angularDamping | 6 | 2–12 |
| selfLevel | 2 | 0–6 |
| spawnSpeed | 50 | |
| camDistance / camHeight / camRate / camLevelPull | 6 / 2 / 8 / 1 | camLevelPull 0 = camera rolls fully |
| fovBase / fovSpeedGain / fovMaxExtra | 70 / 0.35 / 30 | |

With the defaults: cruise with W held is about 77 m/s (sqrt(thrust/dragCoeff)) at under a
degree of nose-up, so small pitch inputs pull hard turns; best glide without thrust is about
2.7:1 (1 / (2·sqrt(dragCoeff/liftCoeff))).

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

**Round 2:** TODO

## Decision

Decision: TODO
