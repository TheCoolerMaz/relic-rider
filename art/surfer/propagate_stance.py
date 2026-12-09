"""Carry hand-made changes to one pose of key_poses onto the others.

Usage:
  blender -b <before.blend> -P propagate_stance.py -- dump <ref.json> [frame]
  blender -b <after.blend>  -P propagate_stance.py -- apply <ref.json> <out.blend> [frame]
`dump` records the pose at `frame` (default 1) as it was before the edits; `apply` takes the edited file, works out
what changed at that frame and puts the same change on every other marker of key_poses:
  FK bones (posture, clavicles, fingers)  the same local change: rotation q * q_before^-1 * q_after (in the bone's
                                          own frame), scale times after / before, location plus the difference
  IK-hand / POLE-elbow                    the same move relative to the chest (the hand's and the pole's offsets in
                                          the chest's frame); the wrist (the hand against its forearm) gets the
                                          same change as on the edited pose
Then each key_<marker> action is re-keyed from key_poses so the single-pose actions match.
"""
import bpy, sys, json
from mathutils import Matrix, Quaternion, Vector

args = sys.argv[sys.argv.index("--") + 1:]
mode, ref = args[0], args[1]
rig = bpy.data.objects["surfer_rig"]
ad = rig.animation_data
sc = bpy.context.scene
pb = rig.pose.bones
SIDES = (".L", ".R")
ARMS = [n + s for s in SIDES for n in ("IK-hand", "POLE-elbow")]


def mat(m):
    return [list(r) for r in m]


def snapshot(frame):
    ad.action = bpy.data.actions["key_poses"]
    sc.frame_set(frame)
    return {
        "local": {p.name: [list(p.location), list(p.rotation_quaternion), list(p.scale)] for p in pb},
        "chest": mat(pb["DEF-chest"].matrix),
        "arm": {n: mat(pb[n].matrix) for n in ARMS},
        "wrist": {s: mat(pb["DEF-forearm" + s].matrix.inverted() @ pb["DEF-hand" + s].matrix) for s in SIDES},
    }


if mode == "dump":
    frame = int(args[2]) if len(args) > 2 else 1
    json.dump(snapshot(frame), open(ref, "w"))
    print("[prop] dumped frame", frame, flush=True)
    sys.exit(0)

out = args[2]
frame0 = int(args[3]) if len(args) > 3 else 1
before = json.load(open(ref))
after = snapshot(frame0)

# ---------------------------------------------------------------- what changed on the edited pose
fk = {}
for name, (l1, q1, s1) in after["local"].items():
    if name in ARMS:
        continue
    l0, q0, s0 = before["local"][name]
    dq = Quaternion(q0).inverted() @ Quaternion(q1)
    dl = Vector(l1) - Vector(l0)
    ds = Vector([b / a if abs(a) > 1e-6 else 1.0 for a, b in zip(s0, s1)])
    if dq.angle > 1e-4 or dl.length > 1e-5 or (ds - Vector((1, 1, 1))).length > 1e-5:
        fk[name] = (dl, dq, ds)
C0, C1 = Matrix(before["chest"]), Matrix(after["chest"])
arm_delta = {}
for n in ARMS:
    r0 = C0.inverted() @ Matrix(before["arm"][n])   # in the chest's frame, before and after
    r1 = C1.inverted() @ Matrix(after["arm"][n])
    arm_delta[n] = r1.translation - r0.translation
wrist_delta = {s: Matrix(before["wrist"][s]).to_quaternion().inverted() @ Matrix(after["wrist"][s]).to_quaternion() for s in SIDES}
print(f"[prop] frame {frame0}: {len(fk)} FK bones changed ({', '.join(sorted(fk))}); arms: " +
      ", ".join(f"{n} {d.length * 100:.1f} cm" for n, d in arm_delta.items()), flush=True)

# ---------------------------------------------------------------- onto every other marker
act = bpy.data.actions["key_poses"]
ad.action = act
for m in sorted(sc.timeline_markers, key=lambda m: m.frame):
    f = m.frame
    if f == frame0:
        continue
    sc.frame_set(f)
    Ck = pb["DEF-chest"].matrix.copy()
    arm_k = {n: pb[n].matrix.copy() for n in ARMS}
    wrist_k = {s: (pb["DEF-forearm" + s].matrix.inverted() @ pb["DEF-hand" + s].matrix).to_quaternion() for s in SIDES}
    for name, (dl, dq, ds) in fk.items():
        p = pb[name]
        p.location = p.location + dl
        p.rotation_quaternion = (p.rotation_quaternion @ dq).normalized()
        p.scale = Vector([a * b for a, b in zip(p.scale, ds)])
        for prop in ("location", "rotation_quaternion", "scale"):
            p.keyframe_insert(prop, frame=f, group=name)
    bpy.context.view_layer.update()
    Ck1 = pb["DEF-chest"].matrix.copy()
    for n in ARMS:
        rel = Ck.inverted() @ arm_k[n]
        pb[n].matrix = Ck1 @ (Matrix.Translation(rel.translation + arm_delta[n]) @ rel.to_quaternion().to_matrix().to_4x4())
        bpy.context.view_layer.update()
    for s in SIDES:   # the IK has placed the forearm; turn the hand so the wrist changes as it did on the edited pose
        n = "IK-hand" + s
        fore = pb["DEF-forearm" + s].matrix
        want = fore.to_quaternion() @ wrist_k[s] @ wrist_delta[s]
        pb[n].matrix = Matrix.Translation(pb[n].matrix.translation) @ want.to_matrix().to_4x4()
        bpy.context.view_layer.update()
    for n in ARMS:
        pb[n].keyframe_insert("location", frame=f, group=n)
        pb[n].keyframe_insert("rotation_quaternion", frame=f, group=n)
    print(f"[prop] {m.name} (frame {f}) updated", flush=True)

for L in act.layers:
    for st in L.strips:
        for cb in st.channelbags:
            for fc in cb.fcurves:
                for kp in fc.keyframe_points:
                    kp.interpolation = "CONSTANT"

# ---------------------------------------------------------------- the single-pose actions follow key_poses
for m in sc.timeline_markers:
    single = bpy.data.actions.get("key_" + m.name)
    if not single:
        continue
    ad.action = act
    sc.frame_set(m.frame)
    vals = {p.name: (p.location.copy(), p.rotation_quaternion.copy(), p.scale.copy()) for p in pb}
    props = {k: rig[k] for k in ("leg_ik", "arm_ik") if k in rig}
    ad.action = single
    for p in pb:
        p.location, p.rotation_quaternion, p.scale = vals[p.name]
        for prop in ("location", "rotation_quaternion", "scale"):
            p.keyframe_insert(prop, frame=1, group=p.name)
    for k, v in props.items():
        rig[k] = v
        rig.keyframe_insert(f'["{k}"]', frame=1)

ad.action = act
sc.frame_set(frame0)
bpy.ops.wm.save_as_mainfile(filepath=out, copy=False)
print("[prop] SAVED", out, flush=True)
