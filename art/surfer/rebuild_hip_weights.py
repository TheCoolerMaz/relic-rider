"""Rebuild the skin weights of the pelvis and the tops of the thighs from the joints.

Usage: blender -b <in.blend> -P rebuild_hip_weights.py -- <out.blend> [F0 F1 B0 B1 MID BLUR]

Automatic weights gave the short DEF-hips bone almost nothing: the thighs reached up into the belly and the sides
of the hips (unevenly left and right), so lifting a leg dragged the belly. Here, round the pelvis:
  thigh   each leg's weight ramps in along its own bone from the hip joint: from the joint's height at the
          front (the groin crease) to 0.2 of the thigh's length below it; at the back the ramp starts lower
          (0.12 to 0.42), so the buttocks stay mostly with the hips. Left and right part over the midline.
  pelvis  what the legs leave goes to DEF-hips, with DEF-spine.01 coming in from the hip joints' height
          to the waist.
  jiggle  the JIG- weights keep their share; the rest is scaled to fill what they leave.
The new weights fade into the old above the waist and down the thighs, get a light blur, then each vertex keeps
its 4 strongest bones, normalised (the game skins 4 a vertex). Prints the worst dent over every marker pose,
before and after.
"""
import bpy, bmesh, sys, math
from mathutils import Vector, Matrix

args = sys.argv[sys.argv.index("--") + 1:]
out = args[0]
# the front ramp along the thigh (start, end), the back's, the midline's half-width (m), the blur passes
F0, F1, B0, B1, MID, BLUR = [float(a) for a in args[1:7]] if len(args) >= 7 else (-0.15, 0.3, 0.12, 0.42, 0.04, 8)
sc = bpy.context.scene
ob = bpy.data.objects["surfer"]
rig = bpy.data.objects["surfer_rig"]
me = ob.data
arm = rig.data
G = {g.name: g.index for g in ob.vertex_groups}
N = {g.index: g.name for g in ob.vertex_groups}


def smooth(e0, e1, x):
    t = min(1.0, max(0.0, (x - e0) / (e1 - e0)))
    return t * t * (3 - 2 * t)


bm = bmesh.new()
bm.from_mesh(me)
bm.verts.ensure_lookup_table()
nbr = [[e.other_vert(v).index for e in v.link_edges] for v in bm.verts]
bm.free()

hip_z = arm.bones["DEF-thigh.L"].head_local.z          # 0.80
waist_z = arm.bones["DEF-spine.01"].tail_local.z        # 0.99
thigh = {s: (arm.bones["DEF-thigh" + s].head_local, arm.bones["DEF-thigh" + s].tail_local) for s in (".L", ".R")}


def leg_param(co, s):
    h, t = thigh[s]
    ax = t - h
    return (co - h).dot(ax) / ax.length_squared


def region_mask(co):
    """1 over the pelvis, fading out above the waist and down the thighs."""
    if abs(co.x) > 0.3:
        return 0.0
    return smooth(waist_z + 0.02, waist_z - 0.08, co.z) * smooth(0.45, 0.58, co.z)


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
    worst = (0.0, "", -1)
    for m in sorted(sc.timeline_markers, key=lambda m: m.frame):
        sc.frame_set(m.frame)
        p = lap()
        for i in verts:
            if p[i] - rest[i] > worst[0]:
                worst = (p[i] - rest[i], m.name, i)
    print(f"[hips] {tag}: worst dent over the poses {worst[0] * 1000:.1f} mm ({worst[1]}, v{worst[2]})", flush=True)
    return worst


# ---------------------------------------------------------------- old weights
W = [{g.group: g.weight for g in v.groups if g.weight > 0} for v in me.vertices]
region = [i for i, v in enumerate(me.vertices) if region_mask(v.co) > 0]
print(f"[hips] {len(region)} vertices round the pelvis", flush=True)
dents("before", region)

jig = {G[n] for n in G if n.startswith("JIG-")}
gH, gS = G["DEF-hips"], G["DEF-spine.01"]
gT = {".L": G["DEF-thigh.L"], ".R": G["DEF-thigh.R"]}

for i in region:
    co = me.vertices[i].co
    m = region_mask(co)
    back = smooth(-0.01, 0.08, co.y)                       # 0 at the front of the body, 1 over the buttocks
    t0, t1 = F0 + (B0 - F0) * back, F1 + (B1 - F1) * back
    left = smooth(-MID, MID, co.x)
    legs = {".L": left * smooth(t0, t1, leg_param(co, ".L")), ".R": (1 - left) * smooth(t0, t1, leg_param(co, ".R"))}
    rest_w = 1.0 - sum(legs.values())
    spine = smooth(hip_z + 0.03, waist_z - 0.02, co.z)
    new = {gT[".L"]: legs[".L"], gT[".R"]: legs[".R"], gH: rest_w * (1 - spine), gS: rest_w * spine}
    j = {g: w for g, w in W[i].items() if g in jig}
    keep = 1.0 - min(0.8, sum(j.values()))
    new = {g: w * keep for g, w in new.items()}
    new.update(j)
    old = W[i]
    gs = set(old) | set(new)
    W[i] = {g: m * new.get(g, 0.0) + (1 - m) * old.get(g, 0.0) for g in gs}

# ---------------------------------------------------------------- a light blur, then 4 bones a vertex, normalised
rs = set(region)
for _ in range(int(BLUR)):
    nw = {}
    for i in region:
        acc = {}
        for j in nbr[i]:
            for g, w in W[j].items():
                acc[g] = acc.get(g, 0.0) + w
        n = len(nbr[i])
        t = 0.5 * region_mask(me.vertices[i].co)
        nw[i] = {g: (1 - t) * W[i].get(g, 0.0) + t * acc.get(g, 0.0) / n for g in set(W[i]) | set(acc)}
    for i, w in nw.items():
        W[i] = w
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
dents("after", region)
sc.frame_set(1)
bpy.ops.wm.save_as_mainfile(filepath=out, copy=False)
print("[hips] SAVED", out, flush=True)
