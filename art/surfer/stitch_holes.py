"""Stitches the fills into the user's cage without moving or rebuilding a single cage vertex or face.

    blender -b <raw.blend> -P art/surfer/stitch_holes.py -- <out.blend> [--relax 12]

Input: the raw file from fill_holes.py: `RetopoFlow` (half cage), `surfer_ai` (sculpt), `holes_region` (the open
parts of the sculpt, face attribute `island`), the scene's `holes_islands` (each island's chains and kind) and
one QuadWild fill `fill_<island>` per large island (mirrored on X when it crosses the seam).

  1. QuadWild fills, cut to x >= 0 and put back on the real sculpt (QuadWild ran on a smoothed copy);
  2. each fill border edge is labelled with the cage chain it runs along (or the mirror seam);
  3. counts: where the fill has more edges along a chain than the cage, a whole quad strip (chord) that
     starts there is collapsed; where it has fewer, one is split. A strip ends on the seam (free) or on a
     chain that needs the same change; failing that, an alternating chain of strips carries the change on to
     one that does. Every face stays a quad;
  4. the fill's border vertices go exactly onto the cage's, in order, and are merged with them;
  5. pattern fills: finger and thumb tips are marched down as rings and capped; the gaps between two rings
     are bridged (3-into-1 steps where the counts differ); the ear bowl, the eye opening, the inside of the
     mouth and the nose hole get grid caps. An opening with an odd edge count gets one triangle (no quad
     fill exists for it);
  6. new vertices are relaxed and put back on the sculpt (eye and mouth caps stay where built).
Writes `RetopoFlow` (cage + fill, same modifiers) and the untouched cage as `RetopoFlow_orig` (hidden).
"""
import json
import math
import os
import sys
import time
from collections import Counter, defaultdict, deque

import bmesh
import bpy
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from mathutils.kdtree import KDTree

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import holes_lib as hl  # noqa: E402

argv = sys.argv[sys.argv.index("--") + 1:]
out_path = argv[0]
opt = {"relax": "12", "collapse_max": "1.3", "collapse_max_head": "1.0", "split_min": "1.6", "bands": "1", "gate_all": "1", "keep_helpers": "0"}
for i in range(1, len(argv) - 1, 2):
    opt[argv[i][2:]] = argv[i + 1]
t0 = time.time()


def log(*a):
    print("[stitch]", f"{time.time() - t0:6.1f}s", *a, flush=True)


SEAM = hl.SEAM
sc = bpy.context.scene
cage_o = bpy.data.objects["RetopoFlow"]
cb = hl.load_cage(cage_o)
chs = hl.chains(cb)
roles = hl.cap_roles(chs)
islands = json.loads(sc["holes_islands"])
log(f"cage: {len(cb.verts)} verts, {len(chs)} open chains; caps {sorted(roles.values())}")

body = bpy.data.objects["surfer_ai"]
sb = bmesh.new()
sb.from_mesh(body.data)
sb.transform(body.matrix_world)
sculpt = BVHTree.FromBMesh(sb)

rb = bmesh.new()
ro = bpy.data.objects["holes_region"]
rb.from_mesh(ro.data)
rb.transform(ro.matrix_world)
region_bvh = {}
for it in islands:
    k = it["island"]
    part = rb.copy()
    play = part.faces.layers.int["island"]
    bmesh.ops.delete(part, geom=[f for f in part.faces if f[play] != k], context="FACES")
    region_bvh[k] = (BVHTree.FromBMesh(part), [v.co.copy() for v in part.verts if v.link_faces])
    part.free()


def on_sculpt(p):
    hit = sculpt.find_nearest(p)
    return hit[0] if hit[0] is not None else p


# ---------------------------------------------------------------- 1. QuadWild fills, half, on the sculpt
F = bmesh.new()
qw_chains = set()
for it in islands:
    if it["kind"] != "quadwild":
        continue
    qw_chains.update(it["chains"])
    o = bpy.data.objects[it["fill"]]
    me = o.data.copy()
    me.transform(o.matrix_world)
    F.from_mesh(me)
    bpy.data.meshes.remove(me)
bmesh.ops.delete(F, geom=[f for f in F.faces if f.calc_center_median().x < 0], context="FACES")
bmesh.ops.delete(F, geom=[v for v in F.verts if not v.link_faces], context="VERTS")
for v in F.verts:
    on = v.is_boundary and abs(v.co.x) < 2e-4
    p = on_sculpt(v.co)
    v.co = Vector((0.0, p.y, p.z)) if on else p
log(f"QuadWild fills: {len(F.faces)} faces, sides {dict(Counter(len(f.verts) for f in F.faces))}")

# ---------------------------------------------------------------- 2. labels
samples, sample_ch = [], []
for c in chs:
    if c.idx not in qw_chains:
        continue
    for a, b in c.segments():
        for k in range(12):
            samples.append(a.lerp(b, (k + 0.5) / 12))
            sample_ch.append(c.idx)
skd = KDTree(len(samples))
for i, p in enumerate(samples):
    skd.insert(p, i)
skd.balance()
cage_len = {c.idx: sum((a - b).length for a, b in c.segments()) / c.n_edges for c in chs}
SEAM_L = -1


def label(e):
    if abs(e.verts[0].co.x) < SEAM and abs(e.verts[1].co.x) < SEAM:
        return SEAM_L
    return sample_ch[skd.find((e.verts[0].co + e.verts[1].co) * 0.5)[1]]


def border_runs():
    """[(chain, edges in order, whole cycle?)]: each run of fill border between seam stretches (a whole hole,
    on the hand) lies along one cage chain, the one most of its edges lie nearest to (edge by edge alone
    mislabels where two chains are close)."""
    bes = [e for e in F.edges if e.is_boundary]
    raw = {e: label(e) for e in bes}
    done, runs = set(), []
    for e0 in bes:
        if e0 in done:
            continue
        cyc = border_cycle(e0)
        done.update(cyc)
        if all(raw[e] != SEAM_L for e in cyc):
            parts = [(cyc, True)]
        else:
            k0 = next(i for i, e in enumerate(cyc) if raw[e] == SEAM_L)
            rot = cyc[k0:] + cyc[:k0]
            parts, cur = [], []
            for e in rot:
                if raw[e] == SEAM_L:
                    if cur:
                        parts.append((cur, False))
                    cur = []
                else:
                    cur.append(e)
            if cur:
                parts.append((cur, False))
        for es, whole in parts:
            runs.append((Counter(raw[e] for e in es).most_common(1)[0][0], es, whole))
    return runs


def border_labels():
    out = {e: SEAM_L for e in F.edges if e.is_boundary}
    for l, es, _ in border_runs():
        for e in es:
            out[e] = l
    return out


def border_cycle(e0):
    """The border loop through boundary edge e0, walked through the faces (right at pinch vertices too)."""
    l0 = e0.link_loops[0]
    cyc, l = [], l0
    while True:
        cyc.append(l.edge)
        nl = l.link_loop_next
        while not nl.edge.is_boundary:
            nl = nl.link_loop_radial_next.link_loop_next
        l = nl
        if l is l0 or len(cyc) > 100000:
            break
    return cyc


target = {i: chs[i].n_edges for i in qw_chains}


def needs(lab):
    cnt = Counter(l for l in lab.values() if l != SEAM_L)
    return {i: cnt.get(i, 0) - n for i, n in target.items()}


lab = border_labels()
need0 = needs(lab)
log("QuadWild edges along each chain (fill/cage): "
    + ", ".join(f"{i}:{need0[i] + n}/{n}" for i, n in sorted(target.items())))


# ---------------------------------------------------------------- 3. chords
def chord(e0):
    """The quad strip that starts at border edge e0: (edges, faces), or None if it is not a clean strip."""
    if len(e0.link_faces) != 1:
        return None
    edges, faces, seen_f = [e0], [], set()
    e, f = e0, e0.link_faces[0]
    while True:
        if len(f.verts) != 4 or f in seen_f:
            return None
        seen_f.add(f)
        faces.append(f)
        loops = list(f.loops)
        i = next(k for k, l in enumerate(loops) if l.edge is e)
        opp = loops[(i + 2) % 4].edge
        edges.append(opp)
        nxt = [g for g in opp.link_faces if g is not f]
        if not nxt:
            break
        e, f = opp, nxt[0]
    vs = [v for e in edges for v in e.verts]
    if len(set(vs)) != len(vs):
        return None
    return edges, faces


def strip_pairs(edges, faces):
    a0, b0 = edges[0].verts
    pairs = [(a0, b0)]
    for e, f in zip(edges[1:], faces):
        pa = pairs[-1][0]
        x, y = e.verts
        side = F.edges.get((pa, x))
        pairs.append((x, y) if side is not None and side in f.edges else (y, x))
    return pairs


def collapse(edges, faces):
    pairs = strip_pairs(edges, faces)
    for i, (a, b) in enumerate(pairs):
        if 0 < i < len(pairs) - 1 and a.is_boundary and b.is_boundary:
            return False
    tmap = {}
    for a, b in pairs:
        seam = abs(a.co.x) < SEAM or abs(b.co.x) < SEAM
        a.co = (a.co + b.co) * 0.5
        if seam:
            a.co.x = 0.0
        tmap[b] = a
    bmesh.ops.weld_verts(F, targetmap=tmap)
    return True


def split(edges):
    bmesh.ops.subdivide_edges(F, edges=edges, cuts=1, use_grid_fill=False)
    return True


def moves(lab, from_chains):
    """Strips starting on the given chains: {(chain, end label): [(score_collapse, score_split, edges, faces, e)]}."""
    out = defaultdict(list)
    for e, l in lab.items():
        if l == SEAM_L or l not in from_chains:
            continue
        ch = chord(e)
        if ch is None:
            continue
        edges, faces = ch
        l_end = lab.get(edges[-1])
        if l_end is None:
            continue
        # Collapse where the strip is narrow all the way along (its widest rung decides: collapsing a strip
        # across big quads leaves bigger ones); split where it is wide all the way (its narrowest rung).
        ref = cage_len[l] if l_end == SEAM_L else 0.5 * (cage_len[l] + cage_len[l_end])
        widths = [x.calc_length() for x in edges]
        sc_c = -max(widths) / ref - 0.002 * len(faces)
        sc_s = min(widths) / ref - 0.002 * len(faces)
        out[(l, l_end)].append((sc_c, sc_s, edges, faces, e))
    return out


head_ch = {c for it in islands if it["crosses_seam"] for c in it["chains"]}
closed_ch = {c for it in islands if not it["crosses_seam"] for c in it["chains"] if chs[c].closed}


def allowed(l, l_end, s, sc_c, sc_s):
    if opt["bands"] == "1" and opt["gate_all"] == "1":
        cmax = float(opt["collapse_max_head"] if l in head_ch else opt["collapse_max"])
        return (-sc_c <= cmax) if s > 0 else (sc_s >= float(opt["split_min"]))
    """On closed loops (no seam to soak up a change) strips are only collapsed where they are narrow and only
    split where they are wide; what is left over is made up by a band of 3-into-1 steps along the loop."""
    if l not in closed_ch and l_end not in closed_ch:
        return True
    return (-sc_c <= float(opt["collapse_max"])) if s > 0 else (sc_s >= float(opt["split_min"]))


ops = Counter()
refused = set()
for it in range(3000):
    lab = border_labels()
    need = needs(lab)
    todo = {i: d for i, d in need.items() if d != 0}
    if not todo:
        break
    mv = moves(lab, set(todo))
    best = None
    for (l, l_end), lst in mv.items():
        s = 1 if need[l] > 0 else -1
        if l_end == SEAM_L:
            ok = True
        elif l_end == l:
            ok = need[l] * s >= 2
        else:
            ok = need.get(l_end, 0) * s >= 1
        if not ok:
            continue
        for sc_c, sc_s, edges, faces, e in lst:
            if e in refused or not allowed(l, l_end, s, sc_c, sc_s):
                continue
            score = sc_c if s > 0 else sc_s
            if l_end == SEAM_L:
                score += 0.1
            if best is None or score > best[0]:
                best = (score, s, edges, faces, e)
    if best is None:
        # An alternating path of strips from an off chain to the seam or to a chain off the same way: take
        # its first step (it leaves the next chain off by one, and the next round goes on from there).
        am = moves(lab, set(target))
        graph = defaultdict(set)
        for (l, l_end), lst_ in am.items():
            for m_ in lst_:
                for s_ in (1, -1):
                    if allowed(l, l_end, s_, m_[0], m_[1]):
                        graph[l].add(l_end)
        found = None
        for c0, d0 in sorted(todo.items(), key=lambda kv: -abs(kv[1])):
            s0 = 1 if d0 > 0 else -1
            prev = {(c0, s0): None}
            q = deque([(c0, s0)])
            while q and found is None:
                c, s = q.popleft()
                for nxt in graph[c]:
                    if nxt == c:
                        continue
                    if nxt == SEAM_L or need.get(nxt, 0) * s >= 1:
                        found = (prev, (c, s), nxt)
                        break
                    key = (nxt, -s)
                    if key not in prev:
                        prev[key] = (c, s)
                        q.append(key)
            if found:
                break
        if found is None:
            log(f"no strip path left for chains {todo}")
            break
        prev, last, nxt = found
        path = [last]
        while prev[path[-1]] is not None:
            path.append(prev[path[-1]])
        path.reverse()
        first_c, first_s = path[0]
        to = path[1][0] if len(path) > 1 else nxt
        lst = [m for m in am[(first_c, to)] if m[4] not in refused and allowed(first_c, to, first_s, m[0], m[1])]
        if not lst:
            break
        m = max(lst, key=lambda m: m[0] if first_s > 0 else m[1])
        best = (0, first_s, m[2], m[3], m[4])
        ops["relayed"] += 1
    _, s, edges, faces, e = best
    ok = collapse(edges, faces) if s > 0 else split(edges)
    if ok:
        ops["collapse" if s > 0 else "split"] += 1
    else:
        refused.add(e)
lab = border_labels()
need = needs(lab)
left = {i: d for i, d in need.items() if d != 0}
log(f"strips: {dict(ops)}; chains still off (fill - cage): {left}")


def border_fix(lab, need):
    """Last resort for an odd count: one border edge merged (a triangle) or split (a triangle and a quad)."""
    fixed = 0
    for c, d in list(need.items()):
        while d != 0:
            es = [e for e, l in lab.items() if l == c and e.is_valid]
            if not es:
                break
            if d > 0:
                e = min(es, key=lambda e: e.calc_length())
                a, b = e.verts
                a.co = (a.co + b.co) * 0.5
                bmesh.ops.weld_verts(F, targetmap={b: a})
                d -= 1
            else:
                e = max(es, key=lambda e: e.calc_length())
                ret = bmesh.ops.subdivide_edges(F, edges=[e], cuts=1)
                m = [v for v in ret["geom_inner"] if isinstance(v, bmesh.types.BMVert)][0]
                f = m.link_faces[0]
                if len(f.verts) == 5:
                    vs = list(f.verts)
                    i = vs.index(m)
                    bmesh.ops.connect_verts(F, verts=[m, vs[(i + 3) % 5]])
                d += 1
            fixed += 1
            lab = border_labels()
    return fixed


# Chains still off: the fill's edge along the chain steps in by about half a quad, and a band of 3-into-1
# steps (built after the merge) joins it to the cage chain. Seam-to-seam chains keep their ends on the seam.
bands = []
chain_island = {c: it["island"] for it in islands for c in it["chains"]}
for c, d in list(left.items()):
    if opt["bands"] != "1":
        break
    runs = [(es, whole) for l, es, whole in border_runs() if l == c]
    if len(runs) != 1 or runs[0][1] != chs[c].closed:
        continue
    cyc, whole = runs[0]
    seq = []
    for i, e in enumerate(cyc):
        if i == 0:
            a_, b_ = e.verts
            if len(cyc) > 1 and a_ in cyc[1].verts:
                a_, b_ = b_, a_
            seq += [a_, b_]
        else:
            seq.append(e.other_vert(seq[-1]))
    if whole:
        seq = seq[:-1]
    newco = {}
    for i, v in enumerate(seq):
        if not whole and i in (0, len(seq) - 1):
            # the end on the seam slides along the seam, away from the chain
            se = [e for e in v.link_edges if e.is_boundary and label(e) == SEAM_L]
            if se:
                w = se[0].other_vert(v)
                p = v.co.lerp(w.co, min(0.5, 0.5 * cage_len[c] / max(se[0].calc_length(), 1e-9)))
                newco[v] = Vector((0.0, p.y, p.z))
            continue
        inner = [e.other_vert(v).co for e in v.link_edges if not e.is_boundary]
        if inner:
            newco[v] = on_sculpt(v.co.lerp(sum(inner, Vector()) / len(inner), 0.5))
    for v, p in newco.items():
        v.co = p
    bands.append((c, seq, chain_island.get(c)))
    del left[c]
log(f"bands (chain, fill verts, cage edges): {[(c, len(seq), chs[c].n_edges) for c, seq, _ in bands]}")
if left:
    n = border_fix(lab, left)
    lab = border_labels()
    need = needs(lab)
    left = {i: d for i, d in need.items() if d != 0}
    log(f"odd counts closed with {n} border triangles; still off: {left}")



def edge_ring(e0):
    """The whole quad strip through edge e0, both ways: (ring edges, closed?, end edges)."""
    def walk(e, f):
        out = []
        seen_f = set()
        while f is not None and len(f.verts) == 4 and f not in seen_f:
            seen_f.add(f)
            loops = list(f.loops)
            i = next(k for k, l in enumerate(loops) if l.edge is e)
            e = loops[(i + 2) % 4].edge
            if e is e0:
                return out, True
            out.append(e)
            nxt = [g for g in e.link_faces if g is not f]
            f = nxt[0] if nxt else None
        return out, False
    fs = list(e0.link_faces)
    a, closed = walk(e0, fs[0]) if fs else ([], False)
    if closed:
        return [e0] + a, True
    b, _ = walk(e0, fs[1]) if len(fs) > 1 else ([], False)
    return b[::-1] + [e0] + a, False


def densify():
    """Split strips that end on the seam at both ends, or close on themselves, where all their rungs are much
    longer than the cage's edges nearby: they touch no cage chain, so the counts stay matched."""
    done, splits = set(), 0
    for _ in range(400):
        best = None
        seen = set()
        for e in F.edges:
            if e in seen:
                continue
            ring, closed = edge_ring(e)
            seen.update(ring)
            if len(set(ring)) != len(ring) or len(ring) < 2:
                continue
            if not closed:
                ends = (ring[0], ring[-1])
                if not all(x.is_boundary and label(x) == SEAM_L for x in ends):
                    continue
            mid = ring[len(ring) // 2]
            p = (mid.verts[0].co + mid.verts[1].co) * 0.5
            ref = cage_len[sample_ch[skd.find(p)[1]]]
            w = min(x.calc_length() for x in ring) / ref
            if w > 1.7 and (best is None or w > best[0]):
                best = (w, ring)
        if best is None:
            break
        split(best[1])
        splits += 1
    return splits


n_dense = densify()
log(f"densified: {n_dense} seam-to-seam or closed strips split where the quads ran large")
log(f"QuadWild fills now {len(F.faces)} faces, sides {dict(Counter(len(f.verts) for f in F.faces))}")

# ---------------------------------------------------------------- 4. border onto the cage
snap = {}
bad = []
by_chain = defaultdict(list)
for l, es, whole in border_runs():
    by_chain[l].append((es, whole))
band_ch = {c for c, _, _ in bands}
for c in chs:
    if c.idx not in qw_chains or c.idx in left or c.idx in band_ch:
        continue
    rs = by_chain.get(c.idx, [])
    if len(rs) != 1 or rs[0][1] != c.closed:
        bad.append(c.idx)
        continue
    es, _ = rs[0]
    # vertices in walking order
    seq = []
    for i, e in enumerate(es):
        if i == 0:
            nxt_e = es[1] if len(es) > 1 else None
            a_, b_ = e.verts
            if nxt_e is not None and a_ in nxt_e.verts:
                a_, b_ = b_, a_
            seq += [a_, b_]
        else:
            seq.append(e.other_vert(seq[-1]))
    if c.closed:
        seq = seq[:-1]
    cv = c.verts
    if len(seq) != len(cv):
        bad.append(c.idx)
        continue
    if c.closed:
        n = len(cv)
        best = None
        for s_ in (seq, seq[::-1]):
            for sh in range(n):
                cost = sum((s_[k].co - cv[(k + sh) % n].co).length for k in range(n))
                if best is None or cost < best[0]:
                    best = (cost, s_, sh)
        _, s_, sh = best
        for k in range(n):
            snap[s_[k]] = cv[(k + sh) % n]
    else:
        if (seq[0].co - cv[0].co).length > (seq[0].co - cv[-1].co).length:
            seq = seq[::-1]
        for k in range(len(cv)):
            snap[seq[k]] = cv[k]
if bad:
    log(f"WARNING chains whose fill border is not one clean run (left open): {bad}")
log(f"snapped {len(snap)} fill border verts onto cage verts")

# Fill parts that touch no cage chain at all are crumbs.
comp_of, comps = {}, []
for f in F.faces:
    if f in comp_of:
        continue
    k = len(comps)
    st, comp = [f], []
    comp_of[f] = k
    while st:
        g = st.pop()
        comp.append(g)
        for e in g.edges:
            for h in e.link_faces:
                if h not in comp_of:
                    comp_of[h] = k
                    st.append(h)
    comps.append(comp)
anchor = set(snap) | {v for _, seq, _ in bands for v in seq}
crumbs = [f for comp in comps if not any(v in anchor for g in comp for v in g.verts) for f in comp]
bmesh.ops.delete(F, geom=crumbs, context="FACES")
bmesh.ops.delete(F, geom=[v for v in F.verts if not v.link_faces], context="VERTS")
if crumbs:
    log(f"dropped {len(crumbs)} fill faces in parts touching no cage edge")

# ---------------------------------------------------------------- 5. merge, then the pattern fills
out = hl.load_cage(cage_o)
OV = list(out.verts)
vmap = {}
for v in F.verts:
    vmap[v] = OV[snap[v].index] if v in snap else out.verts.new(v.co)
new_faces = []


def add_face(vs):
    if len(set(vs)) != len(vs):
        vs = [v for i, v in enumerate(vs) if v not in vs[:i]]
        if len(vs) < 3:
            return None
    if out.faces.get(vs) is not None:
        return None
    try:
        f = out.faces.new(vs)
    except ValueError:
        return None
    new_faces.append(f)
    return f


for f in F.faces:
    add_face([vmap[v] for v in f.verts])
new_verts = {vmap[v] for v in F.verts if v not in snap}
fixed_verts = set()          # new verts relaxation leaves alone (eye and mouth caps)


def loop_normal(cos):
    c = sum(cos, Vector()) / len(cos)
    n = Vector()
    for a, b in zip(cos, cos[1:] + cos[:1]):
        n += (a - c).cross(b - c)
    return c, n.normalized()


def grid_cap(pos, symmetric_seam=False):
    """Quads over a closed ring of positions: a grid with sides a, b, a, b (a/b near the ring's aspect,
    corners where it turns most), inside by a Coons patch. An odd ring is built one longer (a midpoint on
    its longest edge) and that point merged back, leaving one triangle.
    Returns (faces as index lists, extra positions, virtual index or None, its merge target, (a, b));
    indices >= len(pos) (+1 with a virtual point) are the extras."""
    n0 = len(pos)
    ring = list(range(n0))
    P = list(pos)
    virt = None
    if n0 % 2:
        k = max(range(n0), key=lambda i: (pos[i] - pos[(i + 1) % n0]).length)
        virt = n0
        P.append((pos[k] + pos[(k + 1) % n0]) * 0.5)
        ring = list(range(k + 1)) + [virt] + list(range(k + 1, n0))
    n = len(ring)
    merge_to = ring[(ring.index(virt) - 1) % n] if virt is not None else None
    if n == 4:
        return [ring], [], virt, merge_to, (1, 1)
    half = n // 2
    cos = [P[i] for i in ring]
    cen = sum(cos, Vector()) / n
    cov = np.zeros((3, 3))
    for p in cos:
        d = np.array(p - cen)
        cov += np.outer(d, d)
    w, vecs = np.linalg.eigh(cov)
    ax = [Vector(vecs[:, 2]), Vector(vecs[:, 1])]
    span = [max((p - cen).dot(a) for p in cos) - min((p - cen).dot(a) for p in cos) for a in ax]
    aspect = span[0] / max(span[1], 1e-9)
    best = None
    for b in range(1, half):
        a = half - b
        for s in range(n):
            if symmetric_seam and (a % 2 or (s + a // 2) % n != 0):
                continue
            corners = [s, (s + a) % n, (s + a + b) % n, (s + 2 * a + b) % n]
            turn = 0.0
            for k in corners:
                d1 = (cos[k] - cos[k - 1]).normalized()
                d2 = (cos[(k + 1) % n] - cos[k]).normalized()
                turn += math.acos(max(-1.0, min(1.0, d1.dot(d2))))
            cost = abs(math.log(a / b / aspect)) * 2.0 - turn
            if best is None or cost < best[0]:
                best = (cost, a, b, s)
    _, a, b, s = best
    R = lambda k: cos[(s + k) % n]                  # noqa: E731
    I = lambda k: ring[(s + k) % n]                 # noqa: E731,E741
    idx, extra = {}, []
    for i in range(a + 1):
        for j in range(b + 1):
            if j == 0:
                idx[i, j] = I(i)
            elif i == a:
                idx[i, j] = I(a + j)
            elif j == b:
                idx[i, j] = I(2 * a + b - i)
            elif i == 0:
                idx[i, j] = I(-j)
            else:
                u, t = i / a, j / b
                p = ((1 - t) * R(i) + t * R(2 * a + b - i) + (1 - u) * R(-j) + u * R(a + j)
                     - ((1 - u) * (1 - t) * R(0) + u * (1 - t) * R(a) + u * t * R(a + b) + (1 - u) * t * R(-b)))
                if symmetric_seam and 2 * i == a:
                    p = Vector((0.0, p.y, p.z))
                idx[i, j] = len(P) + len(extra)
                extra.append(p)
    quads = [[idx[i, j], idx[i + 1, j], idx[i + 1, j + 1], idx[i, j + 1]] for i in range(a) for j in range(b)]
    return quads, extra, virt, merge_to, (a, b)


def build_cap(ring_verts, extra_pos, quads, virt, merge_to, project, symmetric_seam=False, fixed=False):
    """ring_verts: BMVerts (None for mirrored positions); extras placed, optionally put on the surface."""
    lookup = list(ring_verts)
    if virt is not None:
        lookup.append("virt")
    for p in extra_pos:
        if symmetric_seam and p.x < -1e-6:
            lookup.append(None)
            continue
        q_ = project(p) if project else p
        if symmetric_seam and abs(p.x) < 1e-9:
            q_ = Vector((0.0, q_.y, q_.z))
        nv = out.verts.new(q_)
        (fixed_verts if fixed else new_verts).add(nv)
        lookup.append(nv)
    made = 0
    for qd in quads:
        vs = [lookup[merge_to] if lookup[k] == "virt" else lookup[k] for k in qd]
        if any(v is None for v in vs):
            continue
        if add_face(vs) is not None:
            made += 1
    return made


def project_region(k):
    bvh = region_bvh[k][0]

    def f(p):
        hit = bvh.find_nearest(p)
        return hit[0] if hit[0] is not None else on_sculpt(p)
    return f


report = []
# Caps on the cage itself: eye opening, inside of the mouth, the nose hole.
for c in chs:
    if c.idx not in roles:
        continue
    role = roles[c.idx]
    if c.closed:
        ring_v = [OV[v.index] for v in c.verts]
        pos = [v.co.copy() for v in c.verts]
        sym = False
    else:
        ring_v = [OV[v.index] for v in c.verts] + [None] * (len(c.verts) - 2)
        pos = [v.co.copy() for v in c.verts] + [Vector((-v.co.x, v.co.y, v.co.z)) for v in reversed(c.verts[1:-1])]
        sym = True
    quads, extra, virt, merge_to, ab = grid_cap(pos, symmetric_seam=sym)
    proj = None
    if role == "eye":
        # the lid's inside points go onto the eyeball along the eye's axis (not to the nearest sculpt point:
        # the lashes are nearer at the rim)
        cen, nrm = loop_normal(pos)
        rad = sum((p - cen).length for p in pos) / len(pos)

        def proj(p, nrm=nrm, rad=rad):
            hits = [h for d in (nrm, -nrm) for h in [sculpt.ray_cast(p, d, 0.6 * rad)] if h[0] is not None]
            return min(hits, key=lambda h: h[3])[0] if hits else p
    made = build_cap(ring_v, extra, quads, virt, merge_to, proj, symmetric_seam=sym, fixed=True)
    report.append(f"{role} cap: ring {len(pos)}, grid {ab[0]} x {ab[1]}, {made} faces")


def ordered_ring(c):
    return [OV[v.index] for v in c.verts]


def tube_to_tip(c, k):
    """March rings from chain c down the finger (island k) and cap the end."""
    bvh, rverts = region_bvh[k]
    ring = ordered_ring(c)
    cos = [v.co.copy() for v in ring]
    n = len(cos)
    c0, d = loop_normal(cos)
    if sum(((p - c0).dot(d) for p in rverts)) < 0:
        d = -d
    step = sum((cos[i] - cos[(i + 1) % n]).length for i in range(n)) / n
    radial = [(p - c0 - d * (p - c0).dot(d)).normalized() for p in cos]
    radius = sum((p - c0).length for p in cos) / n
    rings = [ring]
    centre = c0
    for _ in range(40):
        remaining = max((p - centre).dot(d) for p in rverts)
        if remaining < max(radius * 1.1, step * 1.2):
            break
        nc = centre + d * step
        pts = []
        for r in radial:
            r = (r - d * r.dot(d)).normalized()
            hit = bvh.ray_cast(nc, r, radius * 3)
            pts.append(hit[0])
        if sum(p is None for p in pts) > n // 3:
            break
        for i, p in enumerate(pts):
            if p is None:
                a = next(pts[(i - j) % n] for j in range(1, n) if pts[(i - j) % n] is not None)
                b = next(pts[(i + j) % n] for j in range(1, n) if pts[(i + j) % n] is not None)
                pts[i] = (a + b) * 0.5
        cen = sum(pts, Vector()) / n
        nd = cen - centre
        if nd.length > 1e-6:
            d = (d * 0.5 + nd.normalized() * 0.5).normalized()
        centre = cen
        radius = sum((p - cen).length for p in pts) / n
        radial = [(p - cen).normalized() for p in pts]
        nv = [out.verts.new(p) for p in pts]
        new_verts.update(nv)
        prev = rings[-1]
        for i in range(n):
            add_face([prev[i], prev[(i + 1) % n], nv[(i + 1) % n], nv[i]])
        rings.append(nv)
    last = rings[-1]
    quads, extra, virt, merge_to, ab = grid_cap([v.co.copy() for v in last])
    build_cap(last, [e + d * radius * 0.6 for e in extra], quads, virt, merge_to, project_region(k))
    return (f"tip (chain {c.idx}): {len(rings) - 1} ring(s) down the finger, cap {ab[0]} x {ab[1]}"
            f"{' + 1 triangle' if virt is not None else ''}")


def dish(c, k):
    ring = ordered_ring(c)
    quads, extra, virt, merge_to, ab = grid_cap([v.co.copy() for v in ring])
    build_cap(ring, extra, quads, virt, merge_to, project_region(k))
    return f"bowl (chain {c.idx}): ring {len(ring)}, grid {ab[0]} x {ab[1]}{' + 1 triangle' if virt is not None else ''}"


def bridge(A, B, proj, max_rows=8, closed=True):
    """Quads between two rings of verts round the same hole (closed), or two runs from the seam to the seam
    (open, ends matched): straight rows, then one row of 3-into-1 steps where the counts differ (an odd
    difference leaves one triangle); past 3 : 1 an in-between ring goes in first.
    Returns (rows, steps, triangles)."""
    ne = (lambda R: len(R)) if closed else (lambda R: len(R) - 1)
    if ne(A) < ne(B):
        A, B = B, A
    nA, nB = ne(A), ne(B)
    if not closed and (A[0].co - B[0].co).length > (A[0].co - B[-1].co).length:
        B = B[::-1]
    if nA > 3 * nB:
        m = -(-nA // 3)
        if (nA - m) % 2:
            m += 1
        cA = sum((v.co for v in A), Vector()) / len(A)
        cB = sum((v.co for v in B), Vector()) / len(B)
        pts = resample([v.co.copy() for v in A], m) if closed else resample_open([v.co.copy() for v in A], m)
        mid = []
        for p in pts:
            q_ = proj(p.lerp(p + (cB - cA), 0.5))
            if not closed and abs(p.x) < 1e-7:
                q_ = Vector((0.0, q_.y, q_.z))
            mid.append(out.verts.new(q_))
        new_verts.update(mid)
        r1 = bridge(A, mid, proj, 1, closed)
        r2 = bridge(mid, B, proj, max_rows, closed)
        return (r1[0] + r2[0], r1[1] + r2[1], r1[2] + r2[2])
    if closed:
        _, nA_ = loop_normal([v.co.copy() for v in A])
        _, nB_ = loop_normal([v.co.copy() for v in B])
        if nA_.dot(nB_) < 0:
            B = B[::-1]
    D = nA - nB
    P3, P2 = D // 2, D % 2
    sizes = [3 if (g + 1) * P3 // nB > g * P3 // nB else 1 for g in range(nB)]
    if P2:
        sizes[next(i for i, s_ in enumerate(sizes) if s_ == 1)] = 2
    if closed:
        best = None
        for o in range(nA):
            for t in range(nB):
                pos, cost = o, 0.0
                for g in range(nB):
                    cost += (A[pos % nA].co - B[(t + g) % nB].co).length
                    pos += sizes[g]
                if best is None or cost < best[0]:
                    best = (cost, o, t)
        _, o, t = best
        A = A[o:] + A[:o]
        B = B[t:] + B[:t]
    At = (lambda i: A[i % nA]) if closed else (lambda i: A[i])
    Bt = (lambda i: B[i % nB]) if closed else (lambda i: B[i])
    starts = [sum(sizes[:g]) for g in range(nB)]
    gap = sum((At(starts[g]).co - Bt(g).co).length for g in range(nB)) / nB
    edge = (sum((At(i).co - At(i + 1).co).length for i in range(nA)) / nA
            + sum((Bt(i).co - Bt(i + 1).co).length for i in range(nB)) / nB) / 2
    rows = max(1, min(max_rows, round(gap / edge)))
    Bpos = []
    for g in range(nB):
        for j in range(sizes[g]):
            Bpos.append(Bt(g).co.lerp(Bt(g + 1).co, j / sizes[g]))
    if not closed:
        Bpos.append(B[-1].co.copy())
    prev = A
    for r in range(1, rows):
        nv = []
        for i, (pv, bp) in enumerate(zip(prev, Bpos)):
            q_ = proj(pv.co.lerp(bp, 1.0 / (rows - r + 1)))
            if not closed and i in (0, len(prev) - 1):
                q_ = Vector((0.0, q_.y, q_.z))
            nv.append(out.verts.new(q_))
        new_verts.update(nv)
        for i in range(nA):
            add_face([prev[i], prev[(i + 1) % len(prev)], nv[(i + 1) % len(nv)], nv[i]])
        prev = nv
    T = prev
    Tt = (lambda i: T[i % nA]) if closed else (lambda i: T[i])
    steps = 0
    for g in range(nB):
        b0, b1 = Bt(g), Bt(g + 1)
        tv = [Tt(starts[g] + j) for j in range(sizes[g] + 1)]
        if sizes[g] == 1:
            add_face([tv[0], tv[1], b1, b0])
        elif sizes[g] == 2:
            add_face([tv[0], tv[1], b0])
            add_face([tv[1], tv[2], b1, b0])
        else:
            m1 = out.verts.new(proj((tv[1].co + b0.co.lerp(b1.co, 1 / 3)) * 0.5))
            m2 = out.verts.new(proj((tv[2].co + b0.co.lerp(b1.co, 2 / 3)) * 0.5))
            new_verts.update((m1, m2))
            add_face([tv[0], tv[1], m1, b0])
            add_face([tv[1], tv[2], m2, m1])
            add_face([tv[2], tv[3], b1, m2])
            add_face([m1, m2, b1, b0])
            steps += 1
    return rows, steps, P2


def resample_open(cos, n_edges):
    """n_edges + 1 points spaced evenly along an open polyline, ends kept."""
    L = [(cos[i] - cos[i + 1]).length for i in range(len(cos) - 1)]
    tot = sum(L)
    pts, i, acc = [], 0, 0.0
    for k in range(n_edges + 1):
        t = tot * k / n_edges
        while i < len(L) - 1 and acc + L[i] < t:
            acc += L[i]
            i += 1
        pts.append(cos[i].lerp(cos[i + 1], min(1.0, (t - acc) / max(L[i], 1e-12))))
    return pts


def resample(cos, n):
    """n points spaced evenly along a closed polyline."""
    L = [(cos[i] - cos[(i + 1) % len(cos)]).length for i in range(len(cos))]
    tot = sum(L)
    pts, i, acc = [], 0, 0.0
    for k in range(n):
        t = tot * k / n
        while acc + L[i] < t and i < len(L) - 1:
            acc += L[i]
            i += 1
        pts.append(cos[i].lerp(cos[(i + 1) % len(cos)], (t - acc) / max(L[i], 1e-12)))
    return pts


def annulus(ca, cb_, k):
    A, B = ordered_ring(ca), ordered_ring(cb_)
    rows, steps, tri = bridge(A, B, project_region(k))
    return (f"gap (chains {ca.idx}, {cb_.idx}): {len(A)} and {len(B)}, {rows} row(s), {steps} 3-into-1 step(s)"
            f"{', 1 triangle' if tri else ''}")


for c, seq, k in bands:
    A = ordered_ring(chs[c])
    B = [vmap[v] for v in seq]
    proj = project_region(k) if k is not None else on_sculpt
    rows, steps, tri = bridge(A, B, proj, max_rows=1, closed=chs[c].closed)
    report.append(f"band on chain {c}: cage {chs[c].n_edges} edges, fill {len(B) - (0 if chs[c].closed else 1)},"
                  f" {steps} 3-into-1 step(s){', 1 triangle' if tri else ''}")

for it in islands:
    k, kind, cl = it["island"], it["kind"], it["chains"]
    if kind == "cap":
        c = chs[cl[0]]
        bvh, rverts = region_bvh[k]
        c0, nrm = loop_normal(list(c.cos))
        radius = sum((p - c0).length for p in c.cos) / len(c.cos)
        depth = max(abs((p - c0).dot(nrm)) for p in rverts)
        report.append(tube_to_tip(c, k) if depth > 1.2 * radius else dish(c, k))
    elif kind == "annulus":
        report.append(annulus(chs[cl[0]], chs[cl[1]], k))
for r in report:
    log(r)

# ---------------------------------------------------------------- 6. winding, relax, report
out.normal_update()
newset = set(f for f in new_faces if f.is_valid)
known = {}
q = deque()
for f in newset:
    for l in f.loops:
        for g in l.edge.link_faces:
            if g is f or g in newset:
                continue
            gl = next(x for x in g.loops if x.edge is l.edge)
            known[f] = gl.vert is l.vert          # same direction along the shared edge: flip
            break
        if f in known:
            break
    if f in known:
        q.append(f)
while q:
    f = q.popleft()
    for l in f.loops:
        for g in l.edge.link_faces:
            if g is f or g not in newset or g in known:
                continue
            gl = next(x for x in g.loops if x.edge is l.edge)
            known[g] = known[f] != (gl.vert is l.vert)
            q.append(g)
for f in newset:
    if f not in known:
        hit = sculpt.find_nearest(f.calc_center_median())
        known[f] = hit[1] is not None and f.normal.dot(hit[1]) < 0
for f, flip in known.items():
    if flip:
        f.normal_flip()

movable = [v for v in new_verts if v.is_valid]
seam_new = {v for v in movable if abs(v.co.x) < SEAM}
for _ in range(int(opt["relax"])):
    newpos = {}
    for v in movable:
        if v.is_boundary and v not in seam_new:
            continue
        nb = [e.other_vert(v).co for e in v.link_edges]
        if nb:
            newpos[v] = v.co.lerp(sum(nb, Vector()) / len(nb), 0.5)
    for v, p in newpos.items():
        q_ = on_sculpt(p)
        v.co = Vector((0.0, q_.y, q_.z)) if v in seam_new else q_
out.normal_update()
newset = [f for f in new_faces if f.is_valid]
new_sides = Counter(len(f.verts) for f in newset)
poles = Counter(len(v.link_edges) for v in movable if not v.is_boundary and len(v.link_edges) != 4)
open_left = [e for e in out.edges if e.is_boundary and not (abs(e.verts[0].co.x) < SEAM and abs(e.verts[1].co.x) < SEAM)]
nonman = [e for e in out.edges if len(e.link_faces) > 2]
inward = 0
for f in newset:
    h = sculpt.find_nearest(f.calc_center_median())
    if h[1] is not None and f.normal.dot(h[1]) < 0:
        inward += 1
log(f"new faces: {len(newset)}, sides {dict(new_sides)}; new interior poles by valence {dict(poles)}")
log(f"result: {len(out.verts)} verts, {len(out.faces)} faces, sides {dict(Counter(len(f.verts) for f in out.faces))}")
log(f"open border left: {len(open_left)} edges; non-manifold edges: {len(nonman)}; new faces facing into the "
    f"sculpt: {inward}")
moved = sum(1 for i, v in enumerate(cb.verts) if (OV[i].co - v.co).length > 1e-9)
log(f"cage verts moved: {moved}")

# ---------------------------------------------------------------- write
orig = cage_o.copy()
orig.data = cage_o.data.copy()
orig.name = "RetopoFlow_orig"
sc.collection.objects.link(orig)
orig.hide_set(True)
out.transform(cage_o.matrix_world.inverted())
out.to_mesh(cage_o.data)
if opt["keep_helpers"] != "1":
    for o in list(bpy.data.objects):
        if o.name.startswith("fill_") or o.name.startswith("holes_") or o.name.endswith("Remeshed"):
            bpy.data.objects.remove(o)
    if "holes_islands" in sc:
        del sc["holes_islands"]
    bpy.data.orphans_purge(do_recursive=True)
else:
    for o in bpy.data.objects:
        if o.name.startswith("fill_") or o.name.startswith("holes_"):
            o.hide_set(True)
            o.hide_render = True
bpy.ops.wm.save_as_mainfile(filepath=out_path, compress=True, copy=True)
log("saved", out_path)
