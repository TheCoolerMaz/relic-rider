"""Put the base pose (the first marker, the stance) between every pose of key_poses.

Usage: blender -b <in.blend> -P add_base_poses.py -- <out.blend> [step]
The poses keep their order, `step` frames apart (default 10), with the first marker's pose before each and once
more at the end: stance, A, stance, B, stance, ... Every channel of key_poses is re-keyed, constant, and the
markers rebuilt (the inserted ones are named after the first marker).
"""
import bpy, sys
args = sys.argv[sys.argv.index("--") + 1:]
out = args[0]
step = int(args[1]) if len(args) > 1 else 10
sc = bpy.context.scene
act = bpy.data.actions["key_poses"]
marks = sorted(((m.frame, m.name) for m in sc.timeline_markers), key=lambda t: t[0])
base_f, base_n = marks[0]
others = [(f, n) for f, n in marks[1:] if n != base_n]   # run it twice and it won't stack bases
seq = [(base_f, base_n)]
for f, n in others:
    seq += [(f, n), (base_f, base_n)]
fcs = [fc for L in act.layers for st in L.strips for cb in st.channelbags for fc in cb.fcurves]
for fc in fcs:
    vals = [fc.evaluate(f) for f, _ in seq]
    while len(fc.keyframe_points):
        fc.keyframe_points.remove(fc.keyframe_points[0])
    for k, v in enumerate(vals):
        kp = fc.keyframe_points.insert(1 + k * step, v, options={"FAST"})
        kp.interpolation = "CONSTANT"
    fc.update()
for m in list(sc.timeline_markers):
    sc.timeline_markers.remove(m)
for k, (_, n) in enumerate(seq):
    sc.timeline_markers.new(n, frame=1 + k * step)
sc.frame_start, sc.frame_end = 1, 1 + (len(seq) - 1) * step + step - 1
sc.frame_set(1)
print("[base]", " ".join(f"{1 + k * step}:{n}" for k, (_, n) in enumerate(seq)), flush=True)
bpy.ops.wm.save_as_mainfile(filepath=out, copy=False)
print("[base] SAVED", out, flush=True)
