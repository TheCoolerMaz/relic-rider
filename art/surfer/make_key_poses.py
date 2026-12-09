"""One keyframe from each surfer clip, for posing by hand.

Usage: blender -b surfer_rigged.blend -P make_key_poses.py -- <out.blend>
Writes actions key_<clip> (one key at frame 1 on every bone, plus leg_ik) and `key_poses`, all of them in a row
10 frames apart with a named marker on each, which the rig plays. The source file is left as it is.
"""
import bpy, sys, math
out = sys.argv[sys.argv.index("--") + 1]
rig = bpy.data.objects["surfer_rig"]
scene = bpy.context.scene
ad = rig.animation_data

def flip_apex():   # the frame where the board is most upside down
    ad.action = bpy.data.actions["surf_flip"]
    best, bf = 2.0, 1
    for f in range(1, 38):
        scene.frame_set(f)
        up_z = (rig.matrix_world @ rig.pose.bones["board"].matrix).to_3x3().col[1].normalized().z   # the deck's up is the bone's Y
        if up_z < best: best, bf = up_z, f
    return bf

# (name, action, frame)
picks = [("stance", "surf_stance", 1), ("turn_right", "surf_right", 1), ("turn_left", "surf_left", 1),
         ("up", "surf_up", 1), ("down", "surf_down", 1), ("flip_crouch", "surf_flip", 7),
         ("flip_apex", "surf_flip", flip_apex()), ("walk_contact", "walk", 1)]

def grab(action, frame):
    for pb in rig.pose.bones:   # bones a clip doesn't key (walk: the board) start from rest, not the last clip
        pb.location = (0, 0, 0); pb.rotation_quaternion = (1, 0, 0, 0); pb.rotation_euler = (0, 0, 0); pb.scale = (1, 1, 1)
    ad.action = bpy.data.actions[action]
    scene.frame_set(frame)
    pose = {}
    for pb in rig.pose.bones:
        pose[pb.name] = (pb.location.copy(), pb.rotation_quaternion.copy(), pb.rotation_euler.copy(), pb.scale.copy())
    return pose, rig.get("leg_ik", 1.0)

grabbed = [(n, *grab(a, f)) for n, a, f in picks]

def put(pose, ik, frame, act):
    ad.action = act
    for pb in rig.pose.bones:
        l, q, e, s = pose[pb.name]
        pb.location, pb.rotation_quaternion, pb.rotation_euler, pb.scale = l, q, e, s
        g = pb.name
        pb.keyframe_insert("location", frame=frame, group=g)
        pb.keyframe_insert("rotation_euler" if pb.rotation_mode not in ("QUATERNION", "AXIS_ANGLE") else "rotation_quaternion", frame=frame, group=g)
        pb.keyframe_insert("scale", frame=frame, group=g)
    rig["leg_ik"] = ik
    rig.keyframe_insert('["leg_ik"]', frame=frame)

allp = bpy.data.actions.new("key_poses"); allp.use_fake_user = True
for k, (n, pose, ik) in enumerate(grabbed):
    a = bpy.data.actions.new("key_" + n); a.use_fake_user = True
    put(pose, ik, 1, a)
for m in list(scene.timeline_markers): scene.timeline_markers.remove(m)
for k, (n, pose, ik) in enumerate(grabbed):
    f = 1 + 10 * k
    put(pose, ik, f, allp)
    scene.timeline_markers.new(n, frame=f)
for fc in [fc for L in allp.layers for st in L.strips for cb in st.channelbags for fc in cb.fcurves]:
    for kp in fc.keyframe_points: kp.interpolation = "CONSTANT"   # each pose holds until the next
ad.action = allp
scene.frame_start, scene.frame_end = 1, 1 + 10 * (len(grabbed) - 1) + 9
scene.frame_set(1)
print("[keys]", [(n, a, f) for n, a, f in picks])
bpy.ops.wm.save_as_mainfile(filepath=out, copy=False)
print("[keys] SAVED", out)
