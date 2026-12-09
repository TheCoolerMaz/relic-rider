"""Bake the high poly's colour (surfer_ai in surfer_ai.blend) onto the rigged low-poly `surfer`.

Usage: blender -b <rigged.blend> -P bake_skin.py -- <out.blend> [size]
Unwraps `surfer` (Smart UV Project, if it has no UV map yet), bakes the high poly's base colour (Cycles, diffuse
colour only, selected to active, in the rest pose where the two meshes line up) into textures/surfer_skin.png,
and gives `surfer` a material `surfer_skin` reading it. The high poly is only appended for the bake.
"""
import bpy, sys, os
args = sys.argv[sys.argv.index("--") + 1:]
out = args[0]
size = int(args[1]) if len(args) > 1 else 2048
here = os.path.dirname(os.path.abspath(__file__))
sc = bpy.context.scene
low = bpy.data.objects["surfer"]
rig = bpy.data.objects["surfer_rig"]
HEAD_Z = 1.30   # the chin is at ~1.36, the shoulders ~1.25

with bpy.data.libraries.load(os.path.join(here, "surfer_ai.blend"), link=False) as (src, dst):
    dst.objects = ["surfer_ai"]
high = dst.objects[0]
sc.collection.objects.link(high)
high.hide_set(False); high.hide_render = False; high.hide_viewport = False

rig.data.pose_position = "REST"
bpy.context.view_layer.update()

# ---------------------------------------------------------------- UVs
for o in bpy.context.selected_objects:
    o.select_set(False)
low.hide_set(False); low.hide_viewport = False
bpy.context.view_layer.objects.active = low
low.select_set(True)
if not low.data.uv_layers:
    low.data.uv_layers.new(name="UVMap")
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(angle_limit=1.15, island_margin=0.004, area_weight=0.0, scale_to_bounds=True)
    bpy.ops.object.mode_set(mode="OBJECT")
    # the face carries the detail (eyes, brows, blush): the head and neck's UVs 3x the body's, then repack
    import bmesh
    bm = bmesh.new()
    bm.from_mesh(low.data)
    uv = bm.loops.layers.uv.active
    # UV islands: faces joined across edges whose two sides share UVs
    seen, islands = set(), []
    for f in bm.faces:
        if f.index in seen:
            continue
        stack, isl = [f], []
        seen.add(f.index)
        while stack:
            g = stack.pop()
            isl.append(g)
            for e in g.edges:
                for h in e.link_faces:
                    if h.index in seen:
                        continue
                    a = [l for l in g.loops if l.edge == e][0]
                    b = [l for l in h.loops if l.edge == e][0]
                    if (a[uv].uv - b.link_loop_next[uv].uv).length < 1e-6 and (a.link_loop_next[uv].uv - b[uv].uv).length < 1e-6:
                        seen.add(h.index)
                        stack.append(h)
        islands.append(isl)
    # the islands mostly above the shoulders
    islands = [isl for isl in islands if sum(f.calc_center_median().z for f in isl) / len(isl) > HEAD_Z]
    print("[bake] head islands:", len(islands), "faces:", sum(len(i) for i in islands), flush=True)
    for isl in islands:
        loops = [l for f in isl for l in f.loops]
        c = sum((l[uv].uv for l in loops), loops[0][uv].uv * 0) / len(loops)
        for l in loops:
            l[uv].uv = c + (l[uv].uv - c) * 3.0
    bm.to_mesh(low.data)
    bm.free()
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.select_all(action="SELECT")
    bpy.ops.uv.pack_islands(rotate=True, margin=0.004)
    bpy.ops.object.mode_set(mode="OBJECT")

# ---------------------------------------------------------------- the image and the material
img = bpy.data.images.get("surfer_skin") or bpy.data.images.new("surfer_skin", size, size, alpha=False)
mat = bpy.data.materials.get("surfer_skin") or bpy.data.materials.new("surfer_skin")
mat.use_nodes = True
nt = mat.node_tree
for n in list(nt.nodes):
    nt.nodes.remove(n)
outn = nt.nodes.new("ShaderNodeOutputMaterial"); outn.location = (400, 0)
bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled"); bsdf.location = (100, 0)
bsdf.inputs["Roughness"].default_value = 0.55
tex = nt.nodes.new("ShaderNodeTexImage"); tex.location = (-300, 0); tex.image = img
nt.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
nt.links.new(bsdf.outputs["BSDF"], outn.inputs["Surface"])
nt.nodes.active = tex
low.data.materials.clear()
low.data.materials.append(mat)

# ---------------------------------------------------------------- bake
sc.render.engine = "CYCLES"
sc.cycles.samples = 4
sc.cycles.device = "CPU"
bk = sc.render.bake
bk.use_selected_to_active = True
bk.cage_extrusion = 0.03
bk.max_ray_distance = 0.1
bk.margin = 16
bk.use_pass_direct = False
bk.use_pass_indirect = False
bk.use_pass_color = True
high.select_set(True)
low.select_set(True)
bpy.context.view_layer.objects.active = low
bpy.ops.object.bake(type="DIFFUSE", pass_filter={"COLOR"})

os.makedirs(os.path.join(here, "textures"), exist_ok=True)
path = os.path.join(here, "textures", "surfer_skin.png")
img.filepath_raw = path
img.file_format = "PNG"
img.save()
img.filepath = "//textures/surfer_skin.png"
print("[bake] wrote", path, "(run fill_texture.py on it before exporting)", flush=True)

# ---------------------------------------------------------------- tidy: drop the high poly, back to the pose
mesh = high.data
bpy.data.objects.remove(high)
bpy.data.meshes.remove(mesh)
for m in list(bpy.data.materials):
    if m.users == 0:
        bpy.data.materials.remove(m)
for i in list(bpy.data.images):
    if i.users == 0:
        bpy.data.images.remove(i)
rig.data.pose_position = "POSE"
sc.render.engine = "BLENDER_EEVEE" if "BLENDER_EEVEE" in {e.identifier for e in bpy.types.RenderSettings.bl_rna.properties["engine"].enum_items} else sc.render.engine
for o in bpy.context.selected_objects:
    o.select_set(False)
rig.select_set(True)
bpy.context.view_layer.objects.active = rig
bpy.ops.object.mode_set(mode="POSE")
bpy.ops.wm.save_as_mainfile(filepath=out, copy=False, relative_remap=True)
print("[bake] SAVED", out, flush=True)
