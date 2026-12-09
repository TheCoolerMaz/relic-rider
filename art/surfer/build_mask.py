"""Her relic mask, after the designer's sketch (~/Downloads/Mask.png) and ComfyUI concept relic_s1 (ancient technology,
no lineart): a smooth egg-shaped shell of dark antique bronze over her face, teal patina, glyph bands engraved along
its seams, the seams themselves thin channels of cyan light; seen from the front, a glowing crystal lens in a bezel and
a broken ring on the left (her right, -X), a bronze disc with three glowing ports on the right (+X), a bridge between,
small clamps at the sides.

    blender -b surfer_master.blend -P build_mask.py -- surfer_master.blend

Builds into the master's `equipment` collection in place: replaces only its own EQUIP-mask objects, keeps everything
else, backs the file up to backup/ first. Everything is bone-parented to DEF-head.
"""
import bpy, bmesh, math, os, shutil, sys, time
from mathutils import Vector, Matrix
from mathutils.bvhtree import BVHTree

OUT = os.path.abspath(sys.argv[sys.argv.index('--') + 1])
HERE = os.path.dirname(os.path.abspath(__file__))
C = Vector((0.0, -0.056, 1.44))       # the shell's centre (near the skull's)
RX, RY, RZ = 0.105, 0.118, 0.13       # its ellipsoid, pushed out wherever the face comes within CLEAR
CLEAR = 0.009
OVAL_W, OVAL_H = 0.082, 0.105         # the mask's outline seen from the front (half width, half height)
EYE_Z, EYE_X = 1.475, 0.034
THICK = 0.004

arm = bpy.data.objects['surfer_rig']; arm.data.pose_position = 'REST'
body = bpy.data.objects['surfer']
bpy.context.view_layer.update()
dg = bpy.context.evaluated_depsgraph_get()
bmb = bmesh.new(); bmb.from_object(body, dg); bmb.transform(body.matrix_world)
bvh = BVHTree.FromBMesh(bmb)
for o in [o for o in bpy.data.objects if o.name.startswith('EQUIP-mask')]: bpy.data.objects.remove(o)
col = bpy.data.collections.get('equipment') or bpy.data.collections.new('equipment')
if col.name not in [c.name for c in bpy.context.scene.collection.children_recursive]:
    bpy.context.scene.collection.children.link(col)


def parent_to_head(o):
    o.parent = arm; o.parent_type = 'BONE'; o.parent_bone = 'DEF-head'
    b = arm.data.bones['DEF-head']
    o.matrix_parent_inverse = (arm.matrix_world @ b.matrix_local @ Matrix.Translation((0, b.length, 0))).inverted()


# ---------------------------------------------------------------- the shell's surface
def half_width(z):
    """The outline: an egg, a touch narrower at the chin."""
    t = (z - C.z) / OVAL_H
    return OVAL_W * math.sqrt(max(0.0, 1 - t * t)) * (0.9 + 0.1 * t)


# The shell's front surface as a height field y(x, z): the ellipsoid, but never closer to her face than CLEAR, smoothed
# (Laplacian, holding the clearance) so the nose and chin don't print through.
GX0, GX1, GZ0, GZ1, GS = -0.11, 0.11, C.z - OVAL_H - 0.01, C.z + OVAL_H + 0.01, 0.002
NX, NZ = int((GX1 - GX0) / GS) + 1, int((GZ1 - GZ0) / GS) + 1


def ellipsoid_y(x, z):
    q = 1 - (x / RX) ** 2 - ((z - C.z) / RZ) ** 2
    return C.y - RY * math.sqrt(max(q, 0.02))


face = [[None] * NX for _ in range(NZ)]
Y = [[0.0] * NX for _ in range(NZ)]
for k in range(NZ):
    for i in range(NX):
        x, z = GX0 + i * GS, GZ0 + k * GS
        hit = bvh.ray_cast(Vector((x, -0.5, z)), Vector((0, 1, 0)), 0.6)
        face[k][i] = hit[0].y - CLEAR if hit[0] is not None else 1.0
        Y[k][i] = min(ellipsoid_y(x, z), face[k][i])
for _ in range(60):
    N2 = [row[:] for row in Y]
    for k in range(1, NZ - 1):
        for i in range(1, NX - 1):
            avg = (Y[k - 1][i] + Y[k + 1][i] + Y[k][i - 1] + Y[k][i + 1]) / 4
            N2[k][i] = min(avg, face[k][i])
    Y = N2


def field(x, z):
    fx = min(max((x - GX0) / GS, 0), NX - 1.001); fz = min(max((z - GZ0) / GS, 0), NZ - 1.001)
    i, k = int(fx), int(fz); a, c = fx - i, fz - k
    return (Y[k][i] * (1 - a) + Y[k][i + 1] * a) * (1 - c) + (Y[k + 1][i] * (1 - a) + Y[k + 1][i + 1] * a) * c


def surf(x, z, lift=0.0):
    """The point on the shell in front of (x, z), lifted along its normal."""
    y = field(x, z); e = 0.0015
    dydx = (field(x + e, z) - field(x - e, z)) / (2 * e); dydz = (field(x, z + e) - field(x, z - e)) / (2 * e)
    n = Vector((dydx, -1.0, dydz)).normalized()          # facing out, toward -Y
    return Vector((x, y, z)) + n * lift, n


print('MASK shell front at y', round(min(min(r) for r in Y), 3))


def build_shell():
    rings, segs = 22, 72
    bm = bmesh.new(); grid = []
    for r in range(rings + 1):
        u = r / rings; row = []
        for s_ in range(segs if r else 1):
            v = 2 * math.pi * s_ / segs
            t = u * math.sin(v)                       # the unit disc onto the egg outline
            z = C.z + OVAL_H * t
            x = OVAL_W * (0.9 + 0.1 * t) * u * math.cos(v) if r else 0.0
            row.append(bm.verts.new(surf(x, z)[0]))
        grid.append(row)
    for s_ in range(segs):
        bm.faces.new((grid[0][0], grid[1][s_], grid[1][(s_ + 1) % segs]))
    for r in range(1, rings):
        for s_ in range(segs):
            a, b = grid[r][s_], grid[r][(s_ + 1) % segs]
            c, d = grid[r + 1][(s_ + 1) % segs], grid[r + 1][s_]
            bm.faces.new((a, d, c, b))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    me = bpy.data.meshes.new('EQUIP-mask-shell'); bm.to_mesh(me); bm.free()
    for p in me.polygons: p.use_smooth = True
    if me.polygons[0].normal.dot(Vector((0, -1, 0))) < 0:      # facing out (toward -Y, her front)
        for p in me.polygons: p.flip()
    o = bpy.data.objects.new('EQUIP-mask-shell', me); col.objects.link(o)
    sol = o.modifiers.new('thick', 'SOLIDIFY'); sol.thickness = THICK; sol.offset = -1; sol.use_rim = True
    bev = o.modifiers.new('rim', 'BEVEL'); bev.width = 0.0015; bev.segments = 3; bev.limit_method = 'ANGLE'
    o.modifiers.new('smooth', 'SUBSURF').levels = 1
    return o


# ---------------------------------------------------------------- materials
def nodes(m):
    m.use_nodes = True; nt = m.node_tree; nt.nodes.clear(); return nt, nt.nodes.new, nt.links.new


def mat_bronze():
    m = bpy.data.materials.get('relic_mask_bronze') or bpy.data.materials.new('relic_mask_bronze')
    nt, N, L = nodes(m)
    out = N('ShaderNodeOutputMaterial'); bs = N('ShaderNodeBsdfPrincipled')
    tc = N('ShaderNodeTexCoord')
    nz = N('ShaderNodeTexNoise'); nz.inputs['Scale'].default_value = 140; nz.inputs['Detail'].default_value = 10
    L(tc.outputs['Object'], nz.inputs['Vector'])
    patina = N('ShaderNodeMapRange'); patina.inputs['From Min'].default_value = 0.64; patina.inputs['From Max'].default_value = 0.70
    L(nz.outputs['Fac'], patina.inputs['Value'])
    mix = N('ShaderNodeMix'); mix.data_type = 'RGBA'
    mix.inputs['A'].default_value = (0.20, 0.11, 0.055, 1); mix.inputs['B'].default_value = (0.12, 0.40, 0.33, 1)
    L(patina.outputs['Result'], mix.inputs['Factor']); L(mix.outputs['Result'], bs.inputs['Base Color'])
    inv = N('ShaderNodeMath'); inv.operation = 'SUBTRACT'; inv.inputs[0].default_value = 1.0
    L(patina.outputs['Result'], inv.inputs[1]); L(inv.outputs[0], bs.inputs['Metallic'])
    rough = N('ShaderNodeMapRange'); rough.inputs['To Min'].default_value = 0.32; rough.inputs['To Max'].default_value = 0.8
    L(patina.outputs['Result'], rough.inputs['Value']); L(rough.outputs['Result'], bs.inputs['Roughness'])
    wear = N('ShaderNodeTexNoise'); wear.inputs['Scale'].default_value = 400; L(tc.outputs['Object'], wear.inputs['Vector'])
    bump = N('ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.08; L(wear.outputs['Fac'], bump.inputs['Height'])
    L(bump.outputs['Normal'], bs.inputs['Normal'])
    L(bs.outputs['BSDF'], out.inputs['Surface'])
    return m


def mat_glyph():
    """Bronze strips along the seams with engraved glyphs: blocks and strokes cut in, patina in them."""
    m = bpy.data.materials.get('relic_mask_glyph') or bpy.data.materials.new('relic_mask_glyph')
    nt, N, L = nodes(m)
    out = N('ShaderNodeOutputMaterial'); bs = N('ShaderNodeBsdfPrincipled')
    uv = N('ShaderNodeUVMap'); mp = N('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (1.0, 1.0, 1)
    L(uv.outputs['UV'], mp.inputs['Vector'])
    # each glyph a cell one band wide: a border cut round it, and inside, a random pick of strokes from a 3x3 grid
    sep = N('ShaderNodeSeparateXYZ'); L(mp.outputs['Vector'], sep.inputs['Vector'])
    fr = N('ShaderNodeMath'); fr.operation = 'FRACT'; L(sep.outputs['X'], fr.inputs[0])
    cell = N('ShaderNodeMath'); cell.operation = 'FLOOR'; L(sep.outputs['X'], cell.inputs[0])
    def edge(val, lo, hi):
        a_ = N('ShaderNodeMath'); a_.operation = 'LESS_THAN'; a_.inputs[1].default_value = lo; L(val, a_.inputs[0])
        b_ = N('ShaderNodeMath'); b_.operation = 'GREATER_THAN'; b_.inputs[1].default_value = hi; L(val, b_.inputs[0])
        m_ = N('ShaderNodeMath'); m_.operation = 'MAXIMUM'; L(a_.outputs[0], m_.inputs[0]); L(b_.outputs[0], m_.inputs[1]); return m_.outputs[0]
    border = N('ShaderNodeMath'); border.operation = 'MAXIMUM'
    L(edge(fr.outputs[0], 0.08, 0.92), border.inputs[0]); L(edge(sep.outputs['Y'], 0.1, 0.9), border.inputs[1])
    g3 = N('ShaderNodeVectorMath'); g3.operation = 'MULTIPLY'; g3.inputs[1].default_value = (3, 3, 1)
    L(mp.outputs['Vector'], g3.inputs[0])
    fl = N('ShaderNodeVectorMath'); fl.operation = 'FLOOR'; L(g3.outputs['Vector'], fl.inputs[0])
    wn = N('ShaderNodeTexWhiteNoise'); wn.noise_dimensions = '3D'; L(fl.outputs['Vector'], wn.inputs['Vector'])
    pick = N('ShaderNodeMath'); pick.operation = 'GREATER_THAN'; pick.inputs[1].default_value = 0.55; L(wn.outputs['Value'], pick.inputs[0])
    fv = N('ShaderNodeVectorMath'); fv.operation = 'FRACTION'; L(g3.outputs['Vector'], fv.inputs[0])
    sv = N('ShaderNodeSeparateXYZ'); L(fv.outputs['Vector'], sv.inputs['Vector'])
    inner = N('ShaderNodeMath'); inner.operation = 'MINIMUM'
    L(edge(sv.outputs['X'], 0.3, 0.7), inner.inputs[0]); L(edge(sv.outputs['Y'], 0.3, 0.7), inner.inputs[1])
    stroke = N('ShaderNodeMath'); stroke.operation = 'SUBTRACT'; stroke.inputs[0].default_value = 1.0; L(inner.outputs[0], stroke.inputs[1])
    glyph = N('ShaderNodeMath'); glyph.operation = 'MULTIPLY'; L(pick.outputs[0], glyph.inputs[0]); L(stroke.outputs[0], glyph.inputs[1])
    mx = N('ShaderNodeMath'); mx.operation = 'MAXIMUM'; L(border.outputs[0], mx.inputs[0]); L(glyph.outputs[0], mx.inputs[1])
    mix = N('ShaderNodeMix'); mix.data_type = 'RGBA'
    mix.inputs['A'].default_value = (0.30, 0.17, 0.07, 1); mix.inputs['B'].default_value = (0.08, 0.30, 0.26, 1)
    L(mx.outputs[0], mix.inputs['Factor']); L(mix.outputs['Result'], bs.inputs['Base Color'])
    met = N('ShaderNodeMath'); met.operation = 'SUBTRACT'; met.inputs[0].default_value = 1.0
    L(mx.outputs[0], met.inputs[1]); L(met.outputs[0], bs.inputs['Metallic'])
    bs.inputs['Roughness'].default_value = 0.35
    bump = N('ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.7; bump.inputs['Distance'].default_value = 0.0015
    L(met.outputs[0], bump.inputs['Height']); L(bump.outputs['Normal'], bs.inputs['Normal'])
    L(bs.outputs['BSDF'], out.inputs['Surface'])
    return m


def mat_glow(name='relic_mask_glow', strength=2.2, glass=False):
    m = bpy.data.materials.get(name) or bpy.data.materials.new(name)
    nt, N, L = nodes(m)
    out = N('ShaderNodeOutputMaterial'); bs = N('ShaderNodeBsdfPrincipled')
    bs.inputs['Base Color'].default_value = (0.05, 0.55, 0.65, 1)
    bs.inputs['Emission Color'].default_value = (0.05, 0.75, 0.95, 1); bs.inputs['Emission Strength'].default_value = strength
    bs.inputs['Roughness'].default_value = 0.05 if glass else 0.4
    if glass: bs.inputs['Coat Weight'].default_value = 1.0
    L(bs.outputs['BSDF'], out.inputs['Surface'])
    return m


BRONZE, GLYPH, GLOW, GLASS = mat_bronze(), mat_glyph(), mat_glow(), mat_glow('relic_mask_lens', 1.6, True)


# ---------------------------------------------------------------- seams: glyph strips and glowing channels
def path2d(pts, n=60):
    """A smooth path through 2D (x, z) control points (Catmull-Rom)."""
    P = [Vector(p) for p in pts]; P = [P[0]] + P + [P[-1]]; out = []
    per = max(2, n // (len(pts) - 1))
    for i in range(1, len(P) - 2):
        p0, p1, p2, p3 = P[i - 1], P[i], P[i + 1], P[i + 2]
        for k in range(per):
            t = k / per
            out.append(0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t
                              + (-p0 + 3 * p1 - 3 * p2 + p3) * t * t * t))
    out.append(P[-2]); return out


def inside(x, z, margin=0.004):
    return abs(z - C.z) < OVAL_H - margin and abs(x) < half_width(z) - margin


def strip(name, pts2, width, lift, mat, offset=0.0):
    """A band on the shell along a 2D path: rails either side of it (shifted by offset across), UV u along, v across."""
    bm = bmesh.new(); uvl = bm.loops.layers.uv.new('UVMap'); rows = []; run = 0.0
    for i, p in enumerate(pts2):
        a = pts2[max(i - 1, 0)]; b = pts2[min(i + 1, len(pts2) - 1)]
        t = (b - a).normalized(); side = Vector((-t.y, t.x))
        l = p + side * (offset - width / 2); r = p + side * (offset + width / 2)
        if i: run += (p - pts2[i - 1]).length
        if not (inside(l.x, l.y, 0.005) and inside(r.x, r.y, 0.005)): continue     # the band stays on the shell
        rows.append((bm.verts.new(surf(l.x, l.y, lift)[0]), bm.verts.new(surf(r.x, r.y, lift)[0]), run))
    for (a, b, ra), (c, d, rb) in zip(rows, rows[1:]):
        if rb - ra > 0.01: continue                     # a gap where it left the shell
        f = bm.faces.new((a, b, d, c))
        for loop, uvv in zip(f.loops, ((ra / width, 0), (ra / width, 1), (rb / width, 1), (rb / width, 0))): loop[uvl].uv = uvv
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    for p in me.polygons: p.use_smooth = True
    if len(me.polygons) and me.polygons[0].normal.dot(Vector((0, -1, 0))) < 0:
        for p in me.polygons: p.flip()
    o = bpy.data.objects.new(name, me); col.objects.link(o); me.materials.append(mat)
    s = o.modifiers.new('thick', 'SOLIDIFY'); s.thickness = 0.0012; s.offset = 1
    return o


def channel(name, pts2, radius, lift):
    """A glowing tube along a 2D path on the shell."""
    pts2 = [p for p in pts2 if inside(p.x, p.y)]
    cu = bpy.data.curves.new(name, 'CURVE'); cu.dimensions = '3D'; cu.bevel_depth = radius; cu.bevel_resolution = 2
    sp = cu.splines.new('POLY'); sp.points.add(len(pts2) - 1)
    for pt, p in zip(sp.points, pts2): pt.co = (*surf(p.x, p.y, lift)[0], 1.0)
    o = bpy.data.objects.new(name + '.curve', cu); col.objects.link(o); cu.materials.append(GLOW)
    me = bpy.data.meshes.new_from_object(o.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    bpy.data.objects.remove(o); bpy.data.curves.remove(cu)
    ob = bpy.data.objects.new(name, me); col.objects.link(ob)
    for p in me.polygons: p.use_smooth = True
    return ob


top, bot = C.z + OVAL_H, C.z - OVAL_H
VERT = path2d([(-0.046, top), (-0.045, EYE_Z + 0.03), (-0.044, EYE_Z - 0.03), (-0.040, C.z - 0.05), (-0.034, bot)])
CURVE_TOP = path2d([(-0.020, top), (-0.014, 1.522), (0.004, 1.503), (0.030, 1.497), (0.052, 1.490), (0.060, EYE_Z)])
CURVE_LOW = path2d([(0.058, EYE_Z - 0.012), (0.054, 1.440), (0.044, 1.418), (0.050, 1.395), (0.040, bot)])


def flip_x(pts): return [Vector((p.x, p.y)) for p in pts]


# ---------------------------------------------------------------- eyes, bridge, clamps
def frame_at(x, z, lift):
    p, n = surf(x, z, lift)
    up = Vector((0, 0, 1)); xa = up.cross(n).normalized(); ya = n.cross(xa)
    return Matrix((xa, ya, n)).transposed().to_4x4(), p


def placed(name, bm, x, z, lift, mat, smooth=True):
    R, p = frame_at(x, z, lift)
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    for f in me.polygons: f.use_smooth = smooth
    o = bpy.data.objects.new(name, me); col.objects.link(o); me.materials.append(mat)
    o.matrix_world = Matrix.Translation(p) @ R
    return o


def torus(R, r, segs=48, gaps=()):
    bm = bmesh.new(); ring = 12; vs = []
    for i in range(segs):
        a = 2 * math.pi * i / segs
        row = []
        for j in range(ring):
            b = 2 * math.pi * j / ring
            row.append(bm.verts.new(((R + r * math.cos(b)) * math.cos(a), (R + r * math.cos(b)) * math.sin(a), r * math.sin(b))))
        vs.append(row)
    for i in range(segs):
        a = 2 * math.pi * (i + 0.5) / segs
        if any(g0 <= a <= g1 for g0, g1 in gaps): continue
        for j in range(ring):
            bm.faces.new((vs[i][j], vs[(i + 1) % segs][j], vs[(i + 1) % segs][(j + 1) % ring], vs[i][(j + 1) % ring]))
    bmesh.ops.delete(bm, geom=[v for v in bm.verts if not v.link_faces], context='VERTS')
    return bm


def disc(radius, depth, segs=48):
    bm = bmesh.new(); bmesh.ops.create_cone(bm, cap_ends=True, segments=segs, radius1=radius, radius2=radius, depth=depth)
    return bm


def lens(radius, squash):
    bm = bmesh.new(); bmesh.ops.create_uvsphere(bm, u_segments=32, v_segments=16, radius=radius)
    bmesh.ops.scale(bm, vec=(1, 1, squash), verts=bm.verts)
    return bm


def build():
    objs = [build_shell()]
    lx, rx = -EYE_X, EYE_X
    # seams: glyph bands beside the channels, the channels glowing in their grooves
    objs.append(strip('EQUIP-mask-glyphs.vert', VERT, 0.010, 0.0008, GLYPH, offset=-0.008))
    objs.append(strip('EQUIP-mask-glyphs.curve', CURVE_TOP, 0.010, 0.0008, GLYPH, offset=0.009))
    objs.append(strip('EQUIP-mask-glyphs.low', CURVE_LOW, 0.009, 0.0008, GLYPH, offset=-0.008))
    objs.append(channel('EQUIP-mask-seam.vert', VERT, 0.0017, 0.0006))
    objs.append(channel('EQUIP-mask-seam.curve', CURVE_TOP, 0.0017, 0.0006))
    objs.append(channel('EQUIP-mask-seam.low', CURVE_LOW, 0.0017, 0.0006))
    # the lens (her right): crystal in a bezel, a broken ring round it
    objs.append(placed('EQUIP-mask-lens', lens(0.0125, 0.55), lx, EYE_Z, 0.003, GLASS))
    objs.append(placed('EQUIP-mask-bezel', torus(0.0138, 0.0028), lx, EYE_Z, 0.0025, BRONZE))
    objs.append(placed('EQUIP-mask-ring', torus(0.0225, 0.0017, 64, gaps=((0.35, 0.75), (2.0, 2.3), (3.6, 4.0), (5.2, 5.5))),
                       lx, EYE_Z, 0.002, BRONZE))
    # the port disc (her left): bronze, three glowing ports, a rim
    objs.append(placed('EQUIP-mask-disc', disc(0.0185, 0.004), rx, EYE_Z, 0.0025, BRONZE))
    objs.append(placed('EQUIP-mask-disc-rim', torus(0.0185, 0.0022), rx, EYE_Z, 0.0042, BRONZE))
    for k, (dx, dz) in enumerate(((-0.0065, 0.0055), (0.0068, 0.0035), (-0.0025, -0.0072))):
        p, n = surf(rx, EYE_Z, 0.0)
        R, _ = frame_at(rx, EYE_Z, 0.0)
        bm = disc(0.0038, 0.0016, 24)
        o = placed(f'EQUIP-mask-port.{k}', bm, rx, EYE_Z, 0.0048, GLOW)
        o.matrix_world = o.matrix_world @ Matrix.Translation((dx, dz, 0)); objs.append(o)
    # the bridge between them
    a, _ = surf(lx + 0.0165, EYE_Z, 0.0045); b, _ = surf(rx - 0.0205, EYE_Z, 0.0045)
    bm = bmesh.new(); bmesh.ops.create_cone(bm, cap_ends=True, segments=16, radius1=0.0022, radius2=0.0022, depth=(b - a).length)
    me = bpy.data.meshes.new('EQUIP-mask-bridge'); bm.to_mesh(me); bm.free()
    for f in me.polygons: f.use_smooth = True
    o = bpy.data.objects.new('EQUIP-mask-bridge', me); col.objects.link(o); me.materials.append(BRONZE)
    z = (b - a).normalized(); x_ = z.orthogonal().normalized(); y_ = z.cross(x_)
    o.matrix_world = Matrix.Translation((a + b) / 2) @ Matrix((x_, y_, z)).transposed().to_4x4(); objs.append(o)
    # side clamps where a strap would hold it
    for s in (-1, 1):
        x = s * (half_width(EYE_Z - 0.005) - 0.004)
        bm = bmesh.new(); bmesh.ops.create_cube(bm, size=1.0); bmesh.ops.scale(bm, vec=(0.011, 0.024, 0.010), verts=bm.verts)
        o = placed(f'EQUIP-mask-clamp.{"L" if s > 0 else "R"}', bm, x, EYE_Z - 0.005, 0.003, BRONZE, smooth=False)
        bv = o.modifiers.new('bevel', 'BEVEL'); bv.width = 0.0015; bv.segments = 2; objs.append(o)
    return objs


objs = build()
for o in objs:
    if not o.data.materials: o.data.materials.append(BRONZE)   # the shell
    parent_to_head(o)
bmb.free()
arm.data.pose_position = 'POSE'
if os.path.exists(OUT):
    os.makedirs(os.path.join(HERE, 'backup'), exist_ok=True)
    shutil.copy2(OUT, os.path.join(HERE, 'backup', os.path.basename(OUT)[:-6] + time.strftime('.before_mask_%m%d_%H%M%S.blend')))
bpy.ops.wm.save_as_mainfile(filepath=OUT, copy=True)
print('MASK saved', OUT, len(objs), 'objects', sum(len(o.data.polygons) for o in objs), 'faces (before modifiers)')
