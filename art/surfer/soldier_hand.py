"""Puts the soldier's hand on the surfer's retopo cage, in place of the hand past the wrist ring.

    blender -b surfer_ai_filled.blend -P soldier_hand.py -- <out.blend>
        [--soldier ~/Projects/Blacksite/art/models/soldier/soldier.blend] [--relax 6]

Run it after stitch_holes.py. Steps:
  1. The soldier's body_retopo is read from its blend (rest pose, no modifiers); its left hand (+X) is cut at the
     wrist loop (10 verts) and kept with its skin weights.
  2. Targets on the surfer: the wrist ring (the main cage's 13-edge loop in the hand), each knuckle (the user's
     knuckle patch pushed halfway through the hand), each finger's centre line (the user's finger rings, then
     marched down the sculpt to the tip).
  3. The hand is placed by a similarity fit (wrist + 4 knuckles), then each finger bone is turned onto the
     surfer's finger (blended by the soldier's weights), then projected onto the sculpt and relaxed.
  4. The cage's hand past the wrist ring is removed (the user's original stays in RetopoFlow_orig) and the
     soldier hand is bridged to the wrist ring: one 3-into-1 step and one triangle (13 against 10 is odd).
The soldier mesh is also kept in the file, hidden, as `soldier_body` (rest pose) for reference.
"""
import math
import os
import sys
from collections import defaultdict

import bmesh
import bpy
import numpy as np
from mathutils import Matrix, Vector
from mathutils.bvhtree import BVHTree

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import holes_lib as hl  # noqa: E402

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
out_path = os.path.abspath(argv[0])
opt = {"soldier": os.path.expanduser("~/Projects/Blacksite/art/models/soldier/soldier.blend"), "relax": "6"}
i = 1
while i < len(argv):
    opt[argv[i][2:]] = argv[i + 1]
    i += 2


def log(*a):
    print("[hand]", *a, flush=True)


def fmt(v):
    return "(" + ", ".join(f"{c:.3f}" for c in v) + ")"


SOLDIER_WRIST = list(range(218, 226)) + [577, 227]   # the soldier's wrist loop (body_retopo, left hand)
SOLDIER_FOREARM = list(range(208, 218))   # the forearm ring above it
FINGERS = ["index", "middle", "ring", "pinky"]
HAND_CROP = (0.40, 1.0)                   # sculpt points with x > 0.40 and z < 1.0 are the hand

# ---------------------------------------------------------------- the soldier
with bpy.data.libraries.load(opt["soldier"], link=False) as (src, dst):
    dst.objects = [n for n in src.objects if n in ("body_retopo", "soldier_rig")]
sold = next(o for o in dst.objects if o.name.startswith("body_retopo"))
rig = next(o for o in dst.objects if o.name.startswith("soldier_rig"))
bones = {b.name: (b.head_local.copy(), b.tail_local.copy()) for b in rig.data.bones}
gname = {g.index: g.name for g in sold.vertex_groups}
sb = bmesh.new()
sb.from_mesh(sold.data)
sb.verts.ensure_lookup_table()
dl = sb.verts.layers.deform.active

# hand faces: flood from the middle fingertip without crossing the wrist loop
wrist_set = {sb.verts[i] for i in SOLDIER_WRIST}
tip_s = min(sb.verts, key=lambda v: (v.co - bones["DEF-middle.03.L"][1]).length)
start = tip_s.link_faces[0]
hand_f, st = {start}, [start]
while st:
    f = st.pop()
    for e in f.edges:
        if e.verts[0] in wrist_set and e.verts[1] in wrist_set:
            continue
        for g in e.link_faces:
            if g not in hand_f:
                hand_f.add(g)
                st.append(g)
hand_v = {v for f in hand_f for v in f.verts}
assert wrist_set <= hand_v and all(v.co.x > 0.3 for v in hand_v), "soldier hand flood leaked past the wrist"
log(f"soldier hand: {len(hand_f)} faces, {len(hand_v)} verts, wrist loop {len(wrist_set)}")


def ring_centre(vs):
    return sum((v.co for v in vs), Vector()) / len(vs)


c_wrist_s = ring_centre([sb.verts[i] for i in SOLDIER_WRIST])
c_fore_s = ring_centre([sb.verts[i] for i in SOLDIER_FOREARM])
mcp_s = [bones[f"DEF-{n}.01.L"][0] for n in FINGERS]

# ---------------------------------------------------------------- the surfer
cage_o = bpy.data.objects["RetopoFlow"]
orig_o = bpy.data.objects["RetopoFlow_orig"]
sculpt_o = bpy.data.objects["surfer_ai"]
ob = hl.load_cage(orig_o)
ob.verts.ensure_lookup_table()
chs = hl.chains(ob)


def comp_of(bm):
    comp, cid = {}, 0
    for f in bm.faces:
        if f in comp:
            continue
        st = [f]
        comp[f] = cid
        while st:
            g = st.pop()
            for e in g.edges:
                for h in e.link_faces:
                    if h not in comp:
                        comp[h] = cid
                        st.append(h)
        cid += 1
    return comp


fcomp = comp_of(ob)
vcomp = {v: fcomp[v.link_faces[0]] for v in ob.verts if v.link_faces}
main = max(set(fcomp.values()), key=lambda c: sum(1 for f in fcomp if fcomp[f] == c))
in_hand = [c for c in chs if c.closed and c.centre().x > HAND_CROP[0] and c.centre().z < HAND_CROP[1]]
wrist_ch = [c for c in in_hand if vcomp[c.verts[0]] == main]
assert len(wrist_ch) == 1, f"expected one wrist ring on the main cage, got {[c.idx for c in wrist_ch]}"
wrist_ch = wrist_ch[0]
c_wrist_u = wrist_ch.centre()
log(f"surfer wrist ring: chain {wrist_ch.idx}, {wrist_ch.n_edges} edges, centre {fmt(c_wrist_u)}")

# the user's hand pieces: knuckle patches (one 4-quad patch per finger), finger rings, thumb rings
pieces = defaultdict(list)
for c in in_hand:
    if c is not wrist_ch:
        pieces[vcomp[c.verts[0]]].append(c)
knuckles = sorted([cs[0] for cs in pieces.values() if len(cs) == 1 and cs[0].n_edges == 6], key=lambda c: c.centre().y)
finger_p = sorted([cs for cs in pieces.values() if len(cs) == 2 and min(c.centre().x for c in cs) > 0.55],
                  key=lambda cs: cs[0].centre().y)
thumb_rings = [c for cs in pieces.values() for c in cs
               if max(cc.centre().x for cc in cs) < 0.53 and c.extent() < 0.025]
assert len(knuckles) == 4 and len(finger_p) == 4 and len(thumb_rings) >= 2, \
    (len(knuckles), len(finger_p), len(thumb_rings))

# the sculpt's hand as a BVH
sm = sculpt_o.data
co = np.empty(len(sm.vertices) * 3)
sm.vertices.foreach_get("co", co)
co = co.reshape(-1, 3)
mw = np.array(sculpt_o.matrix_world)
co = co @ mw[:3, :3].T + mw[:3, 3]
tri = np.empty(len(sm.polygons) * 3, dtype=np.int64)
assert all(len(p.vertices) == 3 for p in sm.polygons[:100])
sm.polygons.foreach_get("vertices", tri)
tri = tri.reshape(-1, 3)
keep = np.all((co[tri][:, :, 0] > HAND_CROP[0] - 0.05) & (co[tri][:, :, 2] < HAND_CROP[1] + 0.05), axis=1)
tri = tri[keep]
used, inv = np.unique(tri, return_inverse=True)
bvh = BVHTree.FromPolygons([Vector(p) for p in co[used]], inv.reshape(-1, 3).tolist())
log(f"sculpt hand: {len(tri)} triangles")


def perp_basis(d):
    u = d.orthogonal().normalized()
    return u, d.cross(u).normalized()


def section_centre(q, d, reach=0.025, n=16):
    u, w = perp_basis(d)
    hits = []
    for k in range(n):
        a = 2 * math.pi * k / n
        h = bvh.ray_cast(q, u * math.cos(a) + w * math.sin(a), reach)
        if h[0] is not None:
            hits.append(h[0])
    return (sum(hits, Vector()) / len(hits), len(hits)) if hits else (None, 0)


def march_to_tip(p, d, step=0.003):
    """Centre line from p along d down the sculpt's finger to its tip (points incl. the tip on the surface)."""
    pts = []
    for _ in range(60):
        h = bvh.ray_cast(p, d, 0.05)
        if h[0] is not None and h[3] < 1.5 * step:
            pts.append(h[0])
            return pts
        q = p + d * step
        c, n = section_centre(q, d)
        if n < 10:
            hh = bvh.ray_cast(p, d, 0.05)
            pts.append(hh[0] if hh[0] is not None else q)
            return pts
        d = (d + (c - p).normalized()).normalized()
        p = c
        pts.append(p)
    return pts


def mcp_from_patch(ch):
    """The knuckle joint under the user's knuckle patch: halfway from the patch to the palm side."""
    cen = ch.centre()
    pos = [v.co for v in ch.verts]
    nrm = Vector()
    for k in range(len(pos)):
        nrm += (pos[k] - cen).cross(pos[(k + 1) % len(pos)] - cen)
    nrm.normalize()
    best = None
    for s in (1, -1):
        h = bvh.ray_cast(cen - nrm * s * 0.004, -nrm * s, 0.06)
        if h[0] is not None and (best is None or h[3] > best[3]):
            best = h
    on = bvh.find_nearest(cen)[0]
    return (on + best[0]) * 0.5 if best else cen


mcp_u = [mcp_from_patch(c) for c in knuckles]
for n, p in zip(FINGERS, mcp_u):
    log(f"surfer {n} knuckle {fmt(p)}")

# ---------------------------------------------------------------- global placement (similarity fit)
src = [c_fore_s.lerp(c_wrist_s, 0.5)] + mcp_s
dst_ = [c_wrist_u] + mcp_u
A = np.array([list(p) for p in src])
B = np.array([list(p) for p in dst_])
wts = np.array([3.0, 1, 1, 1, 1])
ma = (A * wts[:, None]).sum(0) / wts.sum()
mb = (B * wts[:, None]).sum(0) / wts.sum()
H = ((A - ma) * wts[:, None]).T @ (B - mb)
U, S_, Vt = np.linalg.svd(H)
D = np.diag([1, 1, np.sign(np.linalg.det(Vt.T @ U.T))])
R = Vt.T @ D @ U.T
scale = (S_ * np.diag(D)).sum() / (((A - ma) ** 2).sum(1) * wts).sum()
Rm = Matrix(R.tolist())
T_hand = Matrix.Translation(Vector(mb)) @ (Rm.to_4x4() * 1.0) @ Matrix.Scale(scale, 4) @ Matrix.Translation(-Vector(ma))
res = [(T_hand @ s - d).length for s, d in zip(src, dst_)]
log(f"hand placed: scale {scale:.3f}, residuals (mm) {[round(r * 1000, 1) for r in res]}")


# ---------------------------------------------------------------- per-finger bone transforms
def rot_between(a, b):
    a, b = a.normalized(), b.normalized()
    ax = a.cross(b)
    s = ax.length
    if s < 1e-9:
        return Matrix.Identity(3)
    return Matrix.Rotation(math.atan2(s, a.dot(b)), 3, ax / s)


def along(poly, dist):
    acc = 0.0
    for k in range(len(poly) - 1):
        L = (poly[k + 1] - poly[k]).length
        if acc + L >= dist or k == len(poly) - 2:
            return poly[k].lerp(poly[k + 1], min(1.0, (dist - acc) / max(L, 1e-9)))
        acc += L


def poly_len(poly):
    return sum((poly[k + 1] - poly[k]).length for k in range(len(poly) - 1))


bone_T = {"DEF-hand.L": T_hand, "DEF-forearm.L": T_hand}


def finger_tip_s(name):
    """The soldier's fingertip: the farthest vert of the finger's last bone along that bone."""
    h, t = bones[f"DEF-{name}.03.L"]
    gi = next(k for k, g in gname.items() if g == f"DEF-{name}.03.L")
    vs = [v for v in hand_v if v[dl].get(gi, 0) > 0.5]
    return max((v.co for v in vs), key=lambda c: (c - h).dot((t - h).normalized()))


def pose_finger(name, poly_u):
    """Turn the soldier finger's three bones onto the surfer's centre line poly_u (root first, tip last)."""
    J = [bones[f"DEF-{name}.01.L"][0]] + [bones[f"DEF-{name}.0{k}.L"][1] for k in (1, 2, 3)] + [finger_tip_s(name)]
    Jp = [T_hand @ j for j in J]
    seg = [(Jp[k + 1] - Jp[k]).length for k in range(4)]
    f = poly_len(poly_u) / sum(seg)
    P = [poly_u[0]]
    acc = 0.0
    for k in range(4):
        acc += seg[k] * f
        P.append(along(poly_u, acc))
    Rk = Matrix.Identity(3)
    for k in range(3):
        dir_now = Rk @ (Jp[k + 1] - Jp[k])
        Rk = rot_between(dir_now, P[k + 1] - P[k]) @ Rk
        if k == 2:  # the last bone also aims its fingertip
            dir_tip = Rk @ (Jp[4] - Jp[2])
            Rk = rot_between(dir_tip, P[4] - P[2]) @ Rk
        M = Matrix.Translation(P[k]) @ (Rk.to_4x4() * 1.0) @ Matrix.Scale(f, 4) @ Matrix.Translation(-Jp[k])
        bone_T[f"DEF-{name}.0{k + 1}.L"] = M @ T_hand
    return f, P


for n, cs, mcp in zip(FINGERS, finger_p, mcp_u):
    rings = sorted([c.centre() for c in cs], key=lambda c: (c - mcp).length)
    d0 = (rings[-1] - rings[0]).normalized()
    tip = march_to_tip(rings[-1], d0)
    poly = [mcp] + rings + tip
    f, P = pose_finger(n, poly)
    log(f"{n}: length {poly_len(poly) * 1000:.0f} mm (x{f:.2f} of the placed soldier finger), tip {fmt(tip[-1])}")

# thumb: from the soldier's thumb root (placed with the hand) through the user's thumb rings to the tip
t_root = T_hand @ bones["DEF-thumb.01.L"][0]
rings = sorted([c.centre() for c in thumb_rings], key=lambda c: (c - t_root).length)
tip = march_to_tip(rings[-1], (rings[-1] - rings[-2]).normalized())
f, P = pose_finger("thumb", [t_root] + rings + tip)
log(f"thumb: length {poly_len([t_root] + rings + tip) * 1000:.0f} mm (x{f:.2f}), tip {fmt(tip[-1])}")

# ---------------------------------------------------------------- skin the hand into place
posed = {}
for v in hand_v:
    acc, wsum = Vector(), 0.0
    if v.index not in SOLDIER_WRIST:
        for gi, w in v[dl].items():
            M = bone_T.get(gname[gi])
            if M is None or w <= 0:
                continue
            acc += (M @ v.co) * w
            wsum += w
    posed[v] = acc / wsum if wsum > 1e-6 else T_hand @ v.co

# ---------------------------------------------------------------- cut the cage's hand, add the soldier's
out = bmesh.new()
out.from_mesh(cage_o.data)
out.verts.ensure_lookup_table()
OV = list(out.verts)
ring_u = [OV[v.index] for v in wrist_ch.verts]
ring_set = set(ring_u)
assert all((a.co - v.co).length < 1e-9 for a, v in zip(ring_u, wrist_ch.verts)), "the cage's vertex order changed"
# the hand side of the wrist ring: faces not sharing a vert with the main cage's forearm side
main_keys = {tuple(sorted(v.index for v in f.verts)) for f in ob.faces if fcomp[f] == main}
fore = {f for v in ring_u for f in v.link_faces if tuple(sorted(w.index for w in f.verts)) in main_keys}
seed = next(f for v in ring_u for f in v.link_faces if f not in fore)
cut, st = {seed}, [seed]
while st:
    f = st.pop()
    for e in f.edges:
        if e.verts[0] in ring_set and e.verts[1] in ring_set:
            continue
        for g in e.link_faces:
            if g not in cut:
                cut.add(g)
                st.append(g)
assert not (cut & fore), "the hand cut leaked onto the forearm"
assert all(v.co.x > HAND_CROP[0] - 0.05 for f in cut for v in f.verts), "the hand cut leaked past the hand"
n_cut = len(cut)
dead_v = {v for f in cut for v in f.verts} - ring_set
bmesh.ops.delete(out, geom=list(cut), context="FACES_ONLY")
bmesh.ops.delete(out, geom=[v for v in dead_v if v.is_valid and not v.link_faces], context="VERTS")
log(f"cut the cage's hand: {n_cut} faces (the user's pieces and the earlier fill)")

nv = {v: out.verts.new(posed[v]) for v in hand_v}
new_faces = []
for f in hand_f:
    new_faces.append(out.faces.new([nv[v] for v in f.verts]))
hand_new = set(nv.values())

# ---------------------------------------------------------------- project onto the sculpt and relax
wrist_new = [nv[sb.verts[i]] for i in SOLDIER_WRIST]
movable = [v for v in hand_new]


def project(v):
    h = bvh.find_nearest(v.co, 0.02)
    if h[0] is not None:
        v.co = h[0]


out.normal_update()
for it in range(int(opt["relax"]) + 1):
    for v in movable:
        project(v)
    if it == int(opt["relax"]):
        break
    newco = {}
    for v in movable:
        nb = [e.other_vert(v).co for e in v.link_edges]
        avg = sum(nb, Vector()) / len(nb)
        d = avg - v.co
        out.normal_update()
        n = v.normal
        newco[v] = v.co + (d - n * d.dot(n)) * 0.5
    for v, p in newco.items():
        v.co = p

# ---------------------------------------------------------------- bridge the wrist ring (13) to the soldier's (10)
axis = (c_wrist_u - ring_centre(wrist_new)).normalized()


def orient(ring, c):
    s = sum((ring[k].co - c).cross(ring[(k + 1) % len(ring)].co - c).dot(axis) for k in range(len(ring)))
    return ring if s > 0 else ring[::-1]


A_ = orient(ring_u, c_wrist_u)
B_ = orient(wrist_new, ring_centre(wrist_new))
nA, nB = len(A_), len(B_)
Dn = nA - nB
sizes = [1] * nB
k3, k2 = Dn // 2, Dn % 2
for g in range(k3):
    sizes[(g * nB) // max(k3 + k2, 1)] = 3
if k2:
    sizes[(k3 * nB) // (k3 + k2) if k3 else 0] = 2
best = None
for o in range(nA):
    for t in range(nB):
        pos, cost = o, 0.0
        for g in range(nB):
            cost += (A_[pos % nA].co - B_[(t + g) % nB].co).length
            pos += sizes[g]
        if best is None or cost < best[0]:
            best = (cost, o, t)
_, o, t = best
A_ = A_[o:] + A_[:o]
B_ = B_[t:] + B_[:t]
bridge = []
pos = 0
for g in range(nB):
    b0, b1 = B_[g], B_[(g + 1) % nB]
    av = [A_[(pos + j) % nA] for j in range(sizes[g] + 1)]
    if sizes[g] == 1:
        bridge.append([av[0], av[1], b1, b0])
    elif sizes[g] == 2:
        bridge += [[av[0], av[1], b0], [av[1], av[2], b1, b0]]
    else:
        m1 = out.verts.new(bvh.find_nearest((av[1].co + b0.co.lerp(b1.co, 1 / 3)) * 0.5)[0])
        m2 = out.verts.new(bvh.find_nearest((av[2].co + b0.co.lerp(b1.co, 2 / 3)) * 0.5)[0])
        bridge += [[av[0], av[1], m1, b0], [av[1], av[2], m2, m1], [av[2], av[3], b1, m2], [m1, m2, b1, b0]]
    pos += sizes[g]
for q in bridge:
    new_faces.append(out.faces.new(q))
log(f"wrist bridge: {nA} cage edges to {nB} soldier edges, {k3} 3-into-1 step(s), {k2} triangle(s)")

# winding: follow the forearm's faces across the wrist ring
region = set(new_faces)
# propagate from the forearm through the new faces
order, done = [], set()
front = []
for f in new_faces:
    for e in f.edges:
        g = next((g for g in e.link_faces if g not in region), None)
        if g is not None:
            front.append((f, e, g))
            break
    if front:
        break
f0, e0, g0 = front[0]
lf = next(l for l in f0.loops if l.edge is e0)
lg = next(l for l in g0.loops if l.edge is e0)
if lf.vert is lg.vert:
    f0.normal_flip()
done.add(f0)
st = [f0]
while st:
    f = st.pop()
    for e in f.edges:
        for g in e.link_faces:
            if g in region and g not in done:
                lf = next(l for l in f.loops if l.edge is e)
                lg = next(l for l in g.loops if l.edge is e)
                if lf.vert is lg.vert:
                    g.normal_flip()
                done.add(g)
                st.append(g)

# ---------------------------------------------------------------- checks and save
open_e = [e for e in out.edges if e.is_boundary and not (hl.on_seam(e.verts[0].co) and hl.on_seam(e.verts[1].co))]
nonman = [e for e in out.edges if len(e.link_faces) > 2]
sides = defaultdict(int)
for f in new_faces:
    sides[len(f.verts)] += 1
moved = sum(1 for a, v in zip(OV, ob.verts) if a.is_valid and (a.co - v.co).length > 1e-9)
inward = sum(1 for f in new_faces if f.normal.dot(bvh.find_nearest(f.calc_center_median())[1]) < 0)
log(f"soldier hand faces {len(new_faces)}, sides {dict(sides)}; open border {len(open_e)}, non-manifold "
    f"{len(nonman)}, new faces facing into the sculpt {inward}, kept cage verts moved {moved}")

out.to_mesh(cage_o.data)
cage_o.data.update()
ref = bpy.data.objects.new("soldier_body", sold.data.copy())
ref.data.name = "soldier_body"
bpy.context.scene.collection.objects.link(ref)
ref.hide_set(True)
ref.hide_render = True
for o in list(dst.objects):
    bpy.data.objects.remove(o)
bpy.data.orphans_purge(do_recursive=True)
bpy.ops.wm.save_as_mainfile(filepath=out_path, copy=True)
log(f"saved {out_path}")
