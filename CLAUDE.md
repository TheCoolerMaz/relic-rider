# Relic Rider

Flying-surfboard prototype (libGDX 1.14.2, Java 11, desktop only). Read `prototype-brief.md` first:
it holds the question under test, the numbers, playtest notes and the keep/kill decision.

- `./gradlew build` runs the flight-model tests (`core/src/test`) and the source scans
  (`BannedCallsTest`, helper `SourceScan`); keep them passing. A ban that can be checked goes into
  a check like these, with its reason in the test's doc comment, not into this file.
  `scripts/precommit.sh` is the git pre-commit hook (install: see README).
- Visual checks: `./gradlew lwjgl3:run -Pshot=/abs/out.png -PshotAt=<s> -Pmoves="<script>"`
  (see README); the run task refuses a shot under `assets/`. A refactor that should change nothing on screen:
  `scripts/capture_scenes.sh shots/before` first, again into `shots/after`, then
  `python3 scripts/compare_scenes.py shots/before shots/after shots/diff` (17 scenes: every mode, menus, HUD, IK test).
- Code layout (2026-12-10 split): `RelicRiderGame` keeps the fixed step, the modes and the switches between them, menu
  input and the frame order; the views read its state and own their models: `SceneryView` (ground, pillars), `RingView`
  (rings, gates, ghost), `DogfightView`, `LevelView`, `SurferRig` (rider, hair, IK test views), `HudView`, `MenuView`,
  over `Overlay` (shapes, batch, fonts, markers); `Palette` holds the UI colours, `MusicPlayer` the stream.
- Every feel number lives in `Tunables.java`; `assets/tunables.json` holds the values the game
  actually uses and may contain the designer's live tuning. After adding/removing a field run
  `python3 scripts/sync_tunables.py` (`SyncTunablesTest`); to change a default the designer asked
  for, edit that one key. Whole-file writes to it are blocked by `.claude/guard-rules`.
- The designer's own edits to `assets/tunables.json` are wanted in the repo (2026-12-06): when you
  find them uncommitted, commit them on their own ("Tuning: <keys and values> (designer)") and push,
  before or alongside your own work. Don't leave them out of commits or revert them. The code
  defaults in `Tunables.java` stay as they are unless the designer asks to change them.
- Local axes: nose -Z, deck normal +Y, right rail +X. `BoardInput.tail` +1 = D = carve right (right rail down,
  nose right). A/D is a carve (`FlightModel.carve`, round 20): `edge` is a roll on top of the mouse roll, so
  anything that reads the player's roll (banking, mouse yaw, slip decay) uses the un-edged frame; the tail push
  is only the carve's washout (all of A/D with `carveRate` 0).
- The flight model ports Do a Barrel Roll (vanilla elytra glide + the mod's thrust, banking,
  righting). Its source is cloned, gitignored, in `reference/do-a-barrel-roll`
  (`git clone --depth 1 https://codeberg.org/enjarai/do-a-barrel-roll.git reference/do-a-barrel-roll`);
  key files: `mixin/client/LivingEntityMixin.java` (thrust), `flight/RotationModifiers.java`
  (banking, righting), `config/ModConfig.java` (defaults). Vanilla's elytra code is not in it.
- Vanilla 1.21.10 classes (from the user's CurseForge install,
  `~/Documents/curseforge/minecraft/Install/versions/1.21.10/1.21.10.jar`) are extracted,
  gitignored, in `reference/mc-1.21.10`. Obfuscated names: elytra glide is `cew.q(foh)`
  (LivingEntity), the mouse smoother is `bga`, the mouse is `gaa`. Read with `javap -c -p -constants`.
- Feel requests ("slidey", "pulled by a string", "drifting"): before building, write the
  predicted behaviour as numbers at representative speeds (e.g. "holding D at 100 m/s: tail out
  ~13 deg, path turns ~40 deg/s, straight within ~0.5 s of release") and name the force that
  limits it (airflow alignment, grip, drag). Show the designer for a new mechanic, then make the
  numbers tests. Round 12 built a tail push with nothing limiting it and it spun out at 100 m/s.
- Ceiling (`FlightModel.ceiling`, `ceiling` 700 / `ceilingBand` 200): in the dogfight modes only
  (`dogfight` true), climbs taper to level at the ceiling for every board, player and pursuer; free
  flight and races stay open for the atmosphere seen from altitude. `FlightModelTest` turns it off in setUp (its tests fly
  at 1000 m); tests that place boards above 500 m must expect it.
- World shape: `planetRadius` 0 = flat plane, > 0 = globe (centre (0, -R, 0), spawn at the north
  pole). Up comes from `Planet.upAt` / `FlightModel.localUp`; small rotations use
  atan2(|cross|, dot); transforms from axes use `Basis.set(out, x, y, z, pos)`. `BannedCallsTest`
  rejects the globe-breaking alternatives (`Vector3.Y`, acos, `setFromCross`, `Matrix4.set` axes).
  The scan only sees `Vector3.Y`: a literal `(0, 1, 0)` is model-space +Y (deck normal), not up.
- Ring boost (2026-12-07, designer-approved numbers in `RingBoostTest`): flying through a race gate,
  or a scenery ring in free flight and the dogfight modes (`SkyWorld.ringAlong`: crossing the fixed
  ring's plane within `RING_INNER` 9 m of its centre; edge-on through the bar doesn't count), surges any board
  (player and pursuers) `ringBoost` 50 m/s over 0.3 s, capped at `ringBoostCap` x `maxThrust`
  (`FlightModel.boostThrough`, the same ring once per pass). The view answers with a FOV kick, a
  halo, a whoosh and a rush of carve streaks (`RelicRiderGame.ringBoost`), and the ring flashes, pops
  and launches its outline in light (`ringPasses`), no shake.
- Terrain (2026-12-07, globe only): `Terrain` (relief `terrainRelief` 380 m, 0 = smooth sphere) is a
  height grid on the planet mesh's own cube-sphere nodes; `groundRadius` intersects the drawn
  triangle, so collision is exactly what is drawn. `Planet.altitude` is above the hills (crashes,
  shadow, pursuers' deck, rounds), `seaHeight` above the sphere (curve following, ceiling,
  atmosphere); `pointAbove` vs `pointAboveSea` likewise. Lakes are dug at sea level from the world
  shader's own lake noise (ported exactly to Java: change both together); flat within 250 m of
  spawn, full relief ~2.2 km out. Crashes use the ground's face normal. `RaceTrack` lifts legs
  that dip within gate radius + 10 m of the hills. Tested in `TerrainTest`; `-PspawnAt=<m>,<deg>`
  spawns anywhere for captures (highest peak: ~4.8 km, bearing -123).
- Scenery kinds (`SkyWorld`): all oriented boxes (hitbox = drawn): spires, needles, stumps,
  leaning spires, groves, arches (legs + `LINTEL`), stepped towers, mesas, monoliths; `group`
  ties a structure's boxes (`clearAround` removes whole groups), `perch` marks tops a turret may use.
- Race mode: `RaceTrack` (gates, crossing), `Race` (laps, timer, ghost), both pure and tested in
  `RaceTest`; the game wires them in `RelicRiderGame`. The racer's own brief is `race-brief.md`.
- Free flight is the endless run (2026-12-10, `race-brief.md` "Endless run"): `Endless` (pure, `EndlessTest`) makes gates ahead
  as you fly round the globe (placed clear of pillars, nothing cleared), scores gates x a combo that kills raise and a miss or
  going down resets, and feeds an open `Dogfight` (`Dogfight.open`: no placed targets or waves) turrets beside its gates and
  pursuers by tier. The game draws its gates from `Endless.slots`; turret, barrel and balloon instances are pooled by kind.
- Dogfight mode (`dogfight-brief.md`): phase A built (gun, balloons, flak turrets): `Dogfight`, `Gun`,
  `Rounds`, pure and tested in `DogfightTest`; phase B built (pursuers: `Pursuer`, a pilot writing
  `BoardInput` from a delayed percept, tested in `PursuerTest`; `pursuit` true; on the menu only through the campaign).
  Pursuers are drawn as geometric hunters (`Meshes.hunter`, 15 m, hitbox 18 m) and cruise ~275 m/s, under the player's 320. Flying into one kills the player and downs it (`Dogfight.rams`: the drawn hunter exactly, hull, halo and eye, sizes shared with `Meshes.hunter` via `Pursuer.HULL_*`; board 1 m, swept per step; `downCause` picks the death message). Its pilot leads the player's turn (read from the same 0.35 s-late percept) and rams: once its body can meet the player within 3 s it flies its path at that point (`Pursuer.ram`), reading the player `pursuerRamReaction` 0.1 s late while committed (so a slow player lining up a shot is hit), unless the player out-turns it (over 1.2 x its 60 deg/s); a late break (~0.9 s out) slips it. It extends 0.8 s after a pass it missed (rounds in `dogfight-brief.md`).
  Capture them with `-Pdogfight=true` / `-Ppursuit=true` and `-PspawnHeading=<deg>`. Size its numbers against the cruise the game actually flies (the
  designer's `maxThrust` in tunables.json, 320 m/s at 400), not the code default's 209.
- Main menu (`MainMenu`, `GameMode`, tested in `MainMenuTest`): boots over the demo flight. Esc in flight (designer,
  2026-12-09) ends the flight or level and returns to that boot menu (`toTitle`, a fresh run of the file's mode behind
  the demo); a lost focus (desktop `pause`, web pointer lock lost without Esc: `MouseMotion.lockLostToEsc`) still pauses
  with Resume. Rows (designer, 2026-12-07): Campaign, Free flight (`GameMode.RACE`, relabelled; `FREE` is
  "Open sky", file only; its row carries the look, 2026-12-09: Left/Right or a click on `< Day >` steps it, the title's
  demo previews it, Enter flies in it with its music; a level keeps its own), IK test (dev only since the itch release, 2026-12-09: `-PikTest=true`, and only when the surfer loads), Mouse sensitivity, Volume, Music, Effects, Quit; Dogfight and Pursuers are flown only through
  the campaign or the file's keys, and screen shake is fixed at `MainMenu.SHAKE` 0.5 (no row). The mode it picks is held in memory and applied over `race`/`dogfight` after every
  F5, unless the file's own keys changed; the menu never writes tunables.json. Its mouse sensitivity row is the player's own (Preferences `relic-rider`; `PlayerPrefs` copies the pre-rename `sky-surf` store into an empty one), not a tunable.
- Demo flight (`DemoFlight`, `DemoFlightTest`; designer 2026-12-08: "a guy flying stably in like the
  upper atmosphere", the gate-threading demo before it banked too hard): behind the boot menu
  (`menu.title`: panel at the left) the board cruises level, never banked, 2.5 km above the sea at 0.8 x
  maxThrust, kinematic, until a mode or level starts. On the globe it circles the look's sun axis 30-50
  deg of arc from the point under the sun, so the light never changes and the sun stands 40-60 deg up
  (the low-sun looks would show dusk otherwise); flat world: an 8 km circle. `frameDemo` swings the
  view up over the rider (at most `ORBIT` 24 deg) and tilts it down so the planet's edge sits
  `LIMB_BELOW` 18 deg under the middle (`viewPitch`), then yaws so the rider is right of the panel.
  Captures: `-Pmenu=true -PshotAt=<s>`. Tile captures with PIL: ImageMagick `montage` palettes them
  into false sky bands.
- Campaign (`levels-brief.md`): nine levels in `Level.ALL` (races, dogfights with two relic levels, pursuers,
  the heist), each adding at most one mechanic; the relic core is a `Dogfight` target (`CORE`, shot down,
  `coreShield` while sealed); `LevelRun` holds healing rings, relay rings, the core's state and
  the heist's beacon; pure and tested in `LevelTest`. A level's numbers go onto a fresh read of the file
  (`retune`), so the menu's modes keep the file's. `Dogfight(world, t, level)` places the level's turret
  clusters (turrets alongside pursuers too), holds the heist's waves until `releaseWaves`, and stops firing
  on `ceaseFire`. Progress is the player's own (Preferences). Captures: `-Plevel=<n>`, `-Pmenu=levels`.
  Each level flies in its own look (`Level.look`: Day, Eclipse, Ember, Relic, Ember, Relic, Bronze, Bronze,
  Eclipse), applied on `startLevel`; Free flight returns to the player's Look pick. `LevelTest` holds
  that the ladder shows every look (four in the first four levels) and that every objective lies in its
  look's daylight (>= 0.95): Bronze's sun is behind the spawn and sets over levels 2-6.
- The surfer (2026-12-08): `assets/models/surfer.skin` replaces Meshes' code-built rider (and the ghost's) when it
  loads. Built in Blender: `art/surfer/surfer_rigged.blend` (`rig_surfer.py` rig + jiggle, `add_walk.py`,
  `surf_anims.py` board bone, leg IK and the first clips), baked by `export_surfer.py` (rerun it after changing
  a clip). The clips now come from the designer's key poses (2026-12-09): `read_poses.py` reads the markers of
  `surfer_poses.blend` (IK solved) into `poses.json`, `pose_loops.py -- poses.json` rebuilds the clips
  in `surfer_rigged.blend`: stance and the four leans as 2 s loops in step (a breath; the leans pulse 8% deeper and
  shallower), the flip through flip_crouch and flip_apex; `Surfer.add` takes (lean clip - stance) at the same time.
  The designer shortens fingers by bone scale, so SRF3 carries a uniform scale per bone and frame. `Surfer` (pure, `SurferTest`) blends the clips additively,
  re-pins the feet with two-bone IK, swings the JIG- bones on springs driven by the board's acceleration and
  skins on the CPU; `SurferView` draws it in the theme's suit/skin colours. In flight (2026-12-09, the rates
  showed nothing in a held turn): lean = sin(bank) / sin 45 + 0.7 x A/D, pitch = the nose's climb / 35 deg
  (`Surfer.flightLean`/`flightPitch`, eased 6/s). The menu's IK test page plays one clip, framed close; its
  "Fly, close view" row flies (Free flight unless a flight is on) with the camera held on her in the board's
  frame, arrows turn it, the wheel zooms, Esc returns to the page;
  captures: `-Pmenu=ik<n>[@<s>]` (clip n of `Surfer.CLIPS`, s seconds in; the capture adds ~1 s).
  Her skin (2026-12-08): the high poly's colour baked onto UVs (`bake_skin.py`, then `fill_texture.py` to fill
  the gutters), `assets/models/surfer_skin.png`; the file (SRF2) carries UVs, split at seams, and `SurferView` draws
  it with material id "painted" (`WorldShader.PAINTED`: the texture is the colour, not a detail map), ignoring the
  theme's suit/skin. Her blue jumpsuit (designer, 2026-12-09) is painted onto the game's copy by `paint_suit.py` over
  the file's "suit" part (all but head and hands); `textures/surfer_skin.png` stays the bare bake, so rerun it after
  `export_surfer.py`. Weights come from the posing file: `take_skin_from.py <pose file>` into `surfer_rigged.blend`,
  then `export_surfer.py` (which copies the texture). Preserve Volume and Corrective Smooth there are Blender only.
  The master character file (designer, 2026-12-09): `art/surfer/surfer_master.blend` is the character in T-pose and
  nothing else: no actions, no markers (`make_master.py` made it from `surfer_pose_rig_skin_v4.blend`, `master_tpose.py`
  stripped it). Hair, equipment and changes to the body or rig go there first, under one collection `surfer` (character,
  hair, equipment, jiggle_springs, WGT_surfer). Animation files pull the rig from it: `surfer_poses.blend`
  (`make_poses_file.py`) links `surfer` as a library override and holds the designer's key poses and actions (copied
  from v4, which is now history); edit poses there, the character in the master. Her hair: `build_hair.py` builds into
  the master in place (only its HAIR- objects, the JIG-pigtail bones and their springs; backs the file up to backup/
  first): hair cards on `hair_cards.png` (`make_hair_cards.py`), bronze relic cuffs on the pigtails' bases, each pigtail
  on a 4-bone swing chain, collision shapes on the chest and neck bones (not the body: the body as collider is a
  dependency cycle through the jiggle bones). In the game (2026-12-09): `export_hair.py` (on the master) writes
  `assets/models/surfer.hair` + `surfer_hair.png`; `Hair` rides the head bone and runs each pigtail as a `HairChain`
  (pure, `HairTest`): a rope in board space pulled to its rest shape, gravity as it differs from the rest pose's, the
  board's acceleration, and airflow drag ~ airspeed^2 (`hairDrag`/`hairFlutter`/`hairDamping`/`hairShape`): hangs at
  30 m/s, ~45 deg back at 100, near flat at 320, a jolt gone in 1.5 s, out of the colliders. `HairView` draws it
  (material "hair": `WorldShader.HAIR` cuts the cards out by alpha, both sides). Capture: `-Pmenu=ikfly[@yaw[@rise[@zoom]]]`
  flies with the close view on her. Her mask (2026-12-09, the designer's sketch and ComfyUI concept relic_s1): `build_mask.py` builds it into the
  master's `equipment` collection in place (only EQUIP-mask objects, backs up first), bone-parented to DEF-head: a bronze
  shell fitted 9 mm off her face (a height field from ray casts, smoothed), engraved glyph bands, glowing seams, the
  crystal lens in a broken ring, the three-port disc, bridge and clamps. Blender only so far; not exported to the game.
- Proto art (2026-12-09, art/proto_1209/README.md): the designer's picked pillar and needle were flown in free flight,
  then taken out of the game (2026-12-09); `export_game.py` still exports them from `art/showcase.blend`. The shader
  keeps their materials: "painted_*" (PAINTED) and "toonPainted_*" (`WorldShader.TOON_PAINTED`: toon bands on a colour texture).
- Sound (2026-12-07): every sound is one synthesised mono stream, `WindSynth` (wind bed, gun, thumps,
  booms, whoosh; pure, measured offline in `WindSynthTest`), played by `WindAudio` (desktop only).
  The wind bed sits at `windDb` -24 (at 0 it was -1 LUFS and clipped, 19 dB over the gun); the
  stream ends in a soft knee above 0.7, never full scale. The menu's Volume, Music and Effects rows
  are the player's own (Preferences `volumeMaster/Music/Effects`, steps 0-10, cubic: `Mix`).
- Music (2026-12-08): the designer's five tracks in `assets/music` (by Nick, made with Suno; credited in `CREDITS.md`, keep it current when assets change) (OGG q4, each gained to -16 LUFS;
  sources were WAVs in ~/Downloads), `musicDb` -8 puts them at -24 LUFS. `Soundtrack` (pure,
  `SoundtrackTest`) picks the track: the boot menu's, else the look's (table in `Soundtrack`), a
  fade out on a change, the next track when one ends, -8 dB while paused; `MusicPlayer`
  plays it through one libGDX `Music` x `menu.mix.musicGain()`. Web: `teavm/build.gradle` keeps
  `music/` out of the preload and copies it beside it; `TeaVMLauncher.fetchMusic` downloads a track
  when first wanted (and the next one ahead); it is heard from the page's first click (autoplay).
- `tunables.json` also has `int` fields now; `scripts/sync_tunables.py` handles float, int, boolean.
- Web build: `teavm/` (gdx-teavm 1.6.2), included only when Gradle runs on JDK 17+ (see README).
  Browser gotchas fixed here, keep them: `DistanceSorter` replaces libGDX's renderable sorter (its
  int maths wraps in JavaScript past ~1.5 km and the sort throws). Mouse, measured 2026-12-07 with
  `scripts/mouse_probe.py` (a uinput virtual mouse: identical counts into both builds, readout
  logged on R/F8; `scripts/mouse-probe-page/` is a bare browser page for the same test):
  libGDX's desktop backend AND gdx-teavm keep only the last cursor event's delta per frame (1000 Hz
  mouse at 60 fps: ~7% got through), so both launchers feed `MotionAccumulator` themselves (desktop:
  a GLFW cursor callback chained in front of libGDX's, raw motion on; web: every `mousemove`).
  Web smoke run: `node scripts/web_smoke.mjs <url> <out> [steps]` (headless Chromium over DevTools in real time,
  SwiftShader WebGL; prints the console, saves shots, sends keys); the extension-driven Chrome can't open local
  servers from agent sessions. gdx-teavm finds `scripts/` from the page URL: serve the page as `/` or `index.html`.
  Chromium 158 on Linux/Wayland refuses `unadjustedMovement` (NotSupportedError) and reports exactly
  2x the device counts at every speed, on a bare page too, so the web build multiplies by
  `webMouseScale` 0.5 only when raw lock was refused. Result: 600/6000 counts in -> desktop 600/6000,
  web 598/5992. `mouseScale` 0.14 then puts the motion back in the units every sensitivity was tuned
  in: the old desktop path (F8 "legacy" mode: plain motion through libGDX's last-event delta)
  delivered 0.14x the raw counts at slow/medium speed, 0.10x on fast flicks. The F3 debug HUD shows the
  readout and mode; F8 cycles raw / plain / legacy on desktop, raw / plain on web. Pointer lock is refused
  in the extension-driven Chrome test tab (WrongDocumentError): probe in a normal browser window; no wind audio (AudioDevice + thread) and no pointer lock
  until a click on WebGL (a click grabs only outside the menu or on a row that starts a flight, `MainMenu.startsFlight`, and the flight waits for the grab; the `__probe` report is sent only from localhost); desktop pauses into the menu on focus loss (`RelicRiderGame.pause`); HUD reflection uses libGDX's `ClassReflection` (`reflection.add` in
  teavm/build.gradle lists `relicrider.Tunables`).

- The look (2026-12-07, view only, nothing in the simulation reads it): `WorldShader` (DefaultShader
  with its own GLSL ES 1.00: per-pixel sun from `WorldShader.sunDir`, sky light by local up, procedural ground picked by material id "ground", banded stone by
  "rock", fog into the sky colour, colour grade), `SkyDome`, `Billboards` (one DecalBatch: `Clouds`,
  `Particles`, glow halos; no bloom pass, so the window keeps its MSAA), `Trails` (rail vapour, wind
  streaks, carve streaks while a turn bleeds speed: `FlightModel.turnShed`), `Feel` (trauma shake x `hitShake` x `MainMenu.SHAKE` 0.5), `Meshes` (board, rider,
  tori: ModelBuilder writes to the part begun last, so finish each part before starting the next).
  Pillars are drawn exactly at their hitboxes; race gates and ring openings inside their pass circles. Crashes in free flight and races hold 0.75 s
  on the wreck (sim paused, so the lap clock costs nothing extra) before the reset. HUD text: `Fonts`
  (SDF, Inter under OFL in `assets/fonts`, rebake with `scripts/bake_fonts.py`). The tunables list
  and flight readout moved to the F3 debug HUD (`-Pdebug=true` in captures). Shake budget:
  `scripts/feel-plan.json` (game-feel `juice_budget.py`).
- Visual types (`Theme`): every colour and light number of the look lives in one `Theme`; `Day` is the
  polish pass above, `Ember` the darker prototype (low red sun ahead of the spawn heading, basalt and
  ash, lava pools and cracks via `#define themeLava`, sun-coloured rims, cyan rings, square HUD).
  Ring and gate shape per look (circle, square, hexagon) and their idle motion and pass juice:
  `RingShape`, `Meshes.ring`, `RingShapeTest`, table in `looks-brief.md`.
  `WorldShader.sky/fragment(theme)` bake its numbers in as GLSL constants, so switching recompiles the
  world and sky shaders (`applyTheme`). The menu's Look row picks it (Preferences `look`, the
  player's own), offered only in Free flight's pause menu; `-Plook=ember` in captures
  (with `-Plevel`, overrides the level's look). Day must stay unchanged: diff a Day capture against an
  earlier one after touching the shaders (wind streaks differ run to run, nothing else should).
  Relic, Bronze and Eclipse (jam theme "ancient technology", specs and what changed in `looks-brief.md`)
  add features a theme switches on by its numbers (0 = off, so Day and Ember are untouched): glyph
  bands, circuit traces (`u_pylons`, the 8 pillars nearest the board), metal highlight, patina, stars,
  eclipse corona, cloud density. `scripts/capture_looks.sh <dir> [look ...]` captures every look in
  seven scenes (incl. dusk and night) and tiles a montage per look.
- Day and night (2026-12-07): the sun is fixed in the world (`Theme.sunAtPole`, its direction seen
  from the spawn); it used to be rebuilt from the camera's up every frame and followed the player.
  The far side of the globe is night: `Look.daylight(sunDir, up)` (smoothstep of the sun's height,
  mirrored in GLSL `daylight`) blends each theme's night palette (`night(...)`: sky, ambients,
  clouds, star density) and a per-pixel terminator shadows the ground; Day reddens toward
  `twilight` near the horizon (`dusk` > 0). The sun drops ~1 degree per 87 m flown (R 5000), so the
  low-sun looks (Ember 9, Bronze 15 degrees) hit night ~1 km from spawn; the flat world is always day.
  `-PspawnSun=<deg>` spawns where the sun stands that high (negative = night), facing it.
  `LookTest` checks spawn is full day, the far side night, and the change is smooth along a lap.
- Atmosphere (2026-12-07, globe only; the flat world keeps its level gradient and distance fog): a
  shell of air `Look.AIR_TOP` 9 km deep, density falling by e every `AIR_HEIGHT` 1.5 km. Sky and fog
  come from the metres of sea-level air along each view ray (`Look.airMetres`, GLSL `air` in
  `WorldShader.sky`, 10 samples, each lit by its own daylight): sky opacity over space (`N_ZENITH`),
  fog `1 - e^(-3.5 (air/fogEnd)^2)` (clouds too, in `Billboards`), and the palette colour from
  columns of air crossed (haze at a horizon-long path, zenith at one column or less, eased at both
  ends: a kink shows as a bright ring). So the haze band sits on the true horizon (10 deg below level
  at 80 m, 48 at 2.5 km), the sky thins and the ground below clears as you climb, and from above
  the air the planet wears a limb (lit on the day side, a sunset ring over the night side).
  `-PspawnAlt=<m>` spawns that high; `scripts/capture_altitude.sh <dir> [look ...]` shoots 80 m to
  8 km, dusk and night, pitched down with the horizon's dip. `LookTest` checks the thickest air
  lies on the true horizon, the overhead sky thins, the limb, and fog by air, not distance.

## Skill routing

Before working in an area below, load its skill (Skill tool, this exact name); a task that spans
areas loads each. Where a skill's advice conflicts with this repo's code, tests or a run, the
evidence wins: fix the skill with `/harden`. No row fits → work from first principles.

| The task touches | Load |
|------------------|------|
| Whether the prototype answers its question, keep/kill, `prototype-brief.md` | `studio:prototype-fast` |
| The flight model, forces, `Tunables`, feel requests and their predicted numbers | `studio:physics-tuning`, plus `studio:game-feel` for how it reads to the player |
| The follow camera, on the flat world or the globe | `studio:camera-systems` |
| Mouse and keys, raw motion, pointer lock | `studio:input-systems` |
| Race tracks and gate layout | `studio:level-design` |
| Shaders, sky, rings and shadows | `studio:shader-programming` |
| How the HUD looks | `ui-design`; anchors, scaling, focus: `studio:game-ui-ux` |
| Wind and other audio | `studio:audio-design` |
| The web build (`teavm/`) | `studio:platform-ports`; uploading it: `studio:itch-publish` |
| Tests, `-Pshot` frames, scripted `-Pmoves` runs | `studio:automated-qa` |
| Frame time and stutter | `studio:performance-optimization` |
| Render loop, viewports, Gradle layout | `studio:libgdx-core` |
| A bug with no clear cause | `diagnosing-bugs` |
