"""Build the pillar kits into art/pillars/pillars.blend (one collection per kit, one per LOD).

    blender -b --factory-startup -P art/pillars/build.py [-- spire ...]

Regenerates the named kits (default: all) from their seeds and saves the .blend. It overwrites hand
edits in those kits' collections; to keep edits, push vertices in the .blend and run only export.py.
Each piece object carries its metadata as custom properties (kit, slot, R, v, lod, h, a, b,
courses), which export.py writes to assets/models/<kit>.json for the game.

The kinds' configs are in kinds.py, the shared pieces and the box cuts in column.py.

The spire: the machine's standard pylon (art-brief.md). Square, with corner piers and recessed
fields between them, built of 6-12 m sections with a V seam at each joint, the shaft standing in
from the box by s0 = min(1.5 m, 8% of the half width); collars (the glyph band set into them), a
foot and a capstone touch the box faces. Chamfers are worn widest on the weather corner, which
also has gouges; each section is turned a little out of true; tall panels are cut where fittings
were torn off and conduit slots run down some fields; the wider capstones have a ring groove round
a flat middle where a turret can stand. `courses` holds a shaft section's height in metres.
"""
import os
import sys

import bpy

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import column  # noqa: E402
from kinds import KITS  # noqa: E402


def main():
    argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    names = argv or list(KITS)
    path = os.path.join(HERE, "pillars.blend")
    if os.path.exists(path):
        bpy.ops.wm.open_mainfile(filepath=path)
    else:
        bpy.ops.wm.read_factory_settings(use_empty=True)
    root = bpy.data.collections.get("pillars")
    if root is None:
        root = bpy.data.collections.new("pillars")
        bpy.context.scene.collection.children.link(root)
    for n in names:
        old = bpy.data.collections.get(n)
        if old is not None:
            for c in list(old.children_recursive) + [old]:
                for o in list(c.objects):
                    bpy.data.objects.remove(o, do_unlink=True)
            for c in list(old.children_recursive):
                bpy.data.collections.remove(c)
            bpy.data.collections.remove(old)
        print("BUILT", n, column.assemble(root, KITS[n]), "pieces", flush=True)
    # Lay the pieces out in a grid so the .blend is browsable (the export ignores object location).
    x = 0.0
    for kit in root.children:
        for lod_col in kit.children:
            y = 0.0
            for o in sorted(lod_col.objects, key=lambda o: o.name):
                o.location = (x + (3.0 * o["R"] + 10.0) * o["lod"], y, 0.0)
                y += 2.6 * o["R"] + 4.0
        x += 60.0 + 6.0 * max((o["R"] for c in kit.children for o in c.objects), default=10.0)
    bpy.ops.wm.save_as_mainfile(filepath=path)


main()
