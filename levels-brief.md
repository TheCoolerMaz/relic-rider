# Levels brief: a campaign that teaches one idea at a time

Started 2026-12-07. Builds on the race (`race-brief.md`) and the dogfight (`dogfight-brief.md`).

## The ask

Designer: "a set of incrementally more difficult levels to polish the 'game' feeling of
progression, so the player slowly gets introduced to new mechanics. Start with a race, then a
dogfight, then dogfight with pursuers. Put healing items in the rings so the player is
incentivised to interact with them even when the objective is the turrets. Three levels where the
player collects an item to complete the level, tying in the ancient technology theme."

2026-12-07, after the first build: "destroy the core instead of take the core; it's too big", and
"make balloons break in 2 bullets" (`balloonHp` 2). Then pursuers 20% slower, 3x as big, and
geometric hunters rather than surfers (`dogfight-brief.md`, "Slower, bigger, not surfers").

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
pursuers), that every relic level comes after the gun (the core is shot down), and that each
stage's numbers get harder.

| # | Level | Kind | New | Layout | Done when |
|---|---|---|---|---|---|
| 1 | First Light | race | gates | 6 gates, 700 m loop, radius 22 m, 50-75 m high | one lap |
| 2 | Pillar Circuit | race | - | 12 gates, 1.1 km loop, radius 15 m, 30-95 m | one lap |
| 3 | Target Practice | dogfight | gun | 6 balloons down the spawn run, 2 rounds each | all popped |
| 4 | The Sleeping Core | relic | core | 5 relay rings zig-zagging out 0.4-1.8 km, core at 2.05 km, 28 m up | relays lit, core destroyed |
| 5 | Flak Alley | dogfight | flak | 3 turrets at 1.3 km; 3 healing rings | turrets down |
| 6 | The Guarded Core | relic | - | 6 turrets in two clusters; core between them, shielded; 4 healing rings | turrets down, core destroyed |
| 7 | First Contact | pursuers | pursuers | 1 pursuer; 2 healing rings | it's down |
| 8 | The Pack | pursuers | - | waves of 1, 2, 3; 4 healing rings | all waves down |
| 9 | The Heist | relic | escape | 3 turrets guard the core at 1.8 km; destroying it launches waves of 1 and 2; 4 rings on the way home | hunters down, home through the beacon |

Healing arrives with flak (level 5), the first thing that hurts, so it is part of that idea, not a
second one.

The three relic levels share the looks brief's story (the pillars are the pylons of an old
machine, the rings its relays): the core is a glowing sphere in a turning gyroscope, in the
look's accent colour; sealed, it sits in a faint shell that stops rounds (sparks, and a line
saying why). Open, it is a `Dogfight` target like any other (`CORE`: lock, assist, hit flash):
`coreHp` 4 rounds (designer, 2026-12-09: 36 had too much life), hit radius 6 m round
the drawn 4.5 m sphere. Level 4 unseals it through its relays (the race's skill, low among
pillars) and teaches shooting something big and still; level 6 behind turrets (the dogfight's);
level 9 brings it down among turrets, then the player escapes home through pursuers (everything).

Colour language: the accent (gold in Day) is the objective (relays, the core, the home beacon),
green is healing only. The heist's beacon first turned green when it opened and read as one more
healing ring (designer, 2026-12-07); now it is a gyroscope like the core (two rings turning inside
it, fast once open), gold, under an opaque gold beam (a thin one over blue sky reads green), and its
marker says "Home" and the distance (beside it when in view, so the marker doesn't hide it). Capture
it with `-Plevel=9 -PlevelStage=home` (core down and hunters cleared at once).

It was first built to be flown through and carried; the designer found the core too big for
that, so it is destroyed, and the first relic level moved from 3 to after the gun.

## Rules and the cap on each exploit

| Rule | Exploit it caps |
|---|---|
| A healing ring gives back 30 health once per life; a board at full health passes through without taking it (it stays lit) | Farming a ring between bursts; wasting rings by accident |
| Healing rings in turret levels lie inside some turret's flak range (test) | Mending in safety |
| Rings and the core are cleared of pillars at 20 m past their radius; turrets find their pillars first after that | A ring or core that can't be flown |
| The core's shield checks the relays' or turrets' state; while it is up rounds stop at its 12 m shell and nothing locks onto it | Wearing the core down before the shield drops |
| The heist's beacon opens only once the waves are down; dying rebuilds the core and holds the waves again | Running home ahead of slower-to-arrive hunters |
| Dying in a dogfight level darkens its relays along with resetting the clock | Lighting the relays, dying, and shooting the core on a fresh clock |
| Once a level is won, turrets and pursuers hold their fire | Losing a won level to a stray burst |
| Dying restarts a dogfight level and the heist whole; a pursuit level restarts its wave (as the Pursuers mode) | - |

## Predictions and what was measured

| Prediction | Measured (`LevelTest`) |
|---|---|
| L1 loop ~4.3 km, gates ~2.3 s apart at 320 m/s, no turn sharper than 70 deg, par ~19 s | 4.23 km, at least 1.77 s apart, sharpest 73 deg (the hexagon's 60 plus wobble), par 18.4 s |
| L2 loop ~7.5 km, gates ~2 s apart, par ~38 s | 7.06 km, at least 1.45 s apart, sharpest 82 deg, par 35.3 s |
| Every ring and core clear of pillars and the ground on the 5 km globe | yes, all nine levels |
| The core falls to ~3 s of fire from 250 m, inside one heat bar | yes: down within 3.5 s of the trigger held, gun not overheated |

Par is the loop's length at the level's par speed (230 m/s for L1, 200 for L2; the full Race
mode's laps average ~170). Beating it is shown, not required.

## Progress

The menu opens on Campaign (Enter, Enter flies the next level). Level 1 is open; completing one
opens the next. Progress and best times are the player's own (Preferences `relic-rider`:
`levelsUnlocked`, `levelDone<i>`, `levelBest<i>`), like the sliders; captures and scripted runs
open every level and save nothing. The menu's Free flight (the race) still reads the file's
numbers; a level's numbers (gate count, turrets, waves) last only while it is flown.

## Looks (2026-12-07)

Designer: "the levels should progress through the different aesthetics so that a casual player
gets to experience the different visuals." Each level flies in its own look (`Level.look`); the
campaign page lists it beside each level, locked ones too, as a reason to open the next.

| # | Level | Look | Why there |
|---|---|---|---|
| 1 | First Light | Day | the most readable world to learn to fly in |
| 2 | Pillar Circuit | Eclipse | a second race, a new sky |
| 3 | Target Practice | Ember | the gun under a red sun |
| 4 | The Sleeping Core | Relic | the buried machine waking at night |
| 5 | Flak Alley | Ember | fire and lava for the flak |
| 6 | The Guarded Core | Relic | the second core |
| 7 | First Contact | Bronze | the hunters' industrial dusk |
| 8 | The Pack | Bronze | |
| 9 | The Heist | Eclipse | the finale under the eclipse |

A player who stops after four levels has seen four looks; all five by level 7. Bronze can't come
sooner: its sun is 15 deg up behind the spawn heading and drops ~1 deg per 87 m flown away from
it, so levels 2-6, which fly ahead, would put their far gates, turrets or core at dusk or night
(sun at -5 to +4 deg). `LevelTest` holds every objective in its look's daylight (>= 0.95, the sun
~4 deg up) and that the ladder shows every look, four in the first four levels. Bronze could open
level 1 instead (7.5 deg at its far gate), which would show all five by level 5, at the cost of a
dim first impression.

The menu's Look row stays the player's: it picks Free flight's look and switches the view at once
inside a level too, until the next level starts in its own.

## Menu (2026-12-07)

Designer: "remove free flight and rename race to free flight. remove dogfight and pursuers and the
screenshake slider; just default the screenshake slider to 50%". The main page is Campaign, Free
flight (the race mode), Mouse sensitivity, Look, Quit. Dogfight and pursuers are flown through the
campaign; the file's `dogfight`/`pursuit` keys and captures still reach them. Shake runs at 50 %
(`MainMenu.SHAKE`) for everyone; a saved slider value is ignored.

Captures: `-Plevel=<1-9>` flies a level; `-Pmenu=levels` shows the campaign page as a player
three levels in sees it.

## Not checked

- Whether level 5's flak and level 9's heist are fair for a first-timer: that is the playtest.
- The web build in a browser.

## Playtest notes

Played by the designer; their changes came as direct asks (the core down in 4 rounds, health
not hull, popup wording, the campaign page's layout) rather than notes here.

## Decision

Decision: keep: the campaign is the itch release (2026-12-09).
