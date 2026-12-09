"""Let the pelvis hold the crotch, so a leg swung out doesn't pinch it.

Usage: blender -b <in.blend> -P crotch_weights.py -- <out.blend> [share] [width]

At the crotch the two thighs had it 50/50 and the hips nothing; with one leg lifted and turned out (the stance's
front leg) the middle was pulled between them and creased up the inner thigh. Here a share of the thigh weights
(default 0.6) moves to DEF-hips at the midline, fading out over `width` (default 0.07 m) to either side and
from the crotch up into the belly and down the inner thighs; then a light blur, 4 bones a vertex, normalised.
Measures the worst dent over every marker pose, before and after.
"""
import bpy, bmesh, sys
from mathutils import Vector

args = sys.argv[sys.argv.index("--") + 1:]
out = args[0]
SHARE = float(args[1]) if len(args) > 1 else 0.6
WIDTH = float(args[2]) if len(args) > 2 else 0.07
sc = bpy.context.scene
ob = bpy.data.objects["surfer"]
rig = bpy.data.objects["surfer_rig"]
me = ob.data
G = {g.name: g.index for g in ob.vertex_groups}


def smooth(e0, e1, x):
    t = min(1.0, max(0.0, (x - e0) / (e1 - e0)))
    return t * t * (3 - 2 * t)


crotch_z = min(v.co.z for v in me.vertices if abs(v.co.x) < 0.01 and 0.5 < v.co.z < 0.9)


def share(co):
    across = 1.0 - smooth(0.6 * WIDTH * 0.25, WIDTH, abs(co.x))
    up = smooth(crotch_z - 0.08, crotch_z + 0.0, co.z) * (1.0 - smooth(crotch_z + 0.14, crotch_z + 0.24, co.z))
    return SHARE * across * up


bm = bmesh.new()
bm.from_mesh(me)
bm.verts.ensure_lookup_table()
nbr = [[e.other_vert(v).index for e in v.link_edges] for v in bm.verts]
bm.free()


def dents(tag, verts):
    def lap():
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
    rest = lap()
    rig.data.pose_position = "POSE"
    worst, per = (0.0, "", -1), {}
    for m in sorted(sc.timeline_markers, key=lambda m: m.frame):
        sc.frame_set(m.frame)
        p = lap()
        d = max(p[i] - rest[i] for i in verts)
        per[m.name] = max(per.get(m.name, 0.0), d)
        for i in verts:
            if p[i] - rest[i] > worst[0]:
                worst = (p[i] - rest[i], m.name, i)
    print(f"[crotch] {tag}: worst dent {worst[0] * 1000:.1f} mm ({worst[1]}, v{worst[2]}); by pose: " +
          ", ".join(f"{k} {v * 1000:.1f}" for k, v in per.items()), flush=True)


W = [{g.group: g.weight for g in v.groups if g.weight > 0} for v in me.vertices]
region = [i for i, v in enumerate(me.vertices) if share(v.co) > 0]
ring = set(region)
for _ in range(3):
    ring |= {j for i in ring for j in nbr[i]}
ring = sorted(ring)
print(f"[crotch] crotch at z {crotch_z:.3f}; {len(region)} vertices take a share, {len(ring)} with the blur", flush=True)
dents("before", ring)

gH = G["DEF-hips"]
legs = [G["DEF-thigh.L"], G["DEF-thigh.R"]]
for i in region:
    s = share(me.vertices[i].co)
    moved = 0.0
    for g in legs:
        if g in W[i]:
            d = W[i][g] * s
            W[i][g] -= d
            moved += d
    W[i][gH] = W[i].get(gH, 0.0) + moved

for _ in range(3):
    nw = {}
    for i in ring:
        acc = {}
        for j in nbr[i]:
            for g, w in W[j].items():
                acc[g] = acc.get(g, 0.0) + w
        n = len(nbr[i])
        nw[i] = {g: 0.6 * W[i].get(g, 0.0) + 0.4 * acc.get(g, 0.0) / n for g in set(W[i]) | set(acc)}
    for i, w in nw.items():
        W[i] = w
for i in ring:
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
dents("after", ring)
sc.frame_set(1)
bpy.ops.wm.save_as_mainfile(filepath=out, copy=False)
print("[crotch] SAVED", out, flush=True)
