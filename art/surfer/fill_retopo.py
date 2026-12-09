"""Fills the user's retopo loops into a whole quad mesh, following their loops.

    blender -b art/surfer/surfer_ai.blend -P art/surfer/fill_retopo.py -- <out.blend>
        [--cage RetopoFlow] [--scale 1.0] [--decimate 0.5] [--remesh 1] [--features all|outline]

(Not --factory-startup: it needs the user's QRemeshify extension.)

The loops are drawn as a half cage (`RetopoFlow`, Mirror on X) of quad strips floating on the sculpt
(`surfer_ai`). The gaps between strips are one connected region, not separate holes, so plain hole
fills don't apply. Instead:
  1. imprint: every cage edge is traced onto a copy of the sculpt as a path of its edges (shortest path,
     kept near the straight chord, never crossing another path) and marked sharp;
  2. QuadWild (QRemeshify) remeshes that copy with X symmetry into pure quads whose edges run along
     every marked path, so the user's loops and rungs come back as edge lines and the gaps fill with
     quads flowing from them;
  3. snap: the output vertex nearest each cage vertex goes exactly onto the cage vertex.
Writes `surfer_retopo` (half mesh, Mirror modifier) to <out.blend>, next to the untouched cage and
sculpt, and prints quad/triangle/n-gon counts, poles and how many cage vertices were matched.
"""
import heapq
import math
import sys
import time

import bmesh
import bpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from mathutils.kdtree import KDTree

argv = sys.argv[sys.argv.index("--") + 1:]
out_path = argv[0]
opt = {"cage": "RetopoFlow", "scale": "1.0", "decimate": "0.5", "remesh": "1", "features": "all"}
for i in range(1, len(argv) - 1, 2):
    opt[argv[i][2:]] = argv[i + 1]
t0 = time.time()
if bpy.context.object and bpy.context.object.mode != "OBJECT":     # the file may be saved mid-edit
    bpy.ops.object.mode_set(mode="OBJECT")


def log(*a):
    print("[fill]", f"{time.time() - t0:6.1f}s", *a, flush=True)


# ---------------------------------------------------------------- the cage, mirrored and merged
cage_o = bpy.data.objects[opt["cage"]]
body = bpy.data.objects["surfer_ai"]
saved = [(m, m.show_viewport) for m in cage_o.modifiers]
for m in cage_o.modifiers:
    m.show_viewport = m.type == "MIRROR"
dg = bpy.context.evaluated_depsgraph_get()
cb = bmesh.new()
cb.from_mesh(cage_o.evaluated_get(dg).to_mesh())
cb.transform(cage_o.matrix_world)
bmesh.ops.remove_doubles(cb, verts=cb.verts, dist=1e-5)
for m, s in saved:
    m.show_viewport = s
cverts = [v.co.copy() for v in cb.verts]
# --features outline: only the strips' outlines guide QuadWild (the user's loops); the rungs inside a strip
# are left free, so lines can end with poles instead of every rung running on across the gaps.
cedges = [(e.verts[0].index, e.verts[1].index) for e in cb.edges
          if opt["features"] == "all" or e.is_boundary]
keep_v = [c.x >= -1e-5 for c in cverts]                       # QuadWild keeps +X; centre included
cedges = [(a, b) for a, b in cedges if keep_v[a] and keep_v[b]]
log(f"cage: {len(cverts)} verts, {len(cedges)} edges on +X")

# ---------------------------------------------------------------- the sculpt copy to imprint on
hb = bmesh.new()
hb.from_mesh(body.data)
hb.transform(body.matrix_world)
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
log(f"sculpt copy: {len(hb.verts)} verts, {len(hb.faces)} tris")

bvh = BVHTree.FromBMesh(hb)
kd = KDTree(len(hb.verts))
for v in hb.verts:
    kd.insert(v.co, v.index)
kd.balance()

# Map each cage vertex to its own sculpt vertex, moved onto the cage vertex's foot on the surface.
claimed = {}            # sculpt vert index -> cage vert index
cmap = {}               # cage vert index -> sculpt vert index
used = {i for e in cedges for i in e}
for ci in sorted(used, key=lambda i: cverts[i].z):
    foot = bvh.find_nearest(cverts[ci])[0] or cverts[ci]
    for co, hi, d in kd.find_n(foot, 12):
        if hi not in claimed:
            claimed[hi] = ci
            cmap[ci] = hi
            hb.verts[hi].co = foot
            break
log(f"mapped {len(cmap)}/{len(used)} cage verts")

# ---------------------------------------------------------------- trace every cage edge
blocked = set(claimed)        # path interiors may not touch other cage verts or earlier paths


def seg_dist(p, a, b):
    ab = b - a
    t = max(0.0, min(1.0, (p - a).dot(ab) / max(ab.length_squared, 1e-12)))
    return (a + ab * t - p).length, a + ab * t


def trace(s, g, allow_blocked=False):
    a, b = hb.verts[s].co.copy(), hb.verts[g].co.copy()
    limit = 4.0 * (a - b).length + 0.01
    dist = {s: 0.0}
    prev = {}
    pq = [(0.0, s)]
    n = 0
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
            if wi != g and wi in blocked:
                if not allow_blocked:
                    continue
                pen = 0.05
            else:
                pen = 0.0
            mid = (vu.co + w.co) * 0.5
            c = e.calc_length() + 2.0 * seg_dist(mid, a, b)[0] + pen
            nd = d + c
            if nd < dist.get(wi, 1e9):
                dist[wi] = nd
                prev[wi] = u
                heapq.heappush(pq, (nd, wi))
    if g not in prev and s != g:
        return None
    path = [g]
    while path[-1] != s:
        path.append(prev[path[-1]])
    return path[::-1]


failed = 0
crossed = 0
order = sorted(cedges, key=lambda e: (cverts[e[0]] - cverts[e[1]]).length)
for ca, cb_ in order:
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
    for vi in path[1:-1]:
        v = hb.verts[vi]
        target = seg_dist(v.co, a, b)[1]         # straighten toward the chord, never past 40% of the
        move = target - v.co                     # shortest neighbouring edge (that flips triangles)
        lim = 0.4 * min(e.calc_length() for e in v.link_edges)
        if move.length > lim:
            move *= lim / move.length
        v.co += move
        blocked.add(vi)
    for u, w in zip(path, path[1:]):
        e = hb.edges.get((hb.verts[u], hb.verts[w]))
        e.smooth = False
        e.seam = True
log(f"traced {len(order) - failed} edges ({crossed} needed to touch another path), {failed} failed")
hb.normal_update()
flipped = sum(1 for f in hb.faces if f.normal.dot(bvh.find_nearest(f.calc_center_median())[1] or f.normal) < 0)
log(f"faces flipped by straightening: {flipped}")

guide_me = bpy.data.meshes.new("retopo_guide")
hb.to_mesh(guide_me)
guide = bpy.data.objects.new("retopo_guide", guide_me)
bpy.context.scene.collection.objects.link(guide)

# ---------------------------------------------------------------- QuadWild
import addon_utils                                      # installed but may be off: enable for this run only
addon_utils.enable("bl_ext.user_default.qremeshify", default_set=False, persistent=False)
sc = bpy.context.scene
qp, rp = sc.quadwild_props, sc.quadpatches_props
qp.enableRemesh = opt["remesh"] == "1"
qp.enableSmoothing = True
qp.enableSharp = True
qp.sharpAngle = 179.0            # only the traced paths (and the symmetry cut) are features
qp.symmetryX, qp.symmetryY, qp.symmetryZ = True, False, False
qp.useCache = False
rp.scaleFact = float(opt["scale"])
for o in bpy.context.selected_objects:
    o.select_set(False)
guide.select_set(True)
bpy.context.view_layer.objects.active = guide
log("QuadWild...")
with bpy.context.temp_override(selected_objects=[guide], active_object=guide, object=guide):
    r = bpy.ops.qremeshify.remesh()
res = [o for o in bpy.data.objects if o.name.startswith("retopo_guide Remeshed")]
if not res:
    raise SystemExit("[fill] QuadWild gave no mesh")
res = res[-1]
log(f"QuadWild {r}: {len(res.data.polygons)} faces (half)")

# ---------------------------------------------------------------- snap onto the cage vertices
rb = bmesh.new()
rb.from_mesh(res.data)
rkd = KDTree(len(rb.verts))
for v in rb.verts:
    rkd.insert(v.co, v.index)
rkd.balance()
rb.verts.ensure_lookup_table()
hit = far = 0
taken = set()
for ci in sorted(used):
    c = cverts[ci]
    if c.x < -1e-5:
        continue
    for co, ri, d in rkd.find_n(c, 4):
        if ri in taken:
            continue
        if d < 0.004:
            rb.verts[ri].co = c if c.x > 1e-5 else Vector((0.0, c.y, c.z))
            taken.add(ri)
            hit += 1
        else:
            far += 1
        break
from collections import Counter
sides = Counter(len(f.verts) for f in rb.faces)
poles = Counter(len(v.link_edges) for v in rb.verts if not v.is_boundary and len(v.link_edges) != 4)
rb.to_mesh(res.data)
rb.free()
log(f"snapped {hit} cage verts exactly, {far} had no output vertex within 4 mm")
log(f"faces by sides (half): {dict(sides)}; interior poles by valence: {dict(poles)}")

res.name = res.data.name = "surfer_retopo"
guide.hide_set(True)
guide.hide_render = True
bpy.ops.wm.save_as_mainfile(filepath=out_path, compress=True, copy=True)
log("saved", out_path)
