"""Build the dogfight props into art/props/props.blend and export each to assets/models/<prop>.g3db.

    blender -b --factory-startup -P art/props/build.py

Ancient machinery like the pillars (art-brief.md), sized to what the game already draws and hits:
- turret: on a pillar top 2.5 m below its origin, inside the old 7 x 7 m base and 2 m dome; the
  ring of vents is its own material (the flak warning lights it, not the whole turret);
- barrel: 6 m along game z, centred (the game places and aims it), muzzle at game -z, a glowing bore;
- balloon: unit radius (the game scales it by the hit radius): a gored envelope (red, set by the
  game), a bronze cage and a glowing seed hanging in it;
- core: unit radius (scaled 4.5): a faceted relic in two bands;
- gyro: the core's and the beacon's turning rings, the scenery torus's size (mid radius 10.5 m,
  game XY plane), a flat band with teeth;
- shield: unit radius (scaled 12): hexagon cells with gaps, translucent;
- beam: a unit hexagonal column (the game scales it 400 m tall).

Each prop's first material is the one the game recolours (materials.get(0)); the others keep their
own colours. Blender Z up -> game Y up; Blender +Y -> game -Z (g3d.py).
"""
import math
import os
import sys

import bmesh
import bpy
from mathutils import Matrix, Vector

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, os.path.join(ROOT, "art", "common"))
import g3d  # noqa: E402

# Materials: id -> (diffuse, emissive, opacity). The first listed per prop is material 0 in the game.
# Detail maps (art/props/tile.py, from the designer's seed-3 picks via FLUX.2): a material gets its map
# in a model whose parts with that material carry UVs.
TEX = {"turret": "turret_detail", "balloon": "balloon_detail", "gyro": "ring", "silver": "silver_detail"}   # turret, balloon: bake.py

MATS = {
    "turret": ((0.55, 0.14, 0.1), (0, 0, 0), 1.0),
    "turretMetal": ((0.16, 0.14, 0.13), (0, 0, 0), 1.0),
    "turretGlow": ((0.2, 0.06, 0.03), (0, 0, 0), 1.0),
    "balloon": ((1.0, 0.2, 0.13), (0, 0, 0), 1.0),          # the game sets it (BALLOON); brighter red, 2026-12-08
    "balloonSeed": ((1.0, 0.82, 0.12), (0.22, 0.15, 0.0), 1.0),   # yellow gem, a low glow so its facets read
    "copper": ((0.5, 0.27, 0.15), (0, 0, 0), 1.0),          # old copper: the balloon's straps, crown, neck
    "copperDark": ((0.32, 0.18, 0.11), (0, 0, 0), 1.0),     # the strap recesses' floors
    "silver": ((0.48, 0.5, 0.53), (0, 0, 0), 1.0),         # the portholes and grilles (designer, 2026-12-08)
    "bronze": ((0.42, 0.3, 0.16), (0, 0, 0), 1.0),
    "core": ((1, 1, 1), (0, 0, 0), 1.0),
    "coreBand": ((0.2, 0.18, 0.16), (0, 0, 0), 1.0),
    "gyro": ((1, 1, 1), (0, 0, 0), 1.0),
    "shield": ((1, 1, 1), (0, 0, 0), 0.7),   # its cells' tint carries colour and opacity (shield_tint_at)
    "beam": ((1, 1, 1), (0, 0, 0), 0.4),
}


def frustum(bm, n, r0, r1, z0, z1, rot=0.0, apothem=False):
    """A closed n-sided frustum about z: radius r0 at z0, r1 at z1 (circumradius, or apothem)."""
    k = 1.0 / math.cos(math.pi / n) if apothem else 1.0
    rot += math.pi / n
    a = [bm.verts.new((r0 * k * math.cos(rot + 2 * math.pi * i / n), r0 * k * math.sin(rot + 2 * math.pi * i / n), z0)) for i in range(n)]
    b = [bm.verts.new((r1 * k * math.cos(rot + 2 * math.pi * i / n), r1 * k * math.sin(rot + 2 * math.pi * i / n), z1)) for i in range(n)]
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((a[i], a[j], b[j], b[i]))
    bm.faces.new(list(reversed(a)))
    bm.faces.new(b)
    return a + b


def stack(bm, n, profile, rot=0.0, apothem=True):
    """A solid of revolution (n-sided) through (radius, z) points bottom to top, closed at both ends."""
    k = 1.0 / math.cos(math.pi / n) if apothem else 1.0
    rot += math.pi / n
    rings = [[bm.verts.new((r * k * math.cos(rot + 2 * math.pi * i / n), r * k * math.sin(rot + 2 * math.pi * i / n), z))
              for i in range(n)] for r, z in profile]
    for a, b in zip(rings, rings[1:]):
        for i in range(n):
            j = (i + 1) % n
            q = [a[i], a[j], b[j], b[i]]
            if (q[0].co - q[3].co).length < 1e-6 and (q[1].co - q[2].co).length < 1e-6:
                continue
            bm.faces.new(q)
    bm.faces.new(list(reversed(rings[0])))
    bm.faces.new(rings[-1])


def box(bm, lo, hi, m=None):
    vs = [bm.verts.new((x, y, z)) for z in (lo[2], hi[2]) for y in (lo[1], hi[1]) for x in (lo[0], hi[0])]
    if m is not None:
        for v in vs:
            v.co = m @ v.co
    for q in ((0, 2, 3, 1), (4, 5, 7, 6), (0, 1, 5, 4), (2, 6, 7, 3), (0, 4, 6, 2), (1, 3, 7, 5)):
        bm.faces.new([vs[i] for i in q])


def band(bm, n, r_in, r_out, z0, z1):
    """A flat ring (rectangular section) about z."""
    revolve(bm, n, [(r_in, z0), (r_out, z0), (r_out, z1), (r_in, z1)])


def revolve(bm, n, profile):
    """A closed (r, z) section swept round z in n steps; the profile runs inner-bottom, outer-bottom,
    outer-top, inner-top like band's, so the faces point out."""
    rings = []
    for r, z in profile:
        rings.append([bm.verts.new((r * math.cos(2 * math.pi * i / n), r * math.sin(2 * math.pi * i / n), z)) for i in range(n)])
    k = len(profile)
    for s in range(k):
        a, b = rings[s], rings[(s + 1) % k]
        for i in range(n):
            j = (i + 1) % n
            bm.faces.new((a[i], a[j], b[j], b[i]))


def unwrap(bm, spec):
    """UVs in tiles, in the part's build space (before its turn). ("frame", S): each face its own plane,
    u along the level tangent, v up the face, S metres a tile, so courses run level all round a
    revolved shell and the faces' vertical edges read as joints. ("polar", n, S): about z, n tiles
    round the circle, v by radius on flat faces and by height on the rest (the gyro's slabs radial)."""
    bm.normal_update()
    layer = bm.loops.layers.uv.verify()
    for f in bm.faces:
        n = f.normal
        if spec[0] == "frame":
            S = spec[1]
            if abs(n.z) > 0.9:
                t, b = Vector((1, 0, 0)), Vector((0, 1, 0))
            else:
                t = Vector((0, 0, 1)).cross(n).normalized()
                b = n.cross(t).normalized()
            for l in f.loops:
                l[layer].uv = (l.vert.co.dot(t) / S, l.vert.co.dot(b) / S)
        else:
            _, tiles, S = spec
            c = f.calc_center_median()
            ac = math.atan2(c.y, c.x)
            for l in f.loops:
                co = l.vert.co
                a = ac + math.remainder(math.atan2(co.y, co.x) - ac, 2 * math.pi)
                v = math.hypot(co.x, co.y) if abs(n.z) > 0.7 else co.z
                l[layer].uv = (a / (2 * math.pi) * tiles, v / S)


def atlas(o):
    """One non-overlapping UV layout over the whole part (smart UV project), for a baked map (bake.py)."""
    for x in bpy.context.view_layer.objects:
        x.select_set(False)
    o.select_set(True)
    bpy.context.view_layer.objects.active = o
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(angle_limit=math.radians(50), island_margin=0.012, area_weight=0.0)
    bpy.ops.object.mode_set(mode="OBJECT")


LINE = 0.4   # an outline is its part's colour at this, unlit (the designer: darker, never black)


def outline(p, thickness):
    """Toon outlines for every part built so far: an inverted hull (the part pushed out along its
    vertex normals by thickness[material], faces reversed, so only its far side draws, round the
    silhouette) in material "<mat>Line", unlit at LINE x the part's colour (WorldShader toon)."""
    for o in list(p.objs):
        if o.get("noline"):
            continue
        mat = o["material"]
        bm = bmesh.new()
        bm.from_mesh(o.data)
        bm.normal_update()
        t = thickness[mat]
        for v in bm.verts:
            v.co += v.normal * t
        bmesh.ops.reverse_faces(bm, faces=bm.faces)
        me = bpy.data.meshes.new(f"{p.name}_{mat}Line")
        bm.to_mesh(me)
        bm.free()
        line = bpy.data.objects.new(f"{p.name}_{len(p.objs)}_{mat}Line", me)
        line["material"] = mat + "Line"
        line["uv"] = False
        line["tint"] = False
        p.col.objects.link(line)
        p.objs.append(line)
        if mat + "Line" not in MATS:
            d = MATS[mat][0]
            MATS[mat + "Line"] = ((0, 0, 0), tuple(LINE * x for x in d), 1.0)


class Prop:
    def __init__(self, name, col):
        self.name, self.col, self.objs = name, col, []

    def part(self, mat, build, matrix=None, recalc=True, uv=None):
        bm = bmesh.new()
        build(bm)
        if uv is not None and uv[0] != "atlas":
            unwrap(bm, uv)
        if matrix is not None:
            bmesh.ops.transform(bm, matrix=matrix, verts=bm.verts)
        if recalc:   # closed solids only: a loose face (the shield's cells) keeps the winding it was built with
            bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
        me = bpy.data.meshes.new(f"{self.name}_{mat}")
        bm.to_mesh(me)
        bm.free()
        o = bpy.data.objects.new(f"{self.name}_{len(self.objs)}_{mat}", me)
        o["material"] = mat
        o["uv"] = uv is not None
        self.col.objects.link(o)
        if uv is not None and uv[0] == "atlas":
            atlas(o)
        self.objs.append(o)
        return o


# ---- The props ---------------------------------------------------------------------------------

def oriented(direction, at):
    """A matrix putting a part built about +z onto `at`, its +z along `direction` (fixtures on a curved shell)."""
    d = Vector(direction).normalized()
    return Matrix.Translation(Vector(at)) @ d.to_track_quat("Z", "Y").to_matrix().to_4x4()


def turret(p):
    # The designer's pick (2026-12-08): ComfyUI refine, seed 3; its surface comes from the detail maps (TEX).
    def body(bm):
        # Plinth on the pillar top (z -2.5): a thick octagonal step and a narrower one (faces on the axes).
        stack(bm, 8, [(3.45, -2.5), (3.45, -1.75), (3.2, -1.75), (3.2, -1.15), (2.9, -1.15)])
        # The drum (a groove for the vents) and a dome laid in courses: each course steps in a little.
        stack(bm, 16, [(2.6, -1.15), (2.6, -0.35), (2.45, -0.35), (2.45, -0.05), (2.6, -0.05), (2.6, 0.35),
                       (2.52, 0.35), (2.32, 0.8), (2.26, 0.8), (1.96, 1.25), (1.9, 1.25), (1.46, 1.62),
                       (1.4, 1.62), (0.95, 1.9), (0.95, 1.95)])
    p.part("turret", body, uv=("atlas",))

    def metal(bm):
        for k in range(4):
            m = Matrix.Rotation(math.pi / 4 + k * math.pi / 2, 4, "Z")
            box(bm, (2.05, -0.26, -1.15), (2.9, 0.26, 0.6), m)        # iron fin, plinth to the dome
            box(bm, (2.88, -0.19, -0.95), (2.98, 0.19, -0.55), m)     # its bolt plate
        stack(bm, 16, [(1.05, 1.75), (1.05, 2.05), (0.85, 2.2)])     # the collar round the lens
        for k in range(16):   # rivets above and below the vent band
            m = Matrix.Rotation((k + 0.5) * math.pi / 8, 4, "Z")
            if k % 4 in (1, 2):
                box(bm, (2.58, -0.05, -0.72), (2.67, 0.05, -0.62), m)
                box(bm, (2.58, -0.05, 0.13), (2.67, 0.05, 0.23), m)
    p.part("turretMetal", metal)

    def vents(bm):
        # The vent strip in the groove and eight square windows across it (the warning lights them).
        stack(bm, 16, [(2.5, -0.33), (2.5, -0.07)])
        for k in range(8):
            m = Matrix.Rotation(k * math.pi / 4 + math.pi / 8, 4, "Z")
            box(bm, (2.48, -0.2, -0.43), (2.72, 0.2, 0.03), m)
    p.part("turretGlow", vents)

    def lens(bm):
        stack(bm, 12, [(0.55, 2.2), (0.55, 2.3), (0.35, 2.42), (0.15, 2.46)])
    p.part("bronze", lens)


def barrel(p):
    # Built along z (breech -3, muzzle +3), then turned so z -> Blender +y = game -z (the muzzle out).
    turn = Matrix.Rotation(-math.pi / 2, 4, "X")

    def tube(bm):
        stack(bm, 12, [(0.34, -3.0), (0.34, 2.25)])
    p.part("turret", tube, turn)

    def fittings(bm):
        stack(bm, 12, [(0.46, -3.0), (0.46, -2.2), (0.38, -2.05)])   # breech
        stack(bm, 12, [(0.42, -0.4), (0.42, 0.1)])                     # the dark band
    p.part("turretMetal", fittings, turn)

    def bore(bm):
        stack(bm, 12, [(0.24, 2.98), (0.24, 3.0)])
    p.part("turretGlow", bore, turn)

    def brake(bm):
        # The brass muzzle: ribbed (raised rings), as in the pick.
        prof = [(0.4, 2.2)]
        for z in (2.25, 2.45, 2.65, 2.85):
            prof += [(0.46, z), (0.46, z + 0.1), (0.41, z + 0.1), (0.41, z + 0.2)]
        prof[-1] = (0.41, 2.98)
        stack(bm, 12, prof)
    p.part("bronze", brake, turn)


def strap_segment(bm, h, m):
    """One segment of a balloon strap, local x out (0.05 thick), y across (0.13), z along (+-h): the
    designer's own edit (2026-12-08, art/backup/showcase_your_save_1927_bevel.blend, on one strap,
    measured and made the same for all): the two outer long edges bevelled 0.022 and a recessed panel
    (0.064 wide, 0.042 short of each end, 0.034 deep) in the outer face."""
    t, w, bev = 0.025, 0.065, 0.022
    iy, iz, floor = 0.032, h - 0.042, -0.009
    prof = [(-t, -w), (t - bev, -w), (t, -w + bev), (t, w - bev), (t - bev, w), (-t, w)]
    lo = [bm.verts.new(m @ Vector((x, y, -h))) for x, y in prof]
    hi = [bm.verts.new(m @ Vector((x, y, h))) for x, y in prof]
    n = len(prof)
    for i in range(n):
        if i == 2:
            continue   # the outer face (C-D): built round the recess below
        j = (i + 1) % n
        bm.faces.new((lo[i], lo[j], hi[j], hi[i]))
    bm.faces.new(list(reversed(lo)))
    bm.faces.new(hi)
    rim = [bm.verts.new(m @ Vector((t, y, z))) for y, z in ((-iy, -iz), (iy, -iz), (iy, iz), (-iy, iz))]
    bot = [bm.verts.new(m @ Vector((floor, y, z))) for y, z in ((-iy, -iz), (iy, -iz), (iy, iz), (-iy, iz))]
    outer = [lo[2], lo[3], hi[3], hi[2]]   # (y -, z -), (y +, z -), (y +, z +), (y -, z +): same order as rim
    for i in range(4):
        j = (i + 1) % 4
        bm.faces.new((outer[i], outer[j], rim[j], rim[i]))   # the frame round the recess
        bm.faces.new((rim[i], rim[j], bot[j], bot[i]))       # the recess walls
    bm.faces.new(bot)                                         # its floor


def strap_floor(bm, h, m):
    """The recess floor's darker plate (copperDark), so the indent reads under flat toon light."""
    iy, iz = 0.0315, h - 0.0425
    box(bm, (-0.009, -iy, -iz), (-0.006, iy, iz), m)


def tint(o, colour):
    """A per-corner colour multiplier "tint" (exported as COLOR; WorldShader's toon kinds multiply the
    material colour by it): colour(face, corner positions) -> one (r, g, b) per corner."""
    me = o.data
    attr = me.color_attributes.new("tint", "FLOAT_COLOR", "CORNER")
    for poly in me.polygons:
        cos = [me.vertices[me.loops[li].vertex_index].co for li in poly.loop_indices]
        for li, c in zip(poly.loop_indices, colour(poly, cos)):
            attr.data[li].color = tuple(c) if len(c) == 4 else (*c, 1.0)   # alpha: the toon kinds' opacity too
    o["tint"] = True
    return o


RUST = (0.5, 0.37, 0.27)   # x copper (0.5, 0.27, 0.15) = dark rust (0.25, 0.1, 0.04)


def rust(base, span):
    """Dark rust where the copper sits on the envelope, clean copper outward (designer, 2026-12-08):
    by distance from the balloon's centre, full rust at `base`, none `span` further out."""
    def colour(poly, cos):
        out = []
        for co in cos:
            d = ((co - Vector((0, 0, BALLOON_C))).length - base) / span
            d = min(1.0, max(0.0, d))
            k = 1.0 - d * d * (3 - 2 * d)
            out.append(tuple(1.0 + (r - 1.0) * k for r in RUST))
        return out
    return colour


OXIDE = (0.3, 0.33, 0.33)   # x silver = dark tarnish, faintly green-grey


def islands(me):
    """Each vertex's connected piece, as a list of vertex-index lists."""
    adj = {v.index: set() for v in me.vertices}
    for e in me.edges:
        a, b = e.vertices
        adj[a].add(b)
        adj[b].add(a)
    seen, out = set(), []
    for v in me.vertices:
        if v.index in seen:
            continue
        comp, stack = [v.index], [v.index]
        seen.add(v.index)
        while stack:
            for w in adj[stack.pop()]:
                if w not in seen:
                    seen.add(w)
                    stack.append(w)
                    comp.append(w)
        out.append(comp)
    return out


def oxidise(o):
    """Silver with dark oxidation (designer, 2026-12-08; "still too shiny ... a similar gradient to the
    copper"): like the copper's rust, each piece is tarnished darkest where it sits on the paper and fades
    over its whole height to clean metal only at its outermost faces; whole faces tarnished a little more
    at random. A per-corner tint; the dirt on top is a map (dirt_map)."""
    import random
    rng = random.Random("silver")
    me = o.data
    centre = Vector((0, 0, BALLOON_C))
    span = {}
    for comp in islands(me):
        ds = [(me.vertices[i].co - centre).length for i in comp]
        for i in comp:
            span[i] = (min(ds), max(ds))

    def colour(poly, cos):
        out = []
        face = rng.random() ** 2 * 0.35
        for li in poly.loop_indices:
            vi = me.loops[li].vertex_index
            lo, hi = span[vi]
            d = min(1.0, max(0.0, ((me.vertices[vi].co - centre).length - lo) / max(hi - lo, 1e-4)))
            k = 0.9 * (1.0 - d * d * (3 - 2 * d))
            k = max(k, face)
            out.append(tuple(1.0 + (x - 1.0) * k for x in OXIDE))
        return out
    return tint(o, colour)


def porthole_split():
    """The designer's decor mesh (art/props/balloon_decor.blend) as two meshes (designer, 2026-12-08: "add
    bevel on the rings and make the holes the same texture as the balloon"): the metal, each porthole's
    two top rims (outer and inner) bevelled at a fifth of its ring's width in two segments; and the holes,
    each porthole's recessed disc (its outermost 10-gon), to be drawn in the envelope's paper."""
    with bpy.data.libraries.load(os.path.join(HERE, "balloon_decor.blend")) as (src, dst):
        dst.meshes = ["balloon_decor"]
    src_me = dst.meshes[0]
    bm = bmesh.new()
    bm.from_mesh(src_me)
    bpy.data.meshes.remove(src_me)
    hole = bm.faces.layers.int.new("hole")
    centre = Vector((0, 0, BALLOON_C))
    seen, bevels = set(), []
    for v0 in bm.verts:
        if v0 in seen:
            continue
        comp, stack = [v0], [v0]
        seen.add(v0)
        while stack:
            for e in stack.pop().link_edges:
                w = e.verts[1] if e.verts[0] in seen else e.verts[0]
                if w not in seen:
                    seen.add(w)
                    stack.append(w)
                    comp.append(w)
        faces = {f for v in comp for f in v.link_faces}
        caps = [f for f in faces if len(f.verts) == 10]
        if len(caps) != 2:
            continue   # a grille
        glass = max(caps, key=lambda f: (f.calc_center_median() - centre).length)
        glass[hole] = 1
        c = glass.calc_center_median()
        axis = glass.normal.copy()
        if axis.dot(c - centre) < 0:
            axis.negate()
        h = {v: (v.co - c).dot(axis) for v in comp}
        top = max(h.values())
        rim = {v for v in comp if h[v] > top - 1e-4}
        radii = [((v.co - c) - axis * h[v]).length for v in rim]
        edges = list({e for v in rim for e in v.link_edges if e.verts[0] in rim and e.verts[1] in rim})
        bevels.append((edges, 0.2 * (max(radii) - min(radii))))
    for edges, off in bevels:
        bmesh.ops.bevel(bm, geom=edges, offset=off, offset_type="OFFSET", segments=2, profile=0.5,
                        affect="EDGES", clamp_overlap=True)
    glass_bm = bm.copy()
    bmesh.ops.delete(glass_bm, geom=[f for f in glass_bm.faces if not f[glass_bm.faces.layers.int["hole"]]], context="FACES")
    bmesh.ops.delete(bm, geom=[f for f in bm.faces if f[hole]], context="FACES_ONLY")
    out = []
    for b, name in ((bm, "decor_metal"), (glass_bm, "decor_glass")):
        me = bpy.data.meshes.new(name)
        b.to_mesh(me)
        b.free()
        out.append(me)
    print("PORTHOLES", len(bevels), "bevelled,", len(out[1].polygons), "holes in paper")
    return out


def paper_uvs(o, envelope):
    """UVs for the porthole holes: each corner takes the envelope's UV under it (nearest point on the
    envelope, interpolated in its triangle), so a hole shows the paper the porthole sits on. Drawn without
    an outline."""
    from mathutils.bvhtree import BVHTree
    from mathutils.geometry import barycentric_transform
    em = envelope.data
    em.calc_loop_triangles()
    tris = list(em.loop_triangles)
    tree = BVHTree.FromPolygons([v.co for v in em.vertices], [t.vertices for t in tris])
    euv = em.uv_layers.active.data
    me = o.data
    layer = me.uv_layers.new(name="UVMap")
    for loop in me.loops:
        co = me.vertices[loop.vertex_index].co
        hit, _, i, _ = tree.find_nearest(co)
        t = tris[i]
        a, b, c = (em.vertices[v].co for v in t.vertices)
        ua, ub, uc = (Vector((*euv[li].uv, 0)) for li in t.loops)
        layer.data[loop.index].uv = barycentric_transform(hit, a, b, c, ua, ub, uc).xy
    o["uv"] = True
    o["noline"] = True
    return o


def write_png(path, rgb, res):
    """An 8-bit RGB PNG (RGB, never one channel: libGDX loads that as alpha only)."""
    import struct, zlib
    raw = b"".join(b"\0" + bytes(rgb[y * res * 3:(y + 1) * res * 3]) for y in range(res))

    def chunk(t, d):
        c = struct.pack(">I", len(d)) + t + d
        return c + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", res, res, 8, 2, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def dirt_map(o, name, res=512):
    """Dirt over the silver (designer, 2026-12-08: "add a noise dirt on top"): grime patches and fine
    specks from 3D noise at each texel's model-space point, so it runs across seams; written as the
    toon detail map (R: 0.5 = clean, darker = dirt; G 0.5 = no shade). Texels off the islands hold the
    mean, so mipmaps don't bleed a light rim."""
    from mathutils import noise
    me = o.data
    me.calc_loop_triangles()
    uv = me.uv_layers.active.data
    grid = [None] * (res * res)
    for tri in me.loop_triangles:
        t = [Vector(uv[li].uv) * res for li in tri.loops]
        p = [me.vertices[v].co for v in tri.vertices]
        x0, x1 = int(max(0, min(q.x for q in t) - 1)), int(min(res - 1, max(q.x for q in t) + 1))
        y0, y1 = int(max(0, min(q.y for q in t) - 1)), int(min(res - 1, max(q.y for q in t) + 1))
        den = (t[1].y - t[2].y) * (t[0].x - t[2].x) + (t[2].x - t[1].x) * (t[0].y - t[2].y)
        if abs(den) < 1e-12:
            continue
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                cx, cy = x + 0.5, y + 0.5
                a = ((t[1].y - t[2].y) * (cx - t[2].x) + (t[2].x - t[1].x) * (cy - t[2].y)) / den
                b = ((t[2].y - t[0].y) * (cx - t[2].x) + (t[0].x - t[2].x) * (cy - t[2].y)) / den
                c = 1 - a - b
                if min(a, b, c) < -0.02:   # a texel's width past the edge: no seams in the filtering
                    continue
                grid[y * res + x] = p[0] * a + p[1] * b + p[2] * c
    vals = []
    for q in grid:
        if q is None:
            vals.append(None)
            continue
        grime = noise.fractal(q * 9.0 + Vector((5.3, 1.7, 8.1)), 0.6, 2.0, 4)        # broad patches
        speck = noise.noise(q * 70.0 + Vector((2.2, 9.4, 4.6)))                     # fine flecks
        g = min(1.0, max(0.0, grime * 0.9 + 0.35))
        r = 0.5 * (1.0 - 0.5 * g) - (0.12 if speck > 0.35 else 0.0)
        vals.append(max(0.0, r))
    have = [v for v in vals if v is not None]
    mean = sum(have) / len(have)
    rgb = bytearray(res * res * 3)
    for k, v in enumerate(vals):
        r = mean if v is None else v
        row, col = divmod(k, res)
        o3 = ((res - 1 - row) * res + col) * 3   # PNG rows top-down; Blender's v up
        rgb[o3] = rgb[o3 + 2] = int(round(r * 255))
        rgb[o3 + 1] = 128
    write_png(os.path.join(ROOT, "assets", "models", name + ".png"), rgb, res)
    print("DIRT", name, f"{len(have) / len(vals):.0%} of texels on the pieces, mean {mean:.2f}")


def facets(seed):
    """The gem (designer, 2026-12-08): "orange gradient in every flat plane, any direction, like light
    reflecting differently in every part": each facet its own direction across it, from the gem's yellow
    at one side to orange at the other, its own strength."""
    import random
    rng = random.Random(seed)

    def colour(poly, cos):
        n = poly.normal
        a = n.orthogonal().normalized()
        b = n.cross(a)
        ang = rng.uniform(0, 2 * math.pi)
        d = a * math.cos(ang) + b * math.sin(ang)
        s = [co.dot(d) for co in cos]
        lo, hi = min(s), max(s)
        k = rng.uniform(0.55, 1.0)
        out = []
        for v in s:
            t = (v - lo) / (hi - lo) if hi > lo else 0.5
            t *= k
            out.append((1.0, 1.0 - 0.5 * t, 1.0 - 0.85 * t))   # yellow (1, .82, .12) -> orange (1, .41, .02)
        return out
    return colour


BALLOON_C, BALLOON_R = 0.18, 0.76   # the envelope's centre height and radius (unit hit sphere)


def balloon(p):
    def on_shell(az, el, lift=0.0):
        d = Vector((math.cos(el) * math.cos(az), math.cos(el) * math.sin(az), math.sin(el)))
        return d, Vector((0, 0, BALLOON_C)) + d * (BALLOON_R * math.cos(math.pi / 12) + lift)

    def envelope(bm):
        # 12 gores in 8 rows of panels, the big crystal hanging under it.
        prof = []
        for i in range(9):
            a = -math.pi / 2 + math.pi * i / 8
            prof.append((max(0.001, BALLOON_R * math.cos(a)), BALLOON_C + BALLOON_R * math.sin(a)))
        prof[0] = (0.12, prof[0][1])
        prof[-1] = (0.08, prof[-1][1])
        stack(bm, 12, prof, apothem=False)
    p.part("balloon", envelope, uv=("atlas",))

    def strap_frames():
        """(half length, matrix) of every strap segment: six straps on the gore seams, eight segments each."""
        rr = BALLOON_R + 0.02
        for k in range(6):
            m = Matrix.Rotation(k * math.pi / 3 + math.pi / 12, 4, "Z")
            for i in range(8):
                a0 = -math.pi / 2 + math.pi * i / 8 + 0.05
                a1 = -math.pi / 2 + math.pi * (i + 1) / 8 - 0.05
                r0, z0 = rr * math.cos(a0), BALLOON_C + rr * math.sin(a0)
                r1, z1 = rr * math.cos(a1), BALLOON_C + rr * math.sin(a1)
                d = Vector((r1 - r0, 0, z1 - z0))
                L = d.length
                rm = Matrix.Translation(Vector(((r0 + r1) / 2, 0, (z0 + z1) / 2))) @ Matrix.Rotation(math.atan2(d.x, d.z), 4, "Y")
                yield L / 2 + 0.05, m @ rm

    def cage(bm):
        # The straps (bevelled, a recessed panel in each segment), a crown, the neck the crystal hangs from.
        for h, mm in strap_frames():
            strap_segment(bm, h, mm)
        stack(bm, 12, [(0.22, 0.9), (0.22, 0.95), (0.12, 0.97)])        # crown
        stack(bm, 12, [(0.12, -0.7), (0.2, -0.62), (0.2, -0.55)])       # neck
        stack(bm, 6, [(0.13, -0.73), (0.13, -0.69)], apothem=False)      # the crystal's cap
    tint(p.part("copper", cage), rust(BALLOON_R - 0.005, 0.05))

    def seed(bm):
        # The amber crystal: a long six-sided point hanging under the neck.
        # Eight sides in four rings of facets at different slopes, so its mirror breaks into facets (reflective).
        # The designer's own edit (showcase, 2026-12-08, art/backup/showcase_your_edit_1906.blend): twice as
        # long, 0.77 as wide, hanging lower: z' = 0.5948 + 2.0601 z, r' = 0.7673 r; then raised 0.1523 to meet
        # the neck (their second edit, art/backup/showcase_your_save_1916.blend). Its tip reaches 1.29 below
        # the centre, so the balloon's hit sphere reaches that far (Dogfight.BALLOON_REACH).
        prof = [(0.001, -0.99), (0.11, -0.9), (0.17, -0.84), (0.17, -0.8), (0.13, -0.755), (0.09, -0.72)]
        stack(bm, 8, [(r * 0.7673, 0.7471 + 2.0601 * z) for r, z in prof], apothem=False)
    tint(p.part("balloonSeed", seed), facets("gem"))

    # The portholes and vent grilles where the designer placed them by hand (2026-12-08: five portholes,
    # one smaller, two grilles, some turned; art/backup/showcase_your_save_1946_decor.blend), kept as
    # their own mesh: edit art/props/balloon_decor.blend (mesh "balloon_decor", model space) to move them.
    metal, glass = porthole_split()
    dirt_map(oxidise(p.part("silver", lambda bm: bm.from_mesh(metal), uv=("atlas",))), "silver_detail")
    hole = p.part("balloon", lambda bm: bm.from_mesh(glass), recalc=False)
    paper_uvs(hole, next(o for o in p.objs if o["material"] == "balloon" and o.data.uv_layers))

    def floors(bm):
        for h, mm in strap_frames():
            strap_floor(bm, h, mm)
    tint(p.part("copperDark", floors), rust(BALLOON_R - 0.005, 0.05))
    outline(p, {"balloon": 0.012, "copper": 0.007, "copperDark": 0.006, "silver": 0.006, "balloonSeed": 0.006})


def core(p):
    def crystal(bm):
        # An uneven gem: 80 facets, each corner pushed in or out a little (seeded).
        import random
        rng = random.Random("core-gem")
        bmesh.ops.create_icosphere(bm, subdivisions=2, radius=0.7)
        for v in bm.verts:
            v.co *= rng.uniform(0.88, 1.1)
    p.part("core", crystal)

    def clamps(bm):
        # Two dark clamps on the gem where the rings' bars cross it.
        for s in (-1, 1):
            stack(bm, 8, [(0.22, s * 0.7 - 0.08), (0.22, s * 0.7 + 0.08)])
    p.part("coreBand", clamps)


def gyro(p):
    # The scenery torus is game XY (mid 10.5 m, tube 1.5): Blender XZ, about Blender Y.
    # The pick's ring: a wide flat band between a thick inner lip and an outer rim, plates on its faces.
    turn = Matrix.Rotation(math.pi / 2, 4, "X")

    def ring(bm):
        band(bm, 48, 8.9, 11.4, -0.6, 0.6)
        # The designer's edit (2026-12-08, art/backup/showcase_your_save_2040.blend): the inner lip's inner
        # edges chamfered 0.16; the outer rim's outer edges chamfered 0.16 and a groove 0.23 deep round its
        # outer face between them (measured off-centre by hand, -0.56/+0.61: centred here at 0.58).
        c = 0.159
        revolve(bm, 48, [(8.4 + c, -0.95), (8.95, -0.95), (8.95, 0.95), (8.4 + c, 0.95),
                         (8.4, 0.95 - c), (8.4, -0.95 + c)])                                  # inner lip
        revolve(bm, 48, [(11.35, -0.85), (11.9 - c, -0.85), (11.9, -0.85 + c), (11.9, -0.58), (11.671, -0.57),
                         (11.671, 0.57), (11.9, 0.58), (11.9, 0.85 - c), (11.9 - c, 0.85), (11.35, 0.85)])   # outer rim
        for k in range(6):   # raised plates on both faces
            m = Matrix.Rotation(k * math.pi / 3 + 0.3, 4, "Z")
            box(bm, (9.4, -0.7, 0.6), (10.9, 0.7, 0.75), m)
            box(bm, (9.4, -0.7, -0.75), (10.9, 0.7, -0.6), m)
        for k in range(8):   # tabs inside the lip
            m = Matrix.Rotation(k * math.pi / 4 + math.pi / 8, 4, "Z")
            box(bm, (7.9, -0.35, -0.6), (8.45, 0.35, 0.6), m)
        # The bar across the ring the gem hangs on (the two rings turn, so their bars cross it).
        box(bm, (-8.5, -0.32, -0.28), (8.5, 0.32, 0.28))
    p.part("gyro", ring, turn, uv=("polar", 6, 10.6))


# The shield's cells (designer, 2026-12-08: "the same toon shader and gradient mentality as the balloon, a
# greenish hue to the outside of the hexagons like emerald"; then "more gradient, it's too sharp a hue"):
# rings out from each cell's middle, an RGBA tint at each (the game draws the shield white, so the tint is
# its colour): pale mint and nearly clear in the middle, easing to emerald and solid toward the edge, then
# shading on into a darker emerald at the edge, the cell's toon line, with no hard step anywhere.
EMERALD = (0.2, 0.85, 0.5)
SHIELD_MID = (0.72, 1.0, 0.85, 0.08)       # the middle: pale mint, nearly clear
SHIELD_EMERALD = (*EMERALD, 0.75)
SHIELD_EDGE = (0.08, 0.42, 0.24, 0.95)     # the edge: darker emerald, solid
SHIELD_FRACS = [0.0, 0.3, 0.5, 0.65, 0.77, 0.87, 0.94, 1.0]   # rings, as fractions of the way to a corner


def shield_tint_at(f):
    """The tint at a fraction f of the way out: mint to emerald eased over 0.1-0.85, emerald to the
    darker edge eased over 0.8-1."""
    def ease(a, b, x):
        t = min(1.0, max(0.0, (x - a) / (b - a)))
        return t * t * (3 - 2 * t)
    g, e = ease(0.1, 0.85, f), ease(0.8, 1.0, f)
    c = [m + (q - m) * g for m, q in zip(SHIELD_MID, SHIELD_EMERALD)]
    return tuple(x + (y - x) * e for x, y in zip(c, SHIELD_EDGE))


def shield(p):
    def cells(bm):
        # The dual of an icosphere: 12 pentagons and the rest hexagons, each shrunk toward its middle.
        ico = bmesh.new()
        bmesh.ops.create_icosphere(ico, subdivisions=3, radius=1.0)   # Blender counts the icosahedron as 1
        ico.faces.ensure_lookup_table()
        ringno = bm.verts.layers.int.new("ring")    # which SHIELD_FRACS entry a vertex is
        for v in ico.verts:
            fs = list(v.link_faces)
            n = v.co.normalized()
            cs = [f.calc_center_median().normalized() for f in fs]
            t = n.orthogonal().normalized()
            u = n.cross(t)
            cs.sort(key=lambda c: math.atan2(c.dot(u), c.dot(t)))
            mid = sum(cs, Vector()) / len(cs)
            corners = [mid + (c - mid) * 0.86 for c in cs]

            def ring(f, no):
                vs = [bm.verts.new((mid + (c - mid) * f).normalized()) for c in corners]
                for x in vs:
                    x[ringno] = no
                return vs
            centre = bm.verts.new(mid.normalized())
            centre[ringno] = 0
            rings = [ring(f, no + 1) for no, f in enumerate(SHIELD_FRACS[1:])]
            k = len(corners)
            for i in range(k):   # the middle's fan, then a band of quads between each pair of rings
                j = (i + 1) % k
                bm.faces.new((centre, rings[0][i], rings[0][j]))
                for a, b in zip(rings, rings[1:]):
                    bm.faces.new((a[i], b[i], b[j], a[j]))
        ico.free()

    o = p.part("shield", cells, recalc=False)
    shield_tint(o)


def shield_tint(o):
    """Each corner's tint by the ring its vertex was built in (the "ring" attribute cells() writes)."""
    me = o.data
    ring = me.attributes["ring"].data

    def colour(poly, cos):
        out = []
        for li in poly.loop_indices:
            no = ring[me.loops[li].vertex_index].value
            out.append(shield_tint_at(SHIELD_FRACS[no]))
        return out
    tint(o, colour)
    me.attributes.remove(me.attributes["ring"])


def beam(p):
    def column(bm):
        stack(bm, 6, [(0.5, -0.5), (0.5, 0.5)])
    p.part("beam", column)


PROPS = {"turret": turret, "barrel": barrel, "balloon": balloon, "core": core, "gyro": gyro, "shield": shield, "beam": beam}


def arrays(o):
    """Indexed (vertices, indices): position, flat normal, and UV if the part has them; Blender
    (x, y, z) -> game (x, z, -y); v flipped to libGDX's top-down rows."""
    me = o.data
    me.calc_loop_triangles()
    layer = me.uv_layers.active if o["uv"] else None
    tint = me.color_attributes.get("tint") if o.get("tint") else None
    verts, index, lookup = [], [], {}
    stride = 6 + (4 if tint else 0) + (2 if layer else 0)
    for tri in me.loop_triangles:
        n = tri.normal
        for li in tri.loops:
            p = me.vertices[me.loops[li].vertex_index].co
            t = tuple(layer.data[li].uv) if layer else ()
            c = tuple(tint.data[li].color) if tint else ()
            key = tuple(round(x, 5) for x in (*p, *t)) + tuple(round(x, 4) for x in (*n, *c))
            k = lookup.get(key)
            if k is None:
                k = len(verts) // stride
                lookup[key] = k
                verts += [p.x, p.z, -p.y, n.x, n.z, -n.y] + list(c) + ([t[0], 1.0 - t[1]] if layer else [])
            index.append(k)
    if len(verts) // stride > 65535:
        raise ValueError(f"{o.name}: G3D indices are 16-bit")
    return verts, index


def export(name, objs):
    mats = []
    for o in objs:
        if o["material"] not in mats:
            mats.append(o["material"])
    meshes, nodes, tris = [], [], 0
    for o in objs:
        pn, index = arrays(o)
        part = o.name + "_part"
        attrs = ["POSITION", "NORMAL"] + (["COLOR"] if o.get("tint") else []) + (["TEXCOORD0"] if o["uv"] else [])
        meshes.append({"attributes": attrs, "vertices": [float(round(v, 5)) for v in pn],
                       "parts": [{"id": part, "type": "TRIANGLES", "indices": [i - 65536 if i > 32767 else i for i in index]}]})
        nodes.append({"id": o.name, "parts": [{"meshpartid": part, "materialid": o["material"]}]})
        tris += len(index) // 3
    materials = []
    for m in mats:
        d, e, a = MATS[m]
        mat = {"id": m, "diffuse": [float(x) for x in d], "emissive": [float(x) for x in e]}
        if a < 1.0:
            mat["opacity"] = float(a)
        if m in TEX and any(o["uv"] and o["material"] == m for o in objs):
            mat["textures"] = [{"id": TEX[m], "filename": TEX[m] + ".png", "type": "DIFFUSE"}]
        materials.append(mat)
    model = {"version": g3d.VERSION, "id": "", "meshes": meshes, "materials": materials, "nodes": nodes, "animations": []}
    path = os.path.join(ROOT, "assets", "models", name + ".g3db")
    with open(path, "wb") as f:
        f.write(g3d.ubjson(model))
    print("EXPORTED", name, len(objs), "parts", tris, "triangles", os.path.getsize(path) // 1024, "KB", flush=True)


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    root = bpy.data.collections.new("props")
    bpy.context.scene.collection.children.link(root)
    x = 0.0
    for name, build in PROPS.items():
        col = bpy.data.collections.new(name)
        root.children.link(col)
        p = Prop(name, col)
        build(p)
        for o in p.objs:
            o.location = (x, 0, 0)
        x += 30.0
        export(name, p.objs)
    bpy.ops.wm.save_as_mainfile(filepath=os.path.join(HERE, "props.blend"))


main()
