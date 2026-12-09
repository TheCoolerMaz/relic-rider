"""Imports the ComfyUI (Pixal3D + TRELLIS.2) GLB of the approved concept and readies it for manual retopology.

    blender -b --factory-startup -P art/surfer/prep_ai_mesh.py -- <in.glb> <out.blend> [--height 1.55]

Welds the glTF seam splits, keeps only the largest connected piece (the generator leaves stray chunks from the background), scales it to
the standing height, centres it on x/y with the soles on z = 0 (Z up, facing -Y), applies the transforms and
saves `surfer_ai` (the textured high poly, ~700k tris) in collection "reference" for retopologising over.
"""
import sys
import bmesh
import bpy
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:]
glb, out = argv[0], argv[1]
height = float(argv[argv.index("--height") + 1]) if "--height" in argv else 1.55

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb)
meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
ob = meshes[0]
for o in list(bpy.context.scene.objects):          # drop import empties, keep the mesh's world transform
    if o is not ob and o.type != "MESH":
        pass
mw = ob.matrix_world.copy()
ob.parent = None
ob.matrix_world = mw
ob.data.transform(ob.matrix_world)
ob.matrix_world.identity()
for o in list(bpy.context.scene.objects):
    if o is not ob:
        bpy.data.objects.remove(o)

# Largest connected piece only.
bm = bmesh.new()
bm.from_mesh(ob.data)
# glTF splits vertices at UV seams; weld them (UVs live per loop, so the texture survives).
welded = len(bm.verts)
bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-6)
welded -= len(bm.verts)
bm.verts.index_update()
seen, islands = set(), []
for v in bm.verts:
    if v.index in seen:
        continue
    stack, isl = [v], []
    seen.add(v.index)
    while stack:
        x = stack.pop()
        isl.append(x)
        for e in x.link_edges:
            y = e.other_vert(x)
            if y.index not in seen:
                seen.add(y.index)
                stack.append(y)
    islands.append(isl)
islands.sort(key=len, reverse=True)
removed = sum(len(i) for i in islands[1:])
bmesh.ops.delete(bm, geom=[v for isl in islands[1:] for v in isl], context="VERTS")
bm.to_mesh(ob.data)
bm.free()
print(f"[prep] welded {welded} seam verts; islands {len(islands)}, kept {len(islands[0])} verts, removed {removed}")

co = [v.co for v in ob.data.vertices]
lo = Vector([min(c[i] for c in co) for i in range(3)])
hi = Vector([max(c[i] for c in co) for i in range(3)])
s = height / (hi.z - lo.z)
off = Vector(((lo.x + hi.x) / 2, (lo.y + hi.y) / 2, lo.z))
for v in ob.data.vertices:
    v.co = (v.co - off) * s
ob.data.update()
dims = (hi - lo) * s
print(f"[prep] scaled x{s:.3f}: {dims.x:.3f} x {dims.y:.3f} x {dims.z:.3f} m, {len(ob.data.polygons)} faces")

ob.name = ob.data.name = "surfer_ai"
coll = bpy.data.collections.new("reference")
bpy.context.scene.collection.children.link(coll)
for c in ob.users_collection:
    c.objects.unlink(ob)
coll.objects.link(ob)
bpy.context.scene.unit_settings.system = "METRIC"
bpy.ops.wm.save_as_mainfile(filepath=out, compress=True)
print("[prep] saved", out)
