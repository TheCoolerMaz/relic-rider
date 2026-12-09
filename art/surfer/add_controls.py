"""Posing controls for the surfer rig: shaped, coloured controllers and IK handles.

Usage: blender -b surfer_key_poses.blend -P add_controls.py -- <out.blend>

Adds
  IK-hand.L/R + POLE-elbow.L/R  arm IK (2-bone on DEF-forearm, DEF-hand copies IK-hand's rotation), switched by the
                                rig property `arm_ik` (0..1), like `leg_ik` for the legs (IK-foot / POLE-knee).
  widgets                       a custom shape on every bone you pose: rings for FK bones, a foot outline for the
                                foot IK, boxes for the hand IK, diamonds for poles, the board's outline, the root.
  bone collections + colours    Root & board, Torso, Arm IK, Leg IK, Fingers shown; Arm FK, Leg mechanics, Jiggle
                                hidden. Left side blue, right red, middle yellow.
Every pose already in the file (the key_* actions and each marker of key_poses) is converted: the hands' and,
where the legs were FK (walk), the feet's controllers are keyed where the FK pose had them, with the IK on, so
the poses look the same and are posed by the handles. The other actions get arm_ik = 0 keyed (they stay FK).
"""
import bpy, sys, math
from mathutils import Vector, Matrix

out = sys.argv[sys.argv.index("--") + 1]
rig = bpy.data.objects["surfer_rig"]
arm = rig.data
sc = bpy.context.scene
ad = rig.animation_data
SIDES = (".L", ".R")

# ---------------------------------------------------------------- the poses to convert: (action, frame)
poses = [(a, 1) for a in bpy.data.actions if a.name.startswith("key_") and a.name != "key_poses"]
if "key_poses" in bpy.data.actions:
    poses += [(bpy.data.actions["key_poses"], m.frame) for m in sorted(sc.timeline_markers, key=lambda m: m.frame)]
start_action = ad.action

# ---------------------------------------------------------------- record each pose's FK limbs (armature space)
rig["arm_ik"] = 0.0
pb = rig.pose.bones
rec = []
for act, f in poses:
    ad.action = act
    sc.frame_set(f)
    r = {"leg_ik": float(rig.get("leg_ik", 0.0))}
    for s in SIDES:
        r["hand" + s] = pb["DEF-hand" + s].matrix.copy()
        r["elbow" + s] = pb["DEF-forearm" + s].head.copy()
        r["shoulder" + s] = pb["DEF-upperarm" + s].head.copy()
        r["foot" + s] = pb["DEF-foot" + s].matrix.copy()
        r["knee" + s] = pb["DEF-shin" + s].head.copy()
        r["hip" + s] = pb["DEF-thigh" + s].head.copy()
    rec.append(r)

# ---------------------------------------------------------------- arm IK bones
bpy.context.view_layer.objects.active = rig
rig.select_set(True)
bpy.ops.object.mode_set(mode="EDIT")
eb = arm.edit_bones
for s in SIDES:
    for n in ("IK-hand" + s, "POLE-elbow" + s):
        if n in eb:
            eb.remove(eb[n])
    h = eb["DEF-hand" + s]
    ik = eb.new("IK-hand" + s)
    ik.head, ik.tail, ik.roll = h.head.copy(), h.tail.copy(), h.roll
    ik.parent, ik.use_deform = eb["board"], False
    p = eb.new("POLE-elbow" + s)
    p.head = eb["DEF-forearm" + s].head + Vector((0, 0.4, 0))   # behind the elbow (she faces -Y)
    p.tail = p.head + Vector((0, 0, 0.08))
    p.parent, p.use_deform = eb["board"], False
bpy.ops.object.mode_set(mode="OBJECT")
pb = rig.pose.bones

rig["arm_ik"] = 0.0
rig.id_properties_ui("arm_ik").update(min=0.0, max=1.0, description="Hands placed by IK-hand / POLE-elbow (1) or posed FK (0)")


def drive(c, prop):
    fc = c.driver_add("influence")
    fc.driver.type = "AVERAGE"
    v = fc.driver.variables.new()
    v.name = prop
    v.targets[0].id = rig
    v.targets[0].data_path = f'["{prop}"]'
    while len(fc.keyframe_points):
        fc.keyframe_points.remove(fc.keyframe_points[0])
    for m in list(fc.modifiers):
        fc.modifiers.remove(m)


for s in SIDES:
    for bn in ("DEF-forearm" + s, "DEF-hand" + s):
        for c in list(pb[bn].constraints):
            if c.name.startswith("arm_"):
                pb[bn].constraints.remove(c)
    c = pb["DEF-forearm" + s].constraints.new("IK")
    c.name = "arm_ik"
    c.target, c.subtarget = rig, "IK-hand" + s
    c.pole_target, c.pole_subtarget = rig, "POLE-elbow" + s
    c.chain_count = 2
    drive(c, "arm_ik")
    c2 = pb["DEF-hand" + s].constraints.new("COPY_ROTATION")
    c2.name = "arm_hand"
    c2.target, c2.subtarget = rig, "IK-hand" + s
    drive(c2, "arm_ik")
    for n in ("IK-hand" + s, "POLE-elbow" + s):
        pb[n].rotation_mode = "QUATERNION"
    pb["POLE-elbow" + s].lock_rotation = (True, True, True)
    pb["POLE-elbow" + s].lock_rotation_w = True
for s in SIDES:
    pb["POLE-knee" + s].lock_rotation = (True, True, True)
    pb["POLE-knee" + s].lock_rotation_w = True


def bend_out(root, mid, end, fallback):
    """Which way the joint at `mid` sticks out of the line root-end (the pole goes that way)."""
    axis = (end - root).normalized()
    d = mid - root
    o = d - axis * d.dot(axis)
    return o.normalized() if o.length > 0.01 else fallback


def place_limb(r, s, limb, fit=True):
    """Key the limb's IK handle and pole where the recorded FK pose had the hand / foot and the joint."""
    if limb == "arm":
        ikn, pn, end, mid, root, fb, prop = "IK-hand", "POLE-elbow", "hand", "elbow", "shoulder", Vector((0, 1, 0)), "arm_ik"
    else:
        ikn, pn, end, mid, root, fb, prop = "IK-foot", "POLE-knee", "foot", "knee", "hip", Vector((0, -1, 0)), "leg_ik"
    ik, pole = pb[ikn + s], pb[pn + s]
    ik.matrix = r[end + s]
    bpy.context.view_layer.update()
    tip = r[end + s].translation
    base = r[mid + s] + bend_out(r[root + s], r[mid + s], tip, fb) * 0.4 - r[root + s]
    axis = (tip - r[root + s]).normalized()
    rest = arm.bones[pn + s].matrix_local.to_3x3().to_4x4()
    chain = "DEF-forearm" if limb == "arm" else "DEF-shin"

    def miss(phi):   # the pole swung phi degrees about the root-tip line: how far the IK joint lands from the FK one
        pole.matrix = Matrix.Translation(r[root + s] + Matrix.Rotation(math.radians(phi), 3, axis) @ base) @ rest
        bpy.context.view_layer.update()
        return (pb[chain + s].head - r[mid + s]).length
    if not fit:
        miss(0.0)
        return
    best = min(range(-180, 180, 5), key=miss)
    best = min((best + d * 0.25 for d in range(-20, 21)), key=miss)
    miss(best)


def key_limb(s, limb, f):
    ikn, pn = ("IK-hand", "POLE-elbow") if limb == "arm" else ("IK-foot", "POLE-knee")
    for n in (ikn + s, pn + s):
        g = n
        pb[n].keyframe_insert("location", frame=f, group=g)
        pb[n].keyframe_insert("rotation_quaternion", frame=f, group=g)


# ---------------------------------------------------------------- the arms' pole angle: the one that puts the IK elbow on the FK one
def elbow_miss(s, angle, r):
    pb["DEF-forearm" + s].constraints["arm_ik"].pole_angle = math.radians(angle)
    bpy.context.view_layer.update()
    return (pb["DEF-forearm" + s].head - r["elbow" + s]).length


ad.action = None   # search on the stance (the first marker), arms only
for b in pb:
    b.location, b.rotation_quaternion, b.scale = (0, 0, 0), (1, 0, 0, 0), (1, 1, 1)
sk = next((k for k, (a, f) in enumerate(poses) if a.name == "key_poses"), 0)
act0, f0 = poses[sk]
ad.action = act0
sc.frame_set(f0)
rig["arm_ik"] = 1.0
for s in SIDES:
    place_limb(rec[sk], s, "arm", fit=False)
    best = min(range(-180, 180, 5), key=lambda a: elbow_miss(s, a, rec[sk]))
    best = min(range(best - 5, best + 6), key=lambda a: elbow_miss(s, a, rec[sk]))
    print(f"[ctrl] arm pole angle {s}: {best} deg, elbow {elbow_miss(s, best, rec[sk]) * 1000:.1f} mm off", flush=True)

# ---------------------------------------------------------------- key the handles into every pose
for (act, f), r in zip(poses, rec):
    ad.action = act
    sc.frame_set(f)
    rig["arm_ik"] = 1.0
    for s in SIDES:
        place_limb(r, s, "arm")
        key_limb(s, "arm", f)
    rig.keyframe_insert('["arm_ik"]', frame=f)
    if r["leg_ik"] < 0.5:   # FK legs (walk): onto the foot handles too
        rig["leg_ik"] = 1.0
        for s in SIDES:
            place_limb(r, s, "leg")
            key_limb(s, "leg", f)
        rig.keyframe_insert('["leg_ik"]', frame=f)


def fcurves(a):
    return [fc for L in a.layers for st in L.strips for cb in st.channelbags for fc in cb.fcurves]


if "key_poses" in bpy.data.actions:
    for fc in fcurves(bpy.data.actions["key_poses"]):
        for kp in fc.keyframe_points:
            kp.interpolation = "CONSTANT"
for a in bpy.data.actions:   # the animations stay FK in the arms
    if not a.name.startswith("key_") and rig.name and any(fc.data_path.startswith("pose.bones") for fc in fcurves(a)):
        ad.action = a
        rig["arm_ik"] = 0.0
        rig.keyframe_insert('["arm_ik"]', frame=int(a.frame_range[0]))

# ---------------------------------------------------------------- check: every pose looks as it did
worst = 0.0
for (act, f), r in zip(poses, rec):
    ad.action = act
    sc.frame_set(f)
    for s in SIDES:
        e = {"hand": (pb["DEF-hand" + s].matrix.translation - r["hand" + s].translation).length,
             "elbow": (pb["DEF-forearm" + s].head - r["elbow" + s]).length,
             "foot": (pb["DEF-foot" + s].matrix.translation - r["foot" + s].translation).length,
             "knee": (pb["DEF-shin" + s].head - r["knee" + s]).length}
        if max(e.values()) > 0.005:
            print(f"[ctrl]   {act.name}@{f}{s}: " + ", ".join(f"{k} {v * 1000:.0f} mm" for k, v in e.items()), flush=True)
        worst = max(worst, *e.values())
print(f"[ctrl] converted {len(poses)} poses, worst joint {worst * 1000:.1f} mm from the FK pose", flush=True)

# ---------------------------------------------------------------- widgets (shapes drawn in armature space, stored in bone space)
wcol = bpy.data.collections.get("WGT_surfer") or bpy.data.collections.new("WGT_surfer")
if wcol.name not in sc.collection.children:
    sc.collection.children.link(wcol)
for o in list(wcol.objects):
    bpy.data.objects.remove(o)


def ring(c, n, r, seg=24):
    n = n.normalized()
    a = n.orthogonal().normalized()
    b = n.cross(a)
    pts = [c + (a * math.cos(t) + b * math.sin(t)) * r for t in (2 * math.pi * k / seg for k in range(seg))]
    return pts, [(k, (k + 1) % seg) for k in range(seg)]


def join(*shapes):
    P, E = [], []
    for p, e in shapes:
        o = len(P)
        P += p
        E += [(i + o, j + o) for i, j in e]
    return P, E


def box(c, x, y, z):
    P = [c + Vector((sx * x, sy * y, sz * z)) for sx in (-1, 1) for sy in (-1, 1) for sz in (-1, 1)]
    E = [(i, j) for i in range(8) for j in range(i + 1, 8) if bin(i ^ j).count("1") == 1]
    return P, E


def diamond(c, r):
    P = [c + Vector(v) * r for v in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))]
    return P, [(i, j) for i in range(6) for j in range(i + 1, 6) if i // 2 != j // 2]


def poly(pts, closed=True):
    n = len(pts)
    return pts, [(k, (k + 1) % n) for k in range(n if closed else n - 1)]


def shape(bone_name, pe, width=2.0):
    P, E = pe
    bone = arm.bones[bone_name]
    inv = bone.matrix_local.inverted()
    me = bpy.data.meshes.new("WGT-" + bone_name)
    me.from_pydata([inv @ p for p in P], E, [])
    o = bpy.data.objects.new("WGT-" + bone_name, me)
    wcol.objects.link(o)
    p = pb[bone_name]
    p.custom_shape = o
    p.use_custom_shape_bone_size = False
    if hasattr(p, "custom_shape_wire_width"):
        p.custom_shape_wire_width = width


B = arm.bones


def mid(n, t=0.5):
    return B[n].head_local.lerp(B[n].tail_local, t)


def along(n):
    return (B[n].tail_local - B[n].head_local)


Z = Vector((0, 0, 1))
shape("root", join(ring(Vector((0, 0, 0)), Z, 1.5, 48), poly([Vector((1.5, 0, 0)), Vector((1.8, 0, 0))], False)), 2.5)
bh = B["board"].head_local
shape("board", join(poly([bh + Vector(v) for v in ((-1.2, -0.38, 0), (1.05, -0.38, 0), (1.3, 0, 0), (1.05, 0.38, 0), (-1.2, 0.38, 0))]),
                    poly([bh + Vector((0.6, 0, 0.01)), bh + Vector((1.0, 0, 0.01)), bh + Vector((0.85, 0.1, 0.01)),
                          bh + Vector((1.0, 0, 0.01)), bh + Vector((0.85, -0.1, 0.01))], False)), 2.5)
shape("DEF-hips", join(ring(B["DEF-hips"].head_local, Z, 0.24, 32), ring(B["DEF-hips"].head_local, Z, 0.22, 32)), 2.5)
for n, r in (("DEF-spine.01", 0.17), ("DEF-spine.02", 0.17), ("DEF-chest", 0.2), ("DEF-neck", 0.07)):
    shape(n, ring(mid(n), along(n), r))
shape("DEF-head", ring(mid("DEF-head", 0.4), along("DEF-head"), 0.13))
for s in SIDES:
    shape("DEF-clavicle" + s, ring(mid("DEF-clavicle" + s, 0.7), along("DEF-clavicle" + s), 0.05))
    shape("DEF-upperarm" + s, ring(mid("DEF-upperarm" + s), along("DEF-upperarm" + s), 0.06))
    shape("DEF-forearm" + s, ring(mid("DEF-forearm" + s), along("DEF-forearm" + s), 0.05))
    shape("DEF-hand" + s, ring(mid("DEF-hand" + s), along("DEF-hand" + s), 0.05))
    shape("IK-hand" + s, box(mid("IK-hand" + s), 0.055, 0.055, 0.055), 2.5)
    shape("POLE-elbow" + s, diamond(B["POLE-elbow" + s].head_local, 0.035))
    shape("POLE-knee" + s, diamond(B["POLE-knee" + s].head_local, 0.045))
    ank, toe = B["DEF-foot" + s].head_local, B["DEF-toe" + s].tail_local
    fwd = (toe - ank)
    fwd.z = 0
    fwd.normalize()
    side = fwd.cross(Z)
    g = min(ank.z, toe.z) - 0.005
    heel = ank - fwd * 0.07
    shape("IK-foot" + s, poly([Vector((p.x, p.y, g)) for p in (heel + side * 0.05, toe + fwd * 0.02 + side * 0.055,
                                                              toe + fwd * 0.02 - side * 0.055, heel - side * 0.05)]), 2.5)
    shape("DEF-toe" + s, ring(mid("DEF-toe" + s), along("DEF-toe" + s), 0.04))
    for b in B:
        if b.name.endswith(s) and b.name.startswith(("DEF-thumb", "DEF-index", "DEF-middle", "DEF-ring", "DEF-pinky")):
            shape(b.name, ring(mid(b.name), along(b.name), 0.012), 1.5)
wcol.hide_viewport = True
wcol.hide_render = True
for o in wcol.objects:
    o.hide_viewport = True

# ---------------------------------------------------------------- bone collections and colours
for c in list(arm.collections_all):
    arm.collections.remove(c)
groups = {
    "Root & board": lambda n: n in ("root", "board"),
    "Torso": lambda n: n in ("DEF-hips", "DEF-spine.01", "DEF-spine.02", "DEF-chest", "DEF-neck", "DEF-head") or n.startswith("DEF-clavicle"),
    "Arm IK": lambda n: n.startswith(("IK-hand", "POLE-elbow")),
    "Leg IK": lambda n: n.startswith(("IK-foot", "POLE-knee", "DEF-toe")),
    "Fingers": lambda n: n.startswith(("DEF-thumb", "DEF-index", "DEF-middle", "DEF-ring", "DEF-pinky")),
    "Arm FK": lambda n: n.startswith(("DEF-upperarm", "DEF-forearm", "DEF-hand")),
    "Leg mechanics": lambda n: n.startswith(("DEF-thigh", "DEF-shin", "DEF-foot")),
    "Jiggle": lambda n: n.startswith("JIG-"),
}
cols = {k: arm.collections.new(k) for k in groups}
other = None
for b in B:
    k = next((k for k, f in groups.items() if f(b.name)), None)
    if k is None:
        other = other or arm.collections.new("Other")
        other.assign(b)
    else:
        cols[k].assign(b)
    pal = "THEME04" if b.name.endswith(".L") else "THEME01" if b.name.endswith(".R") else "THEME09"
    if b.name in ("root", "board"):
        pal = "THEME03"
    b.color.palette = pal
    pb[b.name].color.palette = pal
for k in ("Arm FK", "Leg mechanics", "Jiggle"):
    cols[k].is_visible = False
if other:
    other.is_visible = False

rig.show_in_front = True
arm.display_type = "OCTAHEDRAL"
arm.show_names = False

# ---------------------------------------------------------------- open on the poses, in pose mode
ad.action = start_action
sc.frame_set(sc.frame_start)
for o in bpy.context.selected_objects:
    o.select_set(False)
rig.select_set(True)
bpy.context.view_layer.objects.active = rig
bpy.ops.object.mode_set(mode="POSE")
bpy.ops.wm.save_as_mainfile(filepath=out, copy=False)
print("[ctrl] SAVED", out, flush=True)
