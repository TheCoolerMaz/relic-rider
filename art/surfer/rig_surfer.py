"""Rigs the surfer's finished retopo mesh, with jiggle bones that move by themselves in Blender.

    blender -b wip/surfer_with_soldier.blend -P rig_surfer.py -- <out.blend> [--mesh soldier_body.001]

What it builds (the input file is only read):
  surfer        the user's mesh, transform applied, skinned (Armature modifier, automatic weights)
  surfer_rig    deform skeleton fitted to the mesh by cross-sections (names as the soldier rig: DEF-hips,
                DEF-spine.01/.02, DEF-chest, DEF-neck, DEF-head, DEF-clavicle/upperarm/forearm/hand, three
                bones per finger and thumb, DEF-thigh/shin/foot/toe; .L = +X) plus jiggle bones:
                JIG-breast.L/.R (on the chest), JIG-butt.L/.R (on the hips), JIG-belly (on spine.01).
  jiggle_*      one hidden point per jiggle bone, parented to the jiggle bone's parent, with a Soft Body
                that pulls it back to its rest spot by a spring. The jiggle bone Damped-Tracks that point,
                so moving the body makes the soft parts lag, overshoot and settle on playback.
Controls (on the rig, Item > Properties in the N panel, or the Object properties > Custom Properties):
  jiggle            0..1, how much the jiggle bones follow their springs (0 = rigid)
Each point's spring is its Soft Body: Goal > Stiffness (goal_spring) and Damping (goal_friction).
Each jiggle bone also carries `stiffness` and `damping` custom properties for a game's own spring bones.
Soft bodies simulate on timeline playback from the start frame; bake them (Physics > Soft Body > Cache)
for renders. The action `jiggle_test` (assigned) bounces the hips twice so playback shows the jiggle.
"""
import math
import os
import sys
from collections import defaultdict

import bmesh
import bpy
from mathutils import Matrix, Vector
from mathutils.kdtree import KDTree

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
out_path = os.path.abspath(argv[0])
opt = {"mesh": "soldier_body.001"}
i = 1
while i < len(argv):
    opt[argv[i][2:]] = argv[i + 1]
    i += 2


def log(*a):
    print("[rig]", *a, flush=True)


def fmt(v):
    return "(" + ", ".join(f"{c:.3f}" for c in v) + ")"


# ---------------------------------------------------------------- the mesh, transform applied
src = bpy.data.objects[opt["mesh"]]
me = src.data.copy()
me.transform(src.matrix_world)
me.name = "surfer"
body = bpy.data.objects.new("surfer", me)
bpy.context.scene.collection.objects.link(body)
src.hide_set(True)
src.hide_render = True
bm = bmesh.new()
bm.from_mesh(me)
loose = [v for v in bm.verts if not v.link_edges]
bm.verts.ensure_lookup_table()
bm.faces.ensure_lookup_table()
V = [v.co.copy() for v in bm.verts]
H = max(p.z for p in V) - min(p.z for p in V)
log(f"mesh {len(bm.verts)} verts, {len(bm.faces)} faces, height {H:.3f} m, loose verts {len(loose)}")
old_groups = {g.index: g.name for g in body.vertex_groups}
dl = bm.verts.layers.deform.active


def section(p, n, near=None):
    """Loops where the plane (p, n) cuts the mesh: list of (centroid, points)."""
    side = [(V[k] - p).dot(n) for k in range(len(V))]
    pts = {}
    for e in bm.edges:
        a, b = e.verts
        sa, sb = side[a.index], side[b.index]
        if (sa > 0) != (sb > 0):
            t = sa / (sa - sb)
            pts[e] = V[a.index].lerp(V[b.index], t)
    parent = {e: e for e in pts}

    def find(x):
        while parent[x] is not x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x
    for f in bm.faces:
        cut = [e for e in f.edges if e in pts]
        for e in cut[1:]:
            parent[find(e)] = find(cut[0])
    groups = defaultdict(list)
    for e in pts:
        groups[find(e)].append(pts[e])
    loops = [(sum(g, Vector()) / len(g), g) for g in groups.values() if len(g) >= 3]
    if near is not None:
        loops.sort(key=lambda L: (L[0] - near).length)
    return loops


Z = Vector((0, 0, 1))
X = Vector((1, 0, 0))
zmin = min(p.z for p in V)
zmax = max(p.z for p in V)


def hsec(z):
    return section(Vector((0, 0, z)), Z)


# ---------------------------------------------------------------- legs and crotch
def leg_loop(z):
    """The left leg's loop at height z, or None while the legs are still one torso loop."""
    loops = [L for L in hsec(z) if L[0].x > 0.02 and all(p.x > -0.005 for p in L[1])]
    loops = [L for L in loops if min(p.x for p in L[1]) > 0.0 and max(p.x for p in L[1]) < 0.3]
    return max(loops, key=lambda L: len(L[1])) if loops else None


z = zmin + 0.02 * H
crotch = None
while z < zmin + 0.7 * H:
    L = leg_loop(z)
    torso_like = [L2 for L2 in hsec(z) if min(p.x for p in L2[1]) < -0.01 and max(p.x for p in L2[1]) > 0.01
                  and abs(L2[0].x) < 0.05]
    if torso_like and z > zmin + 0.3 * H:
        crotch = z
        break
    z += 0.005
assert crotch, "no crotch found"
leg_c = {}
for k in range(60):
    zz = zmin + 0.06 * H + (crotch - 0.01 - zmin - 0.06 * H) * k / 59
    L = leg_loop(zz)
    if L:
        leg_c[zz] = L[0]
zs = sorted(leg_c)
log(f"crotch at z {crotch:.3f}")


def leg_at(z):
    k = min(range(len(zs)), key=lambda j: abs(zs[j] - z))
    return leg_c[zs[k]].copy()


hip_j = leg_at(crotch - 0.01)
hip_j.z = crotch + 0.045 * H
hip_j.x *= 0.95
ankle = leg_at(zmin + 0.06 * H)
ankle.z = zmin + 0.055 * H
knee = leg_at(ankle.z + 0.49 * (hip_j.z - ankle.z))
knee.y -= 0.012   # bend backwards: the knee sits a little forward of the leg's line
foot_v = [p for p in V if p.z < zmin + 0.06 * H and p.x > 0]
toe_tip = min(foot_v, key=lambda p: p.y)
heel = max(foot_v, key=lambda p: p.y)
toe_j = Vector((toe_tip.x, heel.y + (toe_tip.y - heel.y) * 0.72, zmin + 0.022 * H))
toe_j.x = sum(p.x for p in foot_v if abs(p.y - toe_j.y) < 0.01) / max(1, sum(1 for p in foot_v if abs(p.y - toe_j.y) < 0.01))
toe_end = Vector((toe_j.x, toe_tip.y, toe_j.z))

# ---------------------------------------------------------------- torso centre line and widths
torso = {}
z = crotch + 0.01
while z < zmax - 0.01:
    loops = [L for L in hsec(z) if min(p.x for p in L[1]) < 0 < max(p.x for p in L[1])]
    if loops:
        L = max(loops, key=lambda L: len(L[1]))
        xs = [p.x for p in L[1]]
        ys = [p.y for p in L[1]]
        torso[z] = (max(xs) - min(xs), min(ys), max(ys), L[0])
    z += 0.005
tz = sorted(torso)


def torso_at(z):
    return torso[min(tz, key=lambda q: abs(q - z))]


# neck: the narrowest torso section between 75% and 92% of the height
neck_band = [q for q in tz if zmin + 0.76 * H < q < zmin + 0.92 * H]
z_neck = min(neck_band, key=lambda q: torso[q][0])
w_neck = torso[z_neck][0]
# shoulders: the highest point where the section is still twice the neck's width
z_sh = max(q for q in tz if q < z_neck and torso[q][0] > 2.6 * w_neck)
z_neck_base = z_sh + 0.25 * (z_neck - z_sh)
z_head = z_neck + 0.03 * H
waist_band = [q for q in tz if crotch + 0.08 * H < q < z_sh - 0.12 * H]
z_waist = min(waist_band, key=lambda q: torso[q][0])
log(f"heights: crotch {crotch:.3f}, waist {z_waist:.3f}, shoulders {z_sh:.3f}, neck {z_neck:.3f}, top {zmax:.3f}")


def spine_pt(z, back=0.62):
    w, ymin, ymax, c = torso_at(z)
    return Vector((0.0, ymin + (ymax - ymin) * back, z))


pelvis = spine_pt(hip_j.z, 0.55)
spine1 = spine_pt(hip_j.z + 0.35 * (z_waist - hip_j.z) + 0.02, 0.6)
spine2 = spine_pt(z_waist + 0.01, 0.62)
chest = spine_pt(z_waist + 0.42 * (z_sh - z_waist), 0.6)
neck = spine_pt(z_neck_base, 0.6)
head = spine_pt(z_head, 0.55)
head_top = Vector((0.0, head.y, zmax))

# ---------------------------------------------------------------- arms
hand_names = [n for n in old_groups.values() if n.endswith(".L") and any(
    k in n for k in ("hand", "index", "middle", "ring", "pinky"))]
hand_idx = {k for k, n in old_groups.items() if n in hand_names}
hand_v = [v for v in bm.verts if v.co.x > 0 and any(g in hand_idx and w > 0.01 for g, w in v[dl].items())]
assert hand_v, "the hand's old weights are gone"
# armpit: highest z where the arm is still its own loop at a horizontal cut
arm_loops = {}
z = z_waist
while z < z_sh:
    loops = [L for L in hsec(z) if L[0].x > 0.12 and min(p.x for p in L[1]) > 0.05]
    if loops:
        arm_loops[z] = max(loops, key=lambda L: L[0].x)[0]
    z += 0.004
z_ap = max(arm_loops)
c_ap = arm_loops[z_ap]
hand_c = sum((v.co for v in hand_v), Vector()) / len(hand_v)
d0 = (hand_c - c_ap).normalized()
# wrist: where the hand's weights start along the arm
t_wr = min((v.co - c_ap).dot(d0) for v in hand_v)
wrist_p = c_ap + d0 * t_wr
L = section(wrist_p, d0, near=wrist_p)[0]
wrist = L[0]
# shoulder joint: back from the armpit loop up the arm's line, inside the deltoid
d_arm = (wrist - c_ap).normalized()
shoulder = c_ap - d_arm * 0.035
shoulder.z += 0.03
L = section(shoulder, d_arm, near=shoulder)
shoulder = L[0][0] if L and (L[0][0] - shoulder).length < 0.06 else shoulder
elbow_p = wrist.lerp(shoulder, 0.47)
L = section(elbow_p, (wrist - shoulder).normalized(), near=elbow_p)
elbow = L[0][0]
elbow.y += 0.012  # bends forwards: the elbow sits a little back
clav_head = Vector((0.02, torso_at(z_sh)[1] + 0.35 * (torso_at(z_sh)[2] - torso_at(z_sh)[1]), z_sh - 0.025))

# fingers: the joint between two of the old finger groups is the middle of the verts they share
gidx = {n: k for k, n in old_groups.items()}


def joint(a, b):
    ga, gb = gidx[a], gidx[b]
    pts = [v.co for v in bm.verts if v[dl].get(ga, 0) > 0.15 and v[dl].get(gb, 0) > 0.15]
    if len(pts) < 3:
        pa = [v.co for v in bm.verts if v[dl].get(ga, 0) > 0.5]
        pb = [v.co for v in bm.verts if v[dl].get(gb, 0) > 0.5]
        ca = sum(pa, Vector()) / len(pa)
        cb = sum(pb, Vector()) / len(pb)
        return ca.lerp(cb, 0.5)
    return sum(pts, Vector()) / len(pts)


fingers = {}
for n in ("index", "middle", "ring", "pinky"):
    j1 = joint(f"DEF-{n}.01.L", f"DEF-{n}.02.L")
    j2 = joint(f"DEF-{n}.02.L", f"DEF-{n}.03.L")
    j0 = joint("DEF-hand.L", f"DEF-{n}.01.L")
    p3 = [v.co for v in bm.verts if v[dl].get(gidx[f"DEF-{n}.03.L"], 0) > 0.5]
    tip = max(p3, key=lambda p: (p - j2).dot((j2 - j1).normalized()))
    j3 = j2 + (tip - j2) * 0.85
    fingers[n] = [j0, j1, j2, j3]
# thumb: the hand-side verts beyond the wrist with no old weights
fing_idx = {gidx[n] for n in hand_names}
side = [v for v in bm.verts if v.co.x > 0 and (v.co - wrist).dot(d_arm) > 0.0 and (v.co - wrist).length < 0.2
        and not any(g in fing_idx and w > 0.01 for g, w in v[dl].items())]
# keep the biggest connected cluster
sset = set(side)
best = []
seen = set()
for v in side:
    if v in seen:
        continue
    comp, st = [v], [v]
    seen.add(v)
    while st:
        u = st.pop()
        for e in u.link_edges:
            w = e.other_vert(u)
            if w in sset and w not in seen:
                seen.add(w)
                comp.append(w)
                st.append(w)
    if len(comp) > len(best):
        best = comp
thumb_v = [v.co for v in best]
log(f"thumb: {len(thumb_v)} unweighted verts by the hand")
t_tip = max(thumb_v, key=lambda p: (p - wrist).length)
t_base = min(thumb_v, key=lambda p: (p - t_tip).dot((t_tip - wrist).normalized()) * -1)
t_dir = (t_tip - wrist).normalized()
thumb_pts = sorted(thumb_v, key=lambda p: (p - wrist).dot(t_dir))
t0 = wrist.lerp(fingers["index"][0], 0.35)


def thumb_centre(frac):
    a = (thumb_pts[0] - wrist).dot(t_dir)
    b = (t_tip - wrist).dot(t_dir)
    tq = a + (b - a) * frac
    near = [p for p in thumb_pts if abs((p - wrist).dot(t_dir) - tq) < 0.006]
    return sum(near, Vector()) / len(near) if near else wrist + t_dir * tq


thumb = [t0, thumb_centre(0.40), thumb_centre(0.66), thumb_centre(0.86)]

# ---------------------------------------------------------------- jiggle spots
def front_apex(zlo, zhi, xlo, xhi):
    c = [p for p in V if zlo < p.z < zhi and xlo < p.x < xhi]
    return min(c, key=lambda p: p.y)


def back_apex(zlo, zhi, xlo, xhi):
    c = [p for p in V if zlo < p.z < zhi and xlo < p.x < xhi]
    return max(c, key=lambda p: p.y)


breast = front_apex(z_waist + 0.3 * (z_sh - z_waist), z_sh - 0.05, 0.03, 0.16)
butt = back_apex(crotch - 0.03, z_waist, 0.02, 0.2)
belly = front_apex(crotch + 0.06, z_waist - 0.03, -0.01, 0.01)
log(f"jiggle apexes: breast {fmt(breast)}, butt {fmt(butt)}, belly {fmt(belly)}")

# ---------------------------------------------------------------- the armature
arm_d = bpy.data.armatures.new("surfer_rig")
rig = bpy.data.objects.new("surfer_rig", arm_d)
bpy.context.scene.collection.objects.link(rig)
arm_d.display_type = "STICK"
rig.show_in_front = True
bpy.context.view_layer.objects.active = rig
for o in bpy.context.selected_objects:
    o.select_set(False)
rig.select_set(True)
bpy.ops.object.mode_set(mode="EDIT")
eb = arm_d.edit_bones


def bone(name, h, t, parent=None, connect=False, deform=True, roll_up=None):
    b = eb.new(name)
    b.head, b.tail = h, t
    if parent:
        b.parent = eb[parent]
        b.use_connect = connect and (eb[parent].tail - h).length < 1e-6
    b.use_deform = deform
    if roll_up is not None:
        b.align_roll(roll_up)
    return b


def mirror_x(p):
    return Vector((-p.x, p.y, p.z))


bone("root", Vector((0, 0, 0)), Vector((0, 0.25, 0)), deform=False)
bone("DEF-hips", spine1, pelvis, "root", roll_up=Vector((0, -1, 0)))
bone("DEF-spine.01", spine1, spine2, "DEF-hips", roll_up=Vector((0, -1, 0)))
bone("DEF-spine.02", spine2, chest, "DEF-spine.01", True, roll_up=Vector((0, -1, 0)))
bone("DEF-chest", chest, neck, "DEF-spine.02", True, roll_up=Vector((0, -1, 0)))
bone("DEF-neck", neck, head, "DEF-chest", True, roll_up=Vector((0, -1, 0)))
bone("DEF-head", head, head_top, "DEF-neck", True, roll_up=Vector((0, -1, 0)))
fwd = Vector((0, -1, 0))
for s, f in ((".L", lambda p: p), (".R", mirror_x)):
    bone("DEF-clavicle" + s, f(clav_head), f(shoulder), "DEF-chest", roll_up=Z)
    bone("DEF-upperarm" + s, f(shoulder), f(elbow), "DEF-clavicle" + s, True, roll_up=fwd)
    bone("DEF-forearm" + s, f(elbow), f(wrist), "DEF-upperarm" + s, True, roll_up=fwd)
    mid = fingers["middle"][0]
    palm_n = (fingers["index"][0] - fingers["pinky"][0]).cross(mid - wrist).normalized()
    bone("DEF-hand" + s, f(wrist), f(mid), "DEF-forearm" + s, True, roll_up=mirror_x(palm_n) if s == ".R" else palm_n)
    for n, J in list(fingers.items()) + [("thumb", thumb)]:
        for k in range(3):
            up = palm_n
            bone(f"DEF-{n}.0{k + 1}{s}", f(J[k]), f(J[k + 1]), "DEF-hand" + s if k == 0 else f"DEF-{n}.0{k}{s}",
                 k > 0, roll_up=mirror_x(up) if s == ".R" else up)
        eb[f"DEF-{n}.01{s}"].parent = eb["DEF-hand" + s]
    bone("DEF-thigh" + s, f(hip_j), f(knee), "DEF-hips", roll_up=fwd)
    bone("DEF-shin" + s, f(knee), f(ankle), "DEF-thigh" + s, True, roll_up=fwd)
    bone("DEF-foot" + s, f(ankle), f(toe_j), "DEF-shin" + s, True, roll_up=Z)
    bone("DEF-toe" + s, f(toe_j), f(toe_end), "DEF-foot" + s, True, roll_up=Z)

# jiggle bones: root inside the body behind the mass, tail at the apex
JIG = {}
for s, f in ((".L", lambda p: p), (".R", mirror_x)):
    b_root = Vector((breast.x * 0.85, chest.y - 0.01, breast.z + 0.012))
    JIG["JIG-breast" + s] = (f(b_root), f(breast), "DEF-chest", 0.090, 0.55, 0.35)
    u_root = Vector((butt.x * 0.85, pelvis.y, butt.z + 0.03))
    JIG["JIG-butt" + s] = (f(u_root), f(butt), "DEF-hips", 0.105, 0.65, 0.4)
JIG["JIG-belly"] = (Vector((0, spine1.y - 0.02, belly.z + 0.02)), belly, "DEF-spine.01", 0.085, 0.8, 0.5)
for n, (h, t, par, *_r) in JIG.items():
    bone(n, h, t, par, roll_up=Z)
bpy.ops.object.mode_set(mode="OBJECT")
log(f"armature: {len(arm_d.bones)} bones")
for n, (h, t, par, rad, stiff, damp) in JIG.items():
    pb = rig.pose.bones[n]
    pb["stiffness"] = stiff
    pb["damping"] = damp

# ---------------------------------------------------------------- skinning: automatic weights, then the jiggle masses
for g in list(body.vertex_groups):
    body.vertex_groups.remove(g)
for o in bpy.context.selected_objects:
    o.select_set(False)
body.select_set(True)
rig.select_set(True)
bpy.context.view_layer.objects.active = rig
# jiggle bones take no part in the heat weights: their masses are painted from distance below
for n in JIG:
    arm_d.bones[n].use_deform = False
bpy.ops.object.parent_set(type="ARMATURE_AUTO")
for n in JIG:
    arm_d.bones[n].use_deform = True
weighted = sum(1 for v in me.vertices if any(g.weight > 1e-3 for g in v.groups))
log(f"automatic weights: {weighted} / {len(me.vertices)} verts weighted")
if weighted < 0.98 * len(me.vertices):
    log("heat weights left verts empty: filling them from the nearest weighted verts")
    kd = KDTree(len(me.vertices))
    for v in me.vertices:
        if any(g.weight > 1e-3 for g in v.groups):
            kd.insert(v.co, v.index)
    kd.balance()
    for v in me.vertices:
        if not any(g.weight > 1e-3 for g in v.groups):
            _, j, _ = kd.find(v.co)
            for g in me.vertices[j].groups:
                body.vertex_groups[g.group].add([v.index], g.weight, "REPLACE")


def smooth01(x):
    x = max(0.0, min(1.0, x))
    return x * x * (3 - 2 * x)


for n, (h, t, par, rad, stiff, damp) in JIG.items():
    g = body.vertex_groups.new(name=n)
    axis = (t - h).normalized()
    for v in me.vertices:
        p = v.co
        d = (p - t).length
        w = 1.0 - smooth01(d / rad)
        # only the side the mass faces: nothing behind the bone's root
        w *= smooth01(((p - h).dot(axis)) / ((t - h).length * 0.6))
        if n.endswith(".L") and p.x < 0.0 or n.endswith(".R") and p.x > 0.0:
            w *= smooth01(abs(p.x) / 0.02) if abs(p.x) < 0.02 else 0.0
        w *= 0.9
        if w < 0.01:
            continue
        # the jiggle takes its share from what is there
        for gg in v.groups:
            gg.weight *= (1.0 - w)
        g.add([v.index], w, "REPLACE")
# normalise
for v in me.vertices:
    s = sum(g.weight for g in v.groups)
    if s > 1e-6:
        for g in v.groups:
            g.weight /= s
mod = next(m for m in body.modifiers if m.type == "ARMATURE")
mod.use_deform_preserve_volume = False

# ---------------------------------------------------------------- springs: one soft-body point per jiggle bone
rig["jiggle"] = 1.0
rig.id_properties_ui("jiggle").update(min=0.0, max=1.0, description="How much the jiggle bones follow their springs")
coll = bpy.data.collections.new("jiggle_springs")
bpy.context.scene.collection.children.link(coll)
for n, (h, t, par, rad, stiff, damp) in JIG.items():
    pm = bpy.data.meshes.new("jiggle_" + n[4:])
    pm.from_pydata([t.copy()], [], [])
    po = bpy.data.objects.new("jiggle_" + n[4:], pm)
    coll.objects.link(po)
    po.parent = rig
    po.parent_type = "BONE"
    po.parent_bone = par
    pbone = rig.data.bones[par]
    po.matrix_parent_inverse = (rig.matrix_world @ pbone.matrix_local @ Matrix.Translation((0, pbone.length, 0))).inverted()
    vg = po.vertex_groups.new(name="tip")
    vg.add([0], 1.0, "REPLACE")  # goal 1.0 would pin it: goal_max below sets how hard the spring pulls
    sb = po.modifiers.new("Softbody", "SOFT_BODY").settings
    goal = min(0.95, 0.82 * stiff / 0.65)
    sb.use_goal = True
    sb.vertex_group_goal = "tip"
    sb.goal_default = goal
    sb.goal_min = 0.0
    sb.goal_max = goal
    sb.goal_spring = 0.7
    sb.goal_friction = 20 * damp / 0.4
    sb.mass = 1.0
    sb.use_edges = False
    sb.effector_weights.gravity = 0.0
    sb.speed = 1.0
    po.hide_render = True
    po.display_type = "WIRE"
    pb = rig.pose.bones[n]
    c = pb.constraints.new("DAMPED_TRACK")
    c.target = po
    c.subtarget = "tip"
    c.track_axis = "TRACK_Y"
    fc = c.driver_add("influence")
    fc.driver.type = "AVERAGE"
    var = fc.driver.variables.new()
    var.name = "jiggle"
    var.targets[0].id = rig
    var.targets[0].data_path = '["jiggle"]'
    while len(fc.keyframe_points):
        fc.keyframe_points.remove(fc.keyframe_points[0])
    for m in list(fc.modifiers):
        fc.modifiers.remove(m)
log(f"jiggle springs: {', '.join(JIG)}")

# ---------------------------------------------------------------- checks: every vert weighted, a bend test
empty = sum(1 for v in me.vertices if not any(g.weight > 1e-3 for g in v.groups))
log(f"verts with no weight: {empty}")
bpy.context.view_layer.update()
dg = bpy.context.evaluated_depsgraph_get()
rest = [v.co.copy() for v in body.evaluated_get(dg).data.vertices]
moved = max((a - v.co).length for a, v in zip(rest, me.vertices))
log(f"rest pose moves the mesh by at most {moved * 1000:.2f} mm")
# a bounce to see the jiggle on playback: action `jiggle_test` (the hips go up and down twice); clear it or
# assign another action for real animation
sc = bpy.context.scene
sc.frame_start, sc.frame_end = 1, 96
rig.animation_data_create()
act = bpy.data.actions.new("jiggle_test")
act.use_fake_user = True
rig.animation_data.action = act
hips = rig.pose.bones["DEF-hips"]
for f, up in ((1, 0), (7, 0.06), (13, -0.015), (17, 0), (49, 0), (55, 0.06), (61, -0.015), (65, 0)):
    hips.location = (0, -up, 0)   # the hips bone points down: -Y is up
    hips.keyframe_insert("location", frame=f)
hips.location = (0, 0, 0)
for po in coll.objects:
    pc = po.modifiers["Softbody"].point_cache
    pc.frame_start, pc.frame_end = sc.frame_start, sc.frame_end
sc.frame_set(1)
bpy.ops.wm.save_as_mainfile(filepath=out_path, copy=True)
log(f"saved {out_path}")
