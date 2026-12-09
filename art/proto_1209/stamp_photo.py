"""Paint stamped textures onto stacked spire pillars (worn / broken, photo / toon) and render them side by side."""
import bpy, bmesh, sys, math, json, random, os
import numpy as np
from mathutils import Vector, Matrix
OUT = sys.argv[sys.argv.index("--") + 1]; os.makedirs(OUT + "/tex", exist_ok=True)
P = "/home/nick/Projects/sky-surf/shots/art/comfy/pillars/"
LIB = json.load(open(P + "stamps/lib.json"))
DENS = 32.0   # texels per metre
sc = bpy.context.scene
for o in list(sc.objects): o.hide_render = True; o.hide_set(True)
STACK = ["foot_v0", "shaft9_v0", "collar_v0", "shaft12_v0", "collar_v1", "shaft9_v1", "cap_v0"]
ROT = math.radians(35)

# ------------------------------------------------------------ images
def load_img(path):
    im = bpy.data.images.load(path, check_existing=True)
    w, h = im.size; a = np.empty(w * h * 4, np.float32); im.pixels.foreach_get(a)
    return a.reshape(h, w, 4)[::-1].copy()   # row 0 = top
def pyramid(a):
    pm = a.copy(); pm[..., :3] *= pm[..., 3:4]; out = [pm]
    while min(out[-1].shape[:2]) > 16:
        b = out[-1]; h, w = b.shape[0] // 2 * 2, b.shape[1] // 2 * 2
        out.append(b[:h, :w].reshape(h // 2, 2, w // 2, 2, 4).mean(axis=(1, 3)))
    return out
CACHE = {}
def stamp(path):
    if path not in CACHE: CACHE[path] = pyramid(load_img(path))
    return CACHE[path]
def streak_stamp():
    h, w = 256, 64; y = np.linspace(0, 1, h)[:, None]; x = np.linspace(-1, 1, w)[None, :]
    width = 0.9 - 0.6 * y; a = np.clip(1 - np.abs(x) / width, 0, 1) ** 0.7 * (1 - y) ** 1.3 * 0.42
    rng = np.random.default_rng(len(CACHE)); a *= 0.75 + 0.25 * rng.random((h, 1))
    s = np.zeros((h, w, 4), np.float32); s[..., 0] = 0.22; s[..., 1] = 0.22; s[..., 2] = 0.2; s[..., 3] = a
    return pyramid(s)

# ------------------------------------------------------------ geometry
def unwrap(o):
    bpy.ops.object.select_all(action="DESELECT"); o.hide_set(False); o.select_set(True)
    bpy.context.view_layer.objects.active = o
    bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(angle_limit=math.radians(60), island_margin=0.01, scale_to_bounds=False)
    bpy.ops.object.mode_set(mode="OBJECT")

def rasterize(o):
    me = o.data; me.calc_loop_triangles(); uv = me.uv_layers.active.data
    area = sum(p.area for p in me.polygons) * (o.matrix_world.to_3x3().determinant() ** (2 / 3))
    res = int(2 ** math.ceil(math.log2(max(64, math.sqrt(area) * DENS * 1.2)))); res = min(res, 4096)
    pos = np.zeros((res, res, 3), np.float32); nrm = np.zeros((res, res, 3), np.float32); fill = np.zeros((res, res), bool)
    M = o.matrix_world; N = M.to_3x3().inverted().transposed()
    V = np.array([M @ v.co for v in me.vertices], np.float32)
    for t in me.loop_triangles:
        uvs = np.array([uv[l].uv[:] for l in t.loops]) * res - 0.5
        P3 = V[list(t.vertices)]; n = np.array((N @ t.normal).normalized())
        x0, y0 = np.floor(uvs.min(0)).astype(int) - 1; x1, y1 = np.ceil(uvs.max(0)).astype(int) + 1
        x0, y0 = max(x0, 0), max(y0, 0); x1, y1 = min(x1, res - 1), min(y1, res - 1)
        if x1 < x0 or y1 < y0: continue
        xs, ys = np.meshgrid(np.arange(x0, x1 + 1), np.arange(y0, y1 + 1))
        (ax, ay), (bx, by), (cx, cy) = uvs
        den = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
        if abs(den) < 1e-12: continue
        l0 = ((by - cy) * (xs - cx) + (cx - bx) * (ys - cy)) / den
        l1 = ((cy - ay) * (xs - cx) + (ax - cx) * (ys - cy)) / den
        l2 = 1 - l0 - l1
        e = -0.7 / max(1.0, math.sqrt(abs(den)))   # conservative: a texel past the edge still gets the face
        m = (l0 >= e) & (l1 >= e) & (l2 >= e)
        if not m.any(): continue
        L = np.stack([np.clip(l0, 0, 1), np.clip(l1, 0, 1), np.clip(l2, 0, 1)], -1); L /= L.sum(-1, keepdims=True)
        p = L @ P3
        yy, xx = ys[m], xs[m]
        pos[yy, xx] = p[m]; nrm[yy, xx] = n; fill[yy, xx] = True
    return res, pos, nrm, fill

# ------------------------------------------------------------ painting
class Canvas:
    def __init__(self, pieces):
        self.pieces = pieces
        P_, N_, I_ = [], [], []
        for k, (o, res, pos, nrm, fill) in enumerate(pieces):
            idx = np.flatnonzero(fill.ravel()); P_.append(pos.reshape(-1, 3)[idx]); N_.append(nrm.reshape(-1, 3)[idx])
            I_.append(np.stack([np.full(len(idx), k), idx], 1))
        self.p = np.concatenate(P_); self.n = np.concatenate(N_); self.ix = np.concatenate(I_)
        order = np.argsort(self.p[:, 2]); self.p, self.n, self.ix = self.p[order], self.n[order], self.ix[order]
        self.z = self.p[:, 2].copy(); self.col = np.zeros((len(self.p), 3), np.float32)
    def base(self, rgb): self.col[:] = rgb
    def put(self, pyr, c, n, size, rot=0.0, up=None, depth=0.6, mindot=0.3, hard=False, opacity=1.0, tint=None, desat=0.0):
        c = np.asarray(c, np.float32); n = np.asarray(n, np.float32); n = n / np.linalg.norm(n)
        sw, sh = (size, size) if np.isscalar(size) else size
        r = max(sw, sh) * 0.75 + depth
        lo, hi = np.searchsorted(self.z, c[2] - r), np.searchsorted(self.z, c[2] + r)
        if hi <= lo: return
        p = self.p[lo:hi]; tn = self.n[lo:hi]; d = p - c
        u = np.array(up if up is not None else (0, 0, 1), np.float32); u = u - n * (u @ n)
        if np.linalg.norm(u) < 0.2: u = np.array((1, 0, 0), np.float32) - n * n[0]
        u /= np.linalg.norm(u); rr = np.cross(u, n)
        cs, sn = math.cos(rot), math.sin(rot); u, rr = cs * u + sn * rr, cs * rr - sn * u
        a = d @ rr / sw; b = d @ u / sh; dz = np.abs(d @ n)
        m = (np.abs(a) < 0.5) & (np.abs(b) < 0.5) & (dz < depth) & (tn @ n > mindot)
        if not m.any(): return
        texel_m = 1.0 / DENS; px_per_m = pyr[0].shape[1] / sw
        lev = int(np.clip(math.floor(math.log2(max(1.0, px_per_m * texel_m / 1.5))), 0, len(pyr) - 1)); img = pyr[lev]
        h, w = img.shape[:2]
        X = np.clip(((a[m] + 0.5) * w).astype(int), 0, w - 1); Y = np.clip(((0.5 - b[m]) * h).astype(int), 0, h - 1)
        s = img[Y, X]; al = s[:, 3]
        rgb = s[:, :3] / np.maximum(al[:, None], 1e-4)
        if tint is not None: rgb = rgb * np.asarray(tint, np.float32)
        if desat: g = rgb.mean(1, keepdims=True); rgb = rgb + (g - rgb) * desat
        if hard: al = (al > 0.5).astype(np.float32)
        al = al * opacity
        sel = np.flatnonzero(m) + lo
        self.col[sel] = self.col[sel] * (1 - al[:, None]) + rgb * al[:, None]
    def write(self, name):
        imgs = []
        for k, (o, res, pos, nrm, fill) in enumerate(self.pieces):
            sel = self.ix[:, 0] == k
            buf = np.zeros((res * res, 3), np.float32); buf[self.ix[sel, 1]] = self.col[sel]
            f = fill.ravel().copy(); buf = buf.reshape(res, res, 3); f = f.reshape(res, res)
            for _ in range(6):   # bleed into the gutters so seams don't show
                acc = np.zeros_like(buf); cnt = np.zeros((res, res), np.float32)
                for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    acc += np.roll(buf * f[..., None], (dy, dx), (0, 1)); cnt += np.roll(f, (dy, dx), (0, 1))
                grow = (~f) & (cnt > 0); buf[grow] = acc[grow] / cnt[grow][:, None]; f = f | grow
            im = bpy.data.images.new(f"{name}_{k}", res, res, alpha=False)
            px = np.concatenate([buf, np.ones((res, res, 1), np.float32)], -1)
            im.pixels.foreach_set(px.ravel()); im.filepath_raw = f"{OUT}/tex/{name}_{k}.png"; im.file_format = "PNG"; im.save()
            imgs.append(im)
        return imgs

# ------------------------------------------------------------ rules
def pick(cv, mask, k, rng):
    idx = np.flatnonzero(mask)
    return [] if len(idx) == 0 else rng.choice(idx, size=min(k, len(idx)), replace=len(idx) < k)
def lib(style, kind): return [P + "stamps/" + f.split("/stamps/")[1] for f in LIB[style][kind]]

def paint(cv, style, state, cx, seed):
    rng = np.random.default_rng(seed); R = random.Random(seed)
    toon = style == "toon"
    up = cv.n[:, 2] > 0.7; side = np.abs(cv.n[:, 2]) < 0.3
    # pillar-local coordinates (for corners)
    c, s = math.cos(-ROT), math.sin(-ROT); lx = (cv.p[:, 0] - cx) * c - cv.p[:, 1] * s; ly = (cv.p[:, 0] - cx) * s + cv.p[:, 1] * c
    corner = side & (np.abs(lx) > 3.1) & (np.abs(ly) > 3.1)
    levels = np.unique(np.round(cv.p[up, 2] * 2) / 2)
    below = np.zeros(len(cv.p), bool)
    for L in levels: below |= side & (cv.p[:, 2] < L - 0.05) & (cv.p[:, 2] > L - 0.7)
    area = len(cv.p) / DENS ** 2
    def corner_normal(i):
        sx, sy = np.sign(lx[i]), np.sign(ly[i]); v = np.array((sx, sy, 0.0)) / math.sqrt(2)
        return np.array((v[0] * math.cos(ROT) - v[1] * math.sin(ROT), v[0] * math.sin(ROT) + v[1] * math.cos(ROT), 0))
    # base
    if toon:
        cv.base((0.47, 0.48, 0.51))
        for i in pick(cv, side | up, int(area / 9), rng):
            f = R.choice(lib("toon", "patch")[:7])
            if "patch/0" in f and int(f[-6:-4]) >= 3: continue
            cv.put(stamp(f), cv.p[i], cv.n[i], R.uniform(1.5, 3.5), R.uniform(0, 6.3), hard=True, opacity=R.choice((0.5, 0.8)))
    else:
        cv.base((0.45, 0.46, 0.47))
        kinds = lib("photo", "stone") + (lib("photo", "stone_worn") if state == "worn" else [])
        for i in pick(cv, np.ones(len(cv.p), bool), int(area / 2.2), rng):
            f = R.choice(kinds); vert = "stone_worn" in f
            cv.put(stamp(f), cv.p[i], cv.n[i], R.uniform(2.5, 4.0), 0 if vert else R.uniform(0, 6.3), mindot=0.5, desat=0.85 if vert else 0.0)
    if state == "worn":
        # rain streaks hanging from every ledge
        for i in pick(cv, below, int(area / 12), rng):
            L = R.uniform(1.5, 5.5); W = R.uniform(0.3, 0.9)
            if toon:
                f = R.choice(lib("toon", "streak") + lib("toon", "patch")[3:7])
                cv.put(stamp(f), cv.p[i] - np.array((0, 0, L / 2)), cv.n[i], (W * 1.6, L), hard=True, opacity=0.55, mindot=0.8)
            else:
                cv.put(streak_stamp(), cv.p[i] - np.array((0, 0, L / 2)), cv.n[i], (W, L), mindot=0.8)
        # cracks
        for i in pick(cv, side, int(area / 30), rng):
            cv.put(stamp(R.choice(lib(style, "crack"))), cv.p[i], cv.n[i], R.uniform(1.8, 3.8), R.uniform(0, 6.3), hard=toon, mindot=0.6)
        if False:  # moss removed (designer, 2026-12-09)
            # moss: on the ledges' tops, then hanging over their lips
          for i in pick(cv, up, int(np.count_nonzero(up) / DENS ** 2 / (2.5 if toon else 1.2)), rng):
              cv.put(stamp(R.choice(lib(style, "moss_fill" if not toon else "moss"))), cv.p[i], cv.n[i], R.uniform(0.7, 1.6) if toon else R.uniform(1.0, 2.2), R.uniform(0, 6.3), hard=toon, depth=0.3)
          for i in pick(cv, below, int(area / 30), rng):
              sz = R.uniform(0.6, 1.4)
              cv.put(stamp(R.choice(lib(style, "moss"))), cv.p[i] - np.array((0, 0, sz * 0.3)), cv.n[i], sz, 0 if toon else R.uniform(-0.4, 0.4), hard=toon, mindot=0.5, depth=1.0)
    else:
        # chips on the corners and lips, fractures running out of them, a few hairline cracks
        chips = list(pick(cv, corner, int(area / 55), rng)) + list(pick(cv, below, int(area / 120), rng))
        for i in chips:
            n = corner_normal(i) if corner[i] else cv.n[i]
            cv.put(stamp(R.choice(lib(style, "chip"))), cv.p[i], n, R.uniform(0.9, 2.4), R.uniform(0, 6.3), hard=toon, mindot=0.2, depth=1.2, tint=(0.92, 0.92, 0.95) if toon else None)
        for i in chips[: len(chips) // 3]:
            cv.put(stamp(R.choice(lib(style, "fracture"))), cv.p[i] + rng.normal(0, 0.6, 3) * (1, 1, 2), cv.n[i] if not corner[i] else corner_normal(i),
                   R.uniform(2.5, 5.0), R.uniform(-0.6, 0.6), hard=toon, mindot=0.2, depth=1.2)
        for i in pick(cv, side, int(area / 70), rng):
            cv.put(stamp(R.choice(lib(style, "crack"))), cv.p[i], cv.n[i], R.uniform(1.5, 3.0), R.uniform(0, 6.3), hard=toon, mindot=0.6)

# ------------------------------------------------------------ materials
line = bpy.data.materials.new("outline"); line.use_nodes = True; line.use_backface_culling = True
ln = line.node_tree; [ln.nodes.remove(n) for n in list(ln.nodes)]
lo_ = ln.nodes.new("ShaderNodeOutputMaterial"); le = ln.nodes.new("ShaderNodeEmission"); le.inputs["Color"].default_value = (0.12, 0.12, 0.14, 1)
ln.links.new(le.outputs[0], lo_.inputs[0])
def material(name, image, toon):
    m = bpy.data.materials.new(name); m.use_nodes = True; nt = m.node_tree; [nt.nodes.remove(n) for n in list(nt.nodes)]
    out = nt.nodes.new("ShaderNodeOutputMaterial"); t = nt.nodes.new("ShaderNodeTexImage"); t.image = image
    if toon:
        dif = nt.nodes.new("ShaderNodeBsdfDiffuse"); s2r = nt.nodes.new("ShaderNodeShaderToRGB"); nt.links.new(dif.outputs[0], s2r.inputs[0])
        bw = nt.nodes.new("ShaderNodeRGBToBW"); nt.links.new(s2r.outputs[0], bw.inputs[0])
        k = nt.nodes.new("ShaderNodeMath"); k.operation = "MULTIPLY"; k.inputs[1].default_value = 1 / 3.5; nt.links.new(bw.outputs[0], k.inputs[0])
        ramp = nt.nodes.new("ShaderNodeValToRGB"); ramp.color_ramp.interpolation = "CONSTANT"; e = ramp.color_ramp.elements
        e[0].position = 0; e[0].color = (0.55, 0.57, 0.66, 1); e[1].position = 0.08; e[1].color = (0.8, 0.8, 0.84, 1); e.new(0.45).color = (1.05, 1.02, 0.97, 1)
        nt.links.new(k.outputs[0], ramp.inputs[0])
        mul = nt.nodes.new("ShaderNodeMix"); mul.data_type = "RGBA"; mul.blend_type = "MULTIPLY"; mul.inputs["Factor"].default_value = 1
        nt.links.new(t.outputs["Color"], mul.inputs[6]); nt.links.new(ramp.outputs["Color"], mul.inputs[7])
        em = nt.nodes.new("ShaderNodeEmission"); em.inputs["Strength"].default_value = 1.35
        nt.links.new(mul.outputs[2], em.inputs["Color"]); nt.links.new(em.outputs[0], out.inputs[0])
    else:
        b = nt.nodes.new("ShaderNodeBsdfPrincipled"); b.inputs["Roughness"].default_value = 0.9; nt.links.new(t.outputs["Color"], b.inputs["Base Color"])
        bump = nt.nodes.new("ShaderNodeBump"); bump.inputs["Strength"].default_value = 0.3; bump.inputs["Distance"].default_value = 0.05
        bwn = nt.nodes.new("ShaderNodeRGBToBW"); nt.links.new(t.outputs["Color"], bwn.inputs[0]); nt.links.new(bwn.outputs[0], bump.inputs["Height"])
        nt.links.new(bump.outputs[0], b.inputs["Normal"]); nt.links.new(b.outputs[0], out.inputs[0])
    return m

# ------------------------------------------------------------ build
W = 22; H = 0
for col_i, (style, state) in enumerate((("photo", "worn"), ("photo", "broken"))):
    x = (col_i - 0.5) * W; z = 0.0; pieces = []
    for part in STACK:
        src = bpy.data.objects[f"spire_R4_{part}_lod0"]
        o = src.copy(); o.data = src.data.copy(); o.name = f"{style}_{state}_{part}"; sc.collection.objects.link(o)
        o.hide_render = False; o.hide_set(False); o.data.materials.clear()
        bb = [Vector(cn) for cn in o.bound_box]; zmin = min(v.z for v in bb); zmax = max(v.z for v in bb)
        o.location = (x, 0, z - zmin); o.rotation_euler = (0, 0, ROT); z += zmax - zmin
        bpy.context.view_layer.update(); unwrap(o)
        pieces.append((o,) + rasterize(o))
    H = max(H, z)
    cv = Canvas(pieces); paint(cv, style, state, x, seed=7 + col_i)
    for (o, *_), im in zip(pieces, cv.write(f"{style}_{state}")):
        o.data.materials.append(material(o.name, im, style == "toon"))
        if style == "toon":
            o.data.materials.append(line); sol = o.modifiers.new("ol", "SOLIDIFY")
            sol.thickness = 0.25; sol.offset = 1; sol.use_flip_normals = True; sol.material_offset = 1
    print("PAINTED", style, state, len(cv.p), "texels", flush=True)

bpy.ops.mesh.primitive_plane_add(size=400, location=(0, 0, 0)); g = bpy.context.object
gm = bpy.data.materials.new("g"); gm.use_nodes = True; gm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.25, 0.4, 0.2, 1); g.data.materials.append(gm)
w = bpy.data.worlds.new("W"); w.use_nodes = True; bg = w.node_tree.nodes["Background"]; bg.inputs[0].default_value = (0.45, 0.62, 0.9, 1); bg.inputs[1].default_value = 0.8; sc.world = w
sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN")); sun.data.energy = 3.5; sun.data.angle = 0.02
sun.rotation_euler = (math.radians(50), 0, math.radians(-75)); sc.collection.objects.link(sun)
cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam")); sc.collection.objects.link(cam); sc.camera = cam
eng = [e.identifier for e in bpy.types.RenderSettings.bl_rna.properties["engine"].enum_items]
sc.render.engine = "BLENDER_EEVEE_NEXT" if "BLENDER_EEVEE_NEXT" in eng else "BLENDER_EEVEE"
sc.view_settings.view_transform = "Standard"
tgt = Vector((0, 0, H * 0.5)); cam.location = tgt + Vector((0, -1, 0.12)).normalized() * H * 1.6
cam.rotation_euler = (tgt - cam.location).to_track_quat("-Z", "Y").to_euler()
sc.render.resolution_x, sc.render.resolution_y = 1200, 1100
sc.render.filepath = OUT + "/nomoss_full.png"; bpy.ops.render.render(write_still=True)
for i, name in enumerate(("photo_worn", "photo_broken")):
    t = Vector(((i - 0.5) * W, 0, H * 0.42)); cam.location = t + Vector((0.3, -1, 0.3)).normalized() * 24
    cam.rotation_euler = (t - cam.location).to_track_quat("-Z", "Y").to_euler()
    sc.render.resolution_x, sc.render.resolution_y = 800, 1000
    sc.render.filepath = f"{OUT}/nomoss_close_{name}.png"; bpy.ops.render.render(write_still=True)
for o in sc.objects:
    if o.name.startswith("spire_R4"): bpy.data.objects.remove(o)
bpy.ops.wm.save_as_mainfile(filepath=OUT + "/pillar_stamped_nomoss.blend")
