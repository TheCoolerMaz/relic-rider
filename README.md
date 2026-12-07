# Sky Surf (prototype)

Flying-surfboard toy, libGDX 1.14.2, desktop only. The question and the keep/kill rules are in
`prototype-brief.md`.

```
./gradlew lwjgl3:run          # play: W thrust, mouse roll/pitch, A/D carve, R reset, Esc free mouse
./gradlew build               # compile + flight-model tests and source scans (core/src/test)
```

Pre-commit hook (once per clone; worktrees share it): runs the source scans (`BannedCallsTest`)
and the `.claude/guard-rules` examples.

```
ln -sf ../../scripts/precommit.sh "$(git rev-parse --git-common-dir)/hooks/pre-commit"
```

Race mode is on by default (`race` in tunables.json; see `race-brief.md`): fly through the green
gate, in order, around the loop; R restarts the run, crashes respawn you past the last gate.

Dogfight mode (`dogfight` true in tunables.json, wins over race; see `dogfight-brief.md`): hold
left mouse to fire, shoot the red balloons down the spawn run, then the six flak turrets on pillar
tops (red dots on the HUD, orange while one is about to fire). R restarts the wave.

Tune while playing: edit `assets/tunables.json`, press F5.

Mouse check (uses /dev/uinput; takes over the pointer ~15 s, hands off the mouse): launch the game
with its output in a file, then

```
python3 scripts/mouse_probe.py --title '^Sky Surf \(prototype\)' --log <desktop game log>
python3 scripts/mouse_probe.py --title '^Sky Surf - ' --class chromium --web --log <web server log>
```

Each line shows the counts sent and what the game received ("applied" is what reaches the board).

Web build (gdx-teavm 1.6.2; Gradle must run on JDK 17+, desktop builds still work on 11):

```
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew teavm:gdx_teavm_web_js_release_build   # teavm/build/dist/js/release/webapp
JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew teavm:itchZip                         # teavm/build/sky-surf-web.zip
```

itch.io: private draft page https://thecoolermaz.itch.io/sky-surf (Kind HTML, embed 1280x720 with a
fullscreen button). Publish a new build after the release build above:

```
butler push teavm/build/dist/js/release/webapp thecoolermaz/sky-surf:html5 --ignore 'WEB-INF' --userversion "0.1.0+$(git rev-parse --short HEAD)" --if-changed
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

Layout: `Planet` (flat or globe: local up, altitude), `FlightModel` (vanilla elytra glide + Do a Barrel Roll thrust/banking; pure maths, tested), `ChaseCamera`, `SkyWorld` (seeded pillars/rings),
`WindAudio` (noise pitched by speed, plus the gun and flak sounds), `Dogfight`/`Gun`/`Rounds` (dogfight rules;
pure, tested in `DogfightTest`), `SkySurfGame` (fixed step, render, HUD, capture).
