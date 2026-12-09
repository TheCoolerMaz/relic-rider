"""Reads the designer's key poses out of a posing file, IK solved, as plain bone transforms.

Usage: blender -b surfer_poses.blend -P read_poses.py -- <poses.json>   (or any posing file with the rig)
For the first marker of each name on key_poses (stance, turn_right, turn_left, up, down, flip_crouch, flip_apex,
walk_contact) every bone's visual transform (constraints applied) relative to its parent and its rest, as
location xyz + rotation quaternion wxyz + uniform scale (the designer
shortens some fingers), so pose_loops.py can key it as FK on surfer_rigged.blend (same bones and
rest; the posing file's arm IK bones are left out).
"""
import bpy, json, sys
out = sys.argv[sys.argv.index("--") + 1]
rig = next(o for o in bpy.data.objects if o.name == "surfer_rig" and o.library is None)   # the local rig (or the override of the master's)
sc = bpy.context.scene
rig.animation_data.action = bpy.data.actions["key_poses"]
rig["jiggle"] = 0.0
SKIP = ("IK-hand", "POLE-elbow")
poses = {}
for m in sorted(sc.timeline_markers, key=lambda m: m.frame):
    if m.name in poses:
        continue
    sc.frame_set(m.frame)
    bones = {}
    for pb in rig.pose.bones:
        if pb.name.startswith(SKIP):
            continue
        b = pb.bone
        if b.parent:
            L = (b.parent.matrix_local.inverted() @ b.matrix_local).inverted() @ pb.parent.matrix.inverted() @ pb.matrix
        else:
            L = b.matrix_local.inverted() @ pb.matrix
        t = L.translation
        q = L.to_quaternion().normalized()
        sc_ = L.to_scale()
        bones[pb.name] = [t.x, t.y, t.z, q.w, q.x, q.y, q.z, (sc_.x + sc_.y + sc_.z) / 3]
    poses[m.name] = {"frame": m.frame, "bones": bones}
json.dump(poses, open(out, "w"), indent=0)
print("[poses]", {n: p["frame"] for n, p in poses.items()}, flush=True)
