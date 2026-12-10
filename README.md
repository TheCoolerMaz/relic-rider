# Relic Rider (prototype)

Flying-surfboard toy, libGDX 1.14.2, desktop only. The question and the keep/kill rules are in
`prototype-brief.md`. Music by Nick (TheCoolerMaz), generated with Suno; all credits in
`CREDITS.md` (with the flight model's debt to the Do a Barrel Roll mod).

```
./gradlew lwjgl3:run          # play: main menu first; W thrust, mouse roll/pitch, A/D carve, wheel view distance, R reset, Esc menu
./gradlew build               # compile + flight-model tests and source scans (core/src/test)
```

Pre-commit hook (once per clone; worktrees share it): runs the source scans (`BannedCallsTest`)
and the `.claude/guard-rules` examples.

```
ln -sf ../../scripts/precommit.sh "$(git rev-parse --git-common-dir)/hooks/pre-commit"
```

The game opens on a main menu over the paused world, on Campaign: nine levels that add one idea
each, each flown in its own look (`levels-brief.md`; finishing one opens the next, Enter after a
win flies the next). Below it Free flight (the race: laps through the gates at your own pace), then
Mouse sensitivity and Look; Esc in flight opens it again with Resume. tunables.json's `race` and
`dogfight` keys pick the mode it boots on (dogfight and pursuers are no longer on the menu; the
campaign flies them); after that the menu's pick holds until those keys change in the file (F5).
Screen shake runs at half strength (`MainMenu.SHAKE`); there is no slider for it. Capture and scripted runs skip the menu (`-Pmenu=true` shows it).
Mouse sensitivity is a menu row (Left/Right or drag the bar, 13%-283% in 19% steps), multiplying all
mouse motion; it is saved per player with libGDX Preferences (`~/.prefs/relic-rider` on desktop,
localStorage on the web; settings saved under the old name `sky-surf` carry over), never in tunables.json.
Capture and scripted runs ignore it.

Race mode, the menu's Free flight (`race` in tunables.json; see `race-brief.md`): fly through the green
gate, in order, around the loop; R restarts the run, crashes respawn you past the last gate.

Dogfight mode (`dogfight` true in tunables.json, wins over race; see `dogfight-brief.md`): hold
left mouse to fire, shoot the red balloons down the spawn run, then the six flak turrets on pillar
tops (red dots on the HUD, orange while one is about to fire). The target nearest the nose locks
(brackets; green when your rounds will hit, with a 5 deg aim assist). R restarts the wave.

Pursuers mode (`dogfight` and `pursuit` true; dogfight-brief.md phase B): waves of 1, 2
and 3 boards that hunt you (pink dots). They fly the same flight model a little faster in a
straight line, but can't turn as hard: turn into them. A locked pursuer shows an amber diamond where
your rounds meet it; put the pipper on it. Dying restarts the current wave.

Tune while playing: edit `assets/tunables.json`, press F5.

Mouse check (uses /dev/uinput; takes over the pointer ~15 s, hands off the mouse): launch the game
with its output in a file, then

```
python3 scripts/mouse_probe.py --title '^Relic Rider \(prototype\)' --log <desktop game log>
python3 scripts/mouse_probe.py --title '^Relic Rider - ' --class chromium --web --log <web server log>
```

Each line shows the counts sent and what the game received ("applied" is what reaches the board).

Web build (gdx-teavm 1.6.2; Gradle must run on JDK 17+, desktop builds still work on 11):

```
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew teavm:gdx_teavm_web_js_release_build   # teavm/build/dist/js/release/webapp
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew teavm:itchZip                         # teavm/build/relic-rider-web.zip
```

itch.io: private draft page https://thecoolermaz.itch.io/relic-rider (Kind HTML, embed 1280x720 with a
fullscreen button). Publish a new build after the release build above:

```
butler push teavm/build/dist/js/release/webapp thecoolermaz/relic-rider:html5 --ignore 'WEB-INF' --userversion "0.1.0+$(git rev-parse --short HEAD)" --if-changed
```

Capture flags (for checking changes without playing):
- `-Pshot=/abs/path.png -PshotAt=3` hidden window, saves the frame at 3 s of sim time, quits. The path must be
  outside `assets/` (the run task fails otherwise); `shots/` is gitignored.
- `-Pplanet=<radius>` overrides `planetRadius` (0 = flat world) for that run without editing
  `tunables.json`.
- `-Pmoves="0-20:W;1-1.5:mx=10;1.5-2:my=3"` scripted input by sim second (W, A, D, F = fire,
  mx=, my= in px per step). Not `-Pscript`: Gradle already uses that name and passes `false`.
- `-Pdogfight=true` turns dogfight mode on for that run; `-PspawnHeading=<deg>` turns the spawn
  (+ = right), e.g. `-PspawnHeading=40` flies straight at a turret cluster.
- `-Plevel=<1-9>` flies that campaign level; `-Pmenu=levels` captures the campaign page; `-PlevelStage=home`
  with `-Plevel=9` starts the heist's last leg (core down, hunters cleared).
- `-Phud=false` leaves the HUD and markers out of the frame (store page art).
- `-PikTest=true` shows the IK test row on the main menu (hidden in the released game).
- `-Pmenu=ikfly@<yaw>@<rise>@<zoom>` flies with the IK test's close view on the surfer (e.g. `ikfly@60@5@0.32`
  with `-Pmoves="0-20:W"` shows her hair streaming at cruise).
- `-Prace=true` Free flight's endless run for that run (`-PendlessGate=<n>` starts n gates in, with that tier's
  turrets and pursuers); `-Pdebug=true` shows the F3 debug HUD (flight readout,
  mouse readout, every tunable) in the capture.
- `-Plook=ember` captures in another visual type (`Theme.ALL`: `day`, `ember`, `relic`, `bronze`,
  `eclipse`); `scripts/capture_looks.sh <dir> [look ...]` captures each look in seven scenes plus a montage.
- `-PspawnSun=<deg>` spawns on the globe where the sun stands that many degrees high, facing it
  (`-2` sunset, `-20` night); the sun is fixed in the world, so the far side of the planet is night.
- `-PspawnAt=<m>,<deg>` spawns that far from the spawn point along that compass bearing (0 = down the spawn
  run, + = right), heading on outward; `-PspawnHeading` still turns it (landmarks, mountains).
- `-PspawnAlt=<m>` spawns that high (the globe's atmosphere seen from altitude);
  `scripts/capture_altitude.sh <dir> [look ...]` captures 80 m, 800 m, 2.5 km, 8 km, dusk and night plus a montage.
- `-PviewDistance=<x>` sets the mouse wheel's view distance, a multiple of `camDistance` (0.6-4, 15% a click;
  in play it is saved per player as Preferences `viewDistance`).
- A shot due within a second after a crash is taken 0.3 s into the crash hold, to show the wreck.

Layout: `Planet` (flat or globe: local up, altitude), `FlightModel` (vanilla elytra glide + Do a Barrel Roll thrust/banking; pure maths, tested), `ChaseCamera`, `SkyWorld` (seeded pillars/rings),
`WindAudio` (noise pitched by speed, plus the gun and flak sounds), `Dogfight`/`Gun`/`Rounds` (dogfight rules;
pure, tested in `DogfightTest`), `RelicRiderGame` (fixed step, modes and menu input, the frame, capture) and its views
(`SceneryView`, `RingView`, `DogfightView`, `LevelView`, `SurferRig`, `HudView`, `MenuView` over `Overlay`). The look: `WorldShader`,
`SkyDome`, `Billboards` (`Clouds`, `Particles`), `Trails`, `Feel`, `Meshes`, `Fonts`, `Textures`, `Look`
(tested in `LookTest`). F3 toggles the debug HUD.

## License

The code is licensed under the GNU General Public License v3.0 (`LICENSE`): the flight model is adapted from
Do a Barrel Roll, which is GPL-3.0. The art (models, rigs, animations, textures) and the music are not covered
by it; they belong to their authors (see `CREDITS.md`), all rights reserved.
