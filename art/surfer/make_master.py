"""Makes the master character file once: a copy of the designer's posing file, sorted into collections, where hair,
equipment and changes to the character go first. Every other surfer file is derived from it.

    blender -b surfer_pose_rig_skin_v4.blend -P make_master.py -- surfer_master.blend

Collections: character (the body and its rig), hair (build_hair.py), equipment (empty, for gear), reference (the
retopo source, the soldier, the board guide); jiggle_springs and WGT_surfer stay as they are. Refuses to overwrite an
existing master: after this it is edited, not regenerated.
"""
import bpy, os, sys

OUT = os.path.abspath(sys.argv[sys.argv.index('--') + 1])
if os.path.exists(OUT):
    sys.exit(f'MASTER exists, not overwriting: {OUT}')
scene = bpy.context.scene.collection


def coll(name):
    c = bpy.data.collections.get(name) or bpy.data.collections.new(name)
    if c.name not in scene.children: scene.children.link(c)
    return c


def move(obj_name, c):
    o = bpy.data.objects.get(obj_name)
    if o is None: return
    for old in list(o.users_collection): old.objects.unlink(o)
    c.objects.link(o)


character, hair, equipment, reference = coll('character'), coll('hair'), coll('equipment'), coll('reference')
for n in ('surfer', 'surfer_rig'): move(n, character)
for n in ('RetopoFlow_orig', 'soldier_body.001', 'board_ref'): move(n, reference)
reference.hide_render = True
bpy.ops.wm.save_as_mainfile(filepath=OUT, copy=True)
print('MASTER saved', OUT)
