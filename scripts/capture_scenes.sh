#!/usr/bin/env bash
# Capture one frame of every mode and screen, for checking that a refactor changed nothing on screen.
# Usage: scripts/capture_scenes.sh <out-dir> [scene ...]   (default: every scene)
# Then: python3 scripts/compare_scenes.py <before-dir> <after-dir>
# Scenes: the file's mode, endless run (start, and 12 gates in with turrets and pursuers, firing), open sky,
# flat world, dogfight (firing at a turret cluster), pursuers, a dive into the ground, boot menu, campaign
# page, levels 1/4/5 and the heist's last leg, the F3 debug HUD, the close view on the surfer, the IK test page.
# Wind streaks may differ run to run; everything else should match exactly.
set -euo pipefail
out=${1:?out dir}; shift || true
mkdir -p "$out"
out=$(cd "$out" && pwd)   # absolute: the game runs from assets/, where a relative -Pshot would land (and is refused)
cd "$(dirname "$0")/.."
want=("$@")
free=(-Prace=false -Pdogfight=false -Ppursuit=false)
run() {
    local name=$1; shift
    if [ ${#want[@]} -gt 0 ] && [[ ! " ${want[*]} " == *" $name "* ]]; then return; fi
    rm -f "$out/$name.png"
    ./gradlew -q lwjgl3:run -Pshot="$out/$name.png" "$@" 2>&1 | grep -iE "exception|error|at relicrider" | head -12 || true
    [ -f "$out/$name.png" ] || { echo "capture failed: $name" >&2; exit 1; }
    echo "$name"
}
run file      -PshotAt=4 -Pmoves="0-20:W;2-2.6:mx=12"
run endless   -Prace=true -PshotAt=3 -Pmoves="0-30:W"
run endless12 -Prace=true -PendlessGate=12 -PshotAt=5 -Pmoves="0-30:W,F"
run open      "${free[@]}" -PshotAt=3 -Pmoves="0-20:W"
run flat      "${free[@]}" -Pplanet=0 -PshotAt=3 -Pmoves="0-20:W"
run dogfight  -Pdogfight=true -Ppursuit=false -Prace=false -PspawnHeading=40 -PshotAt=6 -Pmoves="0-20:W,F"
run pursuit   -Ppursuit=true -PshotAt=6 -Pmoves="0-20:W;2-2.5:mx=-10"
run crash     "${free[@]}" -PshotAt=8 -Pmoves="0-20:W;0-20:my=6"
run menu      -Pmenu=true -PshotAt=1
run levels    -Pmenu=levels -PshotAt=1
run level1    -Plevel=1 -PshotAt=3 -Pmoves="0-20:W"
run level4    -Plevel=4 -PshotAt=4 -Pmoves="0-20:W,F"
run level5    -Plevel=5 -PshotAt=4 -Pmoves="0-20:W"
run level9    -Plevel=9 -PlevelStage=home -PshotAt=3 -Pmoves="0-20:W"
run debug     "${free[@]}" -Pdebug=true -PshotAt=2 -Pmoves="0-20:W"
run ikfly     -Pmenu=ikfly@60@5@0.32 -PshotAt=2 -Pmoves="0-20:W"
run iktest    -PikTest=true -Pmenu=ik2@0.5 -PshotAt=1
