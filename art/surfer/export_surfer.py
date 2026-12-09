"""Exports the surfer (skinned mesh, skeleton, surf clips) for the game: assets/models/surfer.skin.

    blender -b surfer_rigged.blend -P export_surfer.py -- [../../assets/models/surfer.skin]

Run after surf_anims.py. Every clip is baked per frame with its IK evaluated, so the game needs no
constraints: it blends the clips and runs its own leg IK and jiggle springs (Surfer.java).
Axes: Blender (x, y, z) -> game (-y, z, -x): the board's nose (Blender +X) is the game's -Z, the rail
the rider faces (Blender -Y) the game's +X (the right rail), up is +Y.
Two parts: "suit" (all but the head and hands) and "skin"; the game paints both with the baked skin texture
(textures/surfer_skin.png, bake_skin.py, copied to assets/models/) when the file has UVs, else in the theme's
suit and skin colours. The copy is the bare bake: run paint_suit.py after this to paint her blue jumpsuit back on.
Vertices are split where a UV seam cuts them (same position, normal and weights).
Little-endian binary:
  "SRF3"; int nv; float pos[nv*3]; float nrm[nv*3]; short bone[nv*4]; float weight[nv*4]; float uv[nv*2]
      (uv: OpenGL's, v up from the image's bottom row, as Blender's)
  int nparts; per part: str name; int n; short idx[n]
  int nbones; per bone: str name; int parent; float restModel[16] (column-major); float length, stiffness, damping
      (a bone's tail is at (-length, 0, 0) in its own game-axes frame)
  int nclips; per clip: str name; int nframes; float fps; byte loop; float [nframes][nbones][8]
      (local translation xyz, rotation quaternion xyzw, uniform scale, relative to the parent's pose; SRF2 had no scale)
  str = int length + UTF-8 bytes
"""
import os
import struct
import sys

import bmesh
import bpy
from mathutils import Matrix, Vector

HERE = os.path.dirname(os.path.abspath(__file__))
argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
out_path = os.path.abspath(argv[0]) if argv else os.path.join(HERE, "..", "..", "assets", "models", "surfer.skin")
CLIPS = ["surf_stance", "surf_right", "surf_left", "surf_up", "surf_down", "surf_flip"]
SKIN_BONES = ("DEF-head", "DEF-hand", "DEF-thumb", "DEF-index", "DEF-middle", "DEF-ring", "DEF-pinky")

C = Matrix(((0, -1, 0, 0), (0, 0, 1, 0), (-1, 0, 0, 0), (0, 0, 0, 1)))
Ci = C.inverted()


def g_vec(v):
    return Vector((-v.y, v.z, -v.x))


def g_mat(M):
    return C @ M @ Ci


rig = bpy.data.objects["surfer_rig"]
body = bpy.data.objects["surfer"]
arm = rig.data

# ---------------------------------------------------------------- bones: board, then the deform bones, parents first
keep = ["board"] + [b.name for b in arm.bones if b.name.startswith(("DEF-", "JIG-"))]


def kept_parent(b):
    p = b.parent
    while p is not None and p.name not in keep:
        p = p.parent
    return p.name if p else None


order = []


def visit(name):
    for b in arm.bones:
        if b.name in keep and kept_parent(b) == name and b.name not in order:
            order.append(b.name)
            visit(b.name)


order.append("board")
visit("board")
missing = [n for n in keep if n not in order]
assert not missing, f"bones not under the board: {missing}"
bi = {n: i for i, n in enumerate(order)}
rest = {n: g_mat(arm.bones[n].matrix_local) for n in order}

# ---------------------------------------------------------------- mesh: triangles, smooth normals, top-4 weights
me = body.data
bm = bmesh.new()
bm.from_mesh(me)
loose = [v for v in bm.verts if not v.link_faces]
bmesh.ops.delete(bm, geom=loose, context="VERTS")
bmesh.ops.triangulate(bm, faces=bm.faces[:])
bm.verts.ensure_lookup_table()
bm.verts.index_update()
bm.normal_update()
dl = bm.verts.layers.deform.active
gname = {g.index: g.name for g in body.vertex_groups}
uvl = bm.loops.layers.uv.active
assert uvl is not None, "the surfer has no UV map: run bake_skin.py (or take_skin_from.py) first"
vb, vw, vs_ = {}, {}, {}
for v in bm.verts:
    ws = sorted(((w, gname[g]) for g, w in v[dl].items() if gname[g] in bi and w > 1e-4), reverse=True)[:4]
    tot = sum(w for w, _ in ws) or 1.0
    ws = [(w / tot, n) for w, n in ws] + [(0.0, "board")] * (4 - len(ws))
    vb[v.index] = [bi[n] for _, n in ws]
    vw[v.index] = [w for w, _ in ws]
    vs_[v.index] = sum(w for w, n in ws if n.startswith(SKIN_BONES))
pos, nrm, bones, weights, uvs, skinny = [], [], [], [], [], []
slot = {}


def out_vertex(loop):
    """The output vertex for this corner: one per (mesh vertex, UV), so seams split."""
    v = loop.vert
    u = loop[uvl].uv
    key = (v.index, round(u.x, 6), round(u.y, 6))
    if key not in slot:
        slot[key] = len(pos)
        pos.append(g_vec(v.co))
        nrm.append(g_vec(v.normal))
        bones.append(vb[v.index])
        weights.append(vw[v.index])
        uvs.append((u.x, u.y))
        skinny.append(vs_[v.index])
    return slot[key]


parts = {"suit": [], "skin": []}
for f in bm.faces:
    vs = [out_vertex(l) for l in f.loops]
    part = "skin" if min(skinny[i] for i in vs) > 0.5 else "suit"
    # the game's front faces wind counter-clockwise; Blender's outward faces do too (the axis change is a rotation)
    parts[part] += vs
assert len(pos) < 65536

# ---------------------------------------------------------------- clips, IK evaluated
sc = bpy.context.scene
rig["jiggle"] = 0.0     # the game runs its own jiggle springs
pb = rig.pose.bones
clips = []
for name in CLIPS:
    act = bpy.data.actions[name]
    rig.animation_data.action = act
    f0, f1 = int(act.frame_start), int(act.frame_end)
    frames = []
    for f in range(f0, f1 + (0 if act.use_cyclic and f1 > f0 else 1)):
        sc.frame_set(f)
        M = {n: g_mat(pb[n].matrix) for n in order}
        row = []
        for n in order:
            p = kept_parent(arm.bones[n])
            L = M[n] if p is None else M[p].inverted() @ M[n]
            t = L.translation
            q = L.to_quaternion().normalized()
            sv = L.to_scale()
            assert max(sv) - min(sv) < 1e-3, f"{name} frame {f}: {n} is scaled unevenly {tuple(sv)}"
            row.append((t.x, t.y, t.z, q.x, q.y, q.z, q.w, sum(sv) / 3))
        frames.append(row)
    clips.append((name, frames, float(sc.render.fps), act.use_cyclic))
    print(f"[export] {name}: {len(frames)} frame(s)", flush=True)

# ---------------------------------------------------------------- write
out = bytearray(b"SRF3")


def i32(n):
    out.extend(struct.pack("<i", n))


def f32s(vals):
    out.extend(struct.pack(f"<{len(vals)}f", *vals))


def s(text):
    b = text.encode("utf-8")
    i32(len(b))
    out.extend(b)


i32(len(pos))
f32s([c for p in pos for c in p])
f32s([c for p in nrm for c in p])
out.extend(struct.pack(f"<{len(bones) * 4}h", *[b for bb in bones for b in bb]))
f32s([w for ww in weights for w in ww])
f32s([c for u in uvs for c in u])
i32(len(parts))
for name, idx in parts.items():
    s(name)
    i32(len(idx))
    out.extend(struct.pack(f"<{len(idx)}H", *idx))
i32(len(order))
for n in order:
    s(n)
    p = kept_parent(arm.bones[n])
    i32(bi[p] if p else -1)
    m = rest[n]
    f32s([m[r][c] for c in range(4) for r in range(4)])
    st = pb[n].get("stiffness", 0.0)
    dp = pb[n].get("damping", 0.0)
    f32s([arm.bones[n].length, float(st), float(dp)])
i32(len(clips))
for name, frames, fps, loop in clips:
    s(name)
    i32(len(frames))
    f32s([fps])
    out.extend(struct.pack("<b", 1 if loop else 0))
    f32s([c for row in frames for b in row for c in b])
os.makedirs(os.path.dirname(out_path), exist_ok=True)
with open(out_path, "wb") as fh:
    fh.write(out)
import shutil
tex = os.path.join(HERE, "textures", "surfer_skin.png")
shutil.copyfile(tex, os.path.join(os.path.dirname(out_path), "surfer_skin.png"))
print(f"[export] {len(pos)} verts ({len(bm.verts)} before the UV seams split them), parts {[(k, len(v) // 3) for k, v in parts.items()]}, {len(order)} bones, "
      f"{len(out) / 1024:.0f} KB -> {out_path}", flush=True)
