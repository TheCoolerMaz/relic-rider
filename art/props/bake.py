"""Bake a generated high-poly model's paint onto a prop's main part (designer, 2026-12-08: "have you run
the 3d pipeline to get the high poly model, maybe use the textures from that if it aligns").

The high-poly model is the sketch pipeline's to3d.py output (Pixal3D + TRELLIS.2) from the seed-3 image.
It is fitted onto the prop automatically: a grid of start rotations, each refined by ICP with scale
(Umeyama), scored by the two-way mean distance; then Cycles bakes its diffuse colour onto the prop's
part with UVs "atlas" (build.py: smart UV project), selected to active. The bake becomes a detail map
like tile.py's: luminance over the median, at half (0.5 = no change), RGB, so every look keeps its colours.

    blender -b art/props/props.blend -P art/props/bake.py -- <prop> <part material> <model.glb> <out.png> [res]
Writes <out.png>; the fit and its error (<name>_fit.txt) and the colour bake (<name>_raw.png) go to
shots/art/comfy/bake/, not under assets/.
"""
import math
import os
import random
import sys

import bpy
import numpy as np
from mathutils import Matrix, Vector
from mathutils.kdtree import KDTree

args = sys.argv[sys.argv.index("--") + 1:]
PROP, MAT, GLB, OUT = args[:4]
RES = int(args[4]) if len(args) > 4 else 1024
CONTRAST = 1.6
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SIDE = os.path.join(ROOT, "shots", "art", "comfy", "bake")   # the raw bake and the fit report: not shipped
os.makedirs(SIDE, exist_ok=True)
STEM = os.path.join(SIDE, os.path.basename(OUT)[:-4])


def samples(objs, n, world=True, seed=1):
    """n points spread by area over the objects' triangles."""
    rng = random.Random(seed)
    tris = []
    for o in objs:
        me = o.data
        me.calc_loop_triangles()
        mx = o.matrix_world if world else Matrix.Identity(4)
        for t in me.loop_triangles:
            a, b, c = (mx @ me.vertices[i].co for i in t.vertices)
            tris.append((a, b, c, ((b - a).cross(c - a)).length / 2))
    w = [t[3] for t in tris]
    out = []
    for a, b, c, _ in rng.choices(tris, w, k=n):
        u, v = rng.random(), rng.random()
        if u + v > 1:
            u, v = 1 - u, 1 - v
        out.append(a + (b - a) * u + (c - a) * v)
    return np.array([tuple(p) for p in out])


def tree(pts):
    t = KDTree(len(pts))
    for i, p in enumerate(pts):
        t.insert(p, i)
    t.balance()
    return t


def umeyama(src, dst):
    """Similarity (s, R, t) taking src onto dst, least squares."""
    ms, md = src.mean(0), dst.mean(0)
    a, b = src - ms, dst - md
    U, S, Vt = np.linalg.svd(b.T @ a / len(src))
    D = np.eye(3)
    D[2, 2] = np.sign(np.linalg.det(U @ Vt))
    R = U @ D @ Vt
    s = (S * np.diag(D)).sum() / (a ** 2).sum() * len(src)
    return s, R, md - s * R @ ms


def nearest(t, pts):
    return np.array([tuple(t.find(Vector(p))[0]) for p in pts])


def emit_bake(part, build):
    """Bake an emission node tree, built by build(nodes, links) -> colour socket, onto the part's UVs
    (object space = the model's own: the props sit at the origin here). Rows top-down, RGB float."""
    mat = bpy.data.materials.new("emit")
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    em = nt.nodes.new("ShaderNodeEmission")
    nt.links.new(build(nt.nodes, nt.links), em.inputs[0])
    nt.links.new(em.outputs[0], out.inputs[0])
    img = bpy.data.images.new("emit", RES, RES, alpha=False, float_buffer=True)
    node = nt.nodes.new("ShaderNodeTexImage")
    node.image = img
    nt.nodes.active = node
    part.data.materials.clear()
    part.data.materials.append(mat)
    bk = bpy.context.scene.render.bake
    bk.use_selected_to_active = False
    bk.margin = 8
    for o in bpy.context.view_layer.objects:
        o.select_set(o is part)
    bpy.context.view_layer.objects.active = part
    bpy.ops.object.bake(type="EMIT")
    return np.array(img.pixels[:]).reshape(RES, RES, 4)[::-1, :, :3]


def paper(part, detail):
    """The balloon's envelope (designer, 2026-12-08: "more papery texture and dark gradient for bottom
    and top"). R: the baked lines times paper (fine fibre grain, soft mottling, faint creases); G: a
    shade, full round the middle, darkening toward the crown and the neck (WorldShader toon multiplies
    it in after the line floor, so the lines stay a darker shade of the colour there too)."""
    def coords(nodes, links):
        tc = nodes.new("ShaderNodeTexCoord")
        add = nodes.new("ShaderNodeVectorMath")
        add.operation = "MULTIPLY_ADD"   # object position into 0..1 (the model is inside +-2)
        add.inputs[1].default_value = (0.25, 0.25, 0.25)
        add.inputs[2].default_value = (0.5, 0.5, 0.5)
        links.new(tc.outputs["Object"], add.inputs[0])
        return add.outputs[0]
    pos = (emit_bake(part, coords) - 0.5) * 4.0

    def fibres(nodes, links):
        tc = nodes.new("ShaderNodeTexCoord")
        grain = nodes.new("ShaderNodeTexNoise")       # fine fibre grain
        grain.inputs["Scale"].default_value = 80.0
        grain.inputs["Detail"].default_value = 6.0
        grain.inputs["Roughness"].default_value = 0.75
        mottle = nodes.new("ShaderNodeTexNoise")      # soft blotches, like hand-laid paper
        mottle.inputs["Scale"].default_value = 7.0
        mottle.inputs["Detail"].default_value = 3.0
        crease = nodes.new("ShaderNodeTexWave")       # faint creases, wandering
        crease.inputs["Scale"].default_value = 5.0
        crease.inputs["Distortion"].default_value = 9.0
        crease.inputs["Detail"].default_value = 3.0
        crease.wave_profile = "SAW"
        for t in (grain, mottle, crease):
            links.new(tc.outputs["Object"], t.inputs["Vector"])
        comb = nodes.new("ShaderNodeCombineColor")
        links.new(grain.outputs["Fac"], comb.inputs[0])
        links.new(mottle.outputs["Fac"], comb.inputs[1])
        links.new(crease.outputs["Fac"], comb.inputs[2])
        return comb.outputs[0]
    f = emit_bake(part, fibres)
    crease = np.clip((f[..., 2] - 0.9) / 0.1, 0, 1)   # the saw's sharp edge: a thin crease line
    p = 1.0 + 0.55 * (f[..., 0] - 0.5) + 0.4 * (f[..., 1] - 0.5) - 0.22 * crease
    lines = detail * p

    t = np.abs(pos[..., 2] - 0.18) / 0.76     # 0 at the envelope's equator, 1 at its poles (build.py BALLOON_C, _R)
    t = np.clip((t - 0.15) / 0.85, 0, 1)
    shade = 1.0 - 0.62 * t * t * (3 - 2 * t)  # smoothstep: down to 0.38 of the colour at the crown and the neck
    return [lines, 0.5 * shade]


FINISH = {"balloon": paper}


def main():
    props = [o for o in bpy.data.objects if o.type == "MESH" and o.name.startswith(PROP + "_")]
    part = next(o for o in props if o["material"] == MAT and o.data.uv_layers)
    for o in props:   # bake in the prop's own space
        o.location = (0, 0, 0)
    bpy.context.view_layer.update()
    target = samples(props, 2500)
    ttree = tree(target)

    before = set(bpy.data.objects)
    bpy.ops.import_scene.gltf(filepath=GLB)
    high = [o for o in bpy.data.objects if o not in before and o.type == "MESH"]
    for o in high:   # apply the importer's transforms so the mesh is in world space
        o.data.transform(o.matrix_world)
        o.matrix_world = Matrix.Identity(4)
    src0 = samples(high, 2500, seed=2)

    best = None
    for pitch in (-40, -20, 0, 20, 40):
        for yaw in range(0, 360, 30):
            R0 = np.array(Matrix.Rotation(math.radians(yaw), 3, "Z") @ Matrix.Rotation(math.radians(pitch), 3, "X"))
            src = (src0 - src0.mean(0)) @ R0.T
            s = np.sqrt((target - target.mean(0)).var(0).sum() / src.var(0).sum())
            src = src * s + target.mean(0)
            M = np.eye(4)
            M[:3, :3] = R0 * s
            M[:3, 3] = target.mean(0) - (R0 * s) @ src0.mean(0)
            for _ in range(12):
                s2, R, t = umeyama(src, nearest(ttree, src))
                src = src @ (s2 * R).T + t
                step = np.eye(4)
                step[:3, :3], step[:3, 3] = s2 * R, t
                M = step @ M
            back = tree(src)
            err = (np.linalg.norm(src - nearest(ttree, src), axis=1).mean()
                   + np.linalg.norm(target - nearest(back, target), axis=1).mean()) / 2
            if best is None or err < best[0]:
                best = (err, yaw, pitch, M)
    err, yaw, pitch, M = best
    size = np.linalg.norm(target.max(0) - target.min(0))
    with open(STEM + "_fit.txt", "w") as f:
        f.write(f"start yaw {yaw} pitch {pitch}; mean two-way distance {err:.4f} ({err / size:.2%} of the prop's size)\n")
    print(f"FIT {PROP}: start yaw {yaw} pitch {pitch}, error {err:.4f} = {err / size:.2%} of size", flush=True)
    import json
    with open(STEM + "_fit.json", "w") as f:   # the showcase places the high model with it
        json.dump({"glb": os.path.abspath(GLB), "matrix": [list(map(float, r)) for r in M]}, f)
    for o in high:
        o.matrix_world = Matrix([list(r) for r in M])

    # Bake the high model's diffuse colour onto the part's UVs.
    img = bpy.data.images.new("bake", RES, RES, alpha=False)
    mat = bpy.data.materials.new("bake")
    mat.use_nodes = True
    node = mat.node_tree.nodes.new("ShaderNodeTexImage")
    node.image = img
    mat.node_tree.nodes.active = node
    part.data.materials.clear()
    part.data.materials.append(mat)
    sc = bpy.context.scene
    sc.render.engine = "CYCLES"
    sc.cycles.device = "CPU"
    sc.cycles.samples = 4
    bk = sc.render.bake
    bk.use_selected_to_active = True
    bk.use_pass_direct = bk.use_pass_indirect = False
    bk.use_pass_color = True
    bk.cage_extrusion = size * 0.04
    bk.max_ray_distance = size * 0.12
    bk.margin = 8
    for o in bpy.context.view_layer.objects:
        o.select_set(o in high)
    part.select_set(True)
    bpy.context.view_layer.objects.active = part
    bpy.ops.object.bake(type="DIFFUSE")
    raw = STEM + "_raw.png"
    img.filepath_raw = raw
    img.file_format = "PNG"
    img.save()

    # Detail map: luminance over the median of what the rays hit (black = missed, left at no change).
    px = np.array(img.pixels[:]).reshape(RES, RES, 4)[::-1, :, :3]   # Blender rows run bottom-up
    lum = px @ np.array([0.2126, 0.7152, 0.0722])
    hit = lum > 1e-4
    med = np.median(lum[hit]) if hit.any() else 1.0
    # CONTRAST: the bake is softer than the picked image (its outlines blur into the high model's paint),
    # so its departures from the base are pushed out 1.6x.
    detail = np.where(hit, np.clip(0.5 + (lum / med - 1.0) * 0.5 * CONTRAST, 0, 1), 0.5)
    chans = [detail, np.full_like(detail, 0.5)]   # R: the lines (and paper), G: shade (0.5 = none)
    if PROP in FINISH:
        chans = FINISH[PROP](part, detail)
    rgb = np.stack([(np.clip(c, 0, 1) * 255 + 0.5).astype(np.uint8) for c in (chans[0], chans[1], chans[0])], axis=2)
    from_rows = bpy.data.images.new("detail", RES, RES, alpha=False)
    flat = np.concatenate([rgb[::-1] / 255.0, np.ones((RES, RES, 1))], axis=2).ravel()
    from_rows.pixels[:] = flat
    from_rows.filepath_raw = OUT
    from_rows.file_format = "PNG"
    from_rows.save()
    print(f"BAKED {OUT}: {hit.mean():.0%} of texels hit", flush=True)


main()
