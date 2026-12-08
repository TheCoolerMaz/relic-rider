#!/usr/bin/env bash
# Capture every visual type (Theme.ALL) in the same scenes and tile them into one montage per look.
# Usage: scripts/capture_looks.sh <out-dir> [look ...]   (default: every look)
# Scenes: globe free flight with the designer's tunables (cruise), race start, flat free flight,
# pursuers, menu, and globe free flight at sunset (the fixed sun ~3 deg up ahead at the shot: 2 s of
# flight toward it raise it ~5 deg) and at night (sun ~15 deg below the horizon). Out: <out-dir>/<look>_<scene>.png and <out-dir>/<look>.png (2x4
# montage, 640x360 tiles).
# Wind streaks are placed randomly per run; everything else is deterministic, so two captures of the
# same look can be diffed (the check that Day stays unchanged).
set -euo pipefail
out=${1:?out dir}; shift || true
mkdir -p "$out"
out=$(cd "$out" && pwd)   # absolute: the game runs from assets/, where a relative -Pshot would land (and is refused)
looks=("$@"); [ ${#looks[@]} -gt 0 ] || looks=(day ember relic bronze eclipse)
cd "$(dirname "$0")/.."
# Each shot is deleted first and must exist afterwards: a failed scene stops the script instead of
# leaving the last run's frame in the montage.
run() {
    local shot="" a
    for a in "$@"; do case $a in -Pshot=*) shot=${a#-Pshot=} ;; esac; done
    [ -z "$shot" ] || rm -f "$shot"
    ./gradlew -q lwjgl3:run "$@" 2>&1 | grep -iE "exception|error|at relicrider" | head -12 || true
    [ -z "$shot" ] || [ -f "$shot" ] || { echo "capture failed: $shot" >&2; exit 1; }
}
for L in "${looks[@]}"; do
    run -Plook="$L" -Pshot="$out/${L}_cruise.png" -PshotAt=4 -Pmoves="0-20:W;2-2.6:mx=12"
    run -Plook="$L" -Pshot="$out/${L}_race.png" -PshotAt=1.2 -Prace=true -Pmoves="0-30:W"
    run -Plook="$L" -Pplanet=0 -Pdogfight=false -Prace=false -Ppursuit=false -Pshot="$out/${L}_flat.png" -PshotAt=3 -Pmoves="0-20:W"
    run -Plook="$L" -Ppursuit=true -Pshot="$out/${L}_pursuit.png" -PshotAt=6 -Pmoves="0-20:W;2-2.5:mx=-10"
    run -Plook="$L" -Pshot="$out/${L}_menu.png" -PshotAt=1 -Pmenu=true
    run -Plook="$L" -Pdogfight=false -Prace=false -Ppursuit=false -PspawnSun=-2 -Pshot="$out/${L}_dusk.png" -PshotAt=2 -Pmoves="0-20:W"
    run -Plook="$L" -Pdogfight=false -Prace=false -Ppursuit=false -PspawnSun=-20 -Pshot="$out/${L}_night.png" -PshotAt=2 -Pmoves="0-20:W"
    python3 - "$out" "$L" <<'EOF'
import sys
from PIL import Image
out, look = sys.argv[1], sys.argv[2]
scenes = ['cruise', 'race', 'flat', 'pursuit', 'menu', 'dusk', 'night']
m = Image.new('RGB', (1280, 1440))
for i, s in enumerate(scenes):
    m.paste(Image.open(f'{out}/{look}_{s}.png').convert('RGB').resize((640, 360)), ((i % 2) * 640, (i // 2) * 360))
m.save(f'{out}/{look}.png')
EOF
done
