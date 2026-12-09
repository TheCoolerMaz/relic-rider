"""Colour the designer's mask by its own shapes (the generated texture doesn't line up with the retopo's features).

    blender -b mask_highpoly.blend -P paint_mask.py -- mask_highpoly.blend

Run after bake_mask.py (it needs mask_lowpoly and its UVs). Reads the designer's `RetopoFlow` from the front: a
depth and normal map by ray casts. Its step walls (faces turned > 25 deg from the smoothed surface) draw the design:
  the lens frame (her right, -X) with its socket (a circle fitted to the inner wall), the port disc (her left, +X, a
  circle fitted to its walls), the bridge between them, and every other pair of walls a seam, closed into a strip:
  bronze edges, a glowing core; bands beside the seams: engraved glyphs. paint_front_features.png shows what it found.
Paints colour, roughness/metal, height and glow in that front view (concept relic_s1: dark antique bronze, polished
trim, teal patina in the crevices, cyan light), projects it onto mask_lowpoly along Y and bakes it into the UV maps in
mask_textures/ (basecolor, orm: G rough B metal, normal from the engraving, emit). The inside of the shell is plain
bronze. The front paint is kept in mask_textures/paint_front_*.png. Saves the file in place (backup/ first).
"""
import bpy, os, shutil, sys, time
import numpy as np
from scipy import ndimage as nd
from mathutils import Vector
from mathutils.bvhtree import BVHTree

OUT = os.path.abspath(sys.argv[sys.argv.index('--') + 1])
HERE = os.path.dirname(OUT); TEX = os.path.join(HERE, 'mask_textures'); os.makedirs(TEX, exist_ok=True)
os.makedirs(os.path.join(HERE, 'backup'), exist_ok=True)
shutil.copy2(OUT, os.path.join(HERE, 'backup', os.path.basename(OUT)[:-6] + time.strftime('.before_paint_%m%d_%H%M%S.blend')))
RES = 2048
X0, X1, Z0, Z1, R = -0.10, 0.10, 1.285, 1.56, 0.00015         # the front view: 0.15 mm pixels
MM = 0.001 / R                                                # pixels per mm
rng = np.random.default_rng(7)

# ---------------------------------------------------------------- 1. the front relief
src = bpy.data.objects['RetopoFlow']; dg = bpy.context.evaluated_depsgraph_get()
me = bpy.data.meshes.new_from_object(src.evaluated_get(dg)); me.transform(src.matrix_world)
T = BVHTree.FromPolygons([v.co for v in me.vertices], [p.vertices for p in me.polygons])
W, H = int((X1 - X0) / R), int((Z1 - Z0) / R)
D = np.full((H, W), np.nan, np.float32); NV = np.zeros((H, W, 3), np.float32)
for r in range(H):
    z = Z1 - r * R
    for c in range(W):
        h = T.ray_cast(Vector((X0 + c * R, -0.5, z)), Vector((0, 1, 0)), 1.0)
        if h[0] is not None: D[r, c] = h[0].y; NV[r, c] = h[1]
bpy.data.meshes.remove(me)
m = np.isfinite(D)
xs = X0 + np.arange(W) * R; zs = Z1 - np.arange(H) * R
XX, ZZ = np.meshgrid(xs, zs)


def blur(a, mm, mask=m):
    s = mm * MM
    return nd.gaussian_filter(np.where(mask, a, 0), s) / np.maximum(nd.gaussian_filter(mask.astype(float), s), 1e-6)


NZ = -NV[..., 1]
edge = nd.distance_transform_edt(m) / MM                      # mm from the mask's outline
inside = m & (edge > 3.0)

# ---------------------------------------------------------------- 2. features, from the step walls
# A wall: a face turned > 25 deg from the smoothed surface (the shell's facets turn a few degrees, the modelled steps
# 60-90). The walls draw the design: the lens frame's outline and its socket, the disc's outline, the bridge, each
# seam as a pair of walls.
Nb = np.stack([blur(NV[..., i], 5) for i in range(3)], 2); Nb /= np.linalg.norm(Nb, axis=2, keepdims=True) + 1e-9
dev = np.degrees(np.arctan2(np.linalg.norm(np.cross(NV, Nb), axis=2), (NV * Nb).sum(2)))
WALL = nd.binary_closing(inside & (dev > 25), iterations=int(0.5 * MM)) & m
Wd = nd.binary_dilation(WALL, iterations=int(0.3 * MM))
lab, n = nd.label(m & ~Wd)
sizes = nd.sum(np.ones_like(lab), lab, range(1, n + 1))
shell_id = int(np.argmax(sizes)) + 1
regions = []
for i in range(1, n + 1):
    if i == shell_id or sizes[i - 1] < (1 * MM) ** 2: continue
    r_ = lab == i
    regions.append(dict(mask=r_, area=sizes[i - 1] / MM ** 2, x=XX[r_].mean(), z=ZZ[r_].mean(),
                        width=2 * nd.distance_transform_edt(r_).max() / MM))
for r_ in sorted(regions, key=lambda r_: -r_['area']): print('PAINT region x %.3f z %.3f area %.0f mm2 width %.1f mm' % (r_['x'], r_['z'], r_['area'], r_['width']))
# the lens: the biggest broad region on her right (-X)
lensr = max([r_ for r_ in regions if r_['x'] < -0.01 and r_['width'] > 6], key=lambda r_: r_['area'])
lens_fill = nd.binary_fill_holes(nd.binary_closing(lensr['mask'] | (Wd & nd.binary_dilation(lensr['mask'], iterations=int(1 * MM))), iterations=int(0.6 * MM)))
lcx, lcz = XX[lens_fill].mean(), ZZ[lens_fill].mean(); lr = np.sqrt(lens_fill.sum() / np.pi) / MM / 1000


def fit_circle(px, pz, cx, cz, r0, keep=1.2e-3, rounds=4):
    """Least-squares circle through wall pixels, dropping those off it (seams and the bridge join the rings)."""
    for _ in range(rounds):
        d = np.hypot(px - cx, pz - cz); sel = np.abs(d - r0) < max(keep, 0.25 * r0)
        if sel.sum() < 20: break
        A = np.stack([px[sel], pz[sel], np.ones(sel.sum())], 1); bb = px[sel] ** 2 + pz[sel] ** 2
        sol = np.linalg.lstsq(A, bb, rcond=None)[0]; cx, cz = sol[0] / 2, sol[1] / 2; r0 = np.sqrt(sol[2] + cx ** 2 + cz ** 2)
        keep *= 0.7
    return cx, cz, r0


# the socket: the wall inside the lens frame (an open C), as a circle
inner = WALL & lens_fill & (nd.distance_transform_edt(lens_fill) / MM > 2.0)
if inner.sum() > 50:
    scx, scz, sr = fit_circle(XX[inner], ZZ[inner], lcx, lcz, lr * 0.55)
else:
    scx, scz, sr = lcx, lcz, lr * 0.55
socket = np.hypot(XX - scx, ZZ - scz) < sr - 0.25e-3
frame = lens_fill & ~socket
# the disc: walls on her left at the lens's height, as a circle
cand = WALL & (XX > 0.01) & (np.abs(ZZ - lcz) < 1.6 * lr)
dcx, dcz, dr = fit_circle(XX[cand], ZZ[cand], -lcx, lcz, lr * 0.9)
dd = np.hypot(XX - dcx, ZZ - dcz)
disc_all = dd < dr + 0.2e-3; dface = dd < dr - 1.0e-3; drim = disc_all & ~dface
print('PAINT lens (%.3f, %.3f) r %.1f mm, socket r %.1f mm; disc (%.3f, %.3f) r %.1f mm' % (lcx, lcz, lr * 1000, sr * 1000, dcx, dcz, dr * 1000))
eyezone = nd.binary_dilation(lens_fill | disc_all, iterations=int(0.8 * MM))
# the bridge: walls between the two, closed into a strip
bandz = np.abs(ZZ - (lcz + (dcz - lcz) * (XX - lcx) / (dcx - lcx))) < 3e-3
bridge = nd.binary_closing(WALL & bandz & (XX > lcx) & (XX < dcx) & ~eyezone, iterations=int(0.8 * MM)) & ~eyezone
# seams: every other wall, each pair closed into one strip; the strip glows, its edges are bronze
seam_w = WALL & ~nd.binary_dilation(eyezone, iterations=int(1.5 * MM)) & ~nd.binary_dilation(bridge, iterations=int(0.5 * MM))
seams = nd.binary_closing(seam_w, iterations=int(1.4 * MM)) & m & ~eyezone
seams = nd.binary_opening(seams, iterations=2)
seams |= np.any([r_['mask'] for r_ in regions if r_ is not lensr and r_['width'] < 6] or [np.zeros_like(m)], axis=0) & ~eyezone
glow = seams & (nd.distance_transform_edt(seams) / MM > 0.35)
strips = seams & ~glow
trim = frame | drim | bridge
print('PAINT seams %.0f mm2 (glow %.0f), bridge %.0f mm2' % (seams.sum() / MM ** 2, glow.sum() / MM ** 2, bridge.sum() / MM ** 2))
# a debug sheet of what was found
dbg = np.zeros((H, W, 3), np.float32); dbg[m] = 0.15
dbg[frame] = (0.9, 0.6, 0.2); dbg[socket] = (0.3, 0.8, 1); dbg[dface] = (0.5, 0.3, 0.15); dbg[drim] = (0.9, 0.6, 0.2)
dbg[bridge] = (1, 0.9, 0.3); dbg[strips] = (0.9, 0.6, 0.2); dbg[glow] = (0.2, 1, 1)

# ---------------------------------------------------------------- 3. paint
def noise(mm, seed):
    g = np.random.default_rng(seed).standard_normal((H, W)).astype(np.float32)
    g = nd.gaussian_filter(g, mm * MM); return g / (g.std() + 1e-9)


def smooth(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0, 1); return t * t * (3 - 2 * t)


C = lambda *v: np.array(v, np.float32)
var = 0.55 * noise(4, 1) + 0.3 * noise(1.2, 2) + 0.15 * noise(0.3, 3)
col = C(0.30, 0.18, 0.09)[None, None] * (1 + 0.16 * var[..., None])
rough = 0.46 + 0.08 * var; metal = np.full((H, W), 0.9, np.float32); height = np.zeros((H, W), np.float32)

# engraved glyph bands beside the seams (concept: block glyphs in panels along the light channels)
dseam = nd.distance_transform_edt(~seams) / MM
band = inside & (dseam > 1.2) & (dseam < 5.6) & ~nd.binary_dilation(eyezone, iterations=int(1.0 * MM)) & (edge > 5)
cell = 2.2e-3
u, v = XX / cell, ZZ / cell; cu, cv = np.floor(u).astype(np.int64), np.floor(v).astype(np.int64)
fu, fv = u - cu, v - cv; su, sv = np.floor(fu * 3).astype(np.int64), np.floor(fv * 3).astype(np.int64)
hsh = lambda *k: ((np.bitwise_xor.reduce([a * p for a, p in zip(k, (73856093, 19349663, 83492791, 2654435761))]) & 0xffff) / 65535.0)
pick = hsh(cu, cv, su, sv) > 0.5
frame = (fu < 0.14) | (fv < 0.14)
glyph = band & (frame | (pick & ~((su == 1) & (sv == 1))))
border = inside & (np.abs(dseam - 6.0) < 0.2) & ~nd.binary_dilation(eyezone, iterations=int(1.0 * MM)) & (edge > 5)
engr = glyph | border
col[engr] = col[engr] * 0.5; rough[engr] = 0.62; height[engr] = -1

# patina: blotches, and settled in the engraving and along every raised edge
near = (nd.distance_transform_edt(~(trim | strips)) / MM)
crevice = (smooth(1.2, 0.0, near) * ~(trim | strips)) + engr * 0.8
pat = np.clip(smooth(1.7, 2.4, noise(2.5, 4) + 0.5 * noise(0.6, 5)) + 0.7 * crevice * smooth(-0.3, 0.6, noise(1.5, 6)), 0, 1)
pat *= inside | (edge > 1)
patc = C(0.20, 0.47, 0.40)[None, None] * (1 + 0.12 * noise(0.8, 7)[..., None])
col = col * (1 - pat[..., None]) + patc * pat[..., None]
rough = rough * (1 - pat) + 0.82 * pat; metal = metal * (1 - pat)

# polished trim: lens frame, disc rim, bridge, seam strips
tr = trim | strips
tcol = C(0.66, 0.44, 0.21)[None, None] * (1 + 0.05 * noise(3.0, 8)[..., None])
tilt = smooth(0.95, 0.7, NZ)                                    # bevel walls a shade darker
tcol = tcol * (1 - 0.35 * tilt[..., None])
col[tr] = tcol[tr]; rough[tr] = 0.26; metal[tr] = 1.0

# the disc's face: a darker plate, an engraved ring, three ports
dd = dd / dr
col[dface] = (C(0.28, 0.17, 0.085)[None, None] * (1 + 0.1 * var[..., None]))[dface]; rough[dface] = 0.4; metal[dface] = 1
ring = dface & (np.abs(dd - 0.62) < 0.035)
col[ring] *= 0.5; height[ring] = -1
ports = np.zeros((H, W), bool); port_rim = np.zeros((H, W), bool)
for ox, oz in ((-0.30, 0.28), (0.33, 0.12), (-0.12, -0.34)):
    pd = np.sqrt((XX - dcx - ox * dr) ** 2 + (ZZ - dcz - oz * dr) ** 2) / dr
    ports |= pd < 0.15; port_rim |= (pd >= 0.15) & (pd < 0.21)
ports &= dface; port_rim &= dface
col[port_rim] = C(0.12, 0.07, 0.04); height[port_rim] = -0.6; height[ports] = -0.4

# the lens: crystal, bright core, a highlight
ld = np.sqrt((XX - scx) ** 2 + (ZZ - scz) ** 2)
lr_s = sr
t = np.clip(ld / max(lr_s, 1e-4), 0, 1)
lens_col = C(0.80, 1.0, 1.0)[None, None] * (1 - t[..., None]) ** 1.5 + C(0.06, 0.48, 0.70)[None, None] * (1 - (1 - t[..., None]) ** 1.5)
hl = np.exp(-(((XX - scx + 0.35 * lr_s) ** 2 + (ZZ - scz - 0.35 * lr_s) ** 2) / (0.18 * lr_s) ** 2))
lens_col = lens_col + hl[..., None] * 0.6
col[socket] = lens_col[socket]; rough[socket] = 0.05; metal[socket] = 0
sock_rim = nd.binary_dilation(socket, iterations=int(0.5 * MM)) & ~socket
col[sock_rim] = C(0.10, 0.06, 0.03)

# light: the seams' channels and the ports
gcol = C(0.30, 0.92, 1.0)
core_l = glow & (nd.distance_transform_edt(glow) > 0.3 * MM)
col[glow] = gcol; col[core_l] = C(0.72, 1.0, 1.0); col[ports] = C(0.55, 1.0, 1.0)
rough[glow | ports] = 0.3; metal[glow | ports] = 0
emit = np.zeros((H, W, 3), np.float32)
emit[glow | ports] = gcol; emit[core_l] = C(0.7, 1, 1); emit[socket] = lens_col[socket] * 0.8
# soft halo of light on the metal around the channels
halo = nd.gaussian_filter((glow | ports).astype(np.float32), 0.6 * MM) * ~(glow | ports | socket)
col = col + C(0.05, 0.22, 0.26)[None, None] * np.clip(halo * 1.6, 0, 1)[..., None]
height = nd.gaussian_filter(height, 0.08 * MM)


def to_image(name, arr, colour):
    a = np.clip(arr, 0, 1).astype(np.float32)
    if a.ndim == 2: a = np.repeat(a[..., None], 3, 2)
    rgba = np.concatenate([a, np.ones(a.shape[:2] + (1,), np.float32)], 2)[::-1]   # Blender's rows run bottom-up
    im = bpy.data.images.get(name)
    if im: bpy.data.images.remove(im)
    im = bpy.data.images.new(name, W, H, alpha=False)
    im.colorspace_settings.name = 'sRGB' if colour else 'Non-Color'
    im.pixels.foreach_set(rgba.ravel()); im.filepath_raw = os.path.join(TEX, name + '.png'); im.file_format = 'PNG'; im.save()
    return im


orm = np.stack([np.ones((H, W)), rough, metal], 2)
to_image('paint_front_features', dbg, True)
F_COL, F_ORM, F_HGT, F_EMI = (to_image('paint_front_color', col, True), to_image('paint_front_orm', orm, False),
                              to_image('paint_front_height', height * 0.5 + 0.5, False), to_image('paint_front_emit', emit, True))

# ---------------------------------------------------------------- 4. project onto mask_lowpoly and bake into its UVs
lo = bpy.data.objects['mask_lowpoly']; assert lo.matrix_world.is_identity, 'bake_mask.py makes mask_lowpoly in world units'
pm = bpy.data.materials.get('relic_mask_paint') or bpy.data.materials.new('relic_mask_paint')
pm.use_nodes = True; nt = pm.node_tree; nt.nodes.clear(); N, L = nt.nodes.new, nt.links.new
tc = N('ShaderNodeTexCoord'); mp = N('ShaderNodeMapping'); mp.vector_type = 'POINT'
mp.inputs['Scale'].default_value = (1 / (X1 - X0), 1, 1 / (Z1 - Z0))
mp.inputs['Location'].default_value = (-X0 / (X1 - X0), 0, -Z0 / (Z1 - Z0))
L(tc.outputs['Object'], mp.inputs['Vector'])
sp = N('ShaderNodeSeparateXYZ'); L(mp.outputs['Vector'], sp.inputs['Vector'])
cb = N('ShaderNodeCombineXYZ'); L(sp.outputs['X'], cb.inputs['X']); L(sp.outputs['Z'], cb.inputs['Y'])
def tex(img):
    t_ = N('ShaderNodeTexImage'); t_.image = img; t_.extension = 'EXTEND'; L(cb.outputs['Vector'], t_.inputs['Vector']); return t_
tC, tO, tH, tE = tex(F_COL), tex(F_ORM), tex(F_HGT), tex(F_EMI)
# the inside of the shell (facing her) is plain bronze, no light
geo = N('ShaderNodeNewGeometry'); gs = N('ShaderNodeSeparateXYZ'); L(geo.outputs['Normal'], gs.inputs['Vector'])
back = N('ShaderNodeMath'); back.operation = 'GREATER_THAN'; back.inputs[1].default_value = 0.3; L(gs.outputs['Y'], back.inputs[0])
def inner(sock, plain):
    mx = N('ShaderNodeMix'); mx.data_type = 'RGBA'; L(back.outputs[0], mx.inputs['Factor'])
    L(sock, mx.inputs['A']); mx.inputs['B'].default_value = plain; return mx.outputs['Result']
out_col = inner(tC.outputs['Color'], (0.22, 0.13, 0.065, 1))
out_orm = inner(tO.outputs['Color'], (1, 0.6, 0.8, 1))
out_emi = inner(tE.outputs['Color'], (0, 0, 0, 1))
em = N('ShaderNodeEmission'); bs = N('ShaderNodeBsdfPrincipled'); out = N('ShaderNodeOutputMaterial')
bump = N('ShaderNodeBump'); bump.inputs['Strength'].default_value = 1.0; bump.inputs['Distance'].default_value = 0.0004
L(tH.outputs['Color'], bump.inputs['Height']); L(bump.outputs['Normal'], bs.inputs['Normal'])

# targets: the UV images bake_mask.py made (same names), plus emit
def target(name, colour):
    im = bpy.data.images.get(name)
    if im is None or tuple(im.size) != (RES, RES):
        if im: bpy.data.images.remove(im)
        im = bpy.data.images.new(name, RES, RES, alpha=False)
    im.colorspace_settings.name = 'sRGB' if colour else 'Non-Color'
    im.filepath_raw = os.path.join(TEX, name + '.png'); im.file_format = 'PNG'
    return im
U_COL, U_ORM, U_NRM, U_EMI = target('mask_basecolor', True), target('mask_orm', False), target('mask_normal', False), target('mask_emit', True)
tnode = N('ShaderNodeTexImage')
lo.data.materials.clear(); lo.data.materials.append(pm)

sc = bpy.context.scene; sc.render.engine = 'CYCLES'; sc.cycles.samples = 4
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
vl = bpy.context.view_layer
for o in vl.objects: o.select_set(False)
lo.hide_set(False); lo.select_set(True); vl.objects.active = lo
bk = sc.render.bake; bk.use_selected_to_active = False; bk.margin = 12; bk.target = 'IMAGE_TEXTURES'


def bake(img, kind, surface=None, **kw):
    for l in list(out.inputs['Surface'].links): nt.links.remove(l)
    if surface is not None:
        L(surface, em.inputs['Color']); L(em.outputs['Emission'], out.inputs['Surface'])
    else:
        L(bs.outputs['BSDF'], out.inputs['Surface'])
    tnode.image = img
    for n_ in nt.nodes: n_.select = False
    tnode.select = True; nt.nodes.active = tnode
    t0 = time.time(); bpy.ops.object.bake(type=kind, **kw); img.save()
    print('PAINT baked', img.name, round(time.time() - t0, 1), 's')


bake(U_COL, 'EMIT', out_col)
bake(U_ORM, 'EMIT', out_orm)
bake(U_EMI, 'EMIT', out_emi)
bake(U_NRM, 'NORMAL', None, normal_space='TANGENT')

# the mask's own material: the baked maps, light from the emit map
mat = bpy.data.materials.get('relic_mask') or bpy.data.materials.new('relic_mask')
mat.use_nodes = True; mt = mat.node_tree; mt.nodes.clear(); N2, L2 = mt.nodes.new, mt.links.new
o2 = N2('ShaderNodeOutputMaterial'); b2 = N2('ShaderNodeBsdfPrincipled')
def utex(img):
    t_ = N2('ShaderNodeTexImage'); t_.image = img; return t_
a, o_, nn, e_ = utex(U_COL), utex(U_ORM), utex(U_NRM), utex(U_EMI)
s2 = N2('ShaderNodeSeparateColor'); nm = N2('ShaderNodeNormalMap')
L2(a.outputs['Color'], b2.inputs['Base Color']); L2(o_.outputs['Color'], s2.inputs['Color'])
L2(s2.outputs['Green'], b2.inputs['Roughness']); L2(s2.outputs['Blue'], b2.inputs['Metallic'])
L2(nn.outputs['Color'], nm.inputs['Color']); L2(nm.outputs['Normal'], b2.inputs['Normal'])
L2(e_.outputs['Color'], b2.inputs['Emission Color']); b2.inputs['Emission Strength'].default_value = 1.2
L2(b2.outputs['BSDF'], o2.inputs['Surface'])
lo.data.materials.clear(); lo.data.materials.append(mat)
bpy.ops.wm.save_mainfile(filepath=OUT)
print('PAINT saved', OUT)
