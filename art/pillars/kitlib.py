"""Shared building blocks for the pillar kits (Blender Z up; a piece's foot at z = 0, its footprint
the square |x|, |y| <= R; the game remaps x and y to the pillar's box, see Kit.java).

A piece is a loft of chamfered-square rings (z, inset, chamfer per corner): `inset` is how far the
ring sits in from the box face (0 = touching it), so the outline never leaves the box and detail is
cut in. Rings at the same z with different insets make the horizontal ledges. Faces carry tags the
export turns into the vertex mask (r band coordinate, g metal, b wear):
- band: the faces of a segment tagged "band" get r = 0.5 + 0.5 * t, t 0..1 from the band's bottom
  to its top (so the shader knows where across the band a pixel is); 0 elsewhere;
- metal: panel floors, socket grooves;
- wear: chamfers, more on the weather corner (+x +y; the game turns each pillar by a quarter
  turn or not, so the weather side differs per pillar but is the same for all its pieces).
"""
import math
import random

import bmesh
import bpy
from mathutils import Matrix, Vector

# The weather corner is corner 0 (+x +y); chamfers there run up to WEATHER x the others.
CORNERS = [(1, 1), (-1, 1), (-1, -1), (1, -1)]
WEATHER = 1.7


def ring_points(R, inset, chamfers, rot=0.0, field=None):
    """16 points CCW (seen from +Z) of a square of half-size h = R - inset, corner k cut by
    chamfers[k]. `field` = (depths[4], pier): each side (0 +x, 1 +y, 2 -x, 3 -y) is recessed by
    depths[side] between corner piers `pier` wide; depth 0 leaves the side flat (the points then
    coincide and the loft skips the empty faces)."""
    h = R - inset
    depths, pier = field if field else ([0.0] * 4, 0.0)
    pts = []
    # Walk CCW: corner 0 (+x +y), side 1 (+y), corner 1 (-x +y), side 2 (-x), ... side 0 (+x) last.
    for k, (sx, sy) in enumerate(CORNERS):
        c = min(chamfers[k], h * 0.45)
        a = (sx * h, sy * (h - c))
        b = (sx * (h - c), sy * h)
        pts += [a, b] if sx * sy > 0 else [b, a]
        # The side after corner k: +y side after corner 0, -x after 1, -y after 2, +x after 3.
        side = (k + 1) % 4
        d = depths[side]
        # The side's ends: the pier's edge, but never past the chamfer of the corner it starts from
        # (e1) or runs to (e2). With no field (pier 0) they sit on the chamfer's ends; past them the
        # outline would fold back round the sharp corner (not watertight: booleans fail on it).
        cn = min(chamfers[(k + 1) % 4], h * 0.45)
        e1 = max(min(h - pier, h - c), 0.0)
        e2 = max(min(h - pier, h - cn), 0.0)
        if side == 1:
            pts += [(e1, h), (e1, h - d), (-e2, h - d), (-e2, h)]
        elif side == 2:
            pts += [(-h, e1), (-h + d, e1), (-h + d, -e2), (-h, -e2)]
        elif side == 3:
            pts += [(-e1, -h), (-e1, -h + d), (e2, -h + d), (e2, -h)]
        else:
            pts += [(h, -e1), (h - d, -e1), (h - d, e2), (h, e2)]
    # Rotate the list so it starts on side 0's far half the same way for every ring (fixed order).
    if rot:
        cr, sr = math.cos(rot), math.sin(rot)
        pts = [(x * cr - y * sr, x * sr + y * cr) for x, y in pts]
    return pts


N_RING = 24


class Piece:
    """Collects rings and segment tags, then builds one bmesh."""

    def __init__(self, R):
        self.R = R
        self.rings = []   # (z, inset, chamfers[4], rot, field)
        self.tags = []    # per segment between ring i and i+1: dict

    def ring(self, z, inset, chamfers, rot=0.0, field=None, **tag):
        """Add a ring; `tag` applies to the segment from this ring up to the next one."""
        self.rings.append((z, inset, list(chamfers), rot, field))
        self.tags.append(tag)
        return self

    def build(self, name, cap_bottom=True, cap_top=True):
        # Both ends closed by default: neighbouring pieces turn by up to 1 deg against each other,
        # and an open end shows the sky through the slivers between them.
        bm = bmesh.new()
        seg_layer = bm.faces.layers.int.new("seg")
        kind_layer = bm.faces.layers.int.new("kind")   # 0 side, 1 chamfer, 2 metal, 3 top, 4 bottom
        verts = []
        for z, inset, ch, rot, field in self.rings:
            # A ring wider than the box would break the hitbox rule: clamp (rotation adds a little).
            pts = ring_points(self.R, inset, ch, rot, field)
            m = max(max(abs(x), abs(y)) for x, y in pts)
            if m > self.R:
                pts = [(x * self.R / m, y * self.R / m) for x, y in pts]
            verts.append([bm.verts.new((x, y, z)) for x, y in pts])
        for i in range(len(verts) - 1):
            a, b = verts[i], verts[i + 1]
            if self.tags[i].get("skip"):
                continue
            n = len(a)
            for j in range(n):
                j1 = (j + 1) % n
                quad = [a[j], a[j1], b[j1], b[j]]
                uniq = []
                for v in quad:   # drop coincident corners: a field that starts here makes a triangle
                    if all((v.co - u.co).length > 1e-5 for u in uniq):
                        uniq.append(v)
                if len(uniq) < 3:
                    continue
                try:
                    f = bm.faces.new(uniq)
                except ValueError:
                    continue
                f[seg_layer] = i
                f[kind_layer] = 1 if j % 6 == 0 else 0
        if cap_bottom:
            f = bm.faces.new(list(reversed(verts[0])))
            f[seg_layer] = -1
            f[kind_layer] = 4
        if cap_top:
            f = bm.faces.new(verts[-1])
            f[seg_layer] = len(verts) - 1
            f[kind_layer] = 3
        bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-4)
        bmesh.ops.dissolve_degenerate(bm, edges=bm.edges, dist=1e-4)
        # Faces left with no area (a side whose field depth is 0 on both rings) go.
        bmesh.ops.delete(bm, geom=[f for f in bm.faces if f.calc_area() < 1e-6], context="FACES")
        bm.normal_update()
        return bm

    def finish(self, bm, name, collection):
        """Masks from the tags, then an object in `collection`."""
        seg_layer = bm.faces.layers.int["seg"]
        kind_layer = bm.faces.layers.int["kind"]
        mask = bm.loops.layers.float_color.new("mask")
        zs = [r[0] for r in self.rings]
        for f in bm.faces:
            s = f[seg_layer]
            tag = self.tags[s] if 0 <= s < len(self.tags) else {}
            kind = f[kind_layer]
            metal = 1.0 if kind == 2 or tag.get("metal") else 0.0   # kind 5: a recess, not metal
            wear = 0.0
            if kind == 1:   # chamfer: wear by how big it is, the weather corner most
                c = f.calc_center_median()
                wear = 0.55 + 0.45 * (1.0 if c.x > 0 and c.y > 0 else 0.0)
            for loop in f.loops:
                band = 0.0
                if "band" in tag and kind in (0, 1) and abs(f.normal.z) < 0.5:
                    z0, z1 = tag["band"]
                    t = (loop.vert.co.z - z0) / max(z1 - z0, 1e-4)
                    band = 0.5 + 0.5 * max(0.0, min(1.0, t))
                loop[mask] = (band, metal, wear, 0.0)
        me = bpy.data.meshes.new(name)
        bm.to_mesh(me)
        bm.free()
        obj = bpy.data.objects.new(name, me)
        collection.objects.link(obj)
        return obj


def panel(bm, z0, z1, half, depth, sides, metal=True):
    """Cut a panel (metal floor) `depth` into the field faces of `sides` (0 +x, 1 +y, 2 -x, 3 -y)
    lying between z0 and z1 (rings must already stand at z0 and z1): the field is split at +-half
    first, only there, so the rest of the piece keeps its faces."""
    kind_layer = bm.faces.layers.int["kind"]
    normals = [Vector((1, 0, 0)), Vector((0, 1, 0)), Vector((-1, 0, 0)), Vector((0, -1, 0))]
    for s in sides:
        n = normals[s]
        tangent = Vector((-n.y, n.x, 0))

        def field_faces():
            return [f for f in bm.faces if f[kind_layer] == 0 and f.normal.dot(n) > 0.99
                    and z0 - 1e-3 <= f.calc_center_median().z <= z1 + 1e-3
                    and abs(f.calc_center_median().dot(tangent)) < half + 0.5]
        for d in (half, -half):
            faces = field_faces()
            if not faces:
                break
            edges = list({e for f in faces for e in f.edges})
            verts = list({v for f in faces for v in f.verts})
            bmesh.ops.bisect_plane(bm, geom=faces + edges + verts, plane_co=tangent * d, plane_no=tangent, dist=1e-4)
        target = [f for f in field_faces() if abs(f.calc_center_median().dot(tangent)) < half]
        if not target:
            continue
        res = bmesh.ops.inset_region(bm, faces=target, thickness=0.0, depth=-depth, use_even_offset=True)
        for f in target:
            f[kind_layer] = 2 if metal else 5
        for f in res["faces"]:
            f[kind_layer] = 0
    bm.normal_update()


def top_socket(bm, border, groove, depth):
    """A ring groove (metal floor) cut `depth` into the top face, leaving a flat middle at the same
    height. Insets with no depth, then the groove's rings moved down by hand (bmesh's inset depth
    sign is easy to get wrong; KitTest holds the middle at the box's top)."""
    kind_layer = bm.faces.layers.int["kind"]
    top = [f for f in bm.faces if f[kind_layer] == 3]
    if not top:
        return
    f = top[0]
    z = f.calc_center_median().z
    bmesh.ops.inset_individual(bm, faces=[f], thickness=border, depth=0.0)
    outer = list(f.verts)
    r = bmesh.ops.inset_individual(bm, faces=[f], thickness=0.001, depth=0.0)
    wall_out = r["faces"]
    down_a = list(f.verts)
    r = bmesh.ops.inset_individual(bm, faces=[f], thickness=groove, depth=0.0)
    floor = r["faces"]
    down_b = list(f.verts)
    r = bmesh.ops.inset_individual(bm, faces=[f], thickness=0.001, depth=0.0)
    wall_in = r["faces"]
    for v in set(down_a) | set(down_b):
        v.co.z = z - depth
    for g in wall_out + wall_in:
        g[kind_layer] = 0
    for g in floor:
        g[kind_layer] = 2   # the groove floor
    f[kind_layer] = 3
    bm.normal_update()


def chamfers(rng, base, spread=0.25):
    """Four corner chamfers round `base`, the weather corner (0) largest: no two rings alike."""
    out = []
    for k in range(4):
        w = WEATHER if k == 0 else (1.25 if k in (1, 3) else 1.0)
        out.append(base * w * (1.0 + rng.uniform(-spread, spread)))
    return out


def set_props(obj, **props):
    for k, v in props.items():
        obj[k] = v
