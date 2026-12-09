"""Builds the surfer's base body into a .blend (headless, rerunnable: it starts from an empty scene).

    blender -b --factory-startup --python art/surfer/build_base.py -- [--voxel 0.0015] [--preview]
        [--faces 24000] [--out art/surfer/surfer_base.blend]

Run order of the surfer pipeline: build_base.py -> render_turnaround.py (clothes and hair later).
Objects it writes:
  surfer_sculpt   dense mesh straight from the distance field (hidden; the shrinkwrap target)
  surfer_base     quad cage from QuadriFlow, mirror-symmetric, for rigging, cloth and UVs
  surfer_high     surfer_base subdivided twice and shrinkwrapped onto the sculpt: the high poly
  eye_R, eye_L    eyeballs (white, big iris, pupil) seated in the sockets
--preview skips the retopology (the sculpt is shown instead): seconds, for checking proportions.
"""
import math
import os
import sys
import time

import bpy
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import body_sdf as B      # noqa: E402
import sdf_mesher as M    # noqa: E402

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
opt = {"voxel": "0.0015", "faces": "24000", "out": os.path.join(HERE, "surfer_base.blend")}
flags = set()
i = 0
while i < len(argv):
    if argv[i] in ("--preview",):
        flags.add(argv[i][2:])
    else:
        opt[argv[i][2:]] = argv[i + 1]
        i += 1
    i += 1
H_VOX = float(opt["voxel"])
PREVIEW = "preview" in flags


def log(*a):
    print("[surfer]", *a, flush=True)


def reset_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    sc.unit_settings.system = "METRIC"
    return sc


def mesh_object(name, verts, faces, coll):
    me = bpy.data.meshes.new(name)
    me.from_pydata(verts.tolist(), [], faces)
    me.validate()
    ob = bpy.data.objects.new(name, me)
    coll.objects.link(ob)
    return ob


def ctx(ob):
    return bpy.context.temp_override(object=ob, active_object=ob, selected_objects=[ob],
                                     selected_editable_objects=[ob])


def apply_all(ob):
    for m in list(ob.modifiers):
        with ctx(ob):
            bpy.ops.object.modifier_apply(modifier=m.name)


def signed_volume(me):
    co = np.empty(len(me.vertices) * 3)
    me.vertices.foreach_get("co", co)
    co = co.reshape(-1, 3)
    me.calc_loop_triangles()
    tri = np.empty(len(me.loop_triangles) * 3, dtype=np.int32)
    me.loop_triangles.foreach_get("vertices", tri)
    t = co[tri.reshape(-1, 3)]
    return np.einsum("ij,ij->i", t[:, 0], np.cross(t[:, 1], t[:, 2])).sum() / 6.0


def make_outward(ob):
    if signed_volume(ob.data) < 0:
        ob.data.flip_normals()
        log("flipped normals outward")


def smooth_shade(ob):
    for p in ob.data.polygons:
        p.use_smooth = True


# ---------------------------------------------------------------- materials
def skin_material():
    m = bpy.data.materials.new("skin")
    m.use_nodes = True
    bsdf = m.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Base Color"].default_value = (0.80, 0.62, 0.53, 1)
    bsdf.inputs["Roughness"].default_value = 0.55
    bsdf.inputs["Subsurface Weight"].default_value = 0.25
    bsdf.inputs["Subsurface Radius"].default_value = (0.9, 0.35, 0.2)
    bsdf.inputs["Subsurface Scale"].default_value = 0.004
    return m


def eye_material():
    """White sclera, a big iris (darker at the top, anime style) and a pupil, mapped flat onto the
    eyeball's front: by the distance from its local Y axis, so the iris reads round from the front."""
    m = bpy.data.materials.new("eye")
    m.use_nodes = True
    nt = m.node_tree
    bsdf = nt.nodes["Principled BSDF"]
    bsdf.inputs["Roughness"].default_value = 0.06
    tc = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(tc.outputs["Object"], sep.inputs[0])
    comb = nt.nodes.new("ShaderNodeCombineXYZ")
    nt.links.new(sep.outputs["X"], comb.inputs["X"])
    nt.links.new(sep.outputs["Z"], comb.inputs["Y"])
    length = nt.nodes.new("ShaderNodeVectorMath")
    length.operation = "LENGTH"
    nt.links.new(comb.outputs[0], length.inputs[0])
    rel = nt.nodes.new("ShaderNodeMath")           # 0 at the centre of the front, 1 at the rim
    rel.operation = "DIVIDE"
    rel.inputs[1].default_value = B.EYES["radius"]
    nt.links.new(length.outputs["Value"], rel.inputs[0])
    ramp = nt.nodes.new("ShaderNodeValToRGB")
    cr = ramp.color_ramp
    cr.elements[0].position, cr.elements[0].color = 0.0, (0.01, 0.01, 0.02, 1)
    cr.elements[1].position, cr.elements[1].color = 1.0, (0.92, 0.92, 0.94, 1)
    for pos, col in ((0.22, (0.01, 0.01, 0.02, 1)), (0.25, (0.30, 0.55, 0.80, 1)),
                     (0.52, (0.10, 0.24, 0.48, 1)), (0.56, (0.03, 0.05, 0.12, 1)),
                     (0.60, (0.92, 0.92, 0.94, 1))):
        cr.elements.new(pos).color = col
    nt.links.new(rel.outputs[0], ramp.inputs["Fac"])
    # Anime shading: the upper iris in the lid's shadow.
    top = nt.nodes.new("ShaderNodeMapRange")
    top.inputs["From Min"].default_value = -0.2 * B.EYES["radius"]
    top.inputs["From Max"].default_value = 0.6 * B.EYES["radius"]
    top.inputs["To Min"].default_value = 1.0
    top.inputs["To Max"].default_value = 0.35
    nt.links.new(sep.outputs["Z"], top.inputs["Value"])
    is_iris = nt.nodes.new("ShaderNodeMath")
    is_iris.operation = "LESS_THAN"
    is_iris.inputs[1].default_value = 0.56
    nt.links.new(rel.outputs[0], is_iris.inputs[0])
    shade = nt.nodes.new("ShaderNodeMix")
    shade.data_type = "FLOAT"
    shade.inputs["A"].default_value = 1.0
    nt.links.new(is_iris.outputs[0], shade.inputs["Factor"])
    nt.links.new(top.outputs["Result"], shade.inputs["B"])
    mul = nt.nodes.new("ShaderNodeMix")
    mul.data_type = "RGBA"
    mul.blend_type = "MULTIPLY"
    mul.inputs["Factor"].default_value = 1.0
    nt.links.new(ramp.outputs["Color"], mul.inputs["A"])
    nt.links.new(shade.outputs["Result"], mul.inputs["B"])
    nt.links.new(mul.outputs["Result"], bsdf.inputs["Base Color"])
    return m


# ---------------------------------------------------------------- build
def main():
    t0 = time.time()
    sc = reset_scene()
    coll = bpy.data.collections.new("surfer")
    sc.collection.children.link(coll)

    prims = B.build()
    pts, tris, quads = M.polygonize(prims, H_VOX, log=log)
    faces = [tuple(q) for q in quads.tolist()] + [tuple(t) for t in tris.tolist()]
    sculpt = mesh_object("surfer_sculpt", pts, faces, coll)
    make_outward(sculpt)
    sm = sculpt.modifiers.new("relax", "SMOOTH")       # takes off the voxel stair-stepping
    sm.factor, sm.iterations = 0.5, 3
    apply_all(sculpt)
    smooth_shade(sculpt)
    skin = skin_material()
    sculpt.data.materials.append(skin)
    log(f"sculpt: {len(sculpt.data.polygons)} faces, {time.time() - t0:.1f} s")

    if PREVIEW:
        body = sculpt
    else:
        # Quad cage: decimate a copy (QuadriFlow is slow on 1M faces), then QuadriFlow with X symmetry.
        cage = sculpt.copy()
        cage.data = sculpt.data.copy()
        cage.name = cage.data.name = "surfer_base"
        coll.objects.link(cage)
        dec = cage.modifiers.new("dec", "DECIMATE")
        dec.ratio = min(1.0, 300000 / max(1, len(cage.data.polygons) * 2))
        apply_all(cage)
        cage.data.use_mirror_x = True
        with ctx(cage):
            r = bpy.ops.object.quadriflow_remesh(target_faces=int(opt["faces"]), use_mesh_symmetry=True,
                                                 use_preserve_sharp=False, use_preserve_boundary=False,
                                                 smooth_normals=True, seed=7)
        log(f"quadriflow {r}: {len(cage.data.polygons)} faces, {time.time() - t0:.1f} s")
        make_outward(cage)
        smooth_shade(cage)
        cage.data.materials.clear()
        cage.data.materials.append(skin)

        high = cage.copy()
        high.data = cage.data.copy()
        high.name = high.data.name = "surfer_high"
        coll.objects.link(high)
        sub = high.modifiers.new("subd", "SUBSURF")
        sub.levels = sub.render_levels = 2
        sw = high.modifiers.new("onto_sculpt", "SHRINKWRAP")
        sw.target = sculpt
        sw.wrap_method = "NEAREST_SURFACEPOINT"
        apply_all(high)
        smooth_shade(high)
        log(f"high: {len(high.data.polygons)} faces, {time.time() - t0:.1f} s")
        # The cage drives rigging and cloth later; it keeps a live level-1 subdivision for the viewport.
        sub = cage.modifiers.new("subd", "SUBSURF")
        sub.levels, sub.render_levels = 1, 1
        cage.hide_render = True
        cage.hide_set(True)
        sculpt.hide_render = True
        sculpt.hide_set(True)
        body = high

    # Eyeballs.
    eye_mat = eye_material()
    c, r = B.EYES["centre"], B.EYES["radius"]
    for side, sx in (("R", 1.0), ("L", -1.0)):
        me = bpy.data.meshes.new(f"eye_{side}")
        ob = bpy.data.objects.new(f"eye_{side}", me)
        coll.objects.link(ob)
        import bmesh
        bm = bmesh.new()
        bmesh.ops.create_uvsphere(bm, u_segments=48, v_segments=24, radius=r)
        bm.to_mesh(me)
        bm.free()
        smooth_shade(ob)
        ob.location = (sx * c[0], c[1], c[2])
        ob.scale = B.EYES["scale"]
        me.materials.append(eye_mat)

    sc["surfer_body"] = body.name
    sc["surfer_voxel"] = H_VOX
    out = opt["out"]
    os.makedirs(os.path.dirname(out), exist_ok=True)
    bpy.ops.wm.save_as_mainfile(filepath=out, compress=True)
    log(f"saved {out} ({time.time() - t0:.1f} s)")


main()
