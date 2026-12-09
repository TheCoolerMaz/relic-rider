"""Append the 2026-12-09 design work to art/showcase.blend: stamped stone pillars (worn, broken), the copper
needle prototype and the skinned surfer, in one new collection south of the props."""
import bpy, math
from mathutils import Vector
SKY = "/home/nick/Projects/sky-surf/"
col = bpy.data.collections.new("New models (2026-12-09)"); bpy.context.scene.collection.children.link(col)
Y = -340.0
def append(path, pick):
    with bpy.data.libraries.load(path, link=False) as (src, dst):
        dst.objects = [n for n in src.objects if pick(n)]
    for o in dst.objects:
        col.objects.link(o)
    return dst.objects
def shift(objs, dv):
    for o in objs:
        if o.parent is None: o.location = o.location + Vector(dv)
def label(text, at, size):
    cu = bpy.data.curves.new(text, "FONT"); cu.body = text; cu.size = size; cu.align_x = "CENTER"
    o = bpy.data.objects.new("label " + text, cu); o.location = at; o.rotation_euler = (math.radians(90), 0, 0)
    m = bpy.data.materials.get("label")
    if m: o.data.materials.append(m)
    col.objects.link(o)
st = append(SKY + "shots/art/comfy/pillars/stamped/pillar_stamped_nomoss.blend", lambda n: n.startswith("photo_"))
shift(st, (40, Y, 0))   # they sit at x -11 / +11 in their file
label("Stone pillar, stamped: worn | broken", (40, Y - 12, 50), 3.0)
nd = append(SKY + "shots/art/comfy/needle/proto/needle_copper.blend", lambda n: n.startswith("copper_") or n.endswith("_frames") or n.endswith("_inner"))
shift(nd, (85, Y, 0))
label("Copper needle (prototype)", (85, Y - 8, 31), 2.5)
sf = append(SKY + "art/surfer/surfer_rigged.blend", lambda n: n in ("surfer", "surfer_rig", "board_ref") or n.startswith("jiggle_"))
for o in sf:
    if o.parent is None: o.location = Vector((115, Y, 0)); o.scale = (6, 6, 6)
label("Surfer, skinned (x6)", (115, Y - 6, 11), 1.5)
n = 0
for im in bpy.data.images:
    if im.source == "FILE" and not im.packed_file and ("stamped" in im.filepath or "surfer" in im.filepath):
        try: im.pack(); n += 1
        except Exception as e: print("PACKFAIL", im.name, e)
print("ADDED", len(st), len(nd), len(sf), "packed", n)
bpy.ops.wm.save_mainfile()
