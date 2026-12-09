"""Loader spike: one test piece, exported as G3D, to prove the pipeline on desktop and web.

    blender -b --factory-startup -P art/spike/build.py

A 10 x 10 m, 30 m tall block (foot at the origin, Blender Z up): chamfered edges, a collar course
near the top whose side faces carry the band mask, an inset panel on the front (metal mask), the
chamfers marked as wear. Writes art/spike/spike.blend and assets/models/spike.g3db (+ .g3dj).
"""
import os
import sys

import bmesh
import bpy

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, os.path.join(ROOT, "art", "common"))
import g3d  # noqa: E402

bpy.ops.wm.read_factory_settings(use_empty=True)

me = bpy.data.meshes.new("spike")
obj = bpy.data.objects.new("spike", me)
bpy.context.scene.collection.objects.link(obj)
bm = bmesh.new()
bmesh.ops.create_cube(bm, size=1.0)
for v in bm.verts:
    v.co.x *= 10
    v.co.y *= 10
    v.co.z = (v.co.z + 0.5) * 30
# Cut the collar course (24-27 m) and a seam, then chamfer every hard edge 0.6 m.
for z in (24.0, 27.0):
    geom = bm.verts[:] + bm.edges[:] + bm.faces[:]
    bmesh.ops.bisect_plane(bm, geom=geom, plane_co=(0, 0, z), plane_no=(0, 0, 1))
bm.normal_update()
sharp = [e for e in bm.edges if e.calc_face_angle(0) > 0.5]
bevel = bmesh.ops.bevel(bm, geom=sharp, offset=0.6, segments=1, affect="EDGES")
wear_faces = set(bevel["faces"])
# Inset panel on the front face (Blender -Y), pushed 0.4 m in.
front = max((f for f in bm.faces if f.normal.y < -0.9), key=lambda f: f.calc_area())
ins = bmesh.ops.inset_individual(bm, faces=[front], thickness=1.5, depth=-0.4)
panel = {front}
bm.normal_update()

layer = bm.loops.layers.float_color.new("mask")
for f in bm.faces:
    zc = f.calc_center_median().z
    band = 1.0 if 24.0 <= zc <= 27.0 and abs(f.normal.z) < 0.5 else 0.0
    metal = 1.0 if f in panel else 0.0
    wear = 1.0 if f in wear_faces else 0.0
    for loop in f.loops:
        loop[layer] = (band, metal, wear, 0.0)
bm.to_mesh(me)
bm.free()
me.color_attributes.active_color_name = "mask"

bpy.ops.wm.save_as_mainfile(filepath=os.path.join(HERE, "spike.blend"))
out = os.path.join(ROOT, "assets", "models")
os.makedirs(out, exist_ok=True)
tris = g3d.export(os.path.join(out, "spike"), [obj])
print("SPIKE_EXPORTED", tris)
