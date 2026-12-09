"""Turnaround and face renders of the surfer base, without saving the .blend.

    blender -b art/surfer/surfer_base.blend --python art/surfer/render_turnaround.py -- OUT_DIR
        [--views front,three_q,side,back,face,face_side] [--res 900x1600] [--samples 64]

Cycles on the GPU when one is available. A neutral studio: grey sweep, key, fill and rim lights,
85 mm lens. Writes OUT_DIR/<view>.png; montage them with ImageMagick for a contact sheet.
"""
import math
import os
import sys

import bpy
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
out = argv[0]
opt = {"views": "front,three_q,side,back,face,face_side", "res": "900x1600", "samples": "64"}
for i in range(1, len(argv) - 1, 2):
    opt[argv[i][2:]] = argv[i + 1]
os.makedirs(out, exist_ok=True)

sc = bpy.context.scene
sc.render.engine = "CYCLES"
prefs = bpy.context.preferences.addons["cycles"].preferences
for kind in ("OPTIX", "CUDA"):
    try:
        prefs.compute_device_type = kind
        prefs.get_devices()
        if any(d.type == kind for d in prefs.devices):
            for d in prefs.devices:
                d.use = d.type == kind
            sc.cycles.device = "GPU"
            break
    except TypeError:
        continue
sc.cycles.samples = int(opt["samples"])
sc.cycles.use_denoising = True
sc.view_settings.view_transform = "AgX"
sc.view_settings.look = "AgX - Base Contrast"

# World: soft grey.
world = bpy.data.worlds.new("studio")
world.use_nodes = True
world.node_tree.nodes["Background"].inputs["Color"].default_value = (0.42, 0.44, 0.47, 1)
world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.6
sc.world = world

# Sweep floor.
bpy.ops.mesh.primitive_plane_add(size=12, location=(0, 0, 0))
floor = bpy.context.active_object
fm = bpy.data.materials.new("floor")
fm.use_nodes = True
fm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.34, 0.35, 0.37, 1)
fm.node_tree.nodes["Principled BSDF"].inputs["Roughness"].default_value = 0.9
floor.data.materials.append(fm)


def area_light(name, loc, energy, size, color=(1, 1, 1)):
    ld = bpy.data.lights.new(name, "AREA")
    ld.energy, ld.size, ld.color = energy, size, color
    lo = bpy.data.objects.new(name, ld)
    sc.collection.objects.link(lo)
    lo.location = loc
    lo.rotation_euler = (Vector((0, 0, 0.95)) - Vector(loc)).to_track_quat("-Z", "Y").to_euler()


area_light("key", (-1.6, -2.4, 2.6), 420, 1.6, (1.0, 0.96, 0.9))
area_light("fill", (2.4, -1.8, 1.4), 140, 2.0, (0.85, 0.9, 1.0))
area_light("rim", (0.8, 2.6, 2.4), 300, 1.2, (0.95, 0.95, 1.0))

cd = bpy.data.cameras.new("cam")
cam = bpy.data.objects.new("cam", cd)
sc.collection.objects.link(cam)
sc.camera = cam
cd.lens = 85

body_h = 1.55
# name: (camera direction from the target, target, distance, resolution)
full_res = tuple(map(int, opt["res"].split("x")))
face_res = (1000, 1000)
views = {
    "front": (Vector((0, -1, 0.06)), Vector((0, 0, body_h / 2)), 5.2, full_res),
    "three_q": (Vector((-0.75, -0.75, 0.08)), Vector((0, 0, body_h / 2)), 5.2, full_res),
    "side": (Vector((-1, 0, 0.06)), Vector((0, 0, body_h / 2)), 5.2, full_res),
    "back": (Vector((0.15, 1, 0.08)), Vector((0, 0, body_h / 2)), 5.2, full_res),
    "face": (Vector((0, -1, 0.05)), Vector((0, -0.02, 1.43)), 1.05, face_res),
    "face_side": (Vector((-0.8, -0.6, 0.08)), Vector((0, -0.02, 1.43)), 1.05, face_res),
    "hand": (Vector((0.6, -0.35, 0.75)), Vector((0.56, -0.05, 0.83)), 0.75, face_res),
}
for name in opt["views"].split(","):
    d, tgt, dist, res = views[name]
    sc.render.resolution_x, sc.render.resolution_y = res
    loc = tgt + d.normalized() * dist
    cam.location = loc
    cam.rotation_euler = (tgt - loc).to_track_quat("-Z", "Y").to_euler()
    sc.render.filepath = os.path.join(out, f"{name}.png")
    bpy.ops.render.render(write_still=True)
    print("[surfer] rendered", sc.render.filepath, flush=True)
