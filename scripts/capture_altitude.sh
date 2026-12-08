#!/usr/bin/env bash
# Capture the globe's horizon and atmosphere from rising altitudes, free flight, one look per run.
# Usage: scripts/capture_altitude.sh <out-dir> [look ...]   (default: day)
# Scenes (spawn heading, so the sun's side differs per look): 80 m (the spawn), 800 m, 2.5 km,
# 8 km (above the air, the limb round the planet), 2.5 km at sunset (sun ~5 deg below the spawn
# point's horizon, the terminator on the ground) and 8 km over the night side.
# Out: <out-dir>/<look>_alt<m>.png ... and <out-dir>/<look>_alt.png (2x3 montage, 640x360 tiles).
set -euo pipefail
out=${1:?out dir}; shift || true
mkdir -p "$out"
out=$(cd "$out" && pwd)   # absolute: the game runs from assets/, where a relative -Pshot would land (and is refused)
looks=("$@"); [ ${#looks[@]} -gt 0 ] || looks=(day)
cd "$(dirname "$0")/.."
# Each shot is deleted first and must exist afterwards: a failed scene stops the script instead of
# leaving the last run's frame in the montage.
run() {
    local shot="" a
    for a in "$@"; do case $a in -Pshot=*) shot=${a#-Pshot=} ;; esac; done
    [ -z "$shot" ] || rm -f "$shot"
    ./gradlew -q lwjgl3:run -Pdogfight=false -Prace=false -Ppursuit=false -PshotAt=1 "$@" 2>&1 | grep -iE "exception|error|at relicrider" | head -12 || true
    [ -z "$shot" ] || [ -f "$shot" ] || { echo "capture failed: $shot" >&2; exit 1; }
}
for L in "${looks[@]}"; do
    # The nose goes down with the horizon's dip (30 deg at 800 m, 48 at 2.5 km, 67 at 8 km), so the
    # planet's edge is in frame.
    run -Plook="$L" -PspawnAlt=80 -Pshot="$out/${L}_alt80.png"
    run -Plook="$L" -PspawnAlt=800 -Pmoves="0-0.6:my=-1.2" -Pshot="$out/${L}_alt800.png"
    run -Plook="$L" -PspawnAlt=2500 -Pmoves="0-0.6:my=-2.1" -Pshot="$out/${L}_alt2500.png"
    run -Plook="$L" -PspawnAlt=8000 -Pmoves="0-0.6:my=-3" -Pshot="$out/${L}_alt8000.png"
    run -Plook="$L" -PspawnAlt=2500 -PspawnSun=-5 -Pmoves="0-0.6:my=-2.1" -Pshot="$out/${L}_altdusk.png"
    run -Plook="$L" -PspawnAlt=8000 -PspawnSun=-40 -Pmoves="0-0.6:my=-3" -Pshot="$out/${L}_altnight.png"
    python3 - "$out" "$L" <<'EOF'
import sys
from PIL import Image
out, look = sys.argv[1], sys.argv[2]
scenes = ['alt80', 'alt800', 'alt2500', 'alt8000', 'altdusk', 'altnight']
m = Image.new('RGB', (1280, 1080))
for i, s in enumerate(scenes):
    m.paste(Image.open(f'{out}/{look}_{s}.png').convert('RGB').resize((640, 360)), ((i % 2) * 640, (i // 2) * 360))
m.save(f'{out}/{look}_alt.png')
EOF
done
