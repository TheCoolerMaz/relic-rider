import bpy
c = bpy.data.collections.get("New models, toon (balloon shader)")
if c:
    for o in list(c.objects): bpy.data.objects.remove(o)
    bpy.data.collections.remove(c)
for m in list(bpy.data.materials):
    if m.name.startswith(("needle ", "toon ", "copper copper_", "copper needle_")) and m.users == 0: bpy.data.materials.remove(m)
bpy.ops.outliner.orphans_purge(do_recursive=True); bpy.ops.wm.save_mainfile(); print("DROPPED")
