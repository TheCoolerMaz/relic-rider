# Levels brief: a campaign that teaches one idea at a time

Started 2026-12-07. Builds on the race (`race-brief.md`) and the dogfight (`dogfight-brief.md`).

## The ask

Designer: "a set of incrementally more difficult levels to polish the 'game' feeling of
progression, so the player slowly gets introduced to new mechanics. Start with a race, then a
dogfight, then dogfight with pursuers. Put healing items in the rings so the player is
incentivised to interact with them even when the objective is the turrets. Three levels where the
player collects an item to complete the level, tying in the ancient technology theme."

## The question

Does a ladder of short levels, each adding one idea, make the flight toy feel like a game a new
player can climb, without a tutorial screen?

What yes looks like: a new tester goes 1 to 9 in order without being told how, fails a level
here and there but retries it rather than quitting, and flies through healing rings on purpose
mid-fight. What kill looks like: they stall on one level (a difficulty wall), or skip the rings
because they cost more than they give.

## The ladder (as built)

Each mechanic gets introduce, develop, twist, conclude. `LevelTest` holds that each level adds at
most one mechanic the player hasn't met, that the stages come in the order asked (races, dogfight,
pursuers) with one relic level in each, and that each stage's numbers get harder.

| # | Level | Kind | New | Layout | Done when |
|---|---|---|---|---|---|
| 1 | First Light | race | gates | 6 gates, 700 m loop, radius 22 m, 50-75 m high | one lap |
| 2 | Pillar Circuit | race | - | 12 gates, 1.1 km loop, radius 15 m, 30-95 m | one lap |
| 3 | The Sleeping Core | relic | core | 5 relay rings zig-zagging out 0.4-1.8 km, core at 2.05 km, 28 m up | relays lit, core taken |
| 4 | Target Practice | dogfight | gun | 6 balloons down the spawn run | all popped |
| 5 | Flak Alley | dogfight | flak | 3 turrets at 1.3 km; 3 healing rings | turrets down |
| 6 | The Guarded Core | relic | - | 6 turrets in two clusters; core between them, shielded; 4 healing rings | turrets down, core taken |
| 7 | First Contact | pursuers | pursuers | 1 pursuer; 2 healing rings | it's down |
| 8 | The Pack | pursuers | - | waves of 1, 2, 3; 4 healing rings | all waves down |
| 9 | The Heist | relic | carry | 3 turrets guard the core at 1.8 km; taking it launches waves of 1 and 2; 4 rings on the way home | hunters down, core through the beacon home |

Healing arrives with flak (level 5), the first thing that hurts, so it is part of that idea, not a
second one.

The three relic levels share the looks brief's story (the pillars are the pylons of an old
machine, the rings its relays): the core is a glowing sphere in a turning gyroscope, in the
look's accent colour; sealed, it sits in a faint shell. Level 3 wakes it through its relays (the
race's skill, low among pillars), level 6 behind turrets (the dogfight's), level 9 is stolen from
turrets and carried home through pursuers (everything).

## Rules and the cap on each exploit

| Rule | Exploit it caps |
|---|---|
| A healing ring mends 30 hull once per life; a board at full hull passes through without taking it (it stays lit) | Farming a ring between bursts; wasting rings by accident |
| Healing rings in turret levels lie inside some turret's flak range (test) | Mending in safety |
| Rings and the core are cleared of pillars at 20 m past their radius; turrets find their pillars first after that | A ring or core that can't be flown |
| The guarded core's shield checks the turrets' state, not where the board is | Grabbing it through the shield |
| The heist's beacon opens only once the waves are down; dying puts the core back and holds the waves again | Running home ahead of slower-to-arrive hunters |
| Once a level is won, turrets and pursuers hold their fire | Losing a won level to a stray burst |
| Dying restarts a dogfight level and the heist whole; a pursuit level restarts its wave (as the Pursuers mode) | - |

## Predictions and what was measured

| Prediction | Measured (`LevelTest`) |
|---|---|
| L1 loop ~4.3 km, gates ~2.3 s apart at 320 m/s, no turn sharper than 70 deg, par ~19 s | 4.23 km, at least 1.77 s apart, sharpest 73 deg (the hexagon's 60 plus wobble), par 18.4 s |
| L2 loop ~7.5 km, gates ~2 s apart, par ~38 s | 7.06 km, at least 1.45 s apart, sharpest 82 deg, par 35.3 s |
| Every ring and core clear of pillars and the ground on the 5 km globe | yes, all nine levels |

Par is the loop's length at the level's par speed (230 m/s for L1, 200 for L2; the full Race
mode's laps average ~170). Beating it is shown, not required.

## Progress

The menu opens on Campaign (Enter, Enter flies the next level). Level 1 is open; completing one
opens the next. Progress and best times are the player's own (Preferences `sky-surf`:
`levelsUnlocked`, `levelDone<i>`, `levelBest<i>`), like the sliders; captures and scripted runs
open every level and save nothing. The menu's four modes are unchanged and still read the file's
numbers; a level's numbers (gate count, turrets, waves) last only while it is flown.

Captures: `-Plevel=<1-9>` flies a level; `-Pmenu=levels` shows the campaign page as a player
three levels in sees it.

## Not checked

- The levels flown by hand start to finish (the objectives are tested headless; the captures are
  stills).
- Whether level 5's flak and level 9's heist are fair for a first-timer: that is the playtest.
- The web build in a browser.

## Playtest notes

TODO

## Decision

Decision: TODO
