import bpy, sys, math
from mathutils import Vector
out = sys.argv[sys.argv.index("--")+1]
names = ["needle_R2.5_foot_v1_lod0","needle_R2.5_shaft8_v0_lod0","needle_R2.5_collar_v1_lod0","needle_R2.5_cap_v1_lod0"]
sc = bpy.context.scene
for o in sc.objects: o.hide_render = True
sc.render.engine = "BLENDER_EEVEE_NEXT" if "BLENDER_EEVEE_NEXT" in [e.identifier for e in bpy.types.RenderSettings.bl_rna.properties["engine"].enum_items] else "BLENDER_EEVEE"
sc.render.resolution_x = sc.render.resolution_y = 1024
sc.render.film_transparent = False
w = bpy.data.worlds.new("W"); w.use_nodes = True
w.node_tree.nodes["Background"].inputs[0].default_value = (1,1,1,1)
w.node_tree.nodes["Background"].inputs[1].default_value = 0.35
m=bpy.data.materials.new("grey"); m.use_nodes=True; b=m.node_tree.nodes["Principled BSDF"]; b.inputs["Base Color"].default_value=(0.32,0.31,0.29,1); b.inputs["Roughness"].default_value=0.85
sc.view_layers[0].material_override=m
sc.world = w
sc.view_settings.view_transform = "Standard"
sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun","SUN")); sun.data.energy = 2.2
sun.rotation_euler = (math.radians(50), 0, math.radians(35)); sc.collection.objects.link(sun)
cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam")); sc.collection.objects.link(cam); sc.camera = cam
cam.data.type = "ORTHO"
for n in names:
    o = bpy.data.objects[n]; o.hide_render = False; o.hide_viewport = False
    for c in o.users_collection: c.hide_render = False
    bb = [o.matrix_world @ Vector(c) for c in o.bound_box]
    lo = Vector([min(v[i] for v in bb) for i in range(3)]); hi = Vector([max(v[i] for v in bb) for i in range(3)])
    ctr = (lo+hi)/2; size = (hi-lo).length
    d = Vector((1,-1.2,0.7)).normalized()
    cam.location = ctr + d*size*3
    cam.rotation_euler = (-d).to_track_quat("-Z","Y").to_euler()
    cam.data.ortho_scale = size*1.15
    sc.render.filepath = f"{out}/{n.split('_')[2]}.png"
    bpy.ops.render.render(write_still=True)
    o.hide_render = True
# assembled: foot, shaft8, collar, shaft8, collar, cap
z = 0; made = []
for n in ["needle_R2.5_foot_v1_lod0","needle_R2.5_shaft8_v0_lod0","needle_R2.5_collar_v1_lod0","needle_R2.5_shaft8_v1_lod0","needle_R2.5_collar_v0_lod0","needle_R2.5_cap_v1_lod0"]:
    s = bpy.data.objects[n]; o = s.copy(); sc.collection.objects.link(o); o.hide_render = False
    bb = [Vector(c) for c in o.bound_box]; zmin = min(v.z for v in bb); zmax = max(v.z for v in bb)
    o.location = (40, 0, z - zmin); z += zmax - zmin
ctr = Vector((40, 0, z / 2)); d = Vector((1, -1.2, 0.35)).normalized()
cam.location = ctr + d * z * 3; cam.rotation_euler = (-d).to_track_quat("-Z", "Y").to_euler(); cam.data.ortho_scale = z * 1.05
sc.render.resolution_x, sc.render.resolution_y = 512, 1408
sc.render.filepath = out + "/mast.png"; bpy.ops.render.render(write_still=True)
