"""The surfer's base body as a signed distance field (pure numpy, no Blender).

An adult woman, 1.55 m, half-anime proportions (~6.5 heads: a larger cranium, small V jaw, long
legs), slim with a defined waist, bust and hips so cloth and jiggle physics have something to act
on later. Mannequin-smooth: no nipples or genital detail (the base under clothes, as usual for a
base mesh). A-pose: arms 45 degrees down, elbows slightly bent forward, palms toward the thighs.

Blender axes: Z up, the body faces -Y, metres, soles on z = 0. Every primitive is listed once;
`side=True` primitives are mirrored onto -X by a smooth |x| (no crease where left meets right).

`build()` returns the ordered primitive list; `evaluate(points, prims)` the distance at (N, 3)
points. Each primitive carries a conservative bounding box so the mesher can skip far ones.
"""
import math
import numpy as np

SABS_E = 0.004   # smoothing of the mirror fold at x = 0 (m)


# ---------------------------------------------------------------- vector helpers
def v(*a):
    return np.array(a, dtype=np.float64)


def nrm(a):
    return a / np.linalg.norm(a)


def frame(axis_a, hint):
    """Rows: a (along), w (hint made perpendicular to a), n = w x a."""
    a = nrm(np.asarray(axis_a, float))
    w = np.asarray(hint, float) - a * np.dot(a, hint)
    w = nrm(w)
    return np.stack([a, w, np.cross(w, a)])


def rot_x(deg):
    t = math.radians(deg)
    c, s = math.cos(t), math.sin(t)
    return np.array([[1, 0, 0], [0, c, -s], [0, s, c]], float)


def rot_y(deg):
    t = math.radians(deg)
    c, s = math.cos(t), math.sin(t)
    return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]], float)


def rot_z(deg):
    t = math.radians(deg)
    c, s = math.cos(t), math.sin(t)
    return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]], float)


# ---------------------------------------------------------------- primitives
class Prim:
    """op: 'add' (smooth union), 'sub' (smooth subtraction), 'cut' (smooth intersection)."""

    def __init__(self, f, lo, hi, k, op="add", side=False, name=""):
        self.f, self.k, self.op, self.side, self.name = f, k, op, side, name
        lo, hi = np.asarray(lo, float), np.asarray(hi, float)
        if side:   # the mirrored copy's box too
            lo[0], hi[0] = min(lo[0], -hi[0]), max(hi[0], -lo[0])
        self.lo, self.hi = lo, hi


def ell(c, r, R=None, k=0.02, **kw):
    """Ellipsoid (IQ's bound), radii r along the rows of R (world axes if None)."""
    c, r = v(*c), v(*r)
    Rm = np.eye(3) if R is None else np.asarray(R, float)

    def f(p):
        q = (p - c) @ Rm.T
        k0 = np.linalg.norm(q / r, axis=1)
        k1 = np.linalg.norm(q / (r * r), axis=1)
        return k0 * (k0 - 1.0) / np.maximum(k1, 1e-9)

    m = r.max()
    return Prim(f, c - m, c + m, k, **kw)


def cone(a, b, r1, r2, k=0.02, **kw):
    """Round cone (capsule with radius r1 at a, r2 at b), IQ's exact formula."""
    a, b = v(*a), v(*b)
    ba = b - a
    l2 = float(ba @ ba)
    rr = r1 - r2
    a2 = l2 - rr * rr
    il2 = 1.0 / l2

    def f(p):
        pa = p - a
        y = pa @ ba
        z = y - l2
        xv = pa * l2 - np.outer(y, ba)
        x2 = np.einsum("ij,ij->i", xv, xv)
        y2 = y * y * l2
        z2 = z * z * l2
        kk = math.copysign(1.0, rr) * rr * rr * x2
        d_mid = (np.sqrt(np.maximum(x2 * a2 * il2, 0)) + y * rr) * il2 - r1
        d_b = np.sqrt(x2 + z2) * il2 - r2
        d_a = np.sqrt(x2 + y2) * il2 - r1
        out = np.where(np.sign(y) * a2 * y2 < kk, d_a, d_mid)
        return np.where(np.sign(z) * a2 * z2 > kk, d_b, out)

    m = max(r1, r2)
    return Prim(f, np.minimum(a, b) - m, np.maximum(a, b) + m, k, **kw)


def rbox(c, half, rad, R, k=0.01, **kw):
    """Rounded box, half extents along the rows of R."""
    c, half = v(*c), v(*half)
    Rm = np.asarray(R, float)

    def f(p):
        q = np.abs((p - c) @ Rm.T) - half
        out = np.linalg.norm(np.maximum(q, 0), axis=1)
        return out + np.minimum(q.max(axis=1), 0) - rad

    m = np.linalg.norm(half) + rad
    return Prim(f, c - m, c + m, k, **kw)


def plane_floor(k=0.006):
    """Keeps z >= 0: flat soles."""
    return Prim(lambda p: -p[:, 2], v(-9, -9, -9), v(9, 9, 9), k, op="cut", name="floor")


# ---------------------------------------------------------------- the body
H = 1.55   # standing height (m)


def chain(points, radii, k, side=True, name=""):
    """Round cones joining successive points."""
    return [cone(points[i], points[i + 1], radii[i], radii[i + 1], k=k, side=side, name=f"{name}{i}")
            for i in range(len(points) - 1)]


def hand(wrist, a_dir):
    """Right hand (x > 0) at the wrist, fingers along a_dir, palm facing the thigh."""
    F = frame(a_dir, (0, 1, 0))       # rows: a (along), w (toward the pinky, +Y back), n (palm side)
    a, w, n = F
    W = np.asarray(wrist, float)
    prims = []
    # Palm and the wrist's flat oval.
    prims.append(ell(W + a * 0.004, (0.019, 0.026, 0.0155), R=F, k=0.012, side=True, name="wrist"))
    prims.append(rbox(W + a * 0.047, (0.029, 0.023, 0.0025), 0.0110, F, k=0.012, side=True, name="palm"))
    # Thenar pad at the thumb's root and the heel of the hand.
    prims.append(ell(W + a * 0.034 - w * 0.016 + n * 0.007, (0.026, 0.014, 0.011), R=F, k=0.01, side=True,
                     name="thenar"))
    # Four fingers, three phalanges, curled a little toward the palm and fanned.
    specs = [  # offset along w, knuckle along a, lengths, base/tip radius, fan (deg toward +w)
        (-0.0270, 0.086, (0.030, 0.020, 0.016), 0.0076, 0.0060, -8.0),
        (-0.0090, 0.089, (0.033, 0.022, 0.018), 0.0078, 0.0062, -2.0),
        (0.0090, 0.086, (0.031, 0.021, 0.017), 0.0074, 0.0058, 5.0),
        (0.0260, 0.079, (0.024, 0.016, 0.014), 0.0066, 0.0053, 12.0),
    ]
    curls = (9.0, 16.0, 11.0)
    for off, along, lens, r0, r1, fan in specs:
        p = W + a * along + w * off
        t_fan = math.radians(fan)
        base_dir = nrm(a * math.cos(t_fan) + w * math.sin(t_fan))
        pts, ang = [p], 0.0
        for L, c in zip(lens, curls):
            ang += math.radians(c)
            d = nrm(base_dir * math.cos(ang) + n * math.sin(ang))
            p = p + d * L
            pts.append(p)
        radii = list(np.linspace(r0, r1, len(pts)))
        prims += chain(pts, radii, k=0.0025, name="finger")
    # Thumb: from the heel of the palm, forward (-w) and across the palm.
    t0 = W + a * 0.014 - w * 0.022 + n * 0.006
    d0 = nrm(a * 0.62 - w * 0.62 + n * 0.45)
    t1 = t0 + d0 * 0.036
    d1 = nrm(a * 0.80 - w * 0.25 + n * 0.55)
    t2 = t1 + d1 * 0.028
    d2 = nrm(a * 0.78 - w * 0.10 + n * 0.62)
    t3 = t2 + d2 * 0.023
    prims += chain([t0, t1, t2, t3], [0.0125, 0.0095, 0.0085, 0.0070], k=0.005, name="thumb")
    return prims


def build():
    P = []
    add = P.append

    # ---- torso
    add(ell((0, 0.008, 1.115), (0.110, 0.080, 0.150), k=0.05, name="ribcage"))
    add(ell((0, -0.004, 1.175), (0.118, 0.068, 0.065), k=0.05, name="upper_chest"))
    add(ell((0, 0.004, 0.965), (0.100, 0.072, 0.125), k=0.06, name="waist"))
    add(ell((0, 0.010, 0.835), (0.132, 0.094, 0.105), k=0.06, name="pelvis"))
    add(ell((0, -0.022, 0.878), (0.082, 0.058, 0.074), k=0.04, name="belly"))
    add(ell((0.068, 0.058, 0.790), (0.074, 0.070, 0.086), R=rot_x(-12), k=0.035, side=True, name="glute"))
    add(ell((0.062, -0.055, 1.100), (0.058, 0.052, 0.056), R=rot_z(14), k=0.03, side=True, name="breast"))
    # shoulders: trapezius slope, collarbone, deltoid
    add(cone((0.0, 0.030, 1.270), (0.135, 0.022, 1.238), 0.034, 0.028, k=0.045, side=True, name="trap"))
    add(cone((0.012, -0.036, 1.242), (0.140, -0.004, 1.250), 0.011, 0.012, k=0.02, side=True, name="clavicle"))
    add(ell((0.162, 0.010, 1.222), (0.044, 0.046, 0.050), k=0.03, side=True, name="deltoid"))

    # ---- neck and head
    add(cone((0, 0.020, 1.215), (0, 0.010, 1.375), 0.052, 0.0425, k=0.03, name="neck"))
    add(ell((0, 0.010, 1.452), (0.081, 0.092, 0.091), k=0.02, name="cranium"))
    # Anime face: soft cheeks that stay wide down to the mouth, a rounded jaw and a small pointed chin,
    # a flat front with a short muzzle for the mouth.
    add(ell((0, -0.004, 1.400), (0.075, 0.068, 0.076), k=0.03, name="jaw"))
    add(ell((0, -0.040, 1.366), (0.030, 0.030, 0.040), k=0.02, name="muzzle"))
    add(ell((0, -0.049, 1.333), (0.013, 0.012, 0.011), k=0.012, name="chin"))
    add(ell((0.048, -0.034, 1.402), (0.030, 0.030, 0.026), k=0.02, side=True, name="cheekbone"))
    add(cone((0, -0.082, 1.420), (0, -0.089, 1.398), 0.0032, 0.0052, k=0.012, name="nose"))
    add(ell((0.079, 0.012, 1.410), (0.0075, 0.016, 0.024), R=rot_x(-15), k=0.006, side=True, name="ear"))

    # ---- legs
    add(cone((0.090, 0.006, 0.790), (0.074, -0.003, 0.440), 0.090, 0.052, k=0.045, side=True, name="thigh"))
    add(ell((0.095, 0.004, 0.700), (0.048, 0.066, 0.115), k=0.045, side=True, name="outer_thigh"))
    add(ell((0.072, -0.010, 0.435), (0.040, 0.042, 0.046), k=0.02, side=True, name="knee"))
    add(cone((0.073, 0.000, 0.430), (0.085, 0.018, 0.080), 0.044, 0.022, k=0.02, side=True, name="shin"))
    add(ell((0.076, 0.022, 0.322), (0.043, 0.044, 0.095), k=0.03, side=True, name="calf"))
    add(ell((0.086, 0.018, 0.068), (0.025, 0.026, 0.028), k=0.015, side=True, name="ankle"))
    add(ell((0.088, 0.034, 0.036), (0.026, 0.032, 0.036), k=0.02, side=True, name="heel"))
    add(ell((0.092, -0.032, 0.030), (0.036, 0.080, 0.027), k=0.02, side=True, name="foot"))
    add(ell((0.097, -0.112, 0.016), (0.038, 0.028, 0.016), R=rot_z(-6), k=0.015, side=True, name="toes"))
    add(cone((0.078, -0.115, 0.016), (0.076, -0.142, 0.012), 0.0125, 0.0105, k=0.01, side=True, name="big_toe"))

    # ---- arms (A-pose)
    S = v(0.163, 0.012, 1.225)
    u = nrm(v(math.sin(math.radians(45)), 0, -math.cos(math.radians(45))))
    E = S + u * 0.255
    u2 = nrm(u + v(0, -0.15, 0))
    Wr = E + u2 * 0.215
    add(cone(S, E, 0.041, 0.030, k=0.03, side=True, name="upper_arm"))
    add(ell(S + u * 0.11, (0.075, 0.033, 0.034), R=frame(u, (0, 1, 0)), k=0.03, side=True, name="biceps"))
    add(cone(E, Wr, 0.030, 0.019, k=0.015, side=True, name="forearm"))
    add(ell(E + u2 * 0.06, (0.065, 0.031, 0.032), R=frame(u2, (0, 1, 0)), k=0.025, side=True, name="forearm_m"))
    P += hand(Wr, u2)

    # ---- carved details
    # The eye opening: an almond window onto the eyeball, the upper lid over its top.
    # (outer corners tilted up 6 degrees; the lid follows the face round toward the ear)
    add(ell((0.034, -0.079, 1.4095), (0.0185, 0.0115, 0.0128), R=rot_y(6), k=0.005, op="sub", side=True,
            name="eye_socket"))
    lid = frame((math.cos(math.radians(28)), math.sin(math.radians(28)), 0.10), (0, 0, 1))
    add(ell((0.033, -0.0745, 1.4225), (0.0165, 0.0030, 0.0040), R=lid, k=0.004, side=True, name="upper_lid"))
    add(ell((0, -0.0705, 1.358), (0.0095, 0.004, 0.0011), k=0.0025, op="sub", name="mouth"))
    add(ell((0, -0.076, 0.925), (0.0045, 0.006, 0.0065), k=0.003, op="sub", name="navel"))
    add(cone((0, 0.099, 1.22), (0, 0.095, 0.92), 0.004, 0.004, k=0.016, op="sub", name="spine"))
    add(plane_floor())
    return P


EYES = {   # eyeball centre (right eye, +X) and radius: separate meshes, sat in the sockets
    "centre": (0.034, -0.0625, 1.412),
    "radius": 0.0165,
    "scale": (1.0, 0.72, 1.1),     # a flattened lens, taller than wide
}


# ---------------------------------------------------------------- evaluation
def smin(a, b, k):
    if k <= 0:
        return np.minimum(a, b)
    h = np.maximum(k - np.abs(a - b), 0.0) / k
    return np.minimum(a, b) - h * h * k * 0.25


def smax(a, b, k):
    return -smin(-a, -b, k)


def evaluate(p, prims):
    """Distance (negative inside) at points p (N, 3) through the listed primitives in order."""
    ps = p.copy()
    ps[:, 0] = np.sqrt(p[:, 0] ** 2 + SABS_E * SABS_E)
    d = np.full(len(p), 1e3)
    for pr in prims:
        q = ps if pr.side else p
        e = pr.f(q)
        if pr.op == "add":
            d = smin(d, e, pr.k)
        elif pr.op == "sub":
            d = smax(d, -e, pr.k)
        else:
            d = smax(d, e, pr.k)
    return d


def bounds(prims):
    adds = [p for p in prims if p.op == "add"]
    lo = np.min([p.lo for p in adds], axis=0)
    hi = np.max([p.hi for p in adds], axis=0)
    lo[2] = max(lo[2], -0.01)
    return lo, hi


def culled(prims, lo, hi, margin):
    """Primitives whose box (grown by margin + blend radius) touches the box lo..hi."""
    out = []
    for p in prims:
        m = margin + p.k
        if np.all(p.lo - m <= hi) and np.all(p.hi + m >= lo):
            out.append(p)
    return out
