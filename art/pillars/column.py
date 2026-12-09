"""Column kits: the pieces every pillar kind is stacked from (art-brief.md), built from one
config per kind (kinds.py; the spire's is SPIRE below).

A piece is a loft of chamfered square rings (kitlib.Piece) plus straight box cuts subtracted by an
exact boolean (cut_boxes: the arch leg's track, the lintel's channel, the monolith's channels, the
mesa's and stump's bays). Pieces stand inside their class's R x R footprint and the game widens them
by zones (Kit.java): |x| < a never stretches (panels, channels, mid buttresses live there), past b
(the corner zone: chamfers, piers) shifts unchanged.

Slots: foot (the plinth, buried at the bottom), shaft sections (corner piers, recessed fields, a V
seam at each joint), collars (the glyph band set into them), cap (the top; flat where a turret may
stand). A config can replace any slot's maker or drop collars.
"""
import json
import math
import random

import bmesh
import bpy

import kitlib
from kitlib import Piece, chamfers, panel, set_props, top_socket


class Cfg:
    """One kind's numbers. CLASS: per width class R (the authored half width): the corner zone K
    (never stretched), the centre zone a (never stretched), pier width, field depth, base chamfer."""

    def __init__(self, name, CLASS, unit=3.0, sections=(2, 3, 4), seam=(0.15, 0.18), collar_h=(3.0, 4.2, 3.4),
                 foot_h=(5.0, 6.5, 8.0), cap_h=(3.0, 4.0, 2.6), band_d=0.22, socket=True, collars=True,
                 panels=True, cuts=None, makers=None, extra=None, lod1_field=True, gouges=True):
        self.name, self.CLASS, self.unit = name, CLASS, unit
        self.sections = tuple(unit * n for n in sections)
        self.seam_w, self.seam_d = seam
        self.collar_h, self.foot_h, self.cap_h = list(collar_h), list(foot_h), list(cap_h)
        self.band_d, self.socket, self.collars, self.panels = band_d, socket, collars, panels
        self.cuts = cuts or (lambda slot, R, h, lod: [])   # box cuts per piece: [(lo, hi, kind)]
        self.makers = makers or {}                         # slot -> maker(cfg, R, v, lod, rng)
        self.extra = extra or []                           # [(slot, heights)] more slots (the leaning head)
        self.lod1_field = lod1_field                       # False: LOD 1 shafts are plain (thin kinds)
        self.gouges = gouges                               # False: no worn-back corner stretches (huge kinds)

    def zones(self, R):
        return self.CLASS[R]["a"], R - self.CLASS[R]["K"]

    def s0(self, R):
        """The shaft's inset from the box: the most the outline may stand in (art-brief.md)."""
        return min(1.5, 0.08 * R)

    def field(self, R, scale=1.0):
        c = self.CLASS[R]
        return ([c["d"] * scale] * 4, c["pier"])

    def field1(self, R):
        """The field at LOD 1 (150-700 m): None on the thin kinds, whose recess is too shallow to see there."""
        return self.field(R) if self.lod1_field else None


def deg(x):
    return math.radians(x)


# ---- The standard pieces (the spire's) ---------------------------------------------------------

def shaft(c, R, H, v, lod, rng):
    """A shaft section H tall: corner piers, recessed fields between, a V seam at both ends (the
    game stacks sections, so each joint shows one full seam). v 0 plain; v 1 a tall panel where a
    fitting was torn off (1-2 sides); v 2 a conduit slot down the field (1-2 sides)."""
    cl = c.CLASS[R]
    s0 = c.s0(R)
    p = Piece(R)
    if lod == 1:
        # One plain prism, the same for every section and variant: the game merges a run of them.
        ch = chamfers(random.Random(R), cl["ch"], 0.0)
        p.ring(0, s0, ch, field=c.field1(R)).ring(H, s0, ch, field=c.field1(R))
        return p, p.build("tmp")
    rot = deg(rng.uniform(-0.5, 0.5))
    f = c.field(R)
    rings = [(0.0, s0 + c.seam_d, None), (c.seam_w, s0, None), (H - c.seam_w, s0, None), (H, s0 + c.seam_d, None)]
    if v == 1:
        rings += [(1.2, s0, None), (H - 1.2, s0, None)]
    elif v == 2:
        rings += [(0.6, s0, None), (H - 0.6, s0, None)]
    # Gouges on the weather corner: a stretch of the edge worn back.
    for _ in range(rng.choice((0, 1, 1, 2)) if c.gouges else 0):
        zc = rng.uniform(0.8, H - 2.5)
        L = rng.uniform(0.6, 1.8)
        rings += [(zc, s0, "chip-in"), (zc + L, s0, "chip-out")]
    rings.sort(key=lambda r: (r[0], r[2] == "chip-out"))
    base = chamfers(rng, cl["ch"])
    chip = False
    for z, inset, what in rings:
        ch = [x * (1 + rng.uniform(-0.12, 0.12)) for x in base]
        big = list(ch)
        big[0] = min(1.0, ch[0] + rng.uniform(0.35, 0.6))
        if what == "chip-in":
            p.ring(z, inset, ch, rot, f)
            chip = True
            p.ring(z, inset, big, rot, f)
        elif what == "chip-out":
            p.ring(z, inset, big, rot, f)
            chip = False
            p.ring(z, inset, ch, rot, f)
        else:
            p.ring(z, inset, big if chip else ch, rot, f)
    bm = p.build("tmp")
    if c.panels and v in (1, 2):
        sides = rng.sample([0, 1, 2, 3], rng.choice((1, 2)))
        if v == 1:
            panel(bm, 1.2, H - 1.2, min(cl["a"] - 0.2, 2.2), 0.4 + 0.05 * R / 4, sides)
        else:
            panel(bm, 0.6, H - 0.6, min(0.4 if R <= 4 else 0.6, cl["a"] * 0.6), 0.5, sides)
    return p, bm


def collar(c, R, v, lod, rng):
    """A collar touching the box faces, the glyph band set into it. v 0 one band between two
    lips; v 1 two bands; v 2 a ledge, then the band. The fields above and below end on it."""
    cl = c.CLASS[R]
    s0 = c.s0(R)
    hc = c.collar_h[v]
    p = Piece(R)
    f = c.field(R)
    BD = c.band_d
    ch = lambda: chamfers(rng, cl["ch"] * 1.15)
    if lod == 1:   # the band block alone: lips and the band's groove are under 1.2 m
        k = chamfers(rng, cl["ch"] * 1.15)
        p.ring(0, s0, k, field=c.field1(R)).ring(0, 0, k, band=(0, hc)).ring(hc, 0, k).ring(hc, s0, k, field=c.field1(R))
        return p, p.build("tmp")
    if v == 1:
        m = hc / 2
        p.ring(0, s0, ch(), field=f).ring(0, 0.3, ch()).ring(0.3, 0, ch()).ring(0.7, 0, ch())
        p.ring(0.7, BD, ch(), band=(0.7, m - 0.35)).ring(m - 0.35, BD, ch()).ring(m - 0.35, 0, ch())
        p.ring(m + 0.35, 0, ch()).ring(m + 0.35, BD, ch(), band=(m + 0.35, hc - 0.7)).ring(hc - 0.7, BD, ch())
        p.ring(hc - 0.7, 0, ch()).ring(hc - 0.3, 0, ch()).ring(hc, 0.3, ch()).ring(hc, s0, ch(), field=f)
    elif v == 2:
        ledge = s0 * 0.5
        p.ring(0, s0, ch(), field=f).ring(0, ledge, ch()).ring(0.8, ledge, ch()).ring(0.8, 0.25, ch()).ring(1.05, 0, ch())
        p.ring(1.4, 0, ch()).ring(1.4, BD, ch(), band=(1.4, hc - 0.7)).ring(hc - 0.7, BD, ch()).ring(hc - 0.7, 0, ch())
        p.ring(hc - 0.25, 0, ch()).ring(hc, 0.25, ch()).ring(hc, s0, ch(), field=f)
    else:
        p.ring(0, s0, ch(), field=f).ring(0, 0.3, ch()).ring(0.3, 0, ch()).ring(0.9, 0, ch())
        p.ring(0.9, BD, ch(), band=(0.9, hc - 0.9)).ring(hc - 0.9, BD, ch()).ring(hc - 0.9, 0, ch())
        p.ring(hc - 0.3, 0, ch()).ring(hc, 0.3, ch()).ring(hc, s0, ch(), field=f)
    return p, p.build("tmp")


def foot(c, R, v, lod, rng):
    """The plinth, touching the box, its bottom buried. v 0 a block with a lip; v 1 battered (its
    faces slope in); v 2 two steps. The fields start in its top part."""
    cl = c.CLASS[R]
    s0 = c.s0(R)
    hf = c.foot_h[v]
    p = Piece(R)
    f = c.field(R)
    ch = lambda: chamfers(rng, cl["ch"] * 1.3)
    if lod == 1:
        k = chamfers(rng, cl["ch"] * 1.3)
        z = hf * 0.55
        p.ring(0, 0, k).ring(z, 0, k).ring(z, s0, k, field=c.field1(R)).ring(hf, s0, k, field=c.field1(R))
        return p, p.build("tmp")
    if v == 0:
        z = hf * 0.55
        p.ring(0, 0, ch()).ring(z, 0, ch()).ring(z + 0.3, 0.3, ch()).ring(z + 0.3, s0, ch(), field=f).ring(hf, s0, ch(), field=f)
    elif v == 1:
        p.ring(0, 0, ch()).ring(hf * 0.2, 0, ch()).ring(hf * 0.8, s0 * 0.8, ch()).ring(hf * 0.8, s0, ch(), field=f).ring(hf, s0, ch(), field=f)
    else:
        z1, z2 = hf * 0.35, hf * 0.7
        p.ring(0, 0, ch()).ring(z1, 0, ch()).ring(z1, s0 * 0.4, ch()).ring(z2, s0 * 0.4, ch())
        p.ring(z2, s0, ch(), field=f).ring(hf, s0, ch(), field=f)
    return p, p.build("tmp")


def cap(c, R, v, lod, rng):
    """The capstone, flat on top (turrets stand there). v 0 a chamfered cornice; v 1 a cornice and
    a crowning block set back; v 2 a sloped shoulder. On the wider ones a ring groove round a flat
    middle the size of a turret's base (lod 0)."""
    cl = c.CLASS[R]
    s0 = c.s0(R)
    hc = c.cap_h[v]
    p = Piece(R)
    f = c.field(R)
    ch = lambda: chamfers(rng, cl["ch"] * 1.1)
    if lod == 1:
        k = chamfers(rng, cl["ch"] * 1.1)
        p.ring(0, s0, k, field=c.field1(R)).ring(0, 0, k).ring(hc, 0, k)
        return p, p.build("tmp", cap_top=True)
    if v == 1:
        crown = max(0.3, min(1.4, R - 3.7))
        p.ring(0, s0, ch(), field=f).ring(0, 0.25, ch()).ring(0.25, 0, ch()).ring(hc * 0.5, 0, ch())
        p.ring(hc * 0.5, crown, ch()).ring(hc - 0.25, crown, ch()).ring(hc, crown + 0.25, ch())
    elif v == 2:
        p.ring(0, s0, ch(), field=f).ring(hc * 0.35, 0, ch()).ring(hc - 0.3, 0, ch()).ring(hc, 0.3, ch())
    else:
        p.ring(0, s0, ch(), field=f).ring(0, 0.3, ch()).ring(0.3, 0, ch()).ring(hc - 0.4, 0, ch()).ring(hc, 0.4, ch())
    bm = p.build("tmp", cap_top=True)
    if c.socket and lod == 0 and R >= 7:
        top_socket(bm, border=0.6, groove=0.45, depth=0.35)
    return p, bm


# ---- Box cuts -----------------------------------------------------------------------------------

def side_box(side, t0, t1, n0, n1, z0, z1):
    """A box on one side (0 +x, 1 +y, 2 -x, 3 -y): t across the face, n along its outward normal
    (distance from the axis), z up. Returns (lo, hi) corners."""
    if side == 0:
        return (n0, t0, z0), (n1, t1, z1)
    if side == 2:
        return (-n1, -t1, z0), (-n0, -t0, z1)
    if side == 1:
        return (-t1, n0, z0), (-t0, n1, z1)
    return (t0, -n1, z0), (t1, -n0, z1)


def cut_boxes(bm, boxes):
    """Subtract axis-aligned boxes [(lo, hi, kind)] from the piece (exact boolean on throwaway
    objects; the face layers come through). Cut faces get `kind` (2 metal floor, 5 plain recess)."""
    if not boxes:
        return bm
    cut = bmesh.new()
    kind = cut.faces.layers.int.new("kind")
    seg = cut.faces.layers.int.new("seg")
    for lo, hi, k in boxes:
        vs = [cut.verts.new((x, y, z)) for z in (lo[2], hi[2]) for y in (lo[1], hi[1]) for x in (lo[0], hi[0])]
        for q in ((0, 2, 3, 1), (4, 5, 7, 6), (0, 1, 5, 4), (2, 6, 7, 3), (0, 4, 6, 2), (1, 3, 7, 5)):
            f = cut.faces.new([vs[i] for i in q])
            f[kind] = k
            f[seg] = -2
    bmesh.ops.recalc_face_normals(cut, faces=cut.faces)
    scene = bpy.context.scene.collection
    me_a, me_c = bpy.data.meshes.new("cut_base"), bpy.data.meshes.new("cut_box")
    bm.to_mesh(me_a)
    cut.to_mesh(me_c)
    bm.free()
    cut.free()
    a, cobj = bpy.data.objects.new("cut_base", me_a), bpy.data.objects.new("cut_box", me_c)
    scene.objects.link(a)
    scene.objects.link(cobj)
    m = a.modifiers.new("cut", "BOOLEAN")
    m.operation, m.object, m.solver = "DIFFERENCE", cobj, "EXACT"
    m.use_self = True
    ev = a.evaluated_get(bpy.context.evaluated_depsgraph_get())
    out = bmesh.new()
    out.from_mesh(ev.to_mesh())
    ev.to_mesh_clear()
    for o in (a, cobj):
        bpy.data.objects.remove(o)
    bpy.data.meshes.remove(me_a)
    bpy.data.meshes.remove(me_c)
    bmesh.ops.remove_doubles(out, verts=out.verts, dist=1e-4)
    bmesh.ops.dissolve_degenerate(out, edges=out.edges, dist=1e-4)
    # The boolean slices flat faces along its cut lines: merge coplanar pieces with the same tags.
    kl, sl = out.faces.layers.int["kind"], out.faces.layers.int["seg"]
    flat = [e for e in out.edges if len(e.link_faces) == 2
            and e.link_faces[0][kl] == e.link_faces[1][kl] and e.link_faces[0][sl] == e.link_faces[1][sl]
            and e.link_faces[0].normal.dot(e.link_faces[1].normal) > 0.99999]
    if flat:
        bmesh.ops.dissolve_edges(out, edges=flat, use_verts=True, use_face_split=False)
    out.normal_update()
    if len(out.faces) == 0:
        raise RuntimeError("cut_boxes: the boolean returned nothing (is the piece watertight?)")
    return out


# ---- Assembly -----------------------------------------------------------------------------------

STANDARD = {"foot": foot, "collar": collar, "cap": cap}


def assemble(root, c):
    """Build kit `c` into a collection under root: every class, LOD 0 and 1, every slot and
    variant. Returns the piece count."""
    kit = bpy.data.collections.new(c.name)
    root.children.link(kit)
    kit["unit"] = c.unit
    kit["far"] = json.dumps({f"{R:g}": c.CLASS[R]["ch"] for R in c.CLASS})
    lods = []
    for lod in range(2):   # the far LOD is the chamfered box itself, built by the game (Kit.java)
        col = bpy.data.collections.new(f"{c.name}_lod{lod}")
        kit.children.link(col)
        lods.append(col)
    count = 0
    for R in c.CLASS:
        a, b = c.zones(R)
        for lod in range(2):
            col = lods[lod]

            def emit(name, slot, h, v, maker, courses=0):
                nonlocal count
                rng = random.Random(f"{c.name}-{R}-{name}-0")
                p, bm = maker(rng)
                cuts = c.cuts(slot, R, h, lod)
                if cuts:
                    bm = cut_boxes(bm, cuts)
                obj = p.finish(bm, f"{c.name}_R{R:g}_{name}_lod{lod}", col)
                set_props(obj, kit=c.name, slot=slot, R=float(R), v=v, lod=lod, h=h, a=a, b=b, courses=courses)
                count += 1

            slots = [("foot", c.foot_h), ("cap", c.cap_h)] + ([("collar", c.collar_h)] if c.collars else []) + c.extra
            for slot, heights in slots:
                mk = c.makers.get(slot, STANDARD.get(slot))
                for v, h in enumerate(heights):
                    emit(f"{slot}_v{v}", slot, h, v, lambda r, v=v, mk=mk: mk(c, R, v, lod, r))
            mk = c.makers.get("shaft", shaft)
            for v in range(3):
                for H in c.sections:
                    emit(f"shaft{H:g}_v{v}", "shaft", H, v, lambda r, v=v, H=H: mk(c, R, H, v, lod, r), courses=int(H))
    return count


SPIRE = Cfg("spire", {4: dict(K=2.0, a=1.2, pier=1.2, d=0.3, ch=0.3),
                      7: dict(K=2.6, a=2.6, pier=1.7, d=0.45, ch=0.42),
                      11: dict(K=3.4, a=3.4, pier=2.2, d=0.6, ch=0.46)})
