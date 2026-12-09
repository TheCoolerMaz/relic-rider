"""Surf poses for the surfer: a board bone, leg IK that pins the feet to the deck, and six actions.

    blender -b surfer_rigged.blend -P surf_anims.py -- <out.blend>

Run after rig_surfer.py and add_walk.py (rerunnable: it removes what an earlier run added). Adds to surfer_rig:
  board         non-deform bone at the board's centre (Blender +X = the board's nose, the rider's left: a
                regular stance, left foot forward, facing the right rail; deck top at z 0.0425 like the game's
                board). DEF-hips hangs off it, so every clip is in board space and a clip can move the board.
  IK-foot.L/.R  foot targets on the deck (children of board); DEF-shin has a 2-bone IK onto them with a knee
  POLE-knee.*   pole, DEF-foot copies their rotation. The rig's `leg_ik` property (0..1) drives all of it;
                the surf actions key it to 1, `walk` and `jiggle_test` to 0.
  board_ref     a stand-in board mesh (hidden in renders), parented to the board bone, to pose against.
Actions (24 fps), all with the feet on the deck by IK:
  surf_stance   crouched stance, a slow breath (frames 1-49, loops)
  surf_right    leaning over the toes (the right rail): full strength of a right carve (1 frame)
  surf_left     sitting back over the heels: a left carve (1 frame)
  surf_up       weight on the back foot, nose up (1 frame)
  surf_down     weight on the front foot, nose down (1 frame)
  surf_flip     crouch, pop, a tucked backflip with the board, land (frames 1-37)
export_surfer.py bakes them (IK evaluated) for the game.
"""
import math
import sys

import bmesh
import bpy
from mathutils import Matrix, Vector

out_path = sys.argv[sys.argv.index("--") + 1]
DECK = 0.0425
X, Y, Z = Vector((1, 0, 0)), Vector((0, 1, 0)), Vector((0, 0, 1))

rig = bpy.data.objects["surfer_rig"]
arm = rig.data
sc = bpy.context.scene
for a in [a for a in bpy.data.actions if a.name.startswith("surf_")]:
    bpy.data.actions.remove(a)
for o in [o for o in bpy.data.objects if o.name == "board_ref"]:
    bpy.data.objects.remove(o)
rig.animation_data_create()
rig.animation_data.action = None

# ---------------------------------------------------------------- bones
bpy.context.view_layer.objects.active = rig
for o in bpy.context.selected_objects:
    o.select_set(False)
rig.select_set(True)
bpy.ops.object.mode_set(mode="EDIT")
eb = arm.edit_bones
for n in ("IK-foot.L", "IK-foot.R", "POLE-knee.L", "POLE-knee.R"):
    if n in eb:
        eb.remove(eb[n])
if "board" not in eb:
    b = eb.new("board")
    b.head, b.tail = Vector((0, 0, 0)), Vector((0, 0, 0.25))
    b.roll = 0.0
    b.parent = eb["root"]
    b.use_deform = False
eb["DEF-hips"].parent = eb["board"]
for s in (".L", ".R"):
    f = eb["DEF-foot" + s]
    ik = eb.new("IK-foot" + s)
    ik.head, ik.tail, ik.roll = f.head.copy(), f.tail.copy(), f.roll
    ik.parent = eb["board"]
    ik.use_deform = False
    kn = eb["DEF-shin" + s].head
    p = eb.new("POLE-knee" + s)
    p.head = kn + Vector((0, -0.5, 0))
    p.tail = p.head + Vector((0, 0, 0.08))
    p.parent = eb["board"]
    p.use_deform = False
bpy.ops.object.mode_set(mode="OBJECT")
pb = rig.pose.bones

# ---------------------------------------------------------------- IK, switched by leg_ik
rig["leg_ik"] = 0.0
rig.id_properties_ui("leg_ik").update(min=0.0, max=1.0, description="Feet pinned to the board by IK (surf actions)")


def drive(c, prop="leg_ik"):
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


for s in (".L", ".R"):
    for bn in ("DEF-shin" + s, "DEF-foot" + s):
        for c in list(pb[bn].constraints):
            if c.name.startswith("surf_"):
                pb[bn].constraints.remove(c)
    c = pb["DEF-shin" + s].constraints.new("IK")
    c.name = "surf_ik"
    c.target, c.subtarget = rig, "IK-foot" + s
    c.pole_target, c.pole_subtarget = rig, "POLE-knee" + s
    c.chain_count = 2
    drive(c)
    c2 = pb["DEF-foot" + s].constraints.new("COPY_ROTATION")
    c2.name = "surf_foot"
    c2.target, c2.subtarget = rig, "IK-foot" + s
    drive(c2)


def knee_miss(s):
    """With the foot target raised 25 cm (the knee bends), the angle between the knee's way out and the pole's."""
    rig["leg_ik"] = 1.0
    ik = pb["IK-foot" + s]
    ik.location = (0, 0, 0)
    M = ik.matrix.copy()
    M.translation += Vector((0, 0, 0.25))
    ik.matrix = M
    bpy.context.view_layer.update()
    hip = pb["DEF-thigh" + s].head
    ank = pb["DEF-shin" + s].tail
    knee = pb["DEF-shin" + s].head
    pole = pb["POLE-knee" + s].head
    axis = (ank - hip).normalized()

    def out(p):
        d = p - hip
        return (d - axis * d.dot(axis)).normalized()
    ang = out(knee).angle(out(pole))
    ik.location = (0, 0, 0)
    rig["leg_ik"] = 0.0
    bpy.context.view_layer.update()
    return ang


for s in (".L", ".R"):
    c = pb["DEF-shin" + s].constraints["surf_ik"]
    best = min(range(-180, 180, 5), key=lambda a: (setattr(c, "pole_angle", math.radians(a)), knee_miss(s))[1])
    c.pole_angle = math.radians(best)
    print(f"[surf] pole angle {s}: {best} deg (knee {math.degrees(knee_miss(s)):.1f} deg off the pole)", flush=True)

# ---------------------------------------------------------------- the stand-in board
bm = bmesh.new()
bmesh.ops.create_cube(bm, size=1.0)
for v in bm.verts:
    v.co = Vector((v.co.x * 2.43 + (1.23 - 1.2) / 2, v.co.y * 0.8, v.co.z * 0.085))
me = bpy.data.meshes.new("board_ref")
bm.to_mesh(me)
ref = bpy.data.objects.new("board_ref", me)
sc.collection.objects.link(ref)
ref.parent = rig
ref.parent_type = "BONE"
ref.parent_bone = "board"
bb = arm.bones["board"]
ref.matrix_parent_inverse = (rig.matrix_world @ bb.matrix_local @ Matrix.Translation((0, bb.length, 0))).inverted()
ref.hide_render = True
ref.display_type = "WIRE"

# ---------------------------------------------------------------- posing helpers (armature space, about each bone's head)
REST = {}


def reset():
    for b in pb:
        b.rotation_mode = "QUATERNION"
        b.location = (0, 0, 0)
        b.rotation_quaternion = (1, 0, 0, 0)
        b.scale = (1, 1, 1)
    pb["board"].rotation_mode = "XYZ"
    pb["board"].rotation_euler = (0, 0, 0)
    bpy.context.view_layer.update()


def rot(axis, deg):
    return Matrix.Rotation(math.radians(deg), 4, axis)


def turn(n, R):
    """Turn bone n (and its children) by the armature-space rotation R about its head."""
    M = pb[n].matrix.copy()
    h = M.translation.copy()
    pb[n].matrix = Matrix.Translation(h) @ R @ Matrix.Translation(-h) @ M
    bpy.context.view_layer.update()


def move(n, d):
    M = pb[n].matrix.copy()
    pb[n].matrix = Matrix.Translation(d) @ M
    bpy.context.view_layer.update()


def aim(n, d, amount=1.0):
    """Turn bone n so it points along d (the shortest turn), by `amount`."""
    M = pb[n].matrix
    cur = M.to_3x3().col[1].normalized()
    q = cur.rotation_difference(d.normalized())
    q = q.slerp(q.__class__(), 1.0 - amount) if amount < 1 else q
    turn(n, q.to_matrix().to_4x4())


def place(n, p, yaw_deg):
    """An IK foot target: its head at p, turned by yaw about the deck's normal (+ = toes toward the nose)."""
    M = arm.bones[n].matrix_local.copy()
    R = rot(Z, yaw_deg)
    M = R @ M
    M.translation = p
    pb[n].matrix = M
    bpy.context.view_layer.update()


rest_ankle = {s: arm.bones["DEF-foot" + s].head_local.copy() for s in (".L", ".R")}
rest_toe = {s: arm.bones["DEF-toe" + s].tail_local.copy() for s in (".L", ".R")}
sole_z = min(v.co.z for v in bpy.data.objects["surfer"].data.vertices)
ANKLE_UP = rest_ankle[".L"].z - sole_z          # ankle height above the sole
FOOT_BACK = (rest_ankle[".L"] - rest_toe[".L"]).y * 0.45   # ankle sits this far behind the foot's middle (+Y)
hips_rest = arm.bones["DEF-thigh.L"].head_local.copy()
hips_rest.x = 0.0

# the stance, in board space (+X nose, -Y the right rail the rider faces)
FEET = {".L": (Vector((0.27, FOOT_BACK, DECK + ANKLE_UP)), 18.0), ".R": (Vector((-0.27, FOOT_BACK, DECK + ANKLE_UP)), -6.0)}


def stance(drop=0.19, breathe=0.0):
    reset()
    rig["leg_ik"] = 1.0
    for s, (p, yaw) in FEET.items():
        place("IK-foot" + s, p, yaw)
        kn_dir = Vector((0.55 if s == ".L" else 0.25, -1.0, 0.0)).normalized()
        pb["POLE-knee" + s].matrix = Matrix.Translation(p + kn_dir * 0.7 + Vector((0, 0, 0.35))) @ arm.bones["POLE-knee" + s].matrix_local.to_3x3().to_4x4()
    bpy.context.view_layer.update()
    # hips: down into the crouch, centred between the feet, the pelvis opened a little to the nose
    move("DEF-hips", Vector((0.0, 0.03, DECK - drop + breathe)))
    turn("DEF-hips", rot(Z, 14) @ rot(X, 8))
    turn("DEF-spine.01", rot(X, 6))
    turn("DEF-spine.02", rot(Z, 10) @ rot(X, 6))
    turn("DEF-chest", rot(Z, 14) @ rot(X, 2 - breathe * 40))
    turn("DEF-neck", rot(Z, 20) @ rot(X, -8))
    turn("DEF-head", rot(Z, 26) @ rot(X, -14))
    # arms out for balance: the front arm toward the nose, the back arm toward the tail
    aim("DEF-upperarm.L", Vector((0.9, -0.25, -0.38)))
    aim("DEF-forearm.L", Vector((0.95, -0.3, -0.05)))
    aim("DEF-hand.L", Vector((0.95, -0.25, -0.1)))
    aim("DEF-upperarm.R", Vector((-0.8, -0.1, -0.55)))
    aim("DEF-forearm.R", Vector((-0.75, -0.35, -0.5)))
    aim("DEF-hand.R", Vector((-0.7, -0.35, -0.6)))
    curl(25)


def curl(deg):
    """Fingers relaxed: each finger bone turns toward the palm by deg."""
    for s in (".L", ".R"):
        hand = pb["DEF-hand" + s].matrix.to_3x3()
        for n in ("index", "middle", "ring", "pinky"):
            for k in (1, 2, 3):
                b = f"DEF-{n}.0{k}{s}"
                M = pb[b].matrix.to_3x3()
                side = M.col[0].normalized()
                # the curl turns about the finger's own side axis toward the palm (the hand's -Z)
                palm = -hand.col[2].normalized()
                ang = deg if M.col[1].cross(palm).dot(side) > 0 else -deg
                turn(b, Matrix.Rotation(math.radians(ang), 4, side))


def key_all(frame):
    for b in pb:
        if b.name.startswith(("DEF-", "IK-", "POLE-")) or b.name == "board":
            b.keyframe_insert("location", frame=frame)
            b.keyframe_insert("rotation_euler" if b.rotation_mode == "XYZ" else "rotation_quaternion", frame=frame)
    rig.keyframe_insert('["leg_ik"]', frame=frame)


def new_action(name, frames=None):
    a = bpy.data.actions.new(name)
    a.use_fake_user = True
    rig.animation_data.action = a
    return a


def finish(a, f0, f1, cyclic):
    a.use_frame_range = True
    a.frame_start, a.frame_end = f0, f1
    a.use_cyclic = cyclic
    rig.animation_data.action = None


# ---------------------------------------------------------------- the clips
a = new_action("surf_stance")
for f, br in ((1, 0.0), (13, 0.012), (25, 0.0), (37, -0.008), (49, 0.0)):
    stance(breathe=br)
    key_all(f)
finish(a, 1, 49, True)


def pose_clip(name, fn):
    a = new_action(name)
    stance()
    fn()
    key_all(1)
    finish(a, 1, 1, False)


def right():   # over the toes: hips toward the rail the rider faces, lower, leaning out
    move("DEF-hips", Vector((0.0, -0.08, -0.05)))
    turn("DEF-hips", rot(X, 14))
    turn("DEF-chest", rot(X, 6))
    aim("DEF-upperarm.R", Vector((-0.75, -0.45, -0.3)))
    aim("DEF-upperarm.L", Vector((0.85, -0.45, -0.2)))


def left():    # over the heels: sitting back, arms reaching forward over the toes
    move("DEF-hips", Vector((0.0, 0.07, -0.04)))
    turn("DEF-hips", rot(X, -16))
    turn("DEF-spine.02", rot(X, 8))
    turn("DEF-chest", rot(X, 8))
    aim("DEF-upperarm.L", Vector((0.6, -0.7, -0.15)))
    aim("DEF-forearm.L", Vector((0.5, -0.85, 0.0)))
    aim("DEF-upperarm.R", Vector((-0.45, -0.75, -0.35)))
    aim("DEF-forearm.R", Vector((-0.2, -0.9, -0.3)))


def up():      # weight on the back foot (the tail, -X), the front arm high
    move("DEF-hips", Vector((-0.08, 0.0, -0.02)))
    turn("DEF-hips", rot(Y, -9))
    turn("DEF-chest", rot(Y, -7))
    aim("DEF-upperarm.L", Vector((0.75, -0.2, 0.35)))
    aim("DEF-forearm.L", Vector((0.7, -0.2, 0.55)))
    aim("DEF-upperarm.R", Vector((-0.7, -0.1, -0.65)))


def down():    # weight on the front foot (the nose, +X), low, arms back
    move("DEF-hips", Vector((0.08, 0.0, -0.07)))
    turn("DEF-hips", rot(Y, 10))
    turn("DEF-spine.02", rot(Y, 6))
    turn("DEF-chest", rot(Y, 6))
    aim("DEF-upperarm.L", Vector((0.5, -0.2, -0.85)))
    aim("DEF-upperarm.R", Vector((-0.85, 0.15, -0.3)))
    aim("DEF-forearm.R", Vector((-0.9, 0.2, -0.1)))


pose_clip("surf_right", right)
pose_clip("surf_left", left)
pose_clip("surf_up", up)
pose_clip("surf_down", down)

# the flip: keyed every frame
PIVOT = Vector((0.0, 0.0, 0.55))


def smooth(x):
    x = max(0.0, min(1.0, x))
    return x * x * (3 - 2 * x)


a = new_action("surf_flip")
prev_e = None
for f in range(1, 38):
    t = f - 1                     # 0..36
    crouch = smooth(t / 6) * (1 - smooth((t - 6) / 3)) + smooth((t - 26) / 3) * (1 - smooth((t - 31) / 5))
    tuck = smooth((t - 9) / 4) * (1 - smooth((t - 22) / 4))
    spin = smooth((t - 9) / 16)  # 0..1 over frames 10-26
    lift = math.sin(math.pi * max(0.0, min(1.0, (t - 8) / 19))) * 0.9
    stance(drop=0.19 + 0.12 * crouch + 0.14 * tuck)
    if tuck > 0:
        turn("DEF-hips", rot(X, 18 * tuck))
        turn("DEF-chest", rot(X, 14 * tuck))
        aim("DEF-upperarm.L", Vector((0.5, -0.6, -0.65)), tuck)
        aim("DEF-forearm.L", Vector((0.2, -0.2, -0.95)), tuck)
        aim("DEF-upperarm.R", Vector((-0.4, -0.6, -0.7)), tuck)
        aim("DEF-forearm.R", Vector((-0.1, -0.2, -0.95)), tuck)
    if crouch > 0:
        turn("DEF-chest", rot(X, 12 * crouch))
        aim("DEF-upperarm.L", Vector((0.6, 0.2, -0.75)), crouch * 0.7)
        aim("DEF-upperarm.R", Vector((-0.6, 0.2, -0.75)), crouch * 0.7)
    # the board (and so the rider): up and over backwards (nose up) about a point at the rider's waist
    ang = -360.0 * spin
    Mb = Matrix.Translation(Vector((0, 0, lift)) + PIVOT) @ rot(Y, ang) @ Matrix.Translation(-PIVOT)
    e = Mb.to_euler("XYZ", prev_e) if prev_e else Mb.to_euler("XYZ")
    prev_e = e
    pbb = pb["board"]
    loc_local = arm.bones["board"].matrix_local.to_3x3().inverted() @ Mb.translation
    rot_local = (arm.bones["board"].matrix_local.to_3x3().inverted() @ Mb.to_3x3() @ arm.bones["board"].matrix_local.to_3x3())
    pbb.location = loc_local
    pbb.rotation_euler = rot_local.to_euler("XYZ", pbb.rotation_euler)
    key_all(f)
finish(a, 1, 37, True)

# the walk and the bounce test run with the legs free
for name in ("walk", "jiggle_test"):
    if name in bpy.data.actions:
        rig.animation_data.action = bpy.data.actions[name]
        rig["leg_ik"] = 0.0
        rig.keyframe_insert('["leg_ik"]', frame=1)
reset()
rig["leg_ik"] = 1.0
rig.animation_data.action = bpy.data.actions["surf_stance"]
sc.frame_start, sc.frame_end = 1, 49
sc.frame_set(1)
print("[surf] actions:", [a.name for a in bpy.data.actions if a.name.startswith("surf_")], flush=True)
bpy.ops.wm.save_as_mainfile(filepath=out_path)
print("[surf] saved", out_path, flush=True)
