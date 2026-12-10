# Prototype: Relic Rider dogfight

Planned: 2026-12-07. Builds on the kept flight toy (`prototype-brief.md`), alongside race mode
(`race-brief.md`). Phase A built 2026-12-07 (see "Phase A as built"); phase B built 2026-12-07 (see
"Phase B as built").

Two questions, so two prototypes, built and played in order. Phase B starts only if phase A
ends in keep or retune.

| Phase | Question | Timebox |
|---|---|---|
| A: guns and stationary enemies | Is a strafing run on a flak turret fun from the board? | half a day, then playtest |
| B: hostile pursuers | Is out-turning a pursuer that flies the same board fun? | half a day, then playtest |

## The player's envelope (measured 2026-12-07, current tunables)

Sustained level turn at full thrust (coordinated mouse-yaw turn, height held, flat world,
20 s settle). Turn drag balances thrust at v = 160 / (0.767 + 0.25 ω), ω in rad/s:

| Turn rate | Speed held | Radius |
|---|---|---|
| 0 (straight) | 209 m/s | - |
| 30 deg/s | 179 m/s | 340 m |
| 57 deg/s | 158 m/s | 159 m |
| 86 deg/s | 141 m/s | 94 m |
| 115 deg/s | 127 m/s | 63 m |

That table is the code defaults (maxThrust 240). The game as played uses the designer's
maxThrust 400 from tunables.json: cruise 320 m/s, and v = 160 / (0.5 + 0.25 ω): 254 m/s at
30 deg/s, 213 at 57, 183 at 86, 160 at 115. Phase A's numbers were rechecked at 320 m/s when built.

Instantaneous turns are limited only by how fast the mouse moves. Turn drag charges for them:
a 180 deg reversal keeps 46% of the speed, and the board needs ~4 s to get back to ~200 m/s.
Every enemy number below is set against this table.

## Phase A: guns and stationary enemies

### The question

Is a strafing run on a flak turret fun from the board? The tension under test: to hit the
turret you must hold the nose steady on it, and steady flight is exactly what its flak hits.

### What yes looks like

Without being told, the tester jinks on the approach, steadies for a short firing window, breaks
away after the kill, and starts picking approach lines (low behind pillars, out of the sun,
diving from above). They restart a cleared wave to do it faster or with less damage taken.

### What kill looks like

They can't hit the turret while moving (aiming the board fights them), they circle at range
because going in is pointless, or they win only by flying straight in and soaking the damage.

### Build order

1. **Gun (the verb, no enemies yet).** Hold left mouse to fire (only while the pointer is
   captured, so the click that captures it doesn't fire). Two guns at the rails firing
   alternately along the nose. Each round starts with the board's velocity plus `gunMuzzleSpeed`
   along the nose, flies straight for `gunRoundLife`, and is drawn as a tracer streak. Rounds stop
   on pillars and the ground. Pipper on the HUD: where the rounds will be at 400 m (or at the
   locked target's range). Because the round keeps the board's velocity, a slipping board
   (A/D) shoots off the nose, toward the travel, and the pipper shows it.
   Check: fire at a pillar at cruise; the hits land on the pipper.
2. **Target balloons.** Floating 6 m spheres, 12 HP, that pop. Hit flash and a small burst on
   each hit. Calibrates the gun before anything shoots back.
3. **Flak turrets.** Squat boxes on pillar tops in two groups of three within 2 km of the pole,
   so their fire overlaps. Each turret:
   - sees the player within `flakRange` if its line of sight clears pillars and the horizon;
   - aims where the player will be: it extrapolates the player's current velocity **and current
     turn rate** over the shell's flight, so a steady manoeuvre is as hittable as a straight line
     and only a *change* of manoeuvre escapes;
   - telegraphs: glows for `flakWarn` s, then fires a burst; the shells explode at the aimed
     point (a time fuse) as dark puffs that damage everything within `flakBlastRadius`.
4. **Wave, health and restart.** Player 100 HP, damage shown as a red edge flash and an arrow
   toward the shooter. 0 HP: explosion, 2 s, wave restarts with every turret back. R restarts
   the wave too (no free heal). HUD: health, gun heat, turrets left, wave time, best time this
   session, off-screen markers for live turrets (the race's marker code).
5. **Mode switch.** `dogfight` boolean in `tunables.json`, F5 switches live like `race`; the two
   are exclusive (dogfight wins if both are set, with a status message).

### Predictions (write tests for these before tuning)

- Gun reach: (700 + 209) m/s x 0.9 s = 818 m at cruise. A 6 m balloon at 400 m is 0.86 deg
  across its radius; one raw mouse count of pitch is 0.126 deg (0.9 deg/px x 0.14), so it is
  ~14 counts across vertically.
- Strafing run: firing from 600 m down to 100 m at cruise is 2.4 s, ~29 rounds; at ~50% hits
  that is ~14 damage, so a clean pass kills a 12 HP turret.
- Flak against a straight run: shell 350 m/s, so 1.1 s of flight at 400 m, 1.7 s at 600 m.
  With 0.5 deg spread and an 8 m blast, a 5-shell burst against steady flight lands ~4 shells:
  ~32 damage. Three steady bursts kill the player.
- Flak against a jink: changing the turn rate by Δω right after the glow moves the board
  v·Δω·t²/2 off the aim point. To clear 8 m in 1.7 s at 200 m/s takes Δω ≥ 1.6 deg/s, so any
  real change of manoeuvre after the glow dodges the whole burst. The danger is the firing
  window, when you choose to fly steady.
- A turret cycle is 0.6 s glow + 0.5 s burst + 2.5 s reload = 3.6 s, so a 2.4 s steady firing
  window overlaps at most one burst. Timing the run to start just after a burst can take a turret
  with no damage.
- A wave of 6 turrets for a first-time player: 2-3 minutes; a practised clean run under 60 s.

### Exploits and the rule that caps each

| Exploit | Cap |
|---|---|
| Sniping turrets from outside their range | `flakRange` 900 m beats the gun's 818 m reach: no safe standoff |
| Holding the trigger forever | Gun heat: 4 s of continuous fire overheats it, 2 s lockout; heat cools at 1/s; HUD bar |
| Resetting to heal | R and death both restart the whole wave |
| Staying under a turret where it can't aim | Turrets aim the whole sky above their mount; only pillars and the horizon block them |
| Hiding behind a pillar | Not capped: cover is a skill, and turrets keep their line of sight checks honest |

### Numbers under test (Tunables, live on F5)

| Name | Start | Why |
|---|---|---|
| dogfight | false | mode switch, like `race` |
| gunRate (rounds/s) | 12 | two guns alternating |
| gunMuzzleSpeed (m/s) | 700 | added to the board's velocity |
| gunRoundLife (s) | 0.9 | 818 m reach at cruise |
| gunSpread (deg) | 0.3 | |
| gunHeatTime / gunCoolRate / gunLockout | 4 s / 1 per s / 2 s | |
| gunAssistDeg | 5 | was 0; round 1: 3, nose within this of the locked target sends rounds at it, further bends them this much toward it; round 2: 5 |
| lockCone / lockKeep (deg) | 15 / 30 | round 1: 10 / 25, a target locks inside lockCone of the rounds' path and gun reach; held until it leaves lockKeep; round 2: 15 / 30 |
| targetHitRadius (m) | 6 | balloons, turrets; boards are 2.4 m long, so hitboxes are fattened |
| turretHp / balloonHp | 12 / 12 | rounds do 1 |
| flakRange (m) | 900 | |
| flakShellSpeed (m/s) | 550 | planned 350 against a 209 m/s board; 550 keeps the ~1.7x ratio at the live 320 |
| flakWarn / flakBurst / flakReload (s) | 0.6 / 0.5 / 2.5 | 5 shells per burst |
| flakSpread (deg) / flakBlastRadius (m) / flakDamage | 1.2 / 5 / 8 | was 0.5 / 8; round 2: "too accurate, explodes too large" |
| playerHp | 100 | |
| dogfightTurrets | 6 | two clusters of three |

### Phase A as built (2026-12-07)

`Dogfight` (targets, flak, health, wave), `Gun` (rate, heat), `Rounds` (pool), tested in
`DogfightTest`; `DogfightView` draws it. Turn it on with `dogfight` true (F5), or
`-Pdogfight=true` for a capture run.

Changes from the plan, each found while building:
- **The game flies at 320 m/s, not 209.** The designer's maxThrust 400 makes cruise 320. With
  350 m/s shells a passing board was barely slower than the flak: intercepts landed 900-1170 m out,
  and the last shells of a burst missed by 30-60 m. `flakShellSpeed` is now 550 (the plan's ~1.7x
  ratio), and a turret holds fire when the intercept is out of range.
- **The gun can't outrange the flak at any speed.** At 320 m/s the plain 0.9 s round life reached
  918 m against flak's 900. Round life is now capped so the reach stays 50 m inside `flakRange`
  (850 m); the 209 m/s figure of 818 m is unchanged.
- **Each burst is aimed from one read.** Re-aiming every shell let shells 2-5 catch a board that
  changed its turn after the glow. The turret now reads the board when the glow ends and aims the
  whole burst from that read, so the brief's rule holds: a change after the glow dodges all five.
- **Shells fired this step move from the next step.** Moving them on the step they were fired put
  every burst one step (~5 m at 320 m/s) behind its aim.
- **One shake and red edge per burst, not per shell.** Five shells landing within 0.5 s had made
  ten flashes a second. The game-feel budget check now passes: shaking 13% of play time at the
  worst hit rate (a burst landing every ~3 s).

Measured (headless, `DogfightTest`), against the predictions:

| Prediction | Measured |
|---|---|
| ~32 damage from a burst on steady flight | 40 (all five shells) at 320 m/s and at 209; 40 in a steady 20 deg/s turn |
| a turn-rate change of ≥ 1.6 deg/s after the glow dodges | 1 deg/s: 32 taken, 2 deg/s: 8, 5 and 20 deg/s: 0; rolling out of a 20 deg/s turn: 0 |
| a clean pass kills a 12 HP turret | yes, with perfect aim: a straight dive from 700 m at 320 m/s kills it after 1.2 s of fire, and the pass costs one burst (40 health) |
| gun reach 818 m at 209 m/s | 818 m; capped at 850 m from 320 m/s up |

Open for the playtest: at 320 m/s the firing window from 600 m to 100 m is 1.6 s, ~19 rounds, so a
12 HP turret needs ~63% of them on target. A human at ~50% won't kill one in a single pass. The
levers are `turretHp`, `gunAssistDeg`, or flying the pass slower (off W).

Frames checked with `-Pshot` (globe, `-PspawnHeading=34/40` straight at a cluster): tracers
from both rails, flak streaks, turret markers turning orange before a burst, the hit wedge
pointing at the shooter, dust where rounds hit a pillar, the health and heat bars. Not yet seen
up close: the turret model and its barrel, a turret explosion. The web build compiles (checked
2026-12-07); its pointer-lock fire path and the gun sound (desktop only) were not tried in a browser.

### Target lock and aim assist (round 1, 2026-12-07)

Designer, first playtest: "the aiming is a little awkward, some kind of loose auto-aim or target
lock would go a long way". Proposed with numbers, approved, built:

- The live target nearest the rounds' path within `lockCone` 10 deg and inside gun reach locks
  automatically (corner brackets: amber locked, green when the rounds will hit). The lock holds
  until the target dies, leaves `lockKeep` 25 deg or goes out of reach: no switching, no flicker.
- With the nose within `gunAssistDeg` 3 deg of the direction that hits the locked target, rounds
  leave in that direction; further off they bend 3 deg toward it, lean visibly, and miss. At
  400 m, 3 deg is 21 m either side of a turret whose hitbox is 6 m (0.86 deg).
- Caps: lock and assist end at the gun's reach (50 m inside flak range), so no sniping; spread
  and heat still apply. If turrets get too easy the lever is `turretHp`.

Measured (`DogfightTest`), against the prediction: a strafing pass at 320 m/s with the nose
wandering up to 2 deg round the turret lands 19 of 19 rounds with the assist and 3 of 19 without
(predicted ~all and ~20%); one such pass kills a 12 HP turret only with the assist. Nose 2 deg
off a balloon at 400 m: 6 of 6 hits with the assist, 0 without; 6 deg off: 0 either way.

### Round 2: looser flak, a more forgiving lock (2026-12-07)

Designer: "the turrets are too accurate and their shells explode too large; the target lock needs
to be a little more forgiving". Changed: `flakSpread` 0.5 -> 1.2 deg, `flakBlastRadius` 8 -> 5 m
(the puff is drawn at the blast radius, so it looks smaller too), `gunAssistDeg` 3 -> 5,
`lockCone` 10 -> 15, `lockKeep` 25 -> 30.

Predicted: a shell lands uniformly in a disc of radius r tan(spread), r its range to the
intercept, so it hits with p = (blast / that)^2. A board crossing at 320 m/s is met ~1.23x farther
out than where it was when the turret fired. From 520 m (met ~640 m out) p = 0.14, ~6 damage a
burst; from 260 m (met ~320 m out) p = 0.56, ~22. At 400 m the assist covers 35 m either side of a
turret.

Measured (`DogfightTest`, mean of 40 spread draws per case):

| Case | Before | After |
|---|---|---|
| one burst, board crossing 500 m out at 320 m/s | 40 | 5.2 |
| same at 209 m/s (met nearer) | 40 | 9.0 |
| same in a steady 20 deg/s turn toward the turret | 40 | 13.8 |
| one burst, crossing 250 m out | 40 | 18.4 |
| turn-rate change of ≥ 5 deg/s after the glow | 0 | 0 |
| nose 4 deg off a balloon at 400 m, 0.5 s of fire | 0 of 6 | 6 of 6 (8 deg off: 0) |
| strafing pass, nose wandering 4 deg round the turret | 3 of 19 at 2 deg | 19 of 19 with assist, 1 without |
| straight dive from 700 m, health lost to the one burst | 40 | 32 (a head-on dive is met close) |

So a pass still costs something up close, and long crossings mostly don't. If flak now feels
toothless at range, the lever is `flakSpread` alone (0.9 gives 1.8x the hits at 640 m).

### Faked or left out

Turrets are boxes with a barrel, balloons are spheres, explosions are expanding spheres that
fade. Flak and rounds fly straight (no gravity; no shell lives past ~3 s). One synthesised gun
sound on desktop only (the web build has no AudioDevice). No weapons choice, ammo, score
screen, upgrades or saving.

## Phase B: hostile pursuers

### The question

Is out-turning a pursuer that flies the same board fun?

### What yes looks like

The tester turns into a pursuer rather than running, uses the tighter turn to get on its tail,
tracks it through its break turn, and asks for more pursuers at once.

### What kill looks like

Pursuers are either harmless (never get a firing solution) or unreadable (hits from nowhere,
perfect aim), or every fight ends in head-on jousting or circling with nobody gaining.

### Design

- **Same physics, player inputs only.** Each pursuer is a `FlightModel` driven by a pilot that
  writes a `BoardInput` each step (thrust, tail, mouse deltas), the same as the player's. It
  turns the way a fighter does: roll until the target lies above the deck, then pull. Its own
  limits are what make it beatable:
  - **+10% straight speed** (`pursuerMaxThrust` scaled so cruise is ~230 m/s): the player cannot
    run away.
  - **-30% sustained turn** (`pursuerMaxTurn` 60 deg/s, holding ~171 m/s with its extra thrust, a 164 m
    radius, against the player's 86 deg/s at 141 m/s and 94 m): the player wins a turning fight.
  - **Reaction delay**: the pilot reads the player's state from `pursuerReaction` 0.35 s ago.
- **Brain: a small state machine per pursuer** (enum switch, timers on the pursuer):
  - *Patrol*: orbit its post at 150 m altitude.
  - *Engage*: lead pursuit toward where its rounds would meet the player; fire when the nose is
    within 3 deg of that point and inside 600 m.
  - *Extend*: after an overshoot or a head-on pass (range < 150 m and closing), fly straight and
    climb for 2 s, then re-engage. Stops endless circling at zero range.
  - *Break*: when the player has been behind it within 600 m and 30 deg of its tail for 0.5 s,
    turn at full rate for 2 s to a side picked by its own seeded RNG.
  - *Avoid* (overrides all): predicted ground or pillar impact within 1.5 s, or below 40 m and
    descending: pull up and away.
  - *Return*: no sight of the player for 8 s, or 3 km from its post: back to Patrol.
- **Perception**: sight within 1500 m in a 120 deg cone (360 deg once aware), blocked by pillars
  and the horizon. Being hit always makes it aware. Becoming aware alerts every pursuer within
  1500 m.
- **Its gun**: the player's gun, but 8 rounds/s, 1.0 deg spread, 6 damage per round.
  Pursuer 12 HP; the player's rounds do 1. Hitboxes favour the player on purpose: a pursuer
  is hit within 6 m, the player within 3 m.
- **Waves**: 1 pursuer, then 2, then 3, spawning 2 km from the player at 150 m. In this mode
  turrets are off unless `dogfightTurrets` > 0, so the phase answers its own question first.

### Predictions (each becomes a headless test with the player flown by script)

- Straight escape fails: a pursuer 1 km behind a player at cruise closes to its 600 m gun range
  in ~19 s (400 m at ~21 m/s).
- A held 86 deg/s player turn beats it: the pursuer's nose stays within 3 deg of the lead point
  for under 20% of a 10 s circle, and the player is on its tail (within 30 deg of its six,
  under 600 m) within ~10 s of a merge.
- Steady flight under its guns is fatal: 400 m behind a straight-flying player it lands ~1.5
  rounds/s (1 deg spread is 7 m at 400 m, against a 3 m player hitbox), ~9 damage/s, death in
  ~11 s.
- With the nose on a pursuer the player kills it in under 2 s (~7 hits/s against 12 HP), but its
  break turn means tracking it for ~2 s at up to 60 deg/s, inside the player's envelope.
- Avoid works: in 100 scripted chases low through pillars, under 10% of pursuer deaths are
  crashes.

### Exploits and the rule that caps each

| Exploit | Cap |
|---|---|
| Out-running pursuers | They were 10% faster in a straight line; since 2026-12-07 they are slower (below), so a run escapes their guns but never clears a wave |
| Luring them into pillars and the ground | Avoid state with a 1.5 s look-ahead; crash share tracked in the test above |
| Pulling one at a time | Awareness spreads to every pursuer within 1500 m |
| Jousting head-on with more HP | Extend after a head-on pass, and both sides shoot; the playtest watches the share of kills made head-on |
| AI reading the player's inputs | The pilot reads only the delayed percept (position, velocity), never `BoardInput` |
| Identical behaviour every fight | Break side and timing jitter from each pursuer's own seeded RNG (seed per wave) |

### Numbers under test

| Name | Start |
|---|---|
| pursuerSpeedScale | 1.1 (0.83 since 2026-12-07) |
| pursuerMaxTurn (deg/s) | 60 |
| pursuerReaction (s) | 0.35 |
| pursuerSight (m) / pursuerCone (deg) | 1500 / 120 |
| pursuerGunRate / pursuerGunSpread / pursuerDamage | 8 / 1.0 / 6 |
| pursuerHp | 12 |
| pursuerHitRadius / playerHitRadius (m) | 6 (18 since 2026-12-07) / 3 |
| pursuerFireCone (deg) / pursuerFireRange (m) | 3 / 600 |
| pursuerLeash (m) / pursuerForget (s) | 3000 / 8 |
| pursuerWaves | 1, 2, 3 |

### Phase B as built (2026-12-07)

`Pursuer` (flight model, gun, pilot and state machine) and `Dogfight` (waves, its rounds, hits),
tested in `PursuerTest`. The menu's fourth mode, Pursuers, turns it on (`dogfight` and `pursuit`
true); balloons and turrets are off there. Designer's answers to the open questions taken as
planned: faster but worse-turning pursuers, and death restarts the current wave.

Resized to the game as flown (320 m/s, the designer's maxThrust 400) before building:
`pursuerSpeedScale` 1.1 gives ~345 m/s. At 60 deg/s a pursuer holds ~220 m/s (a 210 m radius);
the player holds 86 deg/s at 183 m/s (122 m).

Changes from the plan, each found while building:
- **Pursuers fly without banking and mouse yaw.** Both turn the path by themselves (banking's nose
  drop reaches 103 deg/s inverted), so no pilot could hold the 60 deg/s cap: measured 76-108 deg/s
  sustained for a second with them on. Off, its turn is its pull and the cap holds (61). Thrust,
  drag and turn drag are still the player's.
- **Avoid pulls at 1.5x the cap and looks further ahead when steep or inverted** (1.5 s plus the
  time to roll upright and to raise the nose), and engaging won't point it down below 100 m (a hard
  deck). Before: 16 of 30 low chases ended in the ground (inverted dives that could not recover).
- **Its lead ignores the player's turn**: a steady turn is enough to spoil its aim. The player's
  lead on a pursuer (the assist, the lock's amber diamond) does use the pursuer's turn.
- **Pursuers are drawn 2.5x size**, the size of their 6 m hitbox: a 2.4 m board is ~3 px at 400 m.
  (Replaced 2026-12-07, below.)
- **No leash while it can see you**: a 3 km leash from the spawn let a straight run reset it before
  it caught up, so it gives up only after losing sight (8 s, or 1 s when beyond the leash).
- Waves spawn 2 km ahead of the player (±25 deg per pursuer), aware, nose on.

Measured (`PursuerTest`), against the predictions:

| Prediction (at 320 m/s) | Measured |
|---|---|
| straight escape: closes from 1 km to 600 m in ~16 s | 15.9 s; pursuer cruise 346 m/s |
| a held 86 deg/s circle: its firing solution < 20% of the time | 0%; its turn: highest 1 s mean 61 deg/s; no damage |
| straight flight with one 400 m behind: death in ~8-11 s | 8.0 s |
| nose on it: dead in under ~2 s | 1.9 s of fire, through its break turn |
| low chases through pillars: crashes < 10% | 0 of 30 |
| it breaks after 0.5 s on its tail; a head-on pass makes it extend | yes; yes |

Not checked: the pursuer up close in a frame (seen at range with the lock bracket and lead
diamond), a full wave played by hand, and pursuers in the web build.

### Round 3: less tricksy pursuers, and a ceiling (2026-12-07)

Designer: "make the pursuers less tricksy; add a maximum altitude in an elegant way so we aren't
chasing pursuers into the stratosphere".

Found (headless, a chaser on its tail flown like a human: 0.25 s late, turn rate building at
300 deg/s^2 to 86 deg/s, firing inside the 5 deg assist): it never killed the pursuer in 40 s, and
followed it to 3.6 km. Two causes in the pilot:
- **Its break climbed.** It turned 90 deg from its own nose, so a break started nose-up kept that
  climb, and the next one ratcheted it higher (pitch 70-85 deg within a few breaks).
- **A player in its rear half was turned toward by a loop.** Pulling toward a point near its six
  from whatever roll it had climbed vertically or flipped as the player crossed a few metres
  either way. It also broke every 0.5 s on its tail to a random side, and extended (climbing
  19 deg at 345 m/s) whenever the player overshot it from behind.

Changed:
- Break: a **level** hard turn **toward the side the player is on** (into the attack), after
  **1 s** on its tail (was 0.5), at most once per **4 s** (`BREAK_COOLDOWN`); only its length
  (1.6-2.4 s) still jitters from its seeded RNG.
- A player in its rear half is reached by a level turn toward their side, tilting toward their
  height (at most ~17 deg).
- Extend: only when the player is ahead of it (its overshoot, a head-on pass); flies out level,
  drifting back toward `pursuerAltitude`.
- **The ceiling (thin air)**, in `FlightModel`, so it binds the player and pursuers alike, in the
  dogfight modes only (free flight and races keep the open sky for the globe's atmosphere, which
  landed the same day and is meant to be seen from 2.5-8 km): from
  `ceilingBand` 200 m below `ceiling` 700 m the steepest climb the air holds tapers from 90 deg to
  level, past it to an 18 deg descent. Nose and path turn down together (no slip), charged as a
  turn by turn drag. Level flight and dives are untouched. The HUD's altitude reads
  "ceiling 700 m" in the accent inside the band. 700 m is ~240 m above the cloud tops (460 m);
  pillars stand to 290 m.

Measured:

| Case | Before | After |
|---|---|---|
| chaser on its tail, 4 headings: kill | none in 40 s | 5.9-8.2 s, 1-2 breaks each |
| highest it flew in that chase | 3.6 km | 302-521 m |
| break height change | climbs into the vertical | within 30 m (level) |
| vertical climb at full thrust into the ceiling | climbs forever (~290 m/s straight up) | tops at 700.0 m, slowest 244 m/s (from ~305), ends level; flat and globe |
| 30 deg climb | - | first flattened at 637 m (predicted 633) |
| above it (1000 m, nose up 20) | - | never climbs, under 700 m after 3.2 s at -18 deg |
| in the game, a held 49 deg climb (capture) | - | levels at 700 m, 297 m/s |

Unchanged and rechecked: straight escape caught in 15.9 s, a 86 deg/s circle out-turns it (0%
firing solution), straight flight under its guns fatal in 8.0 s, 0 of 30 low pillar chases crash.
Not checked: a wave flown by hand (the chaser is a script, not a person), head-on jousting
(the scripted chaser kills it head-on in 2.1 s for 24 health, as before).

## Code layout (both phases)

Rules live in plain classes with no `Gdx.*` calls, tested headless like `Race`/`RaceTrack`;
`RelicRiderGame` only wires them and its views draw them. Everything works on the globe: up from
`Planet.upAt`/`FlightModel.localUp`, transforms through `Basis.set` (`BannedCallsTest` holds this).

| Class | Holds | Tested in |
|---|---|---|
| `Gun` | rate, alternation, heat, spawning rounds | `DogfightTest` |
| `Rounds` | pooled rounds and shells, swept segment-sphere hits (a round moves ~15 m a step), pillar and ground stops | `DogfightTest` |
| `Turret` | sight, lead with turn-rate extrapolation, glow/burst/reload | `DogfightTest` |
| `Pursuer` | percept → `BoardInput`, the state machine, its flight model and gun | `PursuerTest` |
| `Dogfight` | health, waves, restart, timer, best time | `DogfightTest` |

## Questions for the designer before building

1. Fire on left mouse (hold), or a key such as Space?
2. Aim help: none to start (`gunAssistDeg` 0, fat hitboxes), or a small cone from the start?
3. Pursuers: faster but worse-turning (planned), or the same speed with a slower reaction?
4. Death: restart the wave (planned), or respawn with the enemies' damage kept?

## Playtest notes

**Round 1 (2026-12-07, the designer, phase A):** aiming the board at targets felt a little
awkward; asked for a loose auto-aim or target lock. Built the lock and 3 deg assist above.

**Round 2 (2026-12-07, the designer):** turrets too accurate, shells exploded too large, and the
lock not forgiving enough. Retuned above (round 2).

**Round 3 (2026-12-07, the designer, phase B):** pursuers too tricksy, and fights drifted into the
stratosphere. Calmer pilot and a 700 m ceiling above (round 3).

## Decision

Decision: keep. Dogfights, relic levels and pursuers fly in the campaign (itch release, 2026-12-09).

### Slower, bigger, not surfers (2026-12-07)

Designer: "the pursuers need to be 20% slower and like 3 times as big and not also surfers, they
can just be like generic geometric enemies."

- **Speed**: `pursuerSpeedScale` 1.1 -> 0.83: thrust 332, cruise 160 x 332 / (160 + 33.2) =
  ~275 m/s, 20% under the old 345 and 45 m/s under the player's 320. Predicted and measured
  (`PursuerTest`): a straight run at full thrust from 400 m ahead leaves its 600 m gun range in
  ~6.5 s (measured 6.0 s, 42 damage taken), and survives. A player a little slower than it is
  still killed (255 m/s: 7.4 s); much slower and it overshoots to its 150 m merge and breaks off
  (230 m/s: 84 damage in 5.5 s, then past). Running never wins: waves must be shot down, and a
  pursuer that loses sight goes back to its post.
- **Size**: drawn at its true size, 15 m long, 10 wide, 6 tall (3x the 2.5x board), and
  `pursuerHitRadius` 6 -> 18. Nose on one: dead in 1.5 s of fire (was 1.9).
- **Shape**: `Meshes.hunter`, a dark faceted diamond with a red halo round its waist and a red eye
  on the nose (both glowing, white on a hit). Its guns fire from beside the eye
  (`Pursuer.NOSE` 9 m ahead, 0.45 m apart: a wider pair would straddle the 3 m player hitbox, as
  2.5 m did in a first try: no kill in 30 s). It dies on a pillar within `Pursuer.BODY` 4 m of
  its centre (was 0.6 m), so it can't sink half its body into one: low chases through pillars
  crash 2 of 30 (was 0; the test allows 3).


### Ramming and more hostile pursuers (2026-12-08)

Designer: "make the pursuers kill you on collision", then "the pursuers don't seem to try to turn
into you, which they should even if they are just aiming right; a little more hostile".

- **Collision** (`Dogfight.rams`): the drawn hunter as a capsule `Pursuer.BODY` 4 m round from
  nose to tail, the board 1 m, swept over the step (head-on they close 10 m a step). Both go down;
  the death message says "Rammed by a pursuer" (deaths now say shot down, crashed or rammed).

Found (headless, scripted players: a hunter turning into it at up to 60 deg/s, circles at 30 and
86 deg/s, a weave): after every pass it extended straight for 2 s, reached ~1.2 km with its nose
170 deg off, and its 3 s turn back took it to ~1.9 km, out of its own sight; its lead ignored the
player's turn and its steering (pull 4x the angle off) trailed a turn at w by w/4 (7.5 deg at
30 deg/s), so a gentle turn left it on a firing solution 0.4% of the time; and a hunter was rammed
in 11 of 20 fights (it extended straight into them).

Changed:
- **Extend 0.8 s** (was 2): it turns back in while close.
- **It leads the player's turn**: the percept carries the turn the player was making 0.35 s ago
  (`Dogfight.percept(..., turn)`, read over 0.2 s); the lead follows it, solved for rounds as fired
  (from the nose after the step, inheriting the pursuer's turned velocity); and it steers at the
  lead rotated 0.25 s (its steering lag) along the turn. Feeding the turn rate into the pull
  instead rolled it right round; the roll control is now damped (it wobbled +-1.5 deg at ~1 Hz).
- **It sidesteps** (replaced by ramming, below): on a collision course within 1.5 s (judged along the player's turn) it aims to
  pass 25 m off.

Measured (`PursuerTest`, before -> after):

| Scripted player | Before | After |
|---|---|---|
| 30 deg/s circle, it 400 m behind: on a firing solution | 0.4%, no hits | ~100%, hits (18 damage in 10 s) |
| 86 deg/s circle: on a firing solution | 0% | 0% (out-turning it still works) |
| hard circling: time beyond 1 km / out of sight | 44% / 23% | 10% / 1% |
| a hunter turning into it: rams | 11 of 20 fights | 1 in 69 merges |
| straight flight with it 400 m behind | dead after 7.4 s | 7.4 s |

Not checked: a fight played by hand.

### Pursuers ram (2026-12-08)

Designer: "there was a commit where the pursuers would be more aggressive and fly into you, it
doesn't seem like they do that at all. If I'm stationary they still fly past me. Charging into one
head on should definitely be a poor decision."

Found: they never rammed anything. The sidestep above steered every collision course 25 m wide,
and inside 150 m with the player ahead it switched to extend (straight out, level) before the
pass, so even a near-stationary player was flown past.

Changed (`Pursuer.ram`):
- **It flies its body at you**: once it can meet the player within `RAM_TIME` 3 s (the player kept
  on the turn it read 0.35 s late, marched in 0.05 s steps), it aims at that meeting point instead
  of its guns' lead. Head-on that is ~1.4 km out; behind a player a little slower than it, only
  the last tens of metres, so tail chases are still gun fights (it fires whenever its nose is on
  the guns' lead, as before).
- **Its path, not its nose**: the glide's angle of attack keeps the nose above the path, which
  passed 9 m under; the nose is now aimed past the point by the path's error (`RAM_GAIN` 1: 0 left
  a 5.5 m miss, as wide as the contact; 2 overshot), and the steering's turn lead is off while
  ramming (with it, a player charging it was rammed in 3 of 20 fights).
- **Out-turning it still wins**: no ram while the player turns harder than 1.2 x its 60 deg/s. A
  steady circle is predictable, and cutting across the brief's 86 deg/s circle rammed 4 of 8;
  at exactly 1x a charger at its own 60 deg/s flickered out of the ram (14 of 20, 19 at 1.2).
- **Extend after the pass, not before**: it extends 0.8 s once a player it had ahead within 150 m
  is behind it (a ram that missed).

Measured (`PursuerTest`, before -> after):

| Scripted player | Before | After |
|---|---|---|
| 60 m/s (near stationary), it 1.5 km off at any bearing | 0 of 12 rammed | 12 of 12 |
| the same on the globe | - | 4 of 4 |
| cruise, it within 30 deg of the nose, 60 m above/below | 0 of 14 | 14 of 14 (2.5-3 s in) |
| charging it (nose held on it, up to 60 deg/s) | 1 in 69 merges | rammed in 19 of 20 fights |
| head-on at 183 m/s: 45 deg/s break from 700 m / 400 m | - | 5 of 5 / 0 of 5 |
| head-on: 86 deg/s break from 700 m; the 86 deg/s circle | - | 0 of 5; never rammed, 0% firing solution |
| 30 deg/s circle, it behind: on a firing solution | ~100% | ~100% (guns unchanged) |

Not checked: a fight played by hand (whether the ram reads as it comes in, and whether 0.9 s is a
fair dodge window).

### Rams on a slow player who aims (2026-12-09)

Designer: "even going 100 m/s the pursuers fail to ram."

Found: the scripted players above fly hands-off. A player in the real flight model at 100 m/s
keeping their nose on the pursuer (lining up a shot) was rammed 1 of 12 (with a twitchy mouse, 1 of
12, missing by 13-36 m). In the last 0.3 s the aim turns them 30-40 deg/s after the hunter's own
final corrections; read 0.35 s late it saw ~5 deg/s and passed 5-9 m off, through its drawn halo,
which the ram test (a 4 m capsule) didn't include. At a 0.1 s read: 10 of 12; at 0: 12 of 12.

Changed:
- **A committed ram reads the player `pursuerRamReaction` 0.1 s late** (`Dogfight.updatePursuers`;
  new tunable). Its guns and everything else still read `pursuerReaction` 0.35 s.
- **The ram test is the drawn hunter** (`Dogfight.rams`/`hunterDist`): the diamond hull exactly
  (5 m half-wide, 3 m half-tall, nose 9 m ahead, tail 5 m behind), the 6.5 m halo and the eye, with
  sizes shared with `Meshes.hunter` (`Pursuer.HULL_*`, `HALO_*`, `EYE*`). The capsule was 1 m short
  of the hull's sides, left out the halo, and counted a board 4.5 m over its back.

Measured (`PursuerTest`, before -> after):

| Scripted player | Before | After |
|---|---|---|
| 100 m/s, flight model, nose kept on it (globe, any bearing) | 1 of 12 | 12 of 12 |
| the same, aim lagging 0.2 s (a human's) | - | 12 of 12 |
| 100 m/s, random mouse jinks | 1 of 12 | 0-1 of 12 (jinking dodges) |
| 60 m/s, hands off; on the globe | 12 of 12; 4 of 4 | 12 of 12; 4 of 4 |
| charging it | 19 of 20 | 20 of 20 |
| cruise, it within 30 deg ahead, 60 m above/below | 14 of 14 | 12 of 14 |
| head-on 183 m/s: 45 deg/s break from 700 / 400 m; 86 deg/s | 5 / 0; 0 | 5 / 0; 0 |

The two cruise misses come from 60 m below 20 deg off: its roll-then-pull steering is still
swinging ~6 m of sideways error out in the last 0.6 s (it rolls ~220 deg) and the board skims
~0.4 m over its back; the capsule counted them. A stronger path gain (1.5-3) traded these for
misses elsewhere (aimers 8-11 of 12, charges 13-15 of 20).

Not checked: played by hand.

