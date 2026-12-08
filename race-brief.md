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

TODO

## Decision

Decision: TODO
