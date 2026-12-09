"""The designer's retopo of the generated mask -> a game mask: thickness, UVs, and the high poly baked onto it.

    blender -b mask_highpoly.blend -P bake_mask.py -- mask_highpoly.blend [thickness_m]

Reads the designer's `RetopoFlow` object (as evaluated, its modifiers as they show them) and the generated high poly
`Mesh_0` (collection mask_highpoly); never changes either. Builds `mask_lowpoly` in collection `mask_retopo`: the
retopo shell given a thickness inward, toward her face (solidify with a rim), smart-UV unwrapped, and bakes onto it
from the high poly at 2048: base colour, tangent-space normal, and roughness/metallic (an ORM-style map: G roughness,
B metallic). Textures go to mask_textures/. Backs the file up to backup/ first, then saves it in place.
"""
import bpy, math, os, shutil, sys, time

args = sys.argv[sys.argv.index('--') + 1:]
OUT = os.path.abspath(args[0]); THICK = float(args[1]) if len(args) > 1 else 0.004
HERE = os.path.dirname(OUT); TEX = os.path.join(HERE, 'mask_textures'); os.makedirs(TEX, exist_ok=True)
RES = 2048

os.makedirs(os.path.join(HERE, 'backup'), exist_ok=True)
shutil.copy2(OUT, os.path.join(HERE, 'backup', os.path.basename(OUT)[:-6] + time.strftime('.before_bake_%m%d_%H%M%S.blend')))

sc = bpy.context.scene; vl = bpy.context.view_layer
src = bpy.data.objects['RetopoFlow']; hi = bpy.data.objects['Mesh_0']
col = bpy.data.collections.get('mask_retopo') or bpy.data.collections.new('mask_retopo')
old = bpy.data.objects.get('mask_lowpoly')
if old: bpy.data.objects.remove(old)

# 1. the retopo as the designer sees it, as its own mesh
dg = bpy.context.evaluated_depsgraph_get()
me = bpy.data.meshes.new_from_object(src.evaluated_get(dg))
lo = bpy.data.objects.new('mask_lowpoly', me); col.objects.link(lo); lo.matrix_world = src.matrix_world.copy()
for o in vl.objects: o.select_set(False)
vl.objects.active = lo; lo.select_set(True)

# work in world units (the retopo object is scaled), and face every piece out from her head: the retopo is several
# open pieces, some wound inward, which sends the bake's rays the wrong way
import bmesh
from mathutils import Matrix, Vector
me.transform(src.matrix_world); lo.matrix_world = Matrix.Identity(4)
HEAD = Vector((0.0, -0.05, 1.43))
bm = bmesh.new(); bm.from_mesh(me)
bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
seen, flipped = set(), 0
for f in bm.faces:
    if f.index in seen: continue
    island, stack = [], [f]; seen.add(f.index)
    while stack:
        g = stack.pop(); island.append(g)
        for e in g.edges:
            for h in e.link_faces:
                if h.index not in seen: seen.add(h.index); stack.append(h)
    if sum(g.calc_area() * g.normal.dot((g.calc_center_median() - HEAD).normalized()) for g in island) < 0:
        bmesh.ops.reverse_faces(bm, faces=island); flipped += 1
bad = sum(1 for g in bm.faces if g.normal.dot((g.calc_center_median() - HEAD).normalized()) < -0.3)
bm.to_mesh(me); bm.free()
print('MASK pieces flipped', flipped, '; faces still facing in', bad)

# 2. thickness, inward, with a rim; smooth shading split at the rim
# seams on the open edge first: solidify copies them to both shells, so outside, inside and rim unwrap apart
import bmesh
bm = bmesh.new(); bm.from_mesh(me)
for e in bm.edges: e.seam = e.is_boundary
bm.to_mesh(me); bm.free()
so = lo.modifiers.new('thickness', 'SOLIDIFY'); so.thickness = THICK; so.offset = -1; so.use_rim = True
so.use_even_offset = False; so.thickness_clamp = 1.0         # no spikes off tiny folded faces
bpy.ops.object.modifier_apply(modifier=so.name)
bpy.ops.object.shade_auto_smooth(angle=math.radians(50))
for m in list(lo.modifiers):
    try: bpy.ops.object.modifier_apply(modifier=m.name)
    except RuntimeError: pass

# 3. UVs
bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_all(action='SELECT')
# seams: only the open edge's, copied by solidify onto both shells, which cuts out the rim between them
bpy.ops.uv.unwrap(method='CONFORMAL', margin=0.01)
bpy.ops.uv.select_all(action='SELECT'); bpy.ops.uv.average_islands_scale()     # UV size follows 3D size
# the inside barely shows: give it a third of the space, then pack everything
bm = bmesh.from_edit_mesh(me); uv = bm.loops.layers.uv.active
for f in bm.faces: f.select = f.normal.y > 0.2
bmesh.update_edit_mesh(me)
inner = [f for f in bm.faces if f.select]
if inner:
    cx = sum(l[uv].uv.x for f in inner for l in f.loops) / sum(len(f.loops) for f in inner)
    cy = sum(l[uv].uv.y for f in inner for l in f.loops) / sum(len(f.loops) for f in inner)
    for f in inner:
        for l in f.loops: l[uv].uv = ((l[uv].uv.x - cx) * 0.33 + cx, (l[uv].uv.y - cy) * 0.33 + cy)
bmesh.update_edit_mesh(me)
bpy.ops.mesh.select_all(action='SELECT'); bpy.ops.uv.select_all(action='SELECT')
bpy.ops.uv.pack_islands(rotate=True, margin=0.006)
bpy.ops.object.mode_set(mode='OBJECT')

# 4. material with the bake targets
def image(name, colour):
    im = bpy.data.images.get(name)
    if im: bpy.data.images.remove(im)
    im = bpy.data.images.new(name, RES, RES, alpha=False, float_buffer=False)
    im.colorspace_settings.name = 'sRGB' if colour else 'Non-Color'
    im.filepath_raw = os.path.join(TEX, name + '.png'); im.file_format = 'PNG'
    return im

IM_COL, IM_NRM, IM_ORM = image('mask_basecolor', True), image('mask_normal', False), image('mask_orm', False)
mat = bpy.data.materials.get('relic_mask') or bpy.data.materials.new('relic_mask')
mat.use_nodes = True; nt = mat.node_tree; nt.nodes.clear(); N, L = nt.nodes.new, nt.links.new
out = N('ShaderNodeOutputMaterial'); bs = N('ShaderNodeBsdfPrincipled')
tc = N('ShaderNodeTexImage'); tc.image = IM_COL
tn = N('ShaderNodeTexImage'); tn.image = IM_NRM; nm = N('ShaderNodeNormalMap')
to = N('ShaderNodeTexImage'); to.image = IM_ORM; sp = N('ShaderNodeSeparateColor')
L(tc.outputs['Color'], bs.inputs['Base Color']); L(tn.outputs['Color'], nm.inputs['Color']); L(nm.outputs['Normal'], bs.inputs['Normal'])
L(to.outputs['Color'], sp.inputs['Color']); L(sp.outputs['Green'], bs.inputs['Roughness']); L(sp.outputs['Blue'], bs.inputs['Metallic'])
L(bs.outputs['BSDF'], out.inputs['Surface'])
me.materials.clear(); me.materials.append(mat)

# 5. bake, selected (high) to active (low)
sc.render.engine = 'CYCLES'; sc.cycles.samples = 8
try:
    prefs = bpy.context.preferences.addons['cycles'].preferences
    for kind in ('OPTIX', 'CUDA'):
        try:
            prefs.compute_device_type = kind; prefs.get_devices()
            if any(d.type == kind for d in prefs.devices):
                for d in prefs.devices: d.use = d.type == kind
                sc.cycles.device = 'GPU'; break
        except TypeError: pass
except KeyError: pass
print('BAKE device', sc.cycles.device)
for o in (hi, lo): o.hide_set(False); o.hide_render = False
for o in vl.objects: o.select_set(False)
hi.select_set(True); lo.select_set(True); vl.objects.active = lo
bk = sc.render.bake; bk.use_selected_to_active = True; bk.cage_extrusion = 0.02; bk.max_ray_distance = 0.06
bk.margin = 8; bk.target = 'IMAGE_TEXTURES'


def bake(img, kind, **kw):
    for n in nt.nodes: n.select = False
    node = {IM_COL: tc, IM_NRM: tn, IM_ORM: to}[img]; node.select = True; nt.nodes.active = node
    t0 = time.time(); bpy.ops.object.bake(type=kind, **kw); img.save()
    print('BAKE', img.name, kind, round(time.time() - t0, 1), 's')


bake(IM_COL, 'DIFFUSE', pass_filter={'COLOR'})
bake(IM_NRM, 'NORMAL', normal_space='TANGENT')
# roughness and metallic: route the high poly's ORM texture to emission for one bake, then put it back
hm = hi.data.materials[0]; hn = hm.node_tree
orm_node = next(l.from_node for l in hn.links if l.to_node.type == 'SEPARATE_COLOR' and l.from_node.type == 'TEX_IMAGE'
                and any(l2.from_node == l.to_node and l2.to_socket.name == 'Roughness' for l2 in hn.links))
hout = next(n for n in hn.nodes if n.type == 'OUTPUT_MATERIAL'); keep = hout.inputs['Surface'].links[0].from_socket
em = hn.nodes.new('ShaderNodeEmission'); hn.links.new(orm_node.outputs['Color'], em.inputs['Color'])
hn.links.new(em.outputs['Emission'], hout.inputs['Surface'])
bake(IM_ORM, 'EMIT')
hn.links.new(keep, hout.inputs['Surface']); hn.nodes.remove(em)

# grade: the generated metal is a cool grey-teal; the concept (relic_s1) is warm antique bronze. Keep the raw bake,
# turn the plain metal bronze, leave the cyan glow and the teal patina as they are.
import numpy as np
shutil.copy2(os.path.join(TEX, 'mask_basecolor.png'), os.path.join(TEX, 'mask_basecolor_raw.png'))
px = np.array(IM_COL.pixels[:]).reshape(-1, 4); rgb = px[:, :3]
r, g, b = rgb[:, 0], rgb[:, 1], rgb[:, 2]; lum = rgb.mean(1)
glow = ((b - r) > 0.18) & (b > 0.3)                          # the cyan channels and lenses
patina = ((g - r) > 0.08) & ~glow
bronze = np.clip(lum[:, None] * np.array([1.55, 1.0, 0.58]) * 1.75, 0, 1)
w = np.where(glow, 0.0, np.where(patina, 0.25, 0.85))[:, None]
px[:, :3] = rgb * (1 - w) + bronze * w
IM_COL.pixels[:] = px.ravel(); IM_COL.save()
print('MASK graded: glow', round(glow.mean(), 3), 'patina', round(patina.mean(), 3))

hi.select_set(False)
bpy.ops.wm.save_mainfile(filepath=OUT)
print('MASK lowpoly', len(me.vertices), 'verts', sum(len(p.vertices) - 2 for p in me.polygons), 'tris, thickness', THICK)
