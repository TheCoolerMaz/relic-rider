"""The surf clips from the designer's key poses (read_poses.py), each pose a loop.

Usage: blender -b surfer_rigged.blend -P pose_loops.py -- <poses.json>
Saves in place, replacing surf_anims.py's clips (run it after surf_anims.py; then export_surfer.py). Every clip is
plain FK with leg_ik keyed 0: the poses come IK-solved from the posing file, and the game pins the feet itself.

  surf_stance, surf_right, surf_left, surf_up, surf_down   the poses stance, turn_right, turn_left, up, down as
      LOOP frames (24 fps, LOOP_S seconds), all in step: a breath (hips up and down BREATH_M, the chest opening
      CHEST_DEG) on every one, and on the four leans the pose pulsing PULSE deeper and shallower than as set. The game
      adds a lean as (lean clip - stance) at the same time, so the breath isn't doubled and the pulse is what's added.
  surf_flip   the flip as before (crouch, pop, tucked backflip about the waist, land; 37 frames, the board spun by
      the script), the body from the poses: stance -> flip_crouch -> flip_apex (the tuck) -> flip_crouch -> stance.
walk_contact isn't used (the game has no walk).
"""
import bpy, json, math, sys
from mathutils import Matrix, Quaternion, Vector

poses = json.load(open(sys.argv[sys.argv.index("--") + 1]))
LOOP_S, FPS = 2.0, 24
BREATH_M, CHEST_DEG, PULSE = 0.010, 1.5, 0.08
CLIPS = {"surf_stance": "stance", "surf_right": "turn_right", "surf_left": "turn_left", "surf_up": "up", "surf_down": "down"}

rig = bpy.data.objects["surfer_rig"]
arm = rig.data
pb = rig.pose.bones
sc = bpy.context.scene
sc.render.fps = FPS
rig.animation_data_create()
rig["jiggle"] = 0.0
X, Y, Z = Vector((1, 0, 0)), Vector((0, 1, 0)), Vector((0, 0, 1))


def local(pose, n):
    v = poses[pose]["bones"][n]
    return Vector(v[:3]), Quaternion(v[3:7]), v[7]


def power(q, k):
    """q's turn scaled by k (k may pass 1)."""
    ax, ang = q.to_axis_angle()
    return Quaternion(ax, ang * k)


def set_local(n, t, q, s):
    b = pb[n]
    b.location = t
    b.scale = (s, s, s)
    if b.rotation_mode == "QUATERNION":
        b.rotation_quaternion = q
    else:
        b.rotation_euler = q.to_euler(b.rotation_mode, b.rotation_euler)


def blend(a, b, k):
    """Each bone from pose a toward pose b by k."""
    for n in poses[a]["bones"]:
        ta, qa, sa = local(a, n)
        tb, qb, sb = local(b, n)
        d = qa.inverted() @ qb
        set_local(n, ta + (tb - ta) * k, qa @ power(d, k), sa + (sb - sa) * k)


def blend_onto(b, k):
    """Each bone from where it is now toward pose b by k."""
    for n in poses[b]["bones"]:
        tb, qb, sb = local(b, n)
        cur_t = pb[n].location.copy()
        cur_s = pb[n].scale.x
        cur_q = pb[n].rotation_quaternion.copy() if pb[n].rotation_mode == "QUATERNION" else pb[n].rotation_euler.to_quaternion()
        set_local(n, cur_t.lerp(tb, k), cur_q.slerp(qb, k), cur_s + (sb - cur_s) * k)


def turn(n, R):
    """Turn bone n by the armature-space rotation R about its head."""
    bpy.context.view_layer.update()
    M = pb[n].matrix.copy()
    h = M.translation.copy()
    pb[n].matrix = Matrix.Translation(h) @ R @ Matrix.Translation(-h) @ M


def move(n, d):
    bpy.context.view_layer.update()
    pb[n].matrix = Matrix.Translation(d) @ pb[n].matrix


def breathe(phase):
    move("DEF-hips", Z * (BREATH_M * math.sin(phase)))
    turn("DEF-chest", Matrix.Rotation(math.radians(-CHEST_DEG * math.sin(phase)), 4, X))   # the chest lifts as she rises


def key_all(f):
    bpy.context.view_layer.update()
    for b in pb:
        if b.name.startswith(("DEF-", "JIG-", "IK-", "POLE-")) or b.name == "board":
            b.keyframe_insert("location", frame=f)
            b.keyframe_insert("rotation_quaternion" if b.rotation_mode == "QUATERNION" else "rotation_euler", frame=f)
            b.keyframe_insert("scale", frame=f)
    rig["leg_ik"] = 0.0
    rig.keyframe_insert('["leg_ik"]', frame=f)


def new_action(name):
    if name in bpy.data.actions:
        bpy.data.actions.remove(bpy.data.actions[name])
    a = bpy.data.actions.new(name)
    a.use_fake_user = True
    rig.animation_data.action = a
    return a


def finish(a, f0, f1):
    a.use_frame_range = True
    a.frame_start, a.frame_end = f0, f1
    a.use_cyclic = True
    for fc in [fc for L in a.layers for st in L.strips for cb in st.channelbags for fc in cb.fcurves]:
        for kp in fc.keyframe_points:
            kp.interpolation = "LINEAR"   # every frame is keyed; the export samples each one


def reset():
    for b in pb:
        b.location = (0, 0, 0)
        b.rotation_quaternion = (1, 0, 0, 0)
        b.rotation_euler = (0, 0, 0)
        b.scale = (1, 1, 1)


N = int(LOOP_S * FPS)            # frames 1..N+1, the last the same as the first (dropped by the export)
for clip, pose in CLIPS.items():
    a = new_action(clip)
    for k in range(N + 1):
        ph = 2 * math.pi * k / N
        reset()
        blend("stance", pose, 1.0 if pose == "stance" else 1.0 + PULSE * math.sin(ph + math.pi / 2))
        breathe(ph)
        key_all(1 + k)
    finish(a, 1, N + 1)
    print(f"[loops] {clip} <- {pose}: {N} frames", flush=True)

# ---------------------------------------------------------------- the flip
PIVOT = Vector((0.0, 0.0, 0.55))


def smooth(x):
    x = max(0.0, min(1.0, x))
    return x * x * (3 - 2 * x)


a = new_action("surf_flip")
prev_e = None
board_m = arm.bones["board"].matrix_local.to_3x3()
for f in range(1, 38):
    t = f - 1
    crouch = smooth(t / 6) * (1 - smooth((t - 6) / 3)) + smooth((t - 26) / 3) * (1 - smooth((t - 31) / 5))
    tuck = smooth((t - 9) / 4) * (1 - smooth((t - 22) / 4))
    spin = smooth((t - 9) / 16)
    lift = math.sin(math.pi * max(0.0, min(1.0, (t - 8) / 19))) * 0.9
    reset()
    blend("stance", "flip_crouch", crouch)
    if tuck > 0:
        blend_onto("flip_apex", tuck)
    Mb = Matrix.Translation(Vector((0, 0, lift)) + PIVOT) @ Matrix.Rotation(math.radians(-360.0 * spin), 4, Y) @ Matrix.Translation(-PIVOT)
    bb = pb["board"]
    bb.location = board_m.inverted() @ Mb.translation
    R = (board_m.inverted() @ Mb.to_3x3() @ board_m)
    if bb.rotation_mode == "QUATERNION":
        bb.rotation_quaternion = R.to_quaternion()
    else:
        e = R.to_euler(bb.rotation_mode, prev_e) if prev_e else R.to_euler(bb.rotation_mode)
        prev_e = e
        bb.rotation_euler = e
    key_all(f)
finish(a, 1, 37)
print("[loops] surf_flip <- flip_crouch, flip_apex: 37 frames", flush=True)

reset()
rig.animation_data.action = bpy.data.actions["surf_stance"]
sc.frame_start, sc.frame_end = 1, N + 1
sc.frame_set(1)
bpy.ops.wm.save_mainfile()
print("[loops] SAVED", bpy.data.filepath, flush=True)
