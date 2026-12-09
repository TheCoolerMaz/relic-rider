import bpy
from mathutils import Vector
col = bpy.data.collections["New models (2026-12-09)"]
gone = [o for o in col.objects if o.name.startswith("copper_") or o.name.endswith(("_frames", "_inner"))]
for o in gone: bpy.data.objects.remove(o)
with bpy.data.libraries.load("/home/nick/Projects/sky-surf/shots/art/comfy/needle/proto/needle_copper.blend", link=False) as (src, dst):
    dst.objects = [n for n in src.objects if n.startswith("copper_") or n.endswith(("_frames", "_inner"))]
for o in dst.objects:
    col.objects.link(o)
    if o.parent is None: o.location = o.location + Vector((85, -340, 0))
bpy.ops.outliner.orphans_purge(do_recursive=True)
print("REPLACED", len(gone), "->", len(dst.objects))
bpy.ops.wm.save_mainfile()
