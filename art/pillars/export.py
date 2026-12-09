"""Export the pillar kits from art/pillars/pillars.blend to assets/models/<kit>.g3db + <kit>.json.

    blender -b --factory-startup -P art/pillars/export.py [-- spire ...]

Reads the .blend as it is (hand edits included). The game widens a piece to its pillar by moving
vertices per zone (|x| < a fixed, a..b stretched, past b shifted; Kit.java). No cuts are needed for
that: the pieces' faces are vertical planes facing an axis, horizontal ledges, or chamfers and
slopes symmetric about an axis, and every such face stays flat under the move. A hand edit that
puts a slanted face across a zone line would crease it slightly (two triangles, no gap). The JSON
lists each piece's metadata and triangle count; G3D node ids are the object names.
"""
import json
import os
import sys

import bpy

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, os.path.join(ROOT, "art", "common"))
import g3d  # noqa: E402

PROPS = ("slot", "R", "v", "lod", "h", "a", "b", "courses")


def main():
    argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    bpy.ops.wm.open_mainfile(filepath=os.path.join(HERE, "pillars.blend"))
    root = bpy.data.collections["pillars"]
    out = os.path.join(ROOT, "assets", "models")
    os.makedirs(out, exist_ok=True)
    for kit in root.children:
        if argv and kit.name not in argv:
            continue
        objs = sorted((o for c in kit.children_recursive for o in c.objects), key=lambda o: o.name)
        arrays = {o.name: g3d._mesh_arrays(o, local=True) for o in objs}
        tris = g3d.export(os.path.join(out, kit.name), objs, arrays=arrays, json_twin=False)
        meta = {"kit": kit.name, "unit": float(kit.get("unit", 3.0)), "far": json.loads(kit.get("far", "{}")),
                "pieces": [dict({k: o[k] for k in PROPS}, id=o.name, tris=tris[o.name]) for o in objs]}
        with open(os.path.join(out, kit.name + ".json"), "w") as f:
            json.dump(meta, f, indent=1)
        total = {lod: sum(p["tris"] for p in meta["pieces"] if p["lod"] == lod) for lod in range(2)}
        print("EXPORTED", kit.name, len(objs), "pieces, triangles by lod", total,
              os.path.getsize(os.path.join(out, kit.name + ".g3db")) // 1024, "KB")


main()
