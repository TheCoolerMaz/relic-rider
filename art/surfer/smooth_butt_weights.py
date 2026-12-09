"""Smooth the skin weights over the buttocks so bending a leg doesn't crease them.

Usage: blender -b <in.blend> -P smooth_butt_weights.py -- <out.blend> [iterations] [rings]

The jiggle bones' weights (JIG-butt.L/R, parented to the hips) were carved out of the thigh's as a patch with a
fairly sharp edge; with the hip bent, the patch stays with the hips while the skin round it follows the thigh, and
its edge dents in. This blurs every weight over the buttocks and a few rings past them (Laplacian, faded out at
the region's edge so nothing outside changes), then keeps each vertex's 4 strongest bones and normalises (the
game skins 4 bones a vertex). Measures the worst dent over all key_poses markers before and after.
"""
import bpy, bmesh, sys
from mathutils import Vector

args = sys.argv[sys.argv.index("--") + 1:]
out = args[0]
iters = int(args[1]) if len(args) > 1 else 20
sc = bpy.context.scene
ob = bpy.data.objects["surfer"]
rig = bpy.data.objects["surfer_rig"]
me = ob.data
names = {g.index: g.name for g in ob.vertex_groups}
byname = {g.name: g.index for g in ob.vertex_groups}

bm = bmesh.new()
bm.from_mesh(me)
bm.verts.ensure_lookup_table()
nbr = [[e.other_vert(v).index for e in v.link_edges] for v in bm.verts]
bm.free()


def weights():
    return [{g.group: g.weight for g in v.groups if g.weight > 0} for v in me.vertices]


def dent_report(tag, verts):
    """Worst inward bulge change (vs rest) of `verts` over every marker pose, in mm."""
    def lap(rest):
        dg = bpy.context.evaluated_depsgraph_get()
        m = ob.evaluated_get(dg).to_mesh()
        b = bmesh.new()
        b.from_mesh(m)
        b.verts.ensure_lookup_table()
        b.normal_update()
        r = {}
        for i in verts:
            v = b.verts[i]
            avg = sum((e.other_vert(v).co for e in v.link_edges), Vector()) / max(1, len(v.link_edges))
            r[i] = (avg - v.co).dot(v.normal)
        b.free()
        ob.evaluated_get(dg).to_mesh_clear()
        return r
    rig.data.pose_position = "REST"
    sc.frame_set(1)
    rest = lap(True)
    rig.data.pose_position = "POSE"
    worst = (0.0, None, None)
    for m in sorted(sc.timeline_markers, key=lambda m: m.frame):
        sc.frame_set(m.frame)
        p = lap(False)
        for i in verts:
            d = p[i] - rest[i]
            if d > worst[0]:
                worst = (d, m.name, i)
    print(f"[butt] {tag}: worst dent {worst[0] * 1000:.1f} mm ({worst[1]}, v{worst[2]})", flush=True)
    return worst[0]


# ---------------------------------------------------------------- the region: the buttocks' patches and 4 rings round them
W = weights()
jig = {byname[n] for n in ("JIG-butt.L", "JIG-butt.R") if n in byname}
core = {i for i, w in enumerate(W) if any(g in w for g in jig)}
ring, front = set(core), set(core)
mask = {i: 1.0 for i in core}
RINGS = int(args[2]) if len(args) > 2 else 4
for k in range(1, RINGS + 1):
    front = {j for i in front for j in nbr[i]} - ring
    ring |= front
    for j in front:
        mask[j] = 1.0 - k / (RINGS + 1)
region = sorted(ring)
print(f"[butt] region: {len(core)} vertices in the jiggle patches, {len(region)} with the rings", flush=True)

before = dent_report("before", region)

# ---------------------------------------------------------------- blur
for _ in range(iters):
    new = {}
    for i in region:
        acc = {}
        for j in nbr[i]:
            for g, w in W[j].items():
                acc[g] = acc.get(g, 0.0) + w
        n = len(nbr[i])
        t = 0.5 * mask[i]
        gs = set(W[i]) | set(acc)
        new[i] = {g: (1 - t) * W[i].get(g, 0.0) + t * acc.get(g, 0.0) / n for g in gs}
    for i, w in new.items():
        W[i] = w

# ---------------------------------------------------------------- 4 bones a vertex, normalised, written back
for i in region:
    top = sorted(((w, g) for g, w in W[i].items() if w > 1e-4), reverse=True)[:4]
    s = sum(w for w, _ in top) or 1.0
    keep = {g: w / s for w, g in top}
    v = me.vertices[i]
    for g in [x.group for x in v.groups]:
        if g not in keep:
            ob.vertex_groups[g].remove([i])
    for g, w in keep.items():
        ob.vertex_groups[g].add([i], w, "REPLACE")
me.update()

after = dent_report("after", region)
sc.frame_set(1)
bpy.ops.wm.save_as_mainfile(filepath=out, copy=False)
print("[butt] SAVED", out, flush=True)
