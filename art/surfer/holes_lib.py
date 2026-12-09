"""Shared by fill_holes.py and stitch_holes.py: the cage's open border as chains, and which chains are caps.

A chain is a run of open-border edges of the half cage `RetopoFlow`: a closed loop, or a run from the mirror
seam (x = 0) back to it. Caps are the openings filled by a fixed pattern instead of QuadWild: the eye opening
(lashes in the sculpt), the inside of the mouth (the lip line) and the small hole in the nose strip.
"""
from collections import defaultdict

import bmesh
from mathutils import Vector

SEAM = 1e-4


def on_seam(co):
    return abs(co.x) < SEAM


def load_cage(obj):
    cb = bmesh.new()
    cb.from_mesh(obj.data)
    cb.transform(obj.matrix_world)
    cb.verts.ensure_lookup_table()
    cb.edges.ensure_lookup_table()
    cb.faces.ensure_lookup_table()
    return cb


class Chain:
    def __init__(self, idx, verts, closed):
        self.idx = idx
        self.verts = verts            # BMVerts in order (a loop does not repeat its first vertex)
        self.closed = closed
        self.cos = [v.co.copy() for v in verts]

    @property
    def n_edges(self):
        return len(self.verts) if self.closed else len(self.verts) - 1

    def segments(self):
        n = len(self.cos)
        for i in range(self.n_edges):
            yield self.cos[i], self.cos[(i + 1) % n]

    def extent(self):
        cos = self.full_loop()
        c = sum(cos, Vector()) / len(cos)
        return max((p - c).length for p in cos)

    def centre(self):
        return sum(self.cos, Vector()) / len(self.cos)

    def full_loop(self):
        """The loop as drawn with the mirror: an open seam-to-seam chain plus its mirror image."""
        if self.closed:
            return list(self.cos)
        back = [Vector((-p.x, p.y, p.z)) for p in reversed(self.cos[1:-1])]
        return list(self.cos) + back


def border_edges(cb):
    return [e for e in cb.edges if e.is_boundary and not (on_seam(e.verts[0].co) and on_seam(e.verts[1].co))]


def chains(cb):
    border = border_edges(cb)
    adj = defaultdict(list)
    for e in border:
        for v in e.verts:
            adj[v].append(e)
    seen, out = set(), []
    for e0 in border:
        if e0 in seen:
            continue
        comp, st = [], [e0]
        while st:
            e = st.pop()
            if e in seen:
                continue
            seen.add(e)
            comp.append(e)
            for v in e.verts:
                st += adj[v]
        vs = {v for e in comp for v in e.verts}
        ends = [v for v in vs if len(adj[v]) == 1]
        closed = not ends
        start = min(ends, key=lambda v: (v.co.z, v.co.y)) if ends else min(vs, key=lambda v: v.index)
        order, prev, cur = [start], None, start
        used = set()
        while True:
            nxt = [e for e in adj[cur] if e not in used]
            if not nxt:
                break
            e = nxt[0]
            used.add(e)
            w = e.other_vert(cur)
            if w is start:
                break
            order.append(w)
            cur = w
        if len(used) != len(comp) or any(len(adj[v]) > 2 for v in vs):
            raise SystemExit(f"[holes] border chain at {start.co} branches or is not simple")
        out.append(Chain(len(out), order, closed))
    return out


def cap_roles(chs):
    """{chain idx: role} for the openings filled by pattern."""
    head = [c for c in chs if c.centre().z > 1.2]
    roles = {}
    loops14 = sorted([c for c in head if c.closed and c.n_edges == 14], key=Chain.extent)
    if loops14:
        roles[loops14[0].idx] = "eye"
    mouth = sorted([c for c in head if not c.closed and c.centre().z < 1.37 and c.centre().y < -0.1],
                   key=Chain.extent)
    if len(mouth) >= 2:
        roles[mouth[0].idx] = "mouth"
    for c in head:
        if c.closed and c.n_edges == 4:
            roles[c.idx] = "quad"
    return roles


def inside_cap(p, ch, margin=0.0):
    """Is p inside the cap's loop, seen along the loop's own normal (and near its plane)?"""
    loop = ch.full_loop()
    c = sum(loop, Vector()) / len(loop)
    nrm = Vector()
    for a, b in zip(loop, loop[1:] + loop[:1]):
        nrm += (a - c).cross(b - c)
    if nrm.length < 1e-12:
        return False
    nrm.normalize()
    u = (loop[0] - c)
    u = (u - nrm * u.dot(nrm)).normalized()
    w = nrm.cross(u)
    d = p - c
    if abs(d.dot(nrm)) > 0.6 * ch.extent() + margin:
        return False
    x, y = d.dot(u), d.dot(w)
    poly = [((q - c).dot(u), (q - c).dot(w)) for q in loop]
    ins = False
    for (x1, y1), (x2, y2) in zip(poly, poly[1:] + poly[:1]):
        if (y1 > y) != (y2 > y) and x < x1 + (y - y1) * (x2 - x1) / (y2 - y1):
            ins = not ins
    return ins
