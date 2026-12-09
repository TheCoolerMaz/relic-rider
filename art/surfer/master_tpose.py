"""Turns the master character file into a pure T-pose library: no actions, no pose markers, every bone at rest, and the
character under one collection `surfer` (character, hair, equipment, jiggle_springs, WGT_surfer) that animation files
link whole and override (make_poses_file.py). The poses and clips live in those files, never here.

    blender -b surfer_master.blend -P master_tpose.py -- surfer_master.blend

Backs the master up to backup/ before saving over it.
"""
import bpy, os, shutil, sys, time

OUT = os.path.abspath(sys.argv[sys.argv.index('--') + 1])
HERE = os.path.dirname(os.path.abspath(__file__))
sc = bpy.context.scene
rig = bpy.data.objects['surfer_rig']

# no animation here: unassign, then remove every action (the poses file keeps its own copies)
for o in bpy.data.objects:
    if o.animation_data: o.animation_data.action = None
names = [a.name for a in bpy.data.actions]
for a in list(bpy.data.actions): bpy.data.actions.remove(a)
sc.timeline_markers.clear()
sc.frame_start, sc.frame_end = 1, 250
sc.frame_set(1)

# every bone at rest: the T-pose
rig.data.pose_position = 'POSE'
for pb in rig.pose.bones:
    pb.location = (0, 0, 0); pb.rotation_quaternion = (1, 0, 0, 0); pb.rotation_euler = (0, 0, 0)
    pb.scale = (1, 1, 1)

# one collection to link: surfer -> character, hair, equipment, jiggle_springs, WGT_surfer
top = bpy.data.collections.get('surfer') or bpy.data.collections.new('surfer')
if top.name not in sc.collection.children: sc.collection.children.link(top)
for n in ('character', 'hair', 'equipment', 'jiggle_springs', 'WGT_surfer'):
    c = bpy.data.collections.get(n)
    if c is None: c = bpy.data.collections.new(n)
    if c.name in sc.collection.children: sc.collection.children.unlink(c)
    if c.name not in top.children: top.children.link(c)
wgt = bpy.data.collections.get('WGT_surfer')
if wgt: wgt.hide_render = True; wgt.hide_viewport = True
for c in (bpy.data.collections.get('jiggle_springs'),):
    if c: c.hide_render = True

if os.path.exists(OUT):
    os.makedirs(os.path.join(HERE, 'backup'), exist_ok=True)
    shutil.copy2(OUT, os.path.join(HERE, 'backup', os.path.basename(OUT)[:-6] + time.strftime('.before_tpose_%m%d_%H%M%S.blend')))
bpy.ops.wm.save_as_mainfile(filepath=OUT, copy=True)
print('TPOSE saved', OUT, 'removed actions:', names)
