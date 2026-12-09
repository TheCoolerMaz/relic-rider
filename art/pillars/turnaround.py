"""Turnaround renders of assembled pillars from the kit pieces in pillars.blend (not saved).

    blender -b --factory-startup -P art/pillars/turnaround.py -- OUT_DIR [--kit spire] [--lod 0]
        [--views 8] [--res 1280x720] [--samples 48] [--close]

Assembles a few pillars of the kit with a Python copy of the game's stacking (Kit.java is the
real one), a stone material that shows the masks (band faces glow teal, metal is dark bronze, worn
edges lighter), a ground disc, sun and sky, and renders a turn round them (or with --close, a view
at 30 m of one pillar's foot and collars). Writes OUT_DIR/<kit>_lod<n>_<i>.png.
"""
import math
import os
import random
import sys

import bpy
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
out = argv[0]
opt = {"kit": "spire", "lod": "0", "views": "8", "res": "1280x720", "samples": "48"}
close = "--close" in argv
for i in range(1, len(argv) - 1):
    if argv[i].startswith("--") and argv[i] != "--close":
        opt[argv[i][2:]] = argv[i + 1]
os.makedirs(out, exist_ok=True)
HERE = os.path.dirname(os.path.abspath(__file__))
bpy.ops.wm.open_mainfile(filepath=os.path.join(HERE, "pillars.blend"))
LOD = int(opt["lod"])

pieces = {}
for o in bpy.data.collections[opt["kit"]].all_objects:
    if o["lod"] == LOD:
        pieces.setdefault((o["slot"], o["R"], o["courses"]), []).append(o)


def place(src, z, x0, y0, sz=1.0, rot=0):
    o = bpy.data.objects.new(src.name + "_inst", src.data)
    o.location = (x0, y0, z)
    o.scale = (1, 1, sz)
    o.rotation_euler = (0, 0, rot * math.pi / 2)
    scene.collection.objects.link(o)
    o.data.materials.clear()
    o.data.materials.append(mat)
    return o


def fill(units, rng):
    """Split `units` (3 m each) into sections of 2, 3 or 4 units (6, 9, 12 m)."""
    out = []
    while units > 0:
        if units in (2, 3, 4):
            out.append(units)
            break
        c = rng.choice((2, 3, 4)) if units >= 6 else 2 if units == 5 else 3
        out.append(c)
        units -= c
    rng.shuffle(out)
    return out


def spire(R, H, x0, y0, seed):
    """Foot, collars every 24-40 m, 6-12 m shaft sections between (stretched to fit), capstone."""
    rng = random.Random(seed)
    rot = rng.randrange(4)
    foot = rng.choice(pieces[("foot", R, 0)])
    cap = rng.choice(pieces[("cap", R, 0)])
    avail = H - foot["h"] - cap["h"]
    ncol = max(0, round(avail / rng.uniform(24, 40)) - 1)
    collars = [rng.choice(pieces[("collar", R, 0)]) for _ in range(ncol)]
    S = avail - sum(c["h"] for c in collars)
    m = max(2 * (ncol + 1), round(S / 3.0))
    sigma = S / (3.0 * m)
    z = 0.0
    place(foot, z, x0, y0, rot=rot)
    z += foot["h"]
    for seg in range(ncol + 1):
        units = m // (ncol + 1) + (1 if seg < m % (ncol + 1) else 0)
        for u in fill(units, rng):
            src = rng.choice(pieces[("shaft", R, 3 * u)])
            place(src, z, x0, y0, sigma, rot)
            z += src["h"] * sigma
        if seg < ncol:
            place(collars[seg], z, x0, y0, rot=rot)
            z += collars[seg]["h"]
    place(cap, z, x0, y0, rot=rot)
    return z + cap["h"]


# A clean scene in the same file: hide the kit, build the set.
for c in bpy.data.collections:
    c.hide_render = True
scene = bpy.context.scene
for o in list(scene.collection.objects):
    bpy.data.objects.remove(o)

mat = bpy.data.materials.new("stone")
mat.use_nodes = True
nt = mat.node_tree
bsdf = nt.nodes["Principled BSDF"]
attr = nt.nodes.new("ShaderNodeAttribute")
attr.attribute_name = "mask"
sep = nt.nodes.new("ShaderNodeSeparateColor")
nt.links.new(attr.outputs["Color"], sep.inputs[0])
stone = nt.nodes.new("ShaderNodeRGB")
stone.outputs[0].default_value = (0.42, 0.40, 0.37, 1)
bronze = nt.nodes.new("ShaderNodeRGB")
bronze.outputs[0].default_value = (0.20, 0.13, 0.07, 1)
worn = nt.nodes.new("ShaderNodeRGB")
worn.outputs[0].default_value = (0.58, 0.55, 0.50, 1)
mix_m = nt.nodes.new("ShaderNodeMix")
mix_m.data_type = "RGBA"
nt.links.new(sep.outputs["Green"], mix_m.inputs["Factor"])
nt.links.new(stone.outputs[0], mix_m.inputs[6])
nt.links.new(bronze.outputs[0], mix_m.inputs[7])
mix_w = nt.nodes.new("ShaderNodeMix")
mix_w.data_type = "RGBA"
wmul = nt.nodes.new("ShaderNodeMath")
wmul.operation = "MULTIPLY"
wmul.inputs[1].default_value = 0.6
nt.links.new(sep.outputs["Blue"], wmul.inputs[0])
nt.links.new(wmul.outputs[0], mix_w.inputs["Factor"])
nt.links.new(mix_m.outputs[2], mix_w.inputs[6])
nt.links.new(worn.outputs[0], mix_w.inputs[7])
nt.links.new(mix_w.outputs[2], bsdf.inputs["Base Color"])
bsdf.inputs["Roughness"].default_value = 0.85
# Band faces glow (r > 0.25), brightest at their edges, as the shader's edge lines.
band = nt.nodes.new("ShaderNodeMath")
band.operation = "GREATER_THAN"
band.inputs[1].default_value = 0.25
nt.links.new(sep.outputs["Red"], band.inputs[0])
glow = nt.nodes.new("ShaderNodeMath")
glow.operation = "MULTIPLY"
glow.inputs[1].default_value = 1.2
nt.links.new(band.outputs[0], glow.inputs[0])
bsdf.inputs["Emission Color"].default_value = (0.25, 1.0, 0.92, 1)
nt.links.new(glow.outputs[0], bsdf.inputs["Emission Strength"])

ground = bpy.data.meshes.new("ground")
bpy.ops.mesh.primitive_circle_add(vertices=64, radius=400, fill_type="NGON")
g = bpy.context.active_object
gm = bpy.data.materials.new("ground")
gm.use_nodes = True
gm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.16, 0.24, 0.11, 1)
g.data.materials.append(gm)

if opt["kit"] == "spire":
    tops = [spire(4, 160, -40, 10, 1), spire(7, 95, 0, -10, 2), spire(11, 52, 45, 8, 3), spire(7, 38, 20, 40, 4),
            spire(4, 70, -30, 50, 5)]
centre = Vector((0, 15, 0))
top = max(tops)

sun = bpy.data.lights.new("sun", "SUN")
sun.energy = 4.0
sun.angle = math.radians(2)
so = bpy.data.objects.new("sun", sun)
so.rotation_euler = (math.radians(50), 0, math.radians(35))
scene.collection.objects.link(so)
world = bpy.data.worlds.new("sky")
world.use_nodes = True
world.node_tree.nodes["Background"].inputs[0].default_value = (0.45, 0.6, 0.85, 1)
world.node_tree.nodes["Background"].inputs[1].default_value = 0.7
scene.world = world

cam = bpy.data.cameras.new("cam")
cam.lens = 35
co = bpy.data.objects.new("cam", cam)
scene.collection.objects.link(co)
scene.camera = co
scene.render.engine = "CYCLES"
prefs = bpy.context.preferences.addons["cycles"].preferences
for kind in ("OPTIX", "CUDA"):
    try:
        prefs.compute_device_type = kind
        prefs.get_devices()
        if any(d.type == kind for d in prefs.devices):
            for d in prefs.devices:
                d.use = d.type == kind
            scene.cycles.device = "GPU"
            break
    except TypeError:
        continue
scene.cycles.samples = int(opt["samples"])
scene.cycles.use_denoising = True
w, h = (int(v) for v in opt["res"].split("x"))
scene.render.resolution_x, scene.render.resolution_y = w, h
scene.view_settings.view_transform = "AgX"


def look(at):
    d = Vector(at) - co.location
    co.rotation_euler = d.to_track_quat("-Z", "Y").to_euler()


views = int(opt["views"])
if close:
    shots = [((14 + 20 * math.cos(a), -6 + 20 * math.sin(a), 14), (0, -10, 12)) for a in (0.3, 2.2, 4.1)]
else:
    shots = []
    for i in range(views):
        a = 2 * math.pi * i / views
        shots.append(((centre.x + 230 * math.cos(a), centre.y + 230 * math.sin(a), 70), (centre.x, centre.y, top * 0.33)))
for i, (pos, at) in enumerate(shots):
    co.location = pos
    look(at)
    scene.render.filepath = os.path.join(out, f"{opt['kit']}_lod{LOD}{'_close' if close else ''}_{i}.png")
    bpy.ops.render.render(write_still=True)
    print("RENDERED", scene.render.filepath)
