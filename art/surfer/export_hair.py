"""Exports her hair from the master for the game: assets/models/surfer.hair (+ the card atlas, surfer_hair.png).

    blender -b surfer_master.blend -P export_hair.py -- [../../assets/models/surfer.hair]

The master's rig is the game rig (same rest bones as surfer_rigged.blend, checked below), so the hair is written in the
same rest space as surfer.skin: Blender (x, y, z) -> game (-y, z, -x). The crown, scalp and cuffs ride DEF-head; each
pigtail is a chain the game simulates (Hair / HairChain: gravity, the board's acceleration, airflow), its vertices
weighted to the head and the chain's segments as in the master (JIG-pigtail.<side>.01-04). Subdivision is left off
(the game draws the cards' own low-poly shape); solidify and bevel (the cuffs) are applied.
Little-endian binary:
  "HAR1"; str headBone
  int nparts; per part: str name; str material ("hair" | "scalp" | "cuff"); byte chain (-1 rigid on the head, else
      the chain's index); int nv; float pos[nv*3]; float nrm[nv*3]; float uv[nv*2] (OpenGL's, v up);
      if chain >= 0: byte node[nv*3] (0 the head, 1.. the chain's segments); float w[nv*3]
      int ni; short idx[ni] (triangles)
  int nchains; per chain: str name; int nj; float joint[nj*3] (the rest chain, root first)
  int nspheres; per sphere: str bone; float centre[3]; float radius (in rest space; they move with their bone)
  str = int length + UTF-8 bytes
"""
import os, shutil, struct, sys
import bpy
from mathutils import Vector

HERE = os.path.dirname(os.path.abspath(__file__))
argv = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
OUT = os.path.abspath(argv[0]) if argv else os.path.join(HERE, '..', '..', 'assets', 'models', 'surfer.hair')
HEAD = 'DEF-head'
SIDES = ('R', 'L')
CHAIN = 4


def g(v): return Vector((-v.y, v.z, -v.x))


rig = bpy.data.objects['surfer_rig']
rig.data.pose_position = 'REST'
inv = rig.matrix_world.inverted()
hairs = [o for o in bpy.data.objects if o.name.startswith('HAIR-') and o.type == 'MESH' and 'collider' not in o.name]
saved = {}
for o in hairs:
    for m in o.modifiers:
        if m.type == 'SUBSURF': saved[(o.name, m.name)] = m.show_viewport; m.show_viewport = False
bpy.context.view_layer.update()
dg = bpy.context.evaluated_depsgraph_get()


def material_of(o):
    if o.name.startswith('HAIR-cuff'): return 'cuff'
    if o.name.startswith('HAIR-scalp'): return 'scalp'
    return 'hair'


def chain_of(o):
    if o.name.startswith(('HAIR-ringlets', 'HAIR-flyaways')): return SIDES.index(o.name[-1])
    return -1


parts = []
for o in sorted(hairs, key=lambda o: o.name):
    e = o.evaluated_get(dg); me = e.to_mesh(); me.calc_loop_triangles()
    M = inv @ e.matrix_world; R = M.to_3x3()
    uvl = me.uv_layers.active
    ch = chain_of(o)
    nodes = [HEAD] + [f'JIG-pigtail.{SIDES[ch]}.{k + 1:02d}' for k in range(CHAIN)] if ch >= 0 else []
    gi = {vg.index: vg.name for vg in o.vertex_groups}
    slot, pos, nrm, uv, nd, wt, idx = {}, [], [], [], [], [], []
    for tri in me.loop_triangles:
        for li in tri.loops:
            vi = me.loops[li].vertex_index
            u = uvl.data[li].uv if uvl else Vector((0, 0))
            key = (vi, round(u.x, 6), round(u.y, 6))
            if key not in slot:
                slot[key] = len(pos)
                v = me.vertices[vi]
                pos.append(g(M @ v.co)); nrm.append(g((R @ v.normal).normalized())); uv.append((u.x, u.y))
                if ch >= 0:
                    ws = sorted(((x.weight, nodes.index(gi[x.group])) for x in v.groups
                                 if gi.get(x.group) in nodes and x.weight > 1e-4), reverse=True)[:3]
                    tot = sum(w for w, _ in ws) or 1.0
                    ws = [(w / tot, n) for w, n in ws] + [(0.0, 0)] * (3 - len(ws))
                    nd.append([n for _, n in ws]); wt.append([w for w, _ in ws])
            idx.append(slot[key])
    assert len(pos) < 65536, o.name
    parts.append((o.name, material_of(o), ch, pos, nrm, uv, nd, wt, idx))
    e.to_mesh_clear()
for (n, m), v in saved.items(): bpy.data.objects[n].modifiers[m].show_viewport = v

# the rest chains: each side's bone joints
chains = []
for s in SIDES:
    J = []
    for k in range(CHAIN):
        b = rig.data.bones[f'JIG-pigtail.{s}.{k + 1:02d}']
        if k == 0: J.append(g(b.head_local))
        J.append(g(b.tail_local))
    chains.append((s, J))

# collision spheres: each collider ellipsoid as three spheres along its long axis, plus the skull
spheres = [(HEAD, g(Vector((0.0, -0.056, 1.45))), 0.105)]
for o in bpy.data.objects:
    if not o.name.startswith('HAIR-collider'): continue
    vs = [o.matrix_world @ v.co for v in o.data.vertices]
    lo = Vector([min(v[i] for v in vs) for i in range(3)]); hi = Vector([max(v[i] for v in vs) for i in range(3)])
    c = (lo + hi) / 2; r = (hi - lo) / 2
    axes = sorted(range(3), key=lambda i: r[i], reverse=True)
    long_, mid = axes[0], r[axes[1]]
    for f in (-1, 0, 1):
        p = c.copy(); p[long_] += f * (r[long_] - mid) if r[long_] > mid else 0.0
        spheres.append((o.parent_bone, g(inv @ p), mid))

out = bytearray(b'HAR1')
def i32(n): out.extend(struct.pack('<i', n))
def f32s(v): out.extend(struct.pack(f'<{len(v)}f', *v))
def st(t): b = t.encode('utf-8'); i32(len(b)); out.extend(b)

st(HEAD)
i32(len(parts))
for name, mat, ch, pos, nrm, uv, nd, wt, idx in parts:
    st(name); st(mat); out.extend(struct.pack('<b', ch)); i32(len(pos))
    f32s([c for p in pos for c in p]); f32s([c for p in nrm for c in p]); f32s([c for u in uv for c in u])
    if ch >= 0:
        out.extend(struct.pack(f'<{len(nd) * 3}b', *[n for x in nd for n in x])); f32s([w for x in wt for w in x])
    i32(len(idx)); out.extend(struct.pack(f'<{len(idx)}H', *idx))
i32(len(chains))
for name, J in chains:
    st(name); i32(len(J)); f32s([c for p in J for c in p])
i32(len(spheres))
for bone, c, r in spheres:
    st(bone); f32s([c.x, c.y, c.z, r])
os.makedirs(os.path.dirname(OUT), exist_ok=True)
open(OUT, 'wb').write(out)
shutil.copyfile(os.path.join(HERE, 'hair_cards.png'), os.path.join(os.path.dirname(OUT), 'surfer_hair.png'))
print('[hair]', len(parts), 'parts', sum(len(p[3]) for p in parts), 'verts', sum(len(p[8]) for p in parts) // 3, 'tris,',
      len(chains), 'chains,', len(spheres), 'spheres,', f'{len(out) / 1024:.0f} KB ->', OUT)
