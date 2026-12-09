"""Makes an animation file that pulls the character from the master: links the master's `surfer` collection (body,
rig, hair, equipment, springs) as a library override, so the rig can be posed here while the mesh, hair, equipment
and rig stay the master's (edit them there; this file picks the changes up when it opens). The actions, markers and
frame range come from a source posing file (the designer's key poses).

    blender -b --factory-startup -P make_poses_file.py -- surfer_master.blend surfer_pose_rig_skin_v4.blend surfer_poses.blend

Refuses to overwrite an existing file: after this it is the designer's.
"""
import bpy, os, sys

MASTER, SOURCE, OUT = [os.path.abspath(p) for p in sys.argv[sys.argv.index('--') + 1:][:3]]
if os.path.exists(OUT):
    sys.exit(f'POSES exists, not overwriting: {OUT}')
sc = bpy.context.scene; vl = bpy.context.view_layer
for o in list(bpy.data.objects): bpy.data.objects.remove(o)
for c in list(sc.collection.children): sc.collection.children.unlink(c)

# save first, so the library path can be relative (//surfer_master.blend)
bpy.ops.wm.save_as_mainfile(filepath=OUT)
rel = bpy.path.relpath(MASTER)
with bpy.data.libraries.load(rel, link=True, relative=True) as (src, dst):
    dst.collections = ['surfer']
linked = dst.collections[0]
sc.collection.children.link(linked)
over = linked.override_hierarchy_create(sc, vl, do_fully_editable=True)
if linked.name in [c.name for c in sc.collection.children if c.library]:   # only the override stays in the scene
    sc.collection.children.unlink(linked)
rig = next(o for o in over.all_objects if o.name == 'surfer_rig' and o.override_library)

# the designer's markers, frame range and rig switches: read from the source scene linked for a moment, then unloaded
with bpy.data.libraries.load(SOURCE, link=True) as (src, dst):
    dst.scenes = [src.scenes[0]]
ssc = dst.scenes[0]
markers = [(m.name, m.frame) for m in ssc.timeline_markers]
frames = (ssc.frame_start, ssc.frame_end, ssc.render.fps)
srig = next((o for o in ssc.objects if o.name == 'surfer_rig'), None)
props = {k: srig[k] for k in ('jiggle', 'leg_ik', 'arm_ik') if srig is not None and k in srig.keys()}
bpy.data.libraries.remove(ssc.library)
for name, f in markers: sc.timeline_markers.new(name, frame=f)
sc.frame_start, sc.frame_end, sc.render.fps = frames
for k, v in props.items(): rig[k] = v

# the designer's actions, copied in (local: they are edited here)
with bpy.data.libraries.load(SOURCE, link=False) as (src, dst):
    dst.actions = [a for a in src.actions if a != 'soldier_body.001Action']

if rig.animation_data is None: rig.animation_data_create()
act = bpy.data.actions.get('key_poses')
rig.animation_data.action = act
if act and getattr(act, 'slots', None) and len(act.slots) and rig.animation_data.action_slot is None:
    rig.animation_data.action_slot = act.slots[0]
sc.frame_set(1)
bpy.ops.wm.save_as_mainfile(filepath=OUT)
print('POSES saved', OUT, 'library', rel, 'actions', sorted(a.name for a in bpy.data.actions if a.library is None))
