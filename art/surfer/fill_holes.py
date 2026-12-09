"""Fills the open parts of the user's retopo cage (head, hands) with quads, leaving every existing face as is.

    blender -b art/surfer/surfer_ai.blend -P art/surfer/fill_holes.py -- <out.blend>
        [--head_scale 6] [--hand_scale 12] [--decimate 0.35]
    then: blender -b <out.blend> -P art/surfer/stitch_holes.py -- <final.blend>

(Not --factory-startup: it needs the user's QRemeshify extension.)

`RetopoFlow` is a half cage (Mirror on X) over the sculpt `surfer_ai`. Its body is done; the head and the
hands are open: guide loops (eyes, ears, nose, mouth, finger rings) with sculpt showing between them.
  1. crop: the sculpt around the head and the +X hand, decimated;
  2. imprint: every cage edge in the crop is traced onto it as a path of its edges and marked sharp (as in
     fill_retopo.py), so QuadWild's quads run along the user's loops and rungs;
  3. QuadWild (QRemeshify) with X symmetry: pure quads over the crop;
  4. keep only its faces in the open parts (centre far from the cage), and stitch their border onto the
     cage's open border: each border vertex goes exactly onto its cage vertex and is merged with it.
The cage's own vertices and faces are never moved or rebuilt. Writes `RetopoFlow` (the cage plus the fill,
half mesh with the same modifiers) to <out.blend>; the sculpt and the untouched cage (`RetopoFlow_orig`)
ride along.
"""
import heapq
import sys
import time
from collections import Counter, defaultdict

import os

import bmesh
import bpy

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import holes_lib  # noqa: E402
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from mathutils.kdtree import KDTree

argv = sys.argv[sys.argv.index("--") + 1:]
out_path = argv[0]
opt = {"head_scale": "6", "hand_scale": "12", "decimate": "0.35", "smooth": "20", "spurs": "1", "spur_len": "0.8", "head_spurs": "1", "hand_spurs": "1"}
for i in range(1, len(argv) - 1, 2):
    opt[argv[i][2:]] = argv[i + 1]
t0 = time.time()
if bpy.context.object and bpy.context.object.mode != "OBJECT":
    bpy.ops.object.mode_set(mode="OBJECT")


def log(*a):
    print("[holes]", f"{time.time() - t0:6.1f}s", *a, flush=True)


SEAM = 1e-4


def in_crop(c):
    return c.z > 1.24 or (c.x > 0.40 and c.z < 1.0)


# ---------------------------------------------------------------- the cage (half, as stored)
cage_o = bpy.data.objects["RetopoFlow"]
body = bpy.data.objects["surfer_ai"]
cb = bmesh.new()
cb.from_mesh(cage_o.data)
cb.transform(cage_o.matrix_world)
cb.verts.ensure_lookup_table()
cverts = [v.co.copy() for v in cb.verts]
# The open border: boundary edges of faces, minus the mirror seam.
border = [e for e in cb.edges if e.is_boundary and not (abs(e.verts[0].co.x) < SEAM and abs(e.verts[1].co.x) < SEAM)]
border_v = {v.index for e in border for v in e.verts}
cedges = [(e.verts[0].index, e.verts[1].index) for e in border]
log(f"cage: {len(cb.verts)} verts; open border {len(border)} edges")
cage_bvh = BVHTree.FromBMesh(cb)

# ---------------------------------------------------------------- the sculpt crop
hb = bmesh.new()
hb.from_mesh(body.data)
hb.transform(body.matrix_world)
bmesh.ops.delete(hb, geom=[f for f in hb.faces if not in_crop(f.calc_center_median())], context="FACES")
bmesh.ops.delete(hb, geom=[v for v in hb.verts if not v.link_faces], context="VERTS")
ratio = float(opt["decimate"])
if ratio < 1.0:
    tmp = bpy.data.meshes.new("tmp")
    hb.to_mesh(tmp)
    tob = bpy.data.objects.new("tmp", tmp)
    bpy.context.scene.collection.objects.link(tob)
    dm = tob.modifiers.new("d", "DECIMATE")
    dm.ratio = ratio
    dm.use_collapse_triangulate = True
    dg = bpy.context.evaluated_depsgraph_get()
    hb.free()
    hb = bmesh.new()
    hb.from_mesh(tob.evaluated_get(dg).to_mesh())
    bpy.data.objects.remove(tob)
bmesh.ops.triangulate(hb, faces=hb.faces)
hb.verts.ensure_lookup_table()
hb.verts.index_update()
for e in hb.edges:
    e.smooth = True
    e.seam = False
log(f"sculpt crop: {len(hb.verts)} verts, {len(hb.faces)} tris")
sculpt_bvh = BVHTree.FromBMesh(hb)
kd = KDTree(len(hb.verts))
for v in hb.verts:
    kd.insert(v.co, v.index)
kd.balance()

# ---------------------------------------------------------------- imprint the cage edges
claimed, cmap = {}, {}
used = {i for e in cedges for i in e}
for ci in sorted(used, key=lambda i: cverts[i].z):
    foot = sculpt_bvh.find_nearest(cverts[ci])[0] or cverts[ci]
    if abs(cverts[ci].x) < SEAM:
        foot = Vector((0.0, foot.y, foot.z))
    for co, hi, d in kd.find_n(foot, 12):
        if hi not in claimed:
            claimed[hi] = ci
            cmap[ci] = hi
            hb.verts[hi].co = foot
            break
blocked = set(claimed)


def seg_dist(p, a, b):
    ab = b - a
    t = max(0.0, min(1.0, (p - a).dot(ab) / max(ab.length_squared, 1e-12)))
    return (a + ab * t - p).length, a + ab * t


def trace(s, g, allow_blocked=False):
    a, b = hb.verts[s].co.copy(), hb.verts[g].co.copy()
    limit = 4.0 * (a - b).length + 0.01
    dist, prev, pq, n = {s: 0.0}, {}, [(0.0, s)], 0
    while pq:
        d, u = heapq.heappop(pq)
        if u == g:
            break
        if d > dist.get(u, 1e9) or d > limit:
            continue
        n += 1
        if n > 40000:
            return None
        vu = hb.verts[u]
        for e in vu.link_edges:
            w = e.other_vert(vu)
            wi = w.index
            pen = 0.0
            if wi != g and wi in blocked:
                if not allow_blocked:
                    continue
                pen = 0.05
            nd = d + e.calc_length() + 2.0 * seg_dist((vu.co + w.co) * 0.5, a, b)[0] + pen
            if nd < dist.get(wi, 1e9):
                dist[wi] = nd
                prev[wi] = u
                heapq.heappush(pq, (nd, wi))
    if g not in prev:
        return None
    path = [g]
    while path[-1] != s:
        path.append(prev[path[-1]])
    return path[::-1]


failed = crossed = 0
path_tag_list = []
for ca, cb_ in sorted(cedges, key=lambda e: (cverts[e[0]] - cverts[e[1]]).length):
    if ca not in cmap or cb_ not in cmap:
        failed += 1
        continue
    s, g = cmap[ca], cmap[cb_]
    path = trace(s, g)
    if path is None:
        path = trace(s, g, allow_blocked=True)
        crossed += 1
    if path is None:
        failed += 1
        continue
    a, b = hb.verts[s].co.copy(), hb.verts[g].co.copy()
    path_tag_list.append((path, a, b))
    for vi in path[1:-1]:
        v = hb.verts[vi]
        move = seg_dist(v.co, a, b)[1] - v.co
        lim = 0.4 * min(e.calc_length() for e in v.link_edges)
        if move.length > lim:
            move *= lim / move.length
        v.co += move
        blocked.add(vi)
    for u, w in zip(path, path[1:]):
        e = hb.edges.get((hb.verts[u], hb.verts[w]))
        e.smooth = False
        e.seam = True
chord_tag = hb.verts.layers.int.new("chord")
for v in hb.verts:
    v[chord_tag] = -1
for k, (path, a, b) in enumerate(path_tag_list):
    for vi in path[1:-1]:
        hb.verts[vi][chord_tag] = k
log(f"imprinted {len(cedges) - failed} cage edges ({crossed} touching another path), {failed} failed")

# Spurs: each open-border vertex with a rung (a cage edge running into the cage) gets a short feature path
# carrying the rung on into the opening, so QuadWild puts a corner (an output vertex) on every cage border
# vertex and its lines continue the user's rungs.
spurs = 0
spur_tag = hb.edges.layers.int.new("spur")
if opt["spurs"] == "1":
    border_set_ = set(border)
    for ci in sorted(border_v):
        v = cb.verts[ci]
        if abs(v.co.x) < SEAM or ci not in cmap:
            continue
        rungs = [e for e in v.link_edges if e not in border_set_ and not e.is_boundary]
        if len(rungs) != 1:
            continue
        d = v.co - rungs[0].other_vert(v).co
        bl = [e.calc_length() for e in v.link_edges if e in border_set_]
        L = float(opt["spur_len"]) * (sum(bl) / len(bl))
        tip = sculpt_bvh.find_nearest(v.co + d.normalized() * L)[0]
        if tip is None:
            continue
        goal = None
        for co, hi, dd in kd.find_n(tip, 8):
            if hi not in blocked:
                goal = hi
                break
        if goal is None:
            continue
        s_ = cmap[ci]
        path = trace(s_, goal)
        if path is None or len(path) < 2:
            continue
        for u, w in zip(path, path[1:]):
            e = hb.edges.get((hb.verts[u], hb.verts[w]))
            e[spur_tag] = 1
        for vi in path[1:]:
            blocked.add(vi)
        spurs += 1
log(f"spurs: {spurs}")

# ---------------------------------------------------------------- keep the sculpt in the open parts only
cb.faces.ensure_lookup_table()
border_set = set(border)


def on_edge_set(loc, fi, pred):
    for e in cb.faces[fi].edges:
        if pred(e) and seg_dist(loc, e.verts[0].co, e.verts[1].co)[0] < 1e-6:
            return True
    return False


def is_open(c, size):
    """Open when the cage point nearest c lies on the open border; under the cage (even where it floats a
    little off the sculpt) the nearest point is inside a cage face."""
    hit = cage_bvh.find_nearest(c)
    if hit[0] is None:
        return True
    if on_edge_set(hit[0], hit[2], lambda e: e in border_set):
        return True
    return on_edge_set(hit[0], hit[2], lambda e: e.is_boundary) and hit[3] > 0.6 * size


def under_cage(f):
    """A cage face straight above or below the triangle (along its normal, within 3 cm): it is covered, even
    where a cage piece floats off the sculpt (the knuckle patches, the thumb piece)."""
    c, n = f.calc_center_median(), f.normal
    for d in (n, -n):
        hit = cage_bvh.ray_cast(c, d, 0.03)
        if hit[0] is not None:
            return True
    return False


covered = {f for f in hb.faces if under_cage(f) or not is_open(f.calc_center_median(), 0.012)}
# A covered patch whose outline isn't the cage's open border (a crowded spot between fingers, sculpt under a
# floating piece but away from its rim) would be a hole in the region that no cage edge closes: it stays open.
border_samples = [a.lerp(b, t / 6) for c in holes_lib.chains(cb) for a, b in c.segments() for t in range(7)]
bkd = KDTree(len(border_samples))
for i, p in enumerate(border_samples):
    bkd.insert(p, i)
bkd.balance()
seen_c, reverted = set(), 0
for f0 in list(covered):
    if f0 in seen_c:
        continue
    comp, st = [], [f0]
    seen_c.add(f0)
    while st:
        g = st.pop()
        comp.append(g)
        for e in g.edges:
            for h in e.link_faces:
                if h in covered and h not in seen_c:
                    seen_c.add(h)
                    st.append(h)
    rim = [e for g in comp for e in g.edges if any(h not in covered for h in e.link_faces)]
    if not rim:
        continue
    near = sum(1 for e in rim if bkd.find((e.verts[0].co + e.verts[1].co) * 0.5)[2] < 0.004)
    if near < 0.3 * len(rim):
        covered.difference_update(comp)
        reverted += len(comp)
log(f"covered patches put back as open (outline not on the cage border): {reverted} tris")
covered = list(covered)
bmesh.ops.delete(hb, geom=covered, context="FACES")
bmesh.ops.delete(hb, geom=[v for v in hb.verts if not v.link_faces], context="VERTS")
# Drop crumbs: islands far smaller than a hole.
seen, islands = set(), []
for f in hb.faces:
    if f in seen:
        continue
    comp, st = [], [f]
    seen.add(f)
    while st:
        g = st.pop()
        comp.append(g)
        for e in g.edges:
            for h in e.link_faces:
                if h not in seen:
                    seen.add(h)
                    st.append(h)
    islands.append(comp)
areas = [sum(g.calc_area() for g in comp) for comp in islands]
crumbs = [f for comp, a in zip(islands, areas) if a < 2e-5 for f in comp]
n_islands = sum(1 for a in areas if a >= 2e-5)
bmesh.ops.delete(hb, geom=crumbs, context="FACES")
bmesh.ops.delete(hb, geom=[v for v in hb.verts if not v.link_faces], context="VERTS")
# The caps (eye opening, inside of the mouth, the nose hole) get fixed patterns, not QuadWild.
cap_ch = [c for c in holes_lib.chains(cb) if c.idx in holes_lib.cap_roles(holes_lib.chains(cb))]
in_caps = [f for f in hb.faces if any(holes_lib.inside_cap(f.calc_center_median(), c) for c in cap_ch)]
bmesh.ops.delete(hb, geom=in_caps, context="FACES")
bmesh.ops.delete(hb, geom=[v for v in hb.verts if not v.link_faces], context="VERTS")
log(f"caps masked: {len(cap_ch)} openings, {len(in_caps)} tris")
# Straighten the region's outline: each point on a traced cage edge goes onto that edge's chord between the
# two cage vertices' feet (on the sculpt), so QuadWild sees a curve that only turns at the cage's vertices
# (a zigzag along the sculpt's triangles reads as corners, and every corner is a split).
moved_n = 0
for v in hb.verts:
    k = v[chord_tag]
    if v.is_boundary and k >= 0:
        _, a, b = path_tag_list[k]
        v.co = seg_dist(v.co, a, b)[1]
        moved_n += 1
log(f"outline points straightened onto their cage edge: {moved_n}")
region_raw = hb.copy()               # the open region as sculpted, for the pattern fills
# Smooth away the sculpt's small detail (lids, lashes, lip lines) so QuadWild's sizing stays even; the
# stitch step puts every vertex back on the real sculpt.
inner = [v for v in hb.verts if not v.is_boundary]
for _ in range(int(opt["smooth"])):
    bmesh.ops.smooth_vert(hb, verts=inner, factor=0.5, use_axis_x=True, use_axis_y=True, use_axis_z=True)
for e in hb.edges:
    keep = e[spur_tag] == 1 and not e.is_boundary
    e.smooth, e.seam = not keep, keep
log(f"spur edges kept as features: {sum(1 for e in hb.edges if e.seam)}")
log(f"open region: {len(hb.faces)} tris in {n_islands} islands")
# ---------------------------------------------------------------- QuadWild, the head and the hand apart
import addon_utils

addon_utils.enable("bl_ext.user_default.qremeshify", default_set=False, persistent=False)
sc = bpy.context.scene
qp, rp = sc.quadwild_props, sc.quadpatches_props
qp.enableRemesh = True
qp.enableSmoothing = True
qp.enableSharp = True
qp.sharpAngle = 179.0                 # the open border is the only feature
qp.symmetryY, qp.symmetryZ = False, False
qp.useCache = False


def remesh(name, keep, symmetric, scale, spurs=True):
    part = hb.copy()
    if not spurs:
        for e in part.edges:
            e.seam, e.smooth = False, True
    bmesh.ops.delete(part, geom=[f for f in part.faces if not keep(f.calc_center_median())], context="FACES")
    bmesh.ops.delete(part, geom=[v for v in part.verts if not v.link_faces], context="VERTS")
    me = bpy.data.meshes.new(name + "_guide")
    part.to_mesh(me)
    part.free()
    g = bpy.data.objects.new(name + "_guide", me)
    sc.collection.objects.link(g)
    qp.symmetryX = symmetric
    rp.scaleFact = scale
    for o in bpy.context.selected_objects:
        o.select_set(False)
    g.select_set(True)
    bpy.context.view_layer.objects.active = g
    with bpy.context.temp_override(selected_objects=[g], active_object=g, object=g):
        bpy.ops.qremeshify.remesh()
    res = [o for o in bpy.data.objects if o.name.startswith(name + "_guide Remeshed")]
    if not res:
        raise SystemExit(f"[holes] QuadWild gave no mesh for {name}")
    res = res[-1]
    res.name = res.data.name = name
    res.data.transform(res.matrix_world)            # bake QuadWild's object transform into the mesh
    res.matrix_world = g.matrix_world
    g.hide_set(True)
    g.hide_render = True
    rbm = bmesh_of(res)
    L = sorted(e.calc_length() for e in rbm.edges)
    rbm.free()
    log(f'{name} matrix was baked; bounds z {min(v.co.z for v in res.data.vertices):.3f}..{max(v.co.z for v in res.data.vertices):.3f}')
    log(f"{name}: {len(res.data.polygons)} faces, edge median {L[len(L) // 2]:.4f}"
        f" (scale {scale}{', mirrored on X' if symmetric else ''})")
    return res


def bmesh_of(o):
    b = bmesh.new()
    b.from_mesh(o.data)
    return b


# Islands of the open region, and the chains around each. Islands bounded by one or two chains (finger and
# thumb tips, the gaps between thumb rings, the ear bowl) are filled by pattern in stitch_holes.py; the rest
# (the head, the back of the hand) by QuadWild, one run each.
import json

hb.faces.ensure_lookup_table()
fid = {}
for comp_i, f0 in enumerate(hb.faces):
    if f0.index in fid:
        continue
    k = len(set(fid.values()))
    st = [f0]
    fid[f0.index] = k
    while st:
        g = st.pop()
        for e in g.edges:
            for h in e.link_faces:
                if h.index not in fid:
                    fid[h.index] = k
                    st.append(h)
region_bvh = BVHTree.FromBMesh(hb)
all_ch = holes_lib.chains(cb)
roles = holes_lib.cap_roles(all_ch)
isl_chains = defaultdict(list)
for c in all_ch:
    if c.idx in roles:
        continue
    votes = Counter()
    for a, b in c.segments():
        hit = region_bvh.find_nearest((a + b) * 0.5)
        if hit[0] is not None and hit[3] < 0.01:
            votes[fid[hit[2]]] += 1
    if votes:
        isl_chains[votes.most_common(1)[0][0]].append(c.idx)
info = []
for k in sorted(set(fid.values())):
    faces = [f for f in hb.faces if fid[f.index] == k]
    crosses = any(v.co.x < -1e-4 for f in faces for v in f.verts)
    chs_k = sorted(isl_chains[k])
    kind = "quadwild" if crosses or len(chs_k) >= 3 else ("annulus" if len(chs_k) == 2 else "cap")
    if not chs_k:
        kind = "none"
    info.append({"island": k, "chains": chs_k, "kind": kind, "crosses_seam": crosses, "tris": len(faces)})
    log(f"island {k}: {len(faces)} tris, chains {chs_k}, {kind}")
for it in info:
    if it["kind"] != "quadwild":
        continue
    k = it["island"]
    head = it["crosses_seam"]
    it["fill"] = f"fill_{k}"
    remesh(f"fill_{k}", lambda c, k=k: fid[region_bvh.find_nearest(c)[2]] == k, head,
           float(opt["head_scale"] if head else opt["hand_scale"]),
           spurs=opt["head_spurs" if head else "hand_spurs"] == "1")
sc["holes_islands"] = json.dumps(info)
lay = region_raw.faces.layers.int.new("island")
region_raw.faces.ensure_lookup_table()
for f in region_raw.faces:
    f[lay] = fid[f.index]
rme = bpy.data.meshes.new("holes_region")
region_raw.to_mesh(rme)
ro = bpy.data.objects.new("holes_region", rme)
sc.collection.objects.link(ro)
ro.hide_set(True)
ro.hide_render = True
bpy.ops.wm.save_as_mainfile(filepath=out_path, compress=True, copy=True)
log("saved", out_path)
