# Prototype: Relic Rider racer

Started: 2026-12-06. Builds on the kept flight toy (`prototype-brief.md`). Timebox: tonight.

## The question

Is threading a gate track at speed close to the ground fun to repeat?

## What yes looks like

The tester retries without being asked, their lap times drop run to run, and they start taking
risky lines (between pillars, low over the ground) to shave time.

## What kill looks like

One lap and they stop, or the gates read as chores to tick off rather than lines to nail.

## Faked or left out on purpose

Menus, saving best times to disk (best lap and ghost live for the session), other racers,
altitude-dependent air density ("low atmosphere" grip), audio beyond the wind. Free flight is
`race` false in tunables.json.

## Design

- 20 gates (`raceGates`) in a closed loop ~1.5 km (`raceLoopRadius`) from the north pole,
  wobbling +-250 m (`raceWobble`) sideways and 20-70 m high; pillars cleared around each gate.
  Gate 0 is start/finish. Gates face along the track and must be flown through in order.
- Timer starts crossing gate 0; a lap ends crossing it again after all others. HUD: lap time,
  last, best, next gate number and distance, and a marker pointing to the next gate.
- Crash or pillar: respawn just past the last gate passed, clock still running. R restarts.
- Ghost: the best lap's path replayed as a translucent board.

## Predictions (before building)

Track ~10 km; at full thrust with turn drag a clean lap ~55-60 s, first laps 70-90 s; gates
~500 m apart, about one every 3 s.

## Built (2026-12-06)

Measured on the game's track (seed 11): 10.1 km, gates 352-636 m apart (at least 1.7 s at
200 m/s), ~59 s per lap at a 170 m/s average, matching the prediction. Placement fix found in a
capture: spawning 300 m before the start gate with the gate's heading pointed the board 3.4 deg
nose-down on the 5 km globe; spawns now level the heading onto the local horizon.

Gates are drawn parallel to the screen (designer: ring orientation was hard to read). So a gate
counts when the board passes within its radius of the centre, from any direction; order still
matters, and spawn/respawn headings still follow the track. Facing the camera position instead
stretched edge-of-screen rings into ellipses in the wide view, so they face the image plane.

## Numbers under test

| Name | Start |
|---|---|
| raceGates | 20 |
| raceLoopRadius (m) | 1500 |
| raceWobble (m) | 250 |
| raceMinHeight / raceMaxHeight (m) | 30 / 105 (was 20 / 70; +50%, designer 2026-12-07) |
| raceGateRadius (m) | 15 |
| raceRespawnSpeed (m/s) | 100 |

## Playtest notes

Played by the designer throughout; their asks went straight into the changes above (gates +50 %
higher, the menu's rename, the endless run) rather than into notes here.

## Decision

Decision: keep. Races fly in the campaign (itch release, 2026-12-09); free flight became the endless run
(2026-12-10).

## Endless run (2026-12-10)

Free flight (the menu's "Free flight", `GameMode.RACE` with no level) is no longer the 20-gate loop:
it is an endless run (`Endless`, tested in `EndlessTest`). Campaign races keep `RaceTrack` and laps.
Designer's pick (2026-12-10): a combo that never ends, over a countdown.

- **Track:** gates made as you fly, `AHEAD` 6 past the next, in `SLOTS` 10 reused rings. Each leg
  turns up to `endlessTurn` 35 deg either way, pulled a third of the way back toward a course that
  drifts 8 deg a gate, so the track wanders but keeps going round the globe (it reaches the far
  side, 15.6 km off, within 150 gates). Legs `endlessLegMin`-`Max` 350-600 m, gates
  `raceMinHeight`-`MaxHeight` above the ground, lifted where the leg would dip within 25 m of a hill.
  Nothing is cleared: a gate must stand 20 m clear of pillars with a straight leg 8 m clear of them;
  tries widen the turn until one fits (1 of 1800 gates over 12 seeds had to be placed high instead).
  The flat world circles its scenery ~1.2 km out.
- **Score:** each gate adds the combo (x1 to `endlessComboMax` 8). A turret down adds
  `endlessTurretCombo` 0.5, a pursuer down 1 (shot, or flown into the scenery chasing you). A
  missed gate (its plane crossed outside the ring, within 800 m) or going down resets it to x1.
  Best score is the player's own (Preferences `endlessBest`).
- **Health:** each gate heals `endlessGateHeal` 6 (~3.5 hp/s at a gate every 1.7 s): racing keeps
  you alive through scattered flak (8 a shell), not through a turret's whole burst or a pursuer
  on your tail (6 a round at 8 rounds/s). Shot down, rammed or crashed: 2 s, then back just past
  the last gate, facing the next, full health, combo lost.
- **Enemies, by tier** (`endlessTierGates` 12 gates, ~20 s): a turret beside a gate (on a perch
  150-450 m from it that can see it) with chance 0 in the first 4 gates, then 20 % rising 8 points
  a tier to 60 %; taken away 2 gates behind. Pursuers: none in tier 0; tier n keeps up to n alive
  (`endlessMaxHunters` 4), one called in per gate flown (not the first 2 gates of a tier), ~2 km
  ahead on the track and 300 m to a side, nose on the player. Loitering calls in nobody, so the
  combo can't be farmed off endless pursuers. Pursuers that lose you by 4 km are taken away.
  Turret placement draws from its own random stream, so retuning enemies leaves the track as it was.
- Captures: `-PendlessGate=<n>` starts n gates in.

Predicted: a gate every 1.6-1.9 s at 250-320 m/s; a clean tier-0 run scores ~12 per 20 s at x1;
killing one pursuer and two turrets doubles the rate. Played by the designer; the predictions not yet
measured against a recorded run.
