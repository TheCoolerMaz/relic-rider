"""Copy a posing file's skin weights, UV map and skin material onto this file's `surfer` (same mesh, vertex for vertex).

Usage: blender -b surfer_rigged.blend -P take_skin_from.py -- <source.blend>
Saves in place. Refuses if the meshes differ (vertex count or any rest position by more than 0.01 mm).
"""
import bpy, sys, os
src_path = os.path.abspath(sys.argv[sys.argv.index("--") + 1])
ob = bpy.data.objects["surfer"]
with bpy.data.libraries.load(src_path, link=False) as (s, d):
    d.objects = ["surfer"]
src = d.objects[0]          # comes in as "surfer.001"; not linked to the scene
a, b = ob.data.vertices, src.data.vertices
assert len(a) == len(b), (len(a), len(b))
assert max((p.co - q.co).length for p, q in zip(a, b)) < 1e-5, "the meshes differ"

# weights: replace every group with the source's
names = [g.name for g in src.vertex_groups]
for g in list(ob.vertex_groups):
    ob.vertex_groups.remove(g)
for n in names:
    ob.vertex_groups.new(name=n)
for v in b:
    for g in v.groups:
        if g.weight > 0:
            ob.vertex_groups[names[g.group]].add([v.index], g.weight, "REPLACE")

# UVs (per loop: same faces in the same order)
assert len(ob.data.loops) == len(src.data.loops)
for uv in list(ob.data.uv_layers):
    ob.data.uv_layers.remove(uv)
for suv in src.data.uv_layers:
    uv = ob.data.uv_layers.new(name=suv.name)
    for i, l in enumerate(suv.data):
        uv.data[i].uv = l.uv

# the skin material (its image is an external file, //textures/surfer_skin.png)
ob.data.materials.clear()
for m in src.data.materials:
    ob.data.materials.append(m)

me = src.data
bpy.data.objects.remove(src)
bpy.data.meshes.remove(me)
print(f"[take] {len(names)} groups, {len(ob.data.uv_layers)} UV map(s), materials {[m.name for m in ob.data.materials]}", flush=True)
bpy.ops.wm.save_mainfile()
print("[take] SAVED", bpy.data.filepath, flush=True)
