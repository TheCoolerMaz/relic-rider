"""Copper needle prototype: hexagon holes through hollow needle pieces, riveted frames and seams (seed 1 design)."""
import bpy, bmesh, math, sys
from mathutils import Vector, Matrix
OUT = sys.argv[sys.argv.index("--") + 1]
sc = bpy.context.scene
for o in list(sc.objects): o.hide_render = True; o.hide_set(True)
col = bpy.data.collections.new("Copper needle (prototype)"); sc.collection.children.link(col)

# ---------------------------------------------------------------- materials
sys.path.insert(0, "/home/nick/Projects/sky-surf/art/proto_1209")
import copper as CU
import numpy as np
EDGE_W, EDGE_DARK, EDGE_DENS = 0.35, 0.75, 72.0   # metres the darkening reaches, its strength at the edge, texels per metre
def copper_mat():
    m = bpy.data.materials.new("copper"); m.use_nodes = True; nt = m.node_tree; n = nt.nodes; L = nt.links
    b = n["Principled BSDF"]
    co = n.new("ShaderNodeTexCoord").outputs["Object"]
    col, green = CU.colour(nt, co)
    # the baked sharp-edge map (bake_edges below) darkens toward every sharp corner
    edge = n.new("ShaderNodeTexImage"); edge.name = edge.label = "edge map"; edge.interpolation = "Linear"
    uvn = n.new("ShaderNodeUVMap"); L.new(uvn.outputs["UV"], edge.inputs["Vector"])
    ek = n.new("ShaderNodeMath"); ek.operation = "MULTIPLY"; ek.inputs[1].default_value = EDGE_DARK; L.new(edge.outputs["Color"], ek.inputs[0])
    dk = n.new("ShaderNodeMix"); dk.data_type = "RGBA"; dk.label = "edge darkening"; L.new(ek.outputs[0], dk.inputs["Factor"])
    L.new(col, dk.inputs[6]); dk.inputs[7].default_value = (0.05, 0.022, 0.012, 1)
    L.new(dk.outputs[2], b.inputs["Base Color"])
    met = n.new("ShaderNodeMath"); met.operation = "SUBTRACT"; met.inputs[0].default_value = 1.0; L.new(green, met.inputs[1]); L.new(met.outputs[0], b.inputs["Metallic"])
    fine = n.new("ShaderNodeTexNoise"); fine.inputs["Scale"].default_value = 6; fine.inputs["Detail"].default_value = 10; L.new(co, fine.inputs["Vector"])
    rr = n.new("ShaderNodeMapRange"); rr.inputs["To Min"].default_value = 0.14; rr.inputs["To Max"].default_value = 0.38
    L.new(fine.outputs["Fac"], rr.inputs["Value"])
    L.new(rr.outputs[0], b.inputs["Roughness"])
    bump = n.new("ShaderNodeBump"); bump.inputs["Strength"].default_value = 0.08; L.new(fine.outputs["Fac"], bump.inputs["Height"]); L.new(bump.outputs[0], b.inputs["Normal"])
    return m
def flat_mat(name, rgb, metallic=0.6, rough=0.6):
    m = bpy.data.materials.new(name); m.use_nodes = True; b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*rgb, 1); b.inputs["Metallic"].default_value = metallic; b.inputs["Roughness"].default_value = rough
    return m
COPPER = copper_mat(); INSIDE = flat_mat("copper_inside", (0.012, 0.007, 0.005), 0.0, 1.0); FRAME = flat_mat("inner_frame", (0.16, 0.09, 0.06), 0.8, 0.5)

# ---------------------------------------------------------------- mesh helpers
def new_obj(name, bm, mat_index_mats):
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    for m in mat_index_mats: me.materials.append(m)
    o = bpy.data.objects.new(name, me); col.objects.link(o); return o
def frame_at(p, n):
    n = n.normalized(); up = Vector((0, 0, 1)); up = (up - n * up.dot(n)); up = up.normalized() if up.length > 1e-3 else Vector((1, 0, 0))
    u = up.cross(n)
    return Matrix(((u.x, up.x, n.x, p.x), (u.y, up.y, n.y, p.y), (u.z, up.z, n.z, p.z), (0, 0, 0, 1)))
def hex2(rx, rz, pointy_up):
    return [(rx * math.cos(math.radians(60 * i + (90 if pointy_up else 0))), rz * math.sin(math.radians(60 * i + (90 if pointy_up else 0)))) for i in range(6)]
def add_prism(bm, M, pts, z0, z1):
    a = [bm.verts.new(M @ Vector((x, y, z0))) for x, y in pts]; b = [bm.verts.new(M @ Vector((x, y, z1))) for x, y in pts]
    bm.faces.new(a[::-1]); bm.faces.new(b)
    for i in range(len(pts)): bm.faces.new((a[i], a[(i + 1) % len(pts)], b[(i + 1) % len(pts)], b[i]))
def add_ring(bm, M, inner, outer, z0, z1):
    k = len(inner); lay = []
    for z in (z0, z1):
        lay.append(([bm.verts.new(M @ Vector((x, y, z))) for x, y in inner], [bm.verts.new(M @ Vector((x, y, z))) for x, y in outer]))
    (i0, o0), (i1, o1) = lay
    for j in range(k):
        q = (j + 1) % k
        bm.faces.new((i1[j], o1[j], o1[q], i1[q])); bm.faces.new((i0[q], o0[q], o0[j], i0[j]))
        bm.faces.new((o0[j], o0[q], o1[q], o1[j])); bm.faces.new((i0[j], i1[j], i1[q], i0[q]))
def add_box(bm, M, sx, sy, sz):
    g = bmesh.ops.create_cube(bm, size=1.0)["verts"]
    for v in g: v.co = M @ Vector((v.co.x * sx, v.co.y * sy, v.co.z * sz))
def add_rivet(bm, M, x, y, z, r=0.055):
    pts = [(x + r * math.cos(a * math.pi / 3), y + r * math.sin(a * math.pi / 3)) for a in range(6)]
    add_prism(bm, M, pts, z, z + r * 0.9)

# ---------------------------------------------------------------- one piece
def holed(src_name, panels, hole, wall=0.32, pointy=True, top_hole=None, seams=True):
    """panels: list of panel centre heights as fractions of the piece height; hole: (rx, rz) as fractions of face width."""
    src = bpy.data.objects[src_name]
    o = src.copy(); o.data = src.data.copy(); col.objects.link(o); o.hide_render = False; o.hide_set(False)
    o.data.materials.clear(); o.data.materials.append(COPPER); o.data.materials.append(INSIDE)
    o.matrix_world = Matrix.Identity(4); bpy.context.view_layer.update()
    bb = [Vector(c) for c in o.bound_box]; lo = Vector([min(v[i] for v in bb) for i in range(3)]); hi = Vector([max(v[i] for v in bb) for i in range(3)])
    c = (lo + hi) / 2; W = hi.x - lo.x; H = hi.z - lo.z
    cut = bmesh.new(); extra = bmesh.new(); frame = bmesh.new()
    # hollow inside (closed at both ends)
    half_in = min(W / 2 - wall - 0.25, W * 0.36)
    add_box(cut, Matrix.Translation(c), 2 * half_in, 2 * half_in, H - 2 * wall)
    # an inner framework: centre post and cross bars at each hole
    add_box(frame, Matrix.Translation(c), 0.22 * W / 5, 0.22 * W / 5, H - 2 * wall)
    for f in panels:
        z = lo.z + f * H
        add_box(frame, Matrix.Translation((c.x, c.y, z)), 2 * half_in, 0.12, 0.12)
        add_box(frame, Matrix.Translation((c.x, c.y, z + 0.5)), 0.12, 2 * half_in, 0.12)
    dirs = [Vector((1, 0, 0)), Vector((-1, 0, 0)), Vector((0, 1, 0)), Vector((0, -1, 0))]
    for d in dirs:
        for f in panels:
            z = lo.z + f * H
            ok, p, n, _ = o.ray_cast(c + d * W + Vector((0, 0, z - c.z)), -d)
            if not ok: continue
            M = frame_at(p, n); rx, rz = hole[0] * W, hole[1] * W
            add_prism(cut, M, hex2(rx, rz, pointy), -(wall + 0.6), 0.4)
            inner = hex2(rx, rz, pointy); fw = 0.16 * W / 5 + 0.06
            outer = hex2(rx + fw * 1.15, rz + fw * 1.15, pointy)
            add_ring(extra, M, inner, outer, -0.03, 0.09)
            mid = hex2(rx + fw * 0.58, rz + fw * 0.58, pointy)
            for x, y in mid: add_rivet(extra, M, x, y, 0.09)
            for i in range(6):   # rivets between the corners too
                (x0, y0), (x1, y1) = mid[i], mid[(i + 1) % 6]; add_rivet(extra, M, (x0 + x1) / 2, (y0 + y1) / 2, 0.09)
        if seams and len(panels) > 1:   # a riveted plate seam between panels
            for k in range(len(panels) - 1):
                z = lo.z + (panels[k] + panels[k + 1]) / 2 * H
                ok, p, n, _ = o.ray_cast(c + d * W + Vector((0, 0, z - c.z)), -d)
                if not ok: continue
                M = frame_at(p, n); wd = W * 0.78
                add_box(extra, M @ Matrix.Translation((0, 0, 0.03)), wd, 0.16, 0.1)
                for i in range(9): add_rivet(extra, M, -wd / 2 + 0.2 + i * (wd - 0.4) / 8, 0, 0.08, 0.05)
    if top_hole:
        ok, p, n, _ = o.ray_cast(c + Vector((0, 0, H)), Vector((0, 0, -1)))
        if ok:
            M = Matrix(((1, 0, 0, p.x), (0, 1, 0, p.y), (0, 0, 1, p.z), (0, 0, 0, 1))); s = top_hole * W
            add_prism(cut, M, [(-s, -s), (s, -s), (s, s), (-s, s)], -(wall + 0.6), 0.4)
            add_ring(extra, M, [(-s, -s), (s, -s), (s, s), (-s, s)], [(-s - .25, -s - .25), (s + .25, -s - .25), (s + .25, s + .25), (-s - .25, s + .25)], -0.03, 0.09)
    cutter = new_obj(o.name + "_cut", cut, [INSIDE])
    mod = o.modifiers.new("holes", "BOOLEAN"); mod.operation = "DIFFERENCE"; mod.solver = "EXACT"; mod.object = cutter
    try: mod.material_mode = "TRANSFER"
    except Exception: pass
    bpy.context.view_layer.objects.active = o
    bpy.ops.object.modifier_apply(modifier=mod.name)
    # faces lying on the cutter (hole walls, the hollow inside) take the dark inside material
    inside = 0
    for f in o.data.polygons:
        ok, q, _, _ = cutter.closest_point_on_mesh(f.center)
        if ok and (q - f.center).length < 2e-3: f.material_index = 1; inside += 1
    print("INSIDE", o.name, inside, "of", len(o.data.polygons), flush=True)
    bpy.data.objects.remove(cutter)
    ex = new_obj(o.name + "_frames", extra, [COPPER]); fr = new_obj(o.name + "_inner", frame, [FRAME])
    for x in (ex, fr): x.parent = o
    return o, H

# ---------------------------------------------------------------- the mast (seed 1)
R = "needle_R2.5_"
spec = [  # piece, panel centres, hole (rx, rz of face width), pointy-up, square top hole
    ("foot_v1_lod0", [0.5], (0.24, 0.17), False, None),
    ("shaft8_v0_lod0", [0.27, 0.74], (0.2, 0.3), True, None),
    ("collar_v1_lod0", [0.5], (0.13, 0.08), False, None),
    ("shaft8_v1_lod0", [0.27, 0.74], (0.2, 0.3), True, None),
    ("collar_v0_lod0", [0.5], (0.13, 0.07), False, None),
    ("cap_v1_lod0", [0.5], (0.12, 0.08), False, 0.14),
]
z = 0.0; pieces = []
kinds = [n.split("_")[0] for n, *_ in spec]
for k, (name, pan, hole, pointy, top) in enumerate(spec):
    o, H = holed(R + name, pan, hole, pointy=pointy, top_hole=top)
    lb = [Vector(cn) for cn in o.bound_box]
    for x in [o] + list(o.children):   # the gradient under and over each collar (copper.oxidise)
        x["z_lo"] = min(v.z for v in lb); x["z_hi"] = max(v.z for v in lb)
        x["ox_lo"] = float(kinds[k].startswith("shaft") and k > 0 and kinds[k - 1] == "collar")
        x["ox_hi"] = float(kinds[k].startswith("shaft") and k + 1 < len(kinds) and kinds[k + 1] == "collar")
    bb = [Vector(cn) for cn in o.bound_box]; zmin = min(v.z for v in bb)
    o.location = (0, 0, z - zmin); z += H; pieces.append(o); o.name = "copper_" + name
    print("PIECE", name, len(o.data.polygons), "faces", flush=True)
TOP = z

def rasterize(o, res):
    me = o.data; me.calc_loop_triangles(); uv = me.uv_layers.active.data
    pos = np.zeros((res, res, 3), np.float32); fill = np.zeros((res, res), bool)
    V = np.array([v.co for v in me.vertices], np.float32)
    for t in me.loop_triangles:
        uvs = np.array([uv[l].uv[:] for l in t.loops]) * res - 0.5; P3 = V[list(t.vertices)]
        x0, y0 = np.maximum(np.floor(uvs.min(0)).astype(int) - 1, 0); x1, y1 = np.minimum(np.ceil(uvs.max(0)).astype(int) + 1, res - 1)
        if x1 < x0 or y1 < y0: continue
        xs, ys = np.meshgrid(np.arange(x0, x1 + 1), np.arange(y0, y1 + 1))
        (ax, ay), (bx, by), (cx, cy) = uvs; den = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
        if abs(den) < 1e-12: continue
        l0 = ((by - cy) * (xs - cx) + (cx - bx) * (ys - cy)) / den; l1 = ((cy - ay) * (xs - cx) + (ax - cx) * (ys - cy)) / den; l2 = 1 - l0 - l1
        e = -0.7 / max(1.0, math.sqrt(abs(den))); m = (l0 >= e) & (l1 >= e) & (l2 >= e)
        if not m.any(): continue
        Lb = np.stack([np.clip(l0, 0, 1), np.clip(l1, 0, 1), np.clip(l2, 0, 1)], -1); Lb /= Lb.sum(-1, keepdims=True)
        pos[ys[m], xs[m]] = (Lb @ P3)[m]; fill[ys[m], xs[m]] = True
    return pos, fill

def bake_edges(o):
    """Unwrap o and write its edge map: 1 at a sharp edge (faces meeting at > 25 deg, or open), falling to 0 at EDGE_W."""
    bpy.ops.object.select_all(action="DESELECT"); o.select_set(True); bpy.context.view_layer.objects.active = o
    bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(angle_limit=math.radians(60), island_margin=0.01, scale_to_bounds=False)
    bpy.ops.object.mode_set(mode="OBJECT")
    bm = bmesh.new(); bm.from_mesh(o.data)
    segs = [(e.verts[0].co.copy(), e.verts[1].co.copy()) for e in bm.edges
            if (len(e.link_faces) != 2 or e.calc_face_angle(0.0) > math.radians(25)) and e.calc_length() > 0.15]   # rivets too small to matter
    area = sum(f.calc_area() for f in bm.faces); bm.free()
    res = int(min(1024, 2 ** math.ceil(math.log2(max(64, math.sqrt(area) * EDGE_DENS)))))
    pos, fill = rasterize(o, res)
    idx = np.flatnonzero(fill.ravel()); P = pos.reshape(-1, 3)[idx]; d = np.full(len(P), 1e9, np.float32)
    order = np.argsort(P[:, 2]); Pz = P[order, 2]
    for a, b in segs:   # only the texels within EDGE_W of this edge's box
        a = np.array(a, np.float32); b = np.array(b, np.float32)
        lo, hi = np.searchsorted(Pz, min(a[2], b[2]) - EDGE_W), np.searchsorted(Pz, max(a[2], b[2]) + EDGE_W)
        if hi <= lo: continue
        sel = order[lo:hi]; p = P[sel]
        box = np.all((p >= np.minimum(a, b) - EDGE_W) & (p <= np.maximum(a, b) + EDGE_W), axis=1)
        if not box.any(): continue
        sel, p = sel[box], p[box]; ab = b - a
        t = np.clip(((p - a) @ ab) / max(float(ab @ ab), 1e-12), 0, 1)
        dist = np.linalg.norm(p - (a + t[:, None] * ab), axis=1)
        d[sel] = np.minimum(d[sel], dist)
    v = np.clip(1 - d / EDGE_W, 0, 1) ** 2
    img = np.zeros(res * res, np.float32); img[idx] = v; img = img.reshape(res, res); f = fill.copy()
    for _ in range(6):   # bleed into the gutters
        acc = np.zeros_like(img); cnt = np.zeros_like(img)
        for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            acc += np.roll(img * f, (dy, dx), (0, 1)); cnt += np.roll(f.astype(np.float32), (dy, dx), (0, 1))
        grow = (~f) & (cnt > 0); img[grow] = acc[grow] / cnt[grow]; f = f | grow
    im = bpy.data.images.new(o.name + "_edges", res, res, alpha=False); im.colorspace_settings.name = "Non-Color"
    im.pixels.foreach_set(np.concatenate([np.repeat(img.reshape(-1, 1), 3, 1), np.ones((res * res, 1), np.float32)], 1).ravel())
    im.filepath_raw = os.path.join(OUT, "edges", o.name + ".png"); im.file_format = "PNG"; im.save(); im.pack()
    m = o.data.materials[0].copy(); m.name = "copper " + o.name; m.node_tree.nodes["edge map"].image = im; o.data.materials[0] = m
    print("EDGES", o.name, res, len(segs), "edges", flush=True)

import os
os.makedirs(os.path.join(OUT, "edges"), exist_ok=True)
for p in pieces:
    for x in [p] + [c for c in p.children if c.name.endswith("_frames")]:
        bake_edges(x)

# ---------------------------------------------------------------- render next to the seed 1 design
w = bpy.data.worlds.new("W"); w.use_nodes = True; wn = w.node_tree; bg = wn.nodes["Background"]; bg.inputs[1].default_value = 1.0; sc.world = w
tc = wn.nodes.new("ShaderNodeTexCoord"); sp = wn.nodes.new("ShaderNodeSeparateXYZ"); wn.links.new(tc.outputs["Generated"], sp.inputs[0])
wr = wn.nodes.new("ShaderNodeValToRGB"); we = wr.color_ramp.elements
we[0].position = 0.35; we[0].color = (0.12, 0.11, 0.1, 1); we[1].position = 0.52; we[1].color = (1.0, 0.98, 0.95, 1); we.new(0.8).color = (0.55, 0.62, 0.75, 1)
mr = wn.nodes.new("ShaderNodeMapRange"); mr.inputs["From Min"].default_value = -1; wn.links.new(sp.outputs["Z"], mr.inputs["Value"]); wn.links.new(mr.outputs[0], wr.inputs[0])
wn.links.new(wr.outputs["Color"], bg.inputs[0])
sc.render.film_transparent = True
sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN")); sun.data.energy = 3.0; sun.rotation_euler = (math.radians(50), 0, math.radians(30)); col.objects.link(sun)
cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam")); col.objects.link(cam); sc.camera = cam; cam.data.type = "ORTHO"
eng = [e.identifier for e in bpy.types.RenderSettings.bl_rna.properties["engine"].enum_items]
sc.render.engine = "BLENDER_EEVEE_NEXT" if "BLENDER_EEVEE_NEXT" in eng else "BLENDER_EEVEE"
try: sc.eevee.use_gtao = True
except Exception: pass
sc.view_settings.view_transform = "AgX"
sc.view_settings.look = "AgX - Medium High Contrast" if "AgX - Medium High Contrast" in [i.identifier for i in sc.view_settings.bl_rna.properties["look"].enum_items_static] else "None"
ctr = Vector((0, 0, TOP / 2)); d = Vector((1, -1.2, 0.35)).normalized()
cam.location = ctr + d * TOP * 3; cam.rotation_euler = (-d).to_track_quat("-Z", "Y").to_euler(); cam.data.ortho_scale = TOP * 1.05
sc.render.resolution_x, sc.render.resolution_y = 512, 1408; sc.render.filepath = OUT + "/proto_mast.png"; bpy.ops.render.render(write_still=True)
# close on one shaft
t = pieces[1].location + Vector((0, 0, 4)); cam.data.type = "PERSP"; cam.data.lens = 50
cam.location = t + Vector((1, -1.2, 0.35)).normalized() * 16; cam.rotation_euler = (t - cam.location).to_track_quat("-Z", "Y").to_euler()
sc.render.resolution_x, sc.render.resolution_y = 900, 1100; sc.render.filepath = OUT + "/proto_close.png"; bpy.ops.render.render(write_still=True)
for o in list(sc.objects):
    if o.users_collection and o.users_collection[0] != col: bpy.data.objects.remove(o)
bpy.ops.outliner.orphans_purge(do_recursive=True)
bpy.ops.wm.save_as_mainfile(filepath=OUT + "/needle_copper.blend")
