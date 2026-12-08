#!/usr/bin/env python3
"""Sync assets/tunables.json with the fields in Tunables.java WITHOUT touching values already in
the JSON (they may be the designer's live tuning). Adds new fields with their code defaults,
drops fields the code no longer has, and orders keys as in the code.

    python3 scripts/sync_tunables.py            # apply
    python3 scripts/sync_tunables.py --check    # report only, exit 1 if out of sync
    python3 scripts/sync_tunables.py --root DIR # another tree (SyncTunablesTest's fixture)

core/src/test/java/relicrider/SyncTunablesTest.java checks that existing values survive.
"""
import json, re, sys, pathlib

args = sys.argv[1:]
root = pathlib.Path(__file__).resolve().parent.parent
if "--root" in args:
    root = pathlib.Path(args[args.index("--root") + 1]).resolve()
java = (root / "core/src/main/java/relicrider/Tunables.java").read_text()
path = root / "assets/tunables.json"
current = json.loads(path.read_text()) if path.exists() else {}

out, added = {}, []
for kind, name, value in re.findall(r"public (float|boolean|int) (\w+) = ([^;]+);", java):
    if name in current:
        out[name] = current[name]
        continue
    if kind == "boolean":
        out[name] = value.strip() == "true"
    elif kind == "int":
        out[name] = int(value.strip())
    else:
        out[name] = float(value.strip().rstrip("f"))
    added.append(name)
removed = [k for k in current if k not in out]

if added or removed:
    print("added:", ", ".join(added) or "-", "| removed:", ", ".join(removed) or "-")
else:
    print("in sync")
if "--check" in args:
    sys.exit(1 if added or removed else 0)
path.write_text(json.dumps(out, indent=2) + "\n")
