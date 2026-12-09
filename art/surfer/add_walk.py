"""Adds a walk cycle to the surfer's rig (run after rig_surfer.py).

    blender -b surfer_rigged.blend -P add_walk.py -- <out.blend>

Action `walk` on surfer_rig: in place, 24 fps, frames 1-32 loop (frame 33 = frame 1, Cycles modifiers), all
bones keyed on the same frames 1, 5, ..., 33. Left foot strikes at frame 1, right at 17. The hips' height is
solved per key so the lowest foot point rests on the ground. The arms come down from the A-pose and swing
against the legs; hips and chest twist against each other. The jiggle bones are left to their springs, so
playback (frames 1-96, three loops) shows them bounce with the steps. The bounce test `jiggle_test` stays
in the file as an unassigned action.
Tunables are the constants below (degrees, metres).
"""
import math
import sys

import bpy
from mathutils import Matrix, Quaternion, Vector

out_path = sys.argv[sys.argv.index("--") + 1]

FRAMES = 32
KEY_EVERY = 4
# thigh pitch over the cycle from heel strike (8 keys; negative = forward): flexed at the strike, extended
# at toe-off, then a quick swing through
THIGH = [-25, -19, -6, 7, 12, 0, -19, -27]
# knee bend over the cycle, from heel strike (8 keys)
KNEE = [3, 15, 6, 5, 36, 60, 40, 6]
# the foot's pitch in the world over the cycle (negative = toes up)
FOOT_WORLD = [-14, 0, 0, 6, 30, 18, 2, -8]
ARM_DOWN = 24.0         # degrees the arms come down from the A-pose
ARM_SWING = 16.0
ELBOW = (12.0, 8.0)     # forearm bend: base and extra on the forward swing
HIP_YAW, HIP_ROLL, CHEST_YAW = 5.0, 3.5, 6.0
LIFT = 0.004            # keep the planted foot this far up (skin vs bone)

rig = bpy.data.objects["surfer_rig"]
arm = rig.data
pb = rig.pose.bones
X, Y, Z = Vector((1, 0, 0)), Vector((0, 1, 0)), Vector((0, 0, 1))


def rest3(n):
    return arm.bones[n].matrix_local.to_3x3()


def world_rot_to_local(n, W):
    """The pose rotation that turns bone n by the world-space rotation W (relative to its parent's frame)."""
    R = rest3(n)
    return (R.inverted() @ W @ R).to_quaternion()


def rx(deg):
    return Matrix.Rotation(math.radians(deg), 3, X)


def ry(deg):
    return Matrix.Rotation(math.radians(deg), 3, Y)


def rz(deg):
    return Matrix.Rotation(math.radians(deg), 3, Z)


def cyc(vals, p):
    """Smooth periodic interpolation of 8 samples at p in [0, 1)."""
    n = len(vals)
    x = (p % 1.0) * n
    i = int(x)
    t = x - i
    p0, p1, p2, p3 = vals[(i - 1) % n], vals[i % n], vals[(i + 1) % n], vals[(i + 2) % n]
    return 0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (-p0 + 3 * p1 - 3 * p2 + p3) * t ** 3)


def leg_angles(p):
    thigh = cyc(THIGH, p)
    knee = cyc(KNEE, p)
    foot_w = cyc(FOOT_WORLD, p)
    return thigh, knee, foot_w - (thigh + knee)


def head(n):
    return arm.bones[n].head_local.copy()


def tail(n):
    return arm.bones[n].tail_local.copy()


def leg_points(s, thigh, knee, foot):
    """Heel and toe tip after the leg's sagittal rotations (about world X through the hip)."""
    hip, kn, an, tj, tt = head("DEF-thigh" + s), head("DEF-shin" + s), head("DEF-foot" + s), head("DEF-toe" + s), tail("DEF-toe" + s)
    heel_rest = Vector((an.x, an.y + 0.045, 0.0))
    R1 = rx(thigh)
    kn2 = hip + R1 @ (kn - hip)
    R2 = R1 @ rx(knee)
    an2 = kn2 + R2 @ (an - kn)
    R3 = R2 @ rx(foot)
    return [an2 + R3 @ (q - an) for q in (heel_rest, tj, tt)]


ground = min(p.z for s in (".L", ".R") for p in leg_points(s, 0, 0, 0))

rig.animation_data_create()
act = bpy.data.actions.new("walk")
act.use_fake_user = True
rig.animation_data.action = act
for b in pb:
    b.rotation_mode = "QUATERNION"
    b.rotation_quaternion = Quaternion()
    b.location = (0, 0, 0)

keyed = [b.name for b in pb if b.name.startswith("DEF-") or b.name == "root"]
drops = []
for f in range(1, FRAMES + 2, KEY_EVERY):
    p = (f - 1) / FRAMES
    low = []
    for s, ph in ((".L", p), (".R", p + 0.5)):
        th, kn, ft = leg_angles(ph)
        pb["DEF-thigh" + s].rotation_quaternion = world_rot_to_local("DEF-thigh" + s, rx(th))
        pb["DEF-shin" + s].rotation_quaternion = world_rot_to_local("DEF-shin" + s, rx(kn))
        pb["DEF-foot" + s].rotation_quaternion = world_rot_to_local("DEF-foot" + s, rx(ft))
        pb["DEF-toe" + s].rotation_quaternion = world_rot_to_local("DEF-toe" + s, rx(-0.6 * max(0.0, cyc(FOOT_WORLD, ph))))
        low += [q.z for q in leg_points(s, th, kn, ft)]
        # arms: down from the A-pose, swing against the leg on the same side
        sg = 1 if s == ".L" else -1
        sw = ARM_SWING * math.cos(2 * math.pi * ph)            # + = back when this side's leg is forward
        pb["DEF-upperarm" + s].rotation_quaternion = world_rot_to_local("DEF-upperarm" + s, rx(sw) @ ry(sg * ARM_DOWN))
        fwd = max(0.0, -math.cos(2 * math.pi * ph))
        pb["DEF-forearm" + s].rotation_quaternion = world_rot_to_local("DEF-forearm" + s, rx(-(ELBOW[0] + ELBOW[1] * fwd)))
    drop = min(low) - ground - LIFT
    drops.append(round(drop * 1000, 1))
    c = math.cos(2 * math.pi * p)
    s2 = math.sin(2 * math.pi * p)
    # hips: down by the drop, twist with the forward leg, drop on the swing side
    up_local = rest3("DEF-hips").inverted() @ Vector((0, 0, -drop))
    pb["DEF-hips"].location = up_local
    pb["DEF-hips"].rotation_quaternion = world_rot_to_local("DEF-hips", rz(HIP_YAW * c) @ ry(-HIP_ROLL * math.sin(4 * math.pi * p + 0.6)))
    pb["DEF-spine.02"].rotation_quaternion = world_rot_to_local("DEF-spine.02", rz(-0.5 * (HIP_YAW + CHEST_YAW) * c))
    pb["DEF-chest"].rotation_quaternion = world_rot_to_local("DEF-chest", rz(-0.5 * CHEST_YAW * c) @ rx(-2))
    pb["DEF-neck"].rotation_quaternion = world_rot_to_local("DEF-neck", rz(0.5 * CHEST_YAW * c))
    pb["DEF-head"].rotation_quaternion = world_rot_to_local("DEF-head", ry(0.5 * HIP_ROLL * math.sin(4 * math.pi * p + 0.6)) @ rx(2))
    for n in keyed:
        pb[n].keyframe_insert("rotation_quaternion", frame=f)
        if n == "DEF-hips":
            pb[n].keyframe_insert("location", frame=f)

def all_fcurves(a):
    if hasattr(a, "layers") and len(a.layers):
        return [fc for L in a.layers for st in L.strips for cb in st.channelbags for fc in cb.fcurves]
    return list(a.fcurves)


for fc in all_fcurves(act):
    fc.modifiers.new("CYCLES")
# the hips' height again, against the skinned mesh: the lowest skin point of each key on the floor
body = bpy.data.objects["surfer"]
floor = min(v.co.z for v in body.data.vertices)
sc0 = bpy.context.scene
for it in range(3):
    worst = 0.0
    for f in range(1, FRAMES + 2, KEY_EVERY):
        sc0.frame_set(f)
        dg = bpy.context.evaluated_depsgraph_get()
        low = min((body.matrix_world @ v.co).z for v in body.evaluated_get(dg).data.vertices)
        dz = low - floor
        worst = max(worst, abs(dz))
        hb = pb["DEF-hips"]
        hb.location = Vector(hb.location) + rest3("DEF-hips").inverted() @ Vector((0, 0, -dz))
        hb.keyframe_insert("location", frame=f)
    print(f"[walk] floor pass {it + 1}: worst gap before it {worst * 1000:.1f} mm", flush=True)
act.use_frame_range = True
act.frame_start, act.frame_end = 1, FRAMES + 1
act.use_cyclic = True
sc = bpy.context.scene
sc.render.fps = 24
sc.frame_start, sc.frame_end = 1, 3 * FRAMES
for o in bpy.data.objects:
    if o.name.startswith("jiggle_") and "Softbody" in o.modifiers:
        pc = o.modifiers["Softbody"].point_cache
        pc.frame_start, pc.frame_end = sc.frame_start, sc.frame_end
for b in pb:
    b.rotation_quaternion = Quaternion()
    b.location = (0, 0, 0)
sc.frame_set(1)
print("[walk] hips drop per key (mm):", drops, flush=True)
bpy.ops.wm.save_as_mainfile(filepath=out_path)
print("[walk] saved", out_path, flush=True)
