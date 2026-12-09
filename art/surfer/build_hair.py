"""Her hair, after the designer's sketch (~/Downloads/Hair.png) and ComfyUI concept relic_s1: golden blonde, smooth over
the crown with a centre part, two low pigtails at the nape in long twisting ringlets, held by angular bronze relic cuffs
(engraved triangle glyphs, teal patina, a thin cyan inlay).

Built as game hair cards (PixelicaCG, "Game-Ready Hair in Blender, Ultimate Hair Card Guide"): strips UV-mapped onto
columns of a strand atlas with alpha (`hair_cards.png`, from make_hair_cards.py: 0 dense, 1 medium, 2 sparse,
3 flyaway), laid in layers over a darker scalp cap. On the crown each card runs from its root (centre part, temple,
nape) over the skull into its pigtail's cuff, root faded in, the part a straight mirrored line. The ringlets follow the
video's braid method: a low-poly tube on the dense column plus an inflated shell on the sparse column; a few flyaway
cards on top.

    blender -b surfer_master.blend -P build_hair.py -- surfer_master.blend

Builds into the master character file (make_master.py): replaces only its own HAIR- objects, pigtail bones and
springs, keeps everything else, and backs the file up to backup/ before saving over it. Everything is
bone-parented to DEF-head except the pigtails, which are weighted to their swing chains (JIG-pigtail.R/L.01-04).
"""
import bpy, bmesh, math, os, random, sys
from mathutils import Vector, Matrix
from mathutils.bvhtree import BVHTree

OUT = sys.argv[sys.argv.index('--') + 1]
HERE = os.path.dirname(os.path.abspath(__file__))
ATLAS = os.path.join(HERE, 'hair_cards.png')
HEAD_C = Vector((0.0, -0.056, 1.45))   # skull centre (DEF-head runs 1.378 -> 1.55 at y -0.056)
DENSE, MEDIUM, SPARSE, WISP = range(4)
rnd = random.Random(3)

arm = bpy.data.objects['surfer_rig']
arm.data.pose_position = 'REST'
body = bpy.data.objects['surfer']
bpy.context.view_layer.update()
dg = bpy.context.evaluated_depsgraph_get()
bm_body = bmesh.new(); bm_body.from_object(body, dg); bm_body.transform(body.matrix_world)
bvh = BVHTree.FromBMesh(bm_body)

for o in [o for o in bpy.data.objects if o.name.startswith('HAIR-')]:
    bpy.data.objects.remove(o)
col = bpy.data.collections.get('hair') or bpy.data.collections.new('hair')
if col.name not in bpy.context.scene.collection.children: bpy.context.scene.collection.children.link(col)


def smooth(e0, e1, x):
    t = min(1.0, max(0.0, (x - e0) / (e1 - e0))); return t * t * (3 - 2 * t)


def skull(d):
    hit = bvh.ray_cast(HEAD_C, d, 0.3)[0]
    return hit if hit is not None else HEAD_C + d * 0.1


def parent_to_head(o):
    o.parent = arm; o.parent_type = 'BONE'; o.parent_bone = 'DEF-head'
    b = arm.data.bones['DEF-head']   # a bone parent sits at the bone's tail, in its frame; keep the rest-pose place
    o.matrix_parent_inverse = (arm.matrix_world @ b.matrix_local @ Matrix.Translation((0, b.length, 0))).inverted()


# ---------------------------------------------------------------- materials
def nodes(m):
    m.use_nodes = True; nt = m.node_tree; nt.nodes.clear(); return nt, nt.nodes.new, nt.links.new


TINT_ROOT, TINT_TIP = (0.20, 0.09, 0.02, 1), (0.85, 0.52, 0.15, 1)


def mat_cards():
    """Atlas grey x a root-to-tip gold ramp; alpha from the atlas, faded in over the root (the video's root blend)."""
    m = bpy.data.materials.get('hair_cards') or bpy.data.materials.new('hair_cards')
    nt, N, L = nodes(m)
    out = N('ShaderNodeOutputMaterial'); bs = N('ShaderNodeBsdfPrincipled')
    tex = N('ShaderNodeTexImage'); tex.image = bpy.data.images.load(ATLAS, check_existing=True)
    tex.image.alpha_mode = 'STRAIGHT'
    uv = N('ShaderNodeUVMap'); sep = N('ShaderNodeSeparateXYZ'); L(uv.outputs['UV'], sep.inputs[0])
    L(uv.outputs['UV'], tex.inputs['Vector'])
    ramp = N('ShaderNodeValToRGB')
    ramp.color_ramp.elements[0].color = TINT_ROOT; ramp.color_ramp.elements[1].color = TINT_TIP
    L(tex.outputs['Color'], ramp.inputs['Fac'])
    L(ramp.outputs['Color'], bs.inputs['Base Color'])
    fade = N('ShaderNodeMapRange')            # v 0.985 at the root -> transparent; solid by 0.93
    fade.inputs['From Min'].default_value = 0.985; fade.inputs['From Max'].default_value = 0.93
    fade.clamp = True; L(sep.outputs['Y'], fade.inputs['Value'])
    mul = N('ShaderNodeMath'); mul.operation = 'MULTIPLY'
    L(tex.outputs['Alpha'], mul.inputs[0]); L(fade.outputs['Result'], mul.inputs[1])
    L(mul.outputs[0], bs.inputs['Alpha'])
    bs.inputs['Roughness'].default_value = 0.38
    bs.inputs['Coat Weight'].default_value = 0.2; bs.inputs['Coat Roughness'].default_value = 0.25
    L(bs.outputs['BSDF'], out.inputs['Surface'])
    m.use_backface_culling = False
    if hasattr(m, 'surface_render_method'): m.surface_render_method = 'DITHERED'
    else: m.blend_method = 'HASHED'
    return m


def mat_scalp():
    """The cap under the cards: flat dark gold, so gaps between cards read as hair in shadow, not skin."""
    m = bpy.data.materials.get('hair_scalp') or bpy.data.materials.new('hair_scalp')
    nt, N, L = nodes(m)
    out = N('ShaderNodeOutputMaterial'); bs = N('ShaderNodeBsdfPrincipled')
    bs.inputs['Base Color'].default_value = (0.30, 0.15, 0.04, 1); bs.inputs['Roughness'].default_value = 0.6
    L(bs.outputs['BSDF'], out.inputs['Surface'])
    return m


def mat_cuff():
    """Bronze; a band of engraved triangles round the middle filled with teal patina; a thin glowing cyan line."""
    m = bpy.data.materials.get('relic_bronze') or bpy.data.materials.new('relic_bronze')
    nt, N, L = nodes(m)
    out = N('ShaderNodeOutputMaterial'); bs = N('ShaderNodeBsdfPrincipled')
    tc = N('ShaderNodeTexCoord'); sep = N('ShaderNodeSeparateXYZ'); L(tc.outputs['Object'], sep.inputs[0])

    def op(kind, a, b=None):
        n = N('ShaderNodeMath'); n.operation = kind
        for i, x in enumerate((a, b)):
            if x is None: continue
            if isinstance(x, (int, float)): n.inputs[i].default_value = x
            else: L(x, n.inputs[i])
        return n.outputs[0]
    ang = op('ARCTAN2', sep.outputs['Y'], sep.outputs['X'])
    u = op('FRACT', op('MULTIPLY', ang, 8 / (2 * math.pi)))                 # one triangle per side
    tri = op('MULTIPLY', op('ABSOLUTE', op('SUBTRACT', u, 0.5)), 2.0)       # 0 at a side's middle, 1 at its edges
    v = op('DIVIDE', op('ABSOLUTE', sep.outputs['Z']), 0.0095)              # 0 at the band's middle, 1 at its rims
    band = op('LESS_THAN', op('ABSOLUTE', sep.outputs['Z']), 0.0095)
    teeth = op('MULTIPLY', band, op('LESS_THAN', op('ADD', tri, v), 0.55))  # engraved triangles
    mix = N('ShaderNodeMix'); mix.data_type = 'RGBA'
    mix.inputs['A'].default_value = (0.62, 0.38, 0.16, 1); mix.inputs['B'].default_value = (0.10, 0.42, 0.38, 1)
    L(teeth, mix.inputs['Factor']); L(mix.outputs['Result'], bs.inputs['Base Color'])
    L(op('SUBTRACT', 1.0, teeth), bs.inputs['Metallic'])
    L(op('ADD', 0.28, op('MULTIPLY', teeth, 0.5)), bs.inputs['Roughness'])
    bump = N('ShaderNodeBump'); bump.inputs['Strength'].default_value = 0.6; bump.inputs['Distance'].default_value = 0.002
    L(op('SUBTRACT', 1.0, teeth), bump.inputs['Height']); L(bump.outputs['Normal'], bs.inputs['Normal'])
    line = op('LESS_THAN', op('ABSOLUTE', op('SUBTRACT', op('ABSOLUTE', sep.outputs['Z']), 0.0115)), 0.0009)
    bs.inputs['Emission Color'].default_value = (0.2, 0.95, 1.0, 1)
    L(op('MULTIPLY', line, 2.5), bs.inputs['Emission Strength'])
    L(bs.outputs['BSDF'], out.inputs['Surface'])
    return m


CARDS, SCALP, BRONZE = mat_cards(), mat_scalp(), mat_cuff()


# ---------------------------------------------------------------- mesh writer
class Mesh:
    """Collects quads with per-corner UVs (cards and tubes split their UVs freely)."""
    def __init__(self): self.v, self.f, self.uv = [], [], []

    def quad(self, a, b, c, d, uvs):
        i = len(self.v); self.v += [a, b, c, d]; self.f.append((i, i + 1, i + 2, i + 3)); self.uv += uvs

    def strip(self, left, right, u0, u1, v0, v1):
        """A ribbon between two rails; UV across = column [u0, u1], along = v0 (root) -> v1 (tip)."""
        n = len(left)
        for i in range(n - 1):
            ta, tb = v0 + (v1 - v0) * i / (n - 1), v0 + (v1 - v0) * (i + 1) / (n - 1)
            self.quad(left[i], right[i], right[i + 1], left[i + 1], [(u0, ta), (u1, ta), (u1, tb), (u0, tb)])

    def build(self, name, mat, subsurf=0):
        me = bpy.data.meshes.new(name); me.from_pydata([tuple(p) for p in self.v], [], self.f)
        lay = me.uv_layers.new(name='UVMap')
        for i, l in enumerate(lay.data): l.uv = self.uv[i]
        me.materials.append(mat)
        for p in me.polygons: p.use_smooth = True
        o = bpy.data.objects.new(name, me); col.objects.link(o)
        bm = bmesh.new(); bm.from_mesh(me)
        bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-6)   # weld shared rails, keep UV seams
        bm.to_mesh(me); bm.free()
        if subsurf:
            s = o.modifiers.new('smooth', 'SUBSURF'); s.levels = s.render_levels = subsurf
        return o


def column(c, inset=0.012):
    return c * 0.25 + inset, (c + 1) * 0.25 - inset


# ---------------------------------------------------------------- the scalp cap
def build_cap():
    bm = bmesh.new(); bmesh.ops.create_uvsphere(bm, u_segments=64, v_segments=40, radius=0.2)
    keep = []
    for v in bm.verts:
        d = v.co.normalized(); p = skull(d); back = d.y
        line = 1.385 + 0.115 * ((1 - back) / 2) ** 0.8   # hairline: nape at the back, forehead in front
        v.co = p + d * 0.003
        keep.append(p.z > line - 0.006 and not (abs(p.x) > 0.085 and p.z < 1.46 and back < 0.6))
    bmesh.ops.delete(bm, geom=[v for v, k in zip(bm.verts, keep) if not k], context='VERTS')
    me = bpy.data.meshes.new('HAIR-scalp'); bm.to_mesh(me); bm.free()
    for p in me.polygons: p.use_smooth = True
    o = bpy.data.objects.new('HAIR-scalp', me); col.objects.link(o); me.materials.append(SCALP)
    return o


# ---------------------------------------------------------------- the pigtails' paths
def catmull(pts, n):
    out = []; P = [pts[0]] + pts + [pts[-1]]
    for i in range(1, len(P) - 2):
        p0, p1, p2, p3 = P[i - 1], P[i], P[i + 1], P[i + 2]
        for k in range(n):
            t = k / n
            out.append(0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t
                              + (-p0 + 3 * p1 - 3 * p2 + p3) * t * t * t))
    out.append(pts[-1]); return out


def frames(path):
    T = [(path[min(i + 1, len(path) - 1)] - path[max(i - 1, 0)]).normalized() for i in range(len(path))]
    n = T[0].orthogonal().normalized(); F = []
    for i, t in enumerate(T):
        if i: n = (n - t * n.dot(t)).normalized()
        F.append((t, n, t.cross(n)))
    return F


# right pigtail (+X); the left mirrors it with its own phase
PATH = [(0.078, 0.055, 1.395), (0.118, 0.088, 1.37), (0.158, 0.118, 1.32), (0.178, 0.140, 1.25),
        (0.135, 0.150, 1.18), (0.195, 0.155, 1.11), (0.140, 0.152, 1.04), (0.205, 0.142, 0.975)]
# ringlets: (radius, helix scale, phase, length, turns)
LOCKS = [(0.022, 1.0, 0.0, 1.00, 1.3), (0.020, 1.0, 2.1, 0.95, 1.3), (0.019, 1.0, 4.2, 0.90, 1.3),
         (0.016, 0.6, 1.0, 0.86, 1.5), (0.015, 0.7, 3.3, 0.97, 1.5)]
SIDES = 8


def tie_of(s):
    c0 = Vector((s * PATH[0][0], PATH[0][1], PATH[0][2])); dT = (c0 - HEAD_C).normalized()
    return skull(dT) + dT * 0.004, dT          # the pigtail starts at the scalp


def lock_centre(path, F, s, phase, hs, ph, length, turns, t):
    n = len(path); j = min(n - 1, int(t * length * (n - 1)))
    T, N, B = F[j]
    helix = hs * (0.003 + 0.016 * smooth(0.0, 0.30, t) + 0.016 * smooth(0.78, 1.0, t))
    a = 2 * math.pi * (turns * t + 0.8 * smooth(0.78, 1.0, t)) * s + ph + phase   # the end curls round
    return path[j] + (N * math.cos(a) + B * math.sin(a)) * helix, T, N, B


def tube(mesh, centres, radii, frames_, c, repeats, v0=0.985, v1=0.04, sides=SIDES, jitter=0.0):
    """A low-poly tube, each face a slice of atlas column c (the braid method): around = `repeats` column widths."""
    u0, u1 = column(c); n = len(centres)
    ring = []
    for i, (p, r, (T, N, B)) in enumerate(zip(centres, radii, frames_)):
        ring.append([p + (N * math.cos(2 * math.pi * k / sides) + B * math.sin(2 * math.pi * k / sides))
                     * r * (1 + jitter * (rnd.random() - 0.5)) for k in range(sides)])
    per = sides / repeats
    for i in range(n - 1):
        ta, tb = v0 + (v1 - v0) * i / (n - 1), v0 + (v1 - v0) * (i + 1) / (n - 1)
        for k in range(sides):
            k2 = (k + 1) % sides
            ua = u0 + (u1 - u0) * ((k % per) / per); ub = u0 + (u1 - u0) * ((k % per + 1) / per)
            mesh.quad(ring[i][k], ring[i][k2], ring[i + 1][k2], ring[i + 1][k], [(ua, ta), (ub, ta), (ub, tb), (ua, tb)])


PATHS = {}


def build_pigtail(side, phase):
    s = 1 if side == 'R' else -1
    tie, dT = tie_of(s)
    ctrl = [Vector((s * x, y, z)) for x, y, z in PATH]; ctrl[0] = tie
    path = catmull(ctrl, 6); F = frames(path); PATHS[side] = path
    core, shell, wisps = Mesh(), Mesh(), Mesh()
    for k, (r, hs, ph, length, turns) in enumerate(LOCKS):
        m = 30; cs, rs, fs = [], [], []
        for i in range(m):
            t = i / (m - 1); p, T, N, B = lock_centre(path, F, s, phase, hs, ph, length, turns, t)
            cs.append(p); fs.append((T, N, B))
            rs.append(r * (0.45 + 0.55 * smooth(0.0, 0.18, t)) * (1 - smooth(0.5, 1.0, t) * 0.85))
        fs = frames(cs)                                   # the lock's own frame, so the tube follows its twist
        tube(core, cs, rs, fs, DENSE, 2)
        tube(shell, cs, [x * 1.35 for x in rs], fs, SPARSE, 2, jitter=0.25)   # the frizz layer, inflated
    # flyaway cards peeling off the outside of the pigtail
    for k in range(4):
        t0 = 0.15 + 0.18 * k; m = 10; L_, R_ = [], []
        for i in range(m):
            t = t0 + 0.28 * i / (m - 1)
            p, T, N, B = lock_centre(path, F, s, phase, 1.0, 0.9 * k, 1.0, 1.3, min(t, 1.0))
            out = (N * math.cos(k * 1.7) + B * math.sin(k * 1.7))
            c = p + out * (0.035 + 0.02 * i / (m - 1))
            w = out.cross(T).normalized() * 0.018
            L_.append(c - w); R_.append(c + w)
        wisps.strip(L_, R_, *column(WISP), 0.985, 0.35)
    objs = [core.build(f'HAIR-ringlets.{side}', CARDS, 1), shell.build(f'HAIR-ringlets-frizz.{side}', CARDS, 1),
            wisps.build(f'HAIR-flyaways.{side}', CARDS)]
    # the cuff sits on the pigtail's base: its head-side rim against the scalp, axis along the pigtail
    i, run = 0, 0.0
    while run < 0.05: run += (path[i + 1] - path[i]).length; i += 1
    T = (path[i] - path[0]).normalized()                 # the way the base heads over its first 5 cm
    Nn = T.orthogonal().normalized(); Bb = T.cross(Nn)
    base = path[0] + T * 0.013
    cm = bmesh.new()
    bmesh.ops.create_cone(cm, cap_ends=False, segments=8, radius1=0.026, radius2=0.026, depth=0.03)
    for a, z in ((0.0285, 0.0135), (0.0285, -0.0135)):   # gold lips at both rims
        ring = bmesh.ops.create_cone(cm, cap_ends=False, segments=8, radius1=a, radius2=a, depth=0.004)
        bmesh.ops.translate(cm, verts=ring['verts'], vec=(0, 0, z))
    cme = bpy.data.meshes.new(f'HAIR-cuff.{side}'); cm.to_mesh(cme); cm.free()
    cu = bpy.data.objects.new(f'HAIR-cuff.{side}', cme); col.objects.link(cu); cme.materials.append(BRONZE)
    sol = cu.modifiers.new('thick', 'SOLIDIFY'); sol.thickness = 0.006; sol.offset = 1
    bev = cu.modifiers.new('bevel', 'BEVEL'); bev.width = 0.0012; bev.segments = 2; bev.limit_method = 'ANGLE'
    cu.matrix_world = Matrix.Translation(base) @ Matrix((Nn, Bb, T)).transposed().to_4x4() \
        @ Matrix.Rotation(math.pi / 8, 4, 'Z')
    return objs + [cu]


# ---------------------------------------------------------------- the crown's cards
def scalp_card(mesh, root_dir, s, c, width, lift, bend=0.0):
    """A card from a root on the scalp over the skull into the tie: the rails hug the skull (edges a touch lower,
    so the card domes), the end tucks into the cuff."""
    tie, dT = tie_of(s)
    a0 = root_dir.normalized(); L_, R_ = [], []
    n = 12
    for i in range(n):
        t = i / (n - 1)
        d = a0.slerp(dT, t) if a0.dot(dT) < 0.9999 else dT
        d = (d + Vector((s * bend * math.sin(math.pi * t), 0, 0))).normalized()
        p = skull(d) + d * (lift + 0.003 * math.sin(math.pi * t))
        if i == n - 1: p = tie + (tie - HEAD_C).normalized() * 0.004
        L_.append(p); R_.append(p)
    W = []
    for i in range(n):
        T = (L_[min(i + 1, n - 1)] - L_[max(i - 1, 0)]).normalized()
        up = (L_[i] - HEAD_C).normalized()
        w = T.cross(up).normalized() * width * (0.5 + 0.5 * (1 - smooth(0.6, 1.0, i / (n - 1))) )   # gathers to the tie
        W.append((L_[i] - w * 0.5 - up * 0.002, L_[i] + w * 0.5 - up * 0.002))
    mesh.strip([w[0] for w in W], [w[1] for w in W], *column(c), 0.985, 0.30)


def crown_roots(s):
    """Root directions on one side: along the centre part (a straight mirrored line, x = 0+), the front hairline, the
    temple and the nape."""
    R = []
    for k in range(8):                                    # centre part, forehead to nape
        a = math.radians(-60 + 150 * k / 7)               # angle from straight up, toward the back
        R.append(Vector((s * 0.03, math.sin(a), math.cos(a) + 0.15)))
    for k in range(4):                                    # front hairline, out to the temple
        R.append(Vector((s * (0.25 + 0.2 * k), -0.85 + 0.12 * k, 0.45 - 0.05 * k)))
    for k in range(3):                                    # above the ear and the nape's side
        R.append(Vector((s * 0.95, -0.2 + 0.35 * k, 0.25 - 0.1 * k)))
    for k in range(5):                                    # the nape hairline, swept up into the tie
        R.append(Vector((s * (0.02 + 0.13 * k), 0.95, -0.32 + 0.06 * k)))
    return R


def build_crown():
    objs = []
    for side, s in (('R', 1), ('L', -1)):
        base, top, fly = Mesh(), Mesh(), Mesh()
        for k, d in enumerate(crown_roots(s)):
            scalp_card(base, d, s, DENSE, 0.048, 0.004)
            scalp_card(top, d + Vector((s * 0.05, 0.05 * math.sin(k), 0)), s, MEDIUM, 0.040, 0.008, bend=0.04)
        for k in range(4):
            scalp_card(fly, Vector((s * (0.15 + 0.2 * k), 0.3 * k - 0.4, 0.9)), s, WISP, 0.03, 0.013, bend=0.08)
        objs += [base.build(f'HAIR-crown.{side}', CARDS, 1), top.build(f'HAIR-crown-top.{side}', CARDS, 1),
                 fly.build(f'HAIR-crown-fly.{side}', CARDS)]
    return objs


objs = [build_cap()] + build_crown()
for side, ph in (('R', 0.0), ('L', 1.3)):
    objs += build_pigtail(side, ph)


# ---------------------------------------------------------------- swing bones
# Each pigtail hangs on a chain of JIG- bones from the tie down. They carry `stiffness`/`damping` like the body's
# jiggle bones (the game swings any bone with a stiffness); in Blender each one Damped-Tracks a soft-body point that a
# spring pulls back to the bone's rest tip, the point riding on the bone above, so the swing runs down the chain.
# Measured (a carve: 0.25 m side to side and 12 deg roll at 1 Hz, then still): tips trail ~8 cm (max 22), flick once
# and settle ~1.3 s after the stop. Colliders (below) stop a flick swinging through her back; they need a 3.5 cm
# margin: at 1-2 cm the points slip inside and stay there.
# The posing file keeps its `jiggle` switch; set it to 1 to see the swing.
CHAIN = 4
STIFF = (0.75, 0.55, 0.42, 0.32)     # the root holds, the tips swing loose
DAMP = 0.4
GOAL = (0.98, 0.97, 0.96, 0.95)   # Blender's soft-body pin per bone: the springs' stiffness there


def chain_joints(path):
    run = [0.0]
    for a, b in zip(path, path[1:]): run.append(run[-1] + (b - a).length)
    J = []
    for k in range(CHAIN + 1):
        want = run[-1] * k / CHAIN
        i = min(range(len(run)), key=lambda j: abs(run[j] - want)); J.append(path[i].copy())
    return J


def build_chain(side):
    J = chain_joints(PATHS[side]); names = []
    bpy.context.view_layer.objects.active = arm; arm.select_set(True)
    bpy.ops.object.mode_set(mode='EDIT')
    eb = arm.data.edit_bones; inv = arm.matrix_world.inverted(); parent = eb['DEF-head']
    for k in range(CHAIN):
        n = f'JIG-pigtail.{side}.{k + 1:02d}'
        if n in eb: eb.remove(eb[n])
        b = eb.new(n); b.head = inv @ J[k]; b.tail = inv @ J[k + 1]
        b.parent = parent; b.use_connect = k > 0; b.use_deform = True
        b.align_roll(Vector((1 if side == 'R' else -1, 0, 0)))
        parent = b; names.append(n)
    bpy.ops.object.mode_set(mode='OBJECT')
    coll = bpy.data.collections.get('jiggle_springs') or col
    for k, n in enumerate(names):
        pb = arm.pose.bones[n]; pb['stiffness'] = STIFF[k]; pb['damping'] = DAMP
        par = 'DEF-head' if k == 0 else names[k - 1]
        pname = 'jiggle_' + n[4:]
        if pname in bpy.data.objects: bpy.data.objects.remove(bpy.data.objects[pname])
        pm = bpy.data.meshes.new(pname); pm.from_pydata([tuple(J[k + 1])], [], [])
        po = bpy.data.objects.new(pname, pm); coll.objects.link(po)
        po.parent = arm; po.parent_type = 'BONE'; po.parent_bone = par
        pbone = arm.data.bones[par]
        po.matrix_parent_inverse = (arm.matrix_world @ pbone.matrix_local @ Matrix.Translation((0, pbone.length, 0))).inverted()
        po.vertex_groups.new(name='tip').add([0], 1.0, 'REPLACE')
        sb = po.modifiers.new('Softbody', 'SOFT_BODY').settings
        goal = GOAL[k]
        sb.use_goal = True; sb.vertex_group_goal = 'tip'
        sb.goal_default = goal; sb.goal_min = 0.0; sb.goal_max = goal
        sb.goal_spring = 0.95; sb.goal_friction = 20.0
        sb.mass = 1.0; sb.use_edges = False; sb.effector_weights.gravity = 0.0
        sb.collision_collection = None
        po.hide_render = True; po.display_type = 'WIRE'
        for c in list(pb.constraints): pb.constraints.remove(c)
        c = pb.constraints.new('DAMPED_TRACK'); c.target = po; c.subtarget = 'tip'; c.track_axis = 'TRACK_Y'
        fc = c.driver_add('influence'); fc.driver.type = 'AVERAGE'
        v = fc.driver.variables.new(); v.name = 'jiggle'; v.targets[0].id = arm; v.targets[0].data_path = '["jiggle"]'
        while len(fc.keyframe_points): fc.keyframe_points.remove(fc.keyframe_points[0])
        for m in list(fc.modifiers): fc.modifiers.remove(m)
    return names, J


def weigh(o, names, J):
    """Smooth weights along the chain: each vertex finds where it lies along the joints (s, in bones) and shares
    itself between the head (s < 0.3) and the bones whose middles are nearest."""
    nodes = [('DEF-head', -0.35)] + [(n, k + 0.5) for k, n in enumerate(names)]
    groups = {n: (o.vertex_groups.get(n) or o.vertex_groups.new(name=n)) for n, _ in nodes}
    for v in o.data.vertices:
        p = o.matrix_world @ v.co; best, s = 1e9, 0.0
        for k in range(CHAIN):
            a, b = J[k], J[k + 1]; ab = b - a
            f = max(0.0, min(1.0, (p - a).dot(ab) / ab.length_squared))
            d = (a + ab * f - p).length
            if d < best: best, s = d, k + f
        ws = [(n, max(0.0, 1.0 - abs(s - c))) for n, c in nodes]
        tot = sum(w for _, w in ws) or 1.0
        for n, w in ws:
            if w > 0: groups[n].add([v.index], w / tot, 'REPLACE')


# Colliders keep a flick from swinging the pigtails through her back. Not the body itself: it is deformed by the rig whose
# jiggle bones follow the springs, a dependency cycle. Simple shapes on the chest and neck bones instead (hidden).
for m in [m for m in body.modifiers if m.name == 'hair_collision']: body.modifiers.remove(m)
COLLIDERS = [  # name, bone, centre, radii (x, y, z) -- fitted to her back at rest (y +0.08 at the shoulder blades)
    ('back', 'DEF-chest', (0.0, -0.025, 1.15), (0.15, 0.105, 0.20)),
    ('shoulders', 'DEF-chest', (0.0, -0.01, 1.27), (0.20, 0.075, 0.065)),
    ('neck', 'DEF-neck', (0.0, -0.01, 1.33), (0.055, 0.05, 0.07)),
]
for name, bone, c, r in COLLIDERS:
    cm = bmesh.new(); bmesh.ops.create_uvsphere(cm, u_segments=16, v_segments=10, radius=1.0)
    bmesh.ops.scale(cm, vec=r, verts=cm.verts); bmesh.ops.translate(cm, vec=c, verts=cm.verts)
    me = bpy.data.meshes.new(f'HAIR-collider.{name}'); cm.to_mesh(me); cm.free()
    o = bpy.data.objects.new(f'HAIR-collider.{name}', me); col.objects.link(o)
    o.display_type = 'WIRE'; o.hide_render = True
    o.modifiers.new('collision', 'COLLISION')
    o.collision.thickness_outer = 0.035; o.collision.damping = 0.5; o.collision.cloth_friction = 5.0
    o.parent = arm; o.parent_type = 'BONE'; o.parent_bone = bone
    pb_ = arm.data.bones[bone]
    o.matrix_parent_inverse = (arm.matrix_world @ pb_.matrix_local @ Matrix.Translation((0, pb_.length, 0))).inverted()
SWING = {}
for side in ('R', 'L'):
    SWING[side] = build_chain(side)
for o in objs:
    side = o.name[-1]
    if o.name.startswith(('HAIR-ringlets', 'HAIR-flyaways')):
        weigh(o, *SWING[side])
        o.parent = arm; o.parent_type = 'OBJECT'; o.matrix_parent_inverse = arm.matrix_world.inverted()
        md = o.modifiers.new('rig', 'ARMATURE'); md.object = arm
        o.modifiers.move(len(o.modifiers) - 1, 0)     # deform before the subdivision
    else:
        parent_to_head(o)
bm_body.free()
arm.data.pose_position = 'POSE'
if os.path.exists(OUT):
    import shutil, time
    os.makedirs(os.path.join(HERE, 'backup'), exist_ok=True)
    shutil.copy2(OUT, os.path.join(HERE, 'backup', os.path.basename(OUT)[:-6] + time.strftime('.before_hair_%m%d_%H%M%S.blend')))
bpy.ops.wm.save_as_mainfile(filepath=OUT, copy=True)
faces = sum(len(o.data.polygons) for o in objs)
print('HAIR saved', OUT, len(objs), 'objects', faces, 'faces before subdivision')
