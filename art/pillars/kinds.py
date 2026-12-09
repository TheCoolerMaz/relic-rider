"""Every pillar kind's kit config (column.Cfg), from the box sizes SkyWorld builds (art-brief.md).

Which kit draws which box, and how it is stacked, is KitSet.java: leaning spires and the spire on a
mesa use the spire kit, a stepped tower's obelisk the needle kit. A width class must not exceed the
smallest half width it is used for (classFor picks the largest class <= the box's narrower half).

    kind       boxes (half widths, height)              kit
    spire      4-16.5, 30-290 (perch)                    spire, R 4 7 11
    needle     2.5-5, 140-340 (perch); obelisk 1.5-10    needle, R 1.5 2.5 3.5
    stump      14-30, 12-42 (perch)                      stump, R 14 20
    grove      2-5, 40-170                               grove, R 2 3 4
    arch leg   6-12 x 6-14, 40-130                       leg, R 6 9 (track up the inner faces)
    lintel     length 54-118, 8-16 thick, 6-14 deep      lintel, R 4 6 (stacked along its length)
    tier       5-48, 14-30.5 (top tier perch)            tier, R 5 10 18 30
    mesa       25-110, 35-110 (perch)                    mesa, R 25 45 70 (bays)
    monolith   14-30 x 6-12, 300-500                     monolith, R 6 9 (channels on the broad faces)
"""
from column import Cfg, SPIRE, cap, collar, foot, side_box  # noqa: F401
from kitlib import Piece, chamfers


def cls(K, a, pier, d, ch):
    return dict(K=K, a=a, pier=pier, d=d, ch=ch)


def through(c, R, depth):
    """A cut's inner and outer face distances: `depth` past the shaft's face, out past the box."""
    return R - c.s0(R) - depth, R + 1.0


# ---- Needle: thin, tall; collars every 20-28 m -------------------------------------------------

NEEDLE = Cfg("needle", {1.5: cls(0.6, 0.3, 0.4, 0.08, 0.15),
                        2.5: cls(1.0, 0.6, 0.7, 0.16, 0.22),
                        3.5: cls(1.3, 0.9, 0.9, 0.22, 0.26)},
             unit=4.0, seam=(0.1, 0.1), collar_h=(2.4, 3.0, 2.8), foot_h=(3.0, 4.0, 5.0), cap_h=(2.0, 2.6, 1.8),
             band_d=0.14, panels=False, lod1_field=False)


# ---- Grove: octagonal fluted rods, a ribbed head ------------------------------------------------

def grove_cap(c, R, v, lod, rng):
    """The rod's head: a glyph band under a bevelled top (v 0), a point (v 1), two bands (v 2).
    Groves are not perches, so the top may narrow."""
    cl = c.CLASS[R]
    s0 = c.s0(R)
    hc = c.cap_h[v]
    p = Piece(R)
    f = c.field(R)
    BD = c.band_d
    ch = lambda: chamfers(rng, cl["ch"])
    if lod == 1:
        k = chamfers(rng, cl["ch"])
        p.ring(0, s0, k, field=c.field1(R)).ring(0, 0, k, band=(0, hc - 1.0)).ring(hc - 1.0, 0, k).ring(hc, R * (0.6 if v == 1 else 0.3), k)
        return p, p.build("tmp")
    p.ring(0, s0, ch(), field=f).ring(0, 0, ch()).ring(0.3, 0, ch())
    if v == 2:
        m = 0.3 + (hc - 1.6) / 2
        p.ring(0.3, BD, ch(), band=(0.3, m - 0.2)).ring(m - 0.2, BD, ch()).ring(m - 0.2, 0, ch()).ring(m + 0.2, 0, ch())
        p.ring(m + 0.2, BD, ch(), band=(m + 0.2, hc - 1.3)).ring(hc - 1.3, BD, ch())
    else:
        p.ring(0.3, BD, ch(), band=(0.3, hc - 1.3)).ring(hc - 1.3, BD, ch())
    p.ring(hc - 1.3, 0, ch()).ring(hc - 0.9, 0, ch())
    if v == 1:
        p.ring(hc - 0.5, R * 0.25, ch()).ring(hc, R * 0.7, ch())
    else:
        p.ring(hc - 0.3, 0.15, ch()).ring(hc, R * 0.3, ch())
    return p, p.build("tmp")


GROVE = Cfg("grove", {2: cls(1.0, 0.4, 0.9, 0.12, 0.55),
                      3: cls(1.4, 0.6, 1.2, 0.18, 0.8),
                      4: cls(1.8, 0.9, 1.5, 0.24, 1.05)},
            seam=(0.1, 0.12), foot_h=(3.0, 4.0, 5.0), cap_h=(4.0, 5.0, 5.5), band_d=0.16,
            collars=False, panels=False, makers={"cap": grove_cap}, lod1_field=False)


# ---- Stump: a low drum, bays round it, a seat on top --------------------------------------------

def stump_cuts(slot, R, h, lod):
    c = STUMP
    if slot != "shaft":
        return []
    a = c.CLASS[R]["a"]
    n0, n1 = through(c, R, c.CLASS[R]["d"] + 0.7)
    # Through the section's whole height, at both LODs: the shaft is one run (no collars), so the
    # bay runs from the foot to the cap, the same near and far.
    return [side_box(s, -0.75 * a, 0.75 * a, n0, n1, -1.0, h + 1.0) + (5,) for s in range(4)]


STUMP = Cfg("stump", {14: cls(3.5, 3.5, 3.0, 0.8, 0.8),
                      20: cls(4.5, 4.5, 3.6, 1.0, 1.0)},
            unit=1.5, seam=(0.12, 0.15), foot_h=(2.5, 3.2, 4.0), cap_h=(2.0, 2.6, 1.8),
            collars=False, panels=False, cuts=lambda *a: stump_cuts(*a))


# ---- Arch leg: a track up the faces toward the span ---------------------------------------------

def leg_cuts(slot, R, h, lod):
    c = LEG
    if slot not in ("shaft", "collar"):
        return []
    a = c.CLASS[R]["a"]
    n0, n1 = through(c, R, 0.5 + 0.1 * R)
    return [side_box(s, -0.45 * a, 0.45 * a, n0, n1, -1.0, h + 1.0) + (2,) for s in (0, 2)]


LEG = Cfg("leg", {6: cls(2.2, 2.0, 1.6, 0.4, 0.4),
                  9: cls(3.0, 3.0, 2.2, 0.55, 0.46)},
          cuts=lambda *a: leg_cuts(*a))


# ---- Lintel: stacked along its length, a groove along its faces, a keystone collar --------------

def lintel_cuts(slot, R, h, lod):
    c = LINTEL
    if slot != "shaft":
        return []
    a = c.CLASS[R]["a"]
    n0, n1 = through(c, R, 0.4 + 0.08 * R)
    return [side_box(s, -0.5 * a, 0.5 * a, n0, n1, -1.0, h + 1.0) + (2,) for s in (1, 3)]


LINTEL = Cfg("lintel", {4: cls(1.6, 1.4, 1.2, 0.3, 0.3),
                        6: cls(2.2, 2.0, 1.6, 0.4, 0.4)},
             foot_h=(5.0, 6.0, 7.0), cap_h=(5.0, 6.0, 7.0), collar_h=(4.2, 4.2, 4.2), socket=False,
             cuts=lambda *a: lintel_cuts(*a))


# ---- Stepped tower tier: walls between piers, a cornice ------------------------------------------

TIER = Cfg("tier", {5: cls(1.8, 1.4, 1.4, 0.35, 0.35),
                    10: cls(3.0, 3.0, 2.4, 0.6, 0.5),
                    18: cls(4.5, 4.5, 3.5, 0.9, 0.8),
                    30: cls(6.0, 6.0, 4.5, 1.2, 1.0)},
           unit=2.0, foot_h=(3.0, 4.0, 5.0), cap_h=(2.6, 3.4, 2.4), collars=False)


# ---- Mesa: buttressed walls, tall bays between ---------------------------------------------------

def mesa_cuts(slot, R, h, lod):
    """Three bays a face, through each shaft section (so a run of sections reads as one bay from
    collar to collar), at both LODs: a mesa is 50-220 m wide and is seen at LOD 1 from 150 m."""
    c = MESA
    if slot != "shaft":
        return []
    cl = c.CLASS[R]
    a, b = c.zones(R)
    n0, n1 = through(c, R, cl["d"] + 1.0)
    out = []
    spans = [(-0.7 * a, 0.7 * a), (a + 0.2 * (b - a), a + 0.7 * (b - a)), (-(a + 0.7 * (b - a)), -(a + 0.2 * (b - a)))]
    for s in range(4):
        for t0, t1 in spans:
            out.append(side_box(s, t0, t1, n0, n1, -1.0, h + 1.0) + (5,))
    return out


MESA = Cfg("mesa", {25: cls(6.0, 5.0, 5.0, 1.4, 1.2),
                    45: cls(8.0, 7.0, 6.5, 1.5, 1.5),
                    70: cls(10.0, 9.0, 8.0, 1.5, 1.8)},
           foot_h=(5.0, 6.5, 8.0), cap_h=(3.0, 4.0, 3.4), collar_h=(3.4, 4.2, 3.4), panels=False, gouges=False,
           cuts=lambda *a: mesa_cuts(*a))


# ---- Monolith: a channel up each broad face -----------------------------------------------------

def monolith_cuts(slot, R, h, lod):
    c = MONOLITH
    if slot not in ("shaft", "collar"):
        return []
    a = c.CLASS[R]["a"]
    n0, n1 = through(c, R, 0.9 + 0.1 * R)
    return [side_box(s, -0.6 * a, 0.6 * a, n0, n1, -1.0, h + 1.0) + (2,) for s in (1, 3)]


MONOLITH = Cfg("monolith", {6: cls(2.2, 2.0, 1.6, 0.4, 0.4),
                            9: cls(3.0, 3.0, 2.2, 0.55, 0.5)},
               unit=4.5, foot_h=(8.0, 10.0, 12.0), cap_h=(4.0, 6.0, 5.0), cuts=lambda *a: monolith_cuts(*a))


KITS = {c.name: c for c in (SPIRE, NEEDLE, STUMP, GROVE, LEG, LINTEL, TIER, MESA, MONOLITH)}
