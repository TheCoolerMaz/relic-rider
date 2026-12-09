"""The designer's picks from art/showcase.blend into the game, to fly past (2026-12-09).

    blender -b art/showcase.blend -P art/proto_1209/export_game.py

Reads the showcase as it is (never saves it) and writes assets/models/proto/:
  pillar.g3db  the stamped worn stone pillar ("New models (2026-12-09)", photo_worn_*), its painted
               images as they are; material "painted_<piece>" (WorldShader: the texture is the colour)
  needle.g3db  the toon copper needle ("New models, toon", toon copper_*: each piece with its hex
               frames and inner framework); the copper network (noise, AO, verdigris, the baked
               sharp-edge darkening) baked to a texture per piece; material "toonPainted_<piece>"
               (toon bands, the texture is the colour), inverted-hull outlines "<mat>Line" as
               art/props/build.py makes them
Each model is its pieces stacked to a game height (nodes reusing the pieces' meshes): the needle
~140 m (the game's needles: 140-340 m), the pillar ~80 m. Blender (x, y, z) -> game (x, z, -y).
"""
import math
import os
import sys

import bmesh
import bpy
from mathutils import Matrix

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, os.path.join(ROOT, "art", "common"))
import g3d  # noqa: E402

OUT = os.path.join(ROOT, "assets", "models", "proto")
os.makedirs(OUT, exist_ok=True)
NEEDLE_STACK = ["foot_v1"] + ["shaft8_v0", "shaft8_v1", "shaft8_v0", "collar_v1", "shaft8_v1", "shaft8_v0", "shaft8_v1", "collar_v0"] * 2 \
    + ["shaft8_v0", "shaft8_v1", "shaft8_v0", "collar_v1", "shaft8_v1", "cap_v1"]
PILLAR_STACK = ["foot_v0", "shaft9_v0", "shaft12_v0", "collar_v0", "shaft9_v1", "shaft12_v0", "collar_v1",
                "shaft9_v0", "shaft12_v0", "cap_v0"]


def game_rgb(c):
    """Blender's linear colour -> the game's (the game's colours are display values: ^(1/2.2))."""
    return [float(round(max(0.0, x) ** (1 / 2.2), 4)) for x in c[:3]]


def arrays(me, mx, faces, uv=True):
    """Indexed (verts, indices) of the given polygons: position, flat normal, UV (v flipped)."""
    me.calc_loop_triangles()
    layer = me.uv_layers.active if uv else None
    nmx = mx.to_3x3().inverted_safe().transposed()
    stride = 8 if layer else 6
    verts, index, lookup = [], [], {}
    for tri in me.loop_triangles:
        if tri.polygon_index not in faces:
            continue
        n = (nmx @ tri.normal).normalized()
        for li in tri.loops:
            p = mx @ me.vertices[me.loops[li].vertex_index].co
            t = tuple(layer.data[li].uv) if layer else ()
            key = tuple(round(x, 5) for x in (*p, *t)) + tuple(round(x, 4) for x in n)
            k = lookup.get(key)
            if k is None:
                k = len(verts) // stride
                lookup[key] = k
                verts += [p.x, p.z, -p.y, n.x, n.z, -n.y] + ([t[0], 1.0 - t[1]] if layer else [])
            index.append(k)
    assert len(verts) // stride < 65536
    return verts, index


def shell(me, mx, thickness):
    """The outline: the mesh pushed out along its vertex normals, faces reversed (build.py outline)."""
    bm = bmesh.new()
    bm.from_mesh(me)
    bm.transform(mx)
    bm.normal_update()
    for v in bm.verts:
        v.co += v.normal * thickness
    bmesh.ops.reverse_faces(bm, faces=bm.faces)
    out = bpy.data.meshes.new("shell")
    bm.to_mesh(out)
    bm.free()
    return arrays(out, Matrix.Identity(4), set(range(len(out.polygons))), uv=False)


class Model:
    def __init__(self):
        self.meshes, self.materials, self.mat_ids = [], [], set()

    def material(self, mid, diffuse=(1, 1, 1), emissive=(0, 0, 0), texture=None):
        if mid in self.mat_ids:
            return mid
        m = {"id": mid, "diffuse": [float(x) for x in diffuse], "emissive": [float(x) for x in emissive]}
        if texture:
            m["textures"] = [{"id": texture, "filename": texture, "type": "DIFFUSE"}]
        self.materials.append(m)
        self.mat_ids.add(mid)
        return mid

    def part(self, pid, verts, index, uv):
        attrs = ["POSITION", "NORMAL"] + (["TEXCOORD0"] if uv else [])
        self.meshes.append({"attributes": attrs, "vertices": [float(round(v, 5)) for v in verts],
                            "parts": [{"id": pid, "type": "TRIANGLES", "indices": [i - 65536 if i > 32767 else i for i in index]}]})
        return pid

    def write(self, name, pieces, stack):
        """pieces: {slot: (height, bottom, [(partid, matid)])}; nodes stacked bottom to top."""
        nodes, y = [], 0.0
        for k, slot in enumerate(stack):
            h, bottom, parts = pieces[slot]
            nodes.append({"id": f"{k:02d}_{slot}", "translation": [0.0, float(round(y - bottom, 4)), 0.0],
                          "parts": [{"meshpartid": p, "materialid": m} for p, m in parts]})
            y += h
        model = {"version": g3d.VERSION, "id": "", "meshes": self.meshes, "materials": self.materials, "nodes": nodes, "animations": []}
        path = os.path.join(OUT, name + ".g3db")
        with open(path, "wb") as f:
            f.write(g3d.ubjson(model))
        tris = sum(len(m["parts"][0]["indices"]) for m in self.meshes) // 3
        print("EXPORTED", name, len(stack), "pieces stacked", round(y, 1), "m,", tris, "triangles in the parts,",
              os.path.getsize(path) // 1024, "KB", flush=True)


def save_png(img, fname):
    """A copy of the image's bytes as a PNG (packed images have no file to copy)."""
    out = bpy.data.images.new("out_" + fname, img.size[0], img.size[1], alpha=False)
    out.pixels.foreach_set(list(img.pixels))   # byte images: the stored (display) values, unchanged
    out.filepath_raw = os.path.join(OUT, fname)
    out.file_format = "PNG"
    out.save()


def pillar():
    m = Model()
    pieces = {}
    saved = set()
    for o in bpy.data.collections["New models (2026-12-09)"].objects:
        if o.type != "MESH" or not o.name.startswith("photo_worn_"):
            continue
        slot = o.name[len("photo_worn_"):]
        mat = o.data.materials[0]
        img = next(n.image for n in mat.node_tree.nodes if n.type == "TEX_IMAGE")
        fname = "pillar_" + img.name.replace(" ", "_") + ".png"
        if fname not in saved:
            save_png(img, fname)
            saved.add(fname)
        mx = Matrix.Identity(4)
        mx = o.matrix_world.to_3x3().to_4x4()
        zs = [(mx @ v.co).z for v in o.data.vertices]
        verts, index = arrays(o.data, mx, set(range(len(o.data.polygons))))
        mid = m.material("painted_" + slot, texture=fname)
        pieces[slot] = (max(zs) - min(zs), min(zs), [(m.part(slot, verts, index, True), mid)])
    m.write("pillar", pieces, PILLAR_STACK)


def bake_colour(o, res):
    """Cycles: the copper's colour (before the toon ramp) baked to an image on the object's UVs."""
    mat = o.data.materials[0]
    nt = mat.node_tree
    nt.links.new(nt.nodes["Mix.002"].outputs["Result"], nt.nodes["Emission"].inputs["Color"])
    img = bpy.data.images.new("bake_" + o.name, res, res, alpha=False)
    for slot in o.data.materials:
        if slot is None or not slot.use_nodes:
            continue
        node = slot.node_tree.nodes.new("ShaderNodeTexImage")
        node.image = img
        slot.node_tree.nodes.active = node
    for md in o.modifiers:
        md.show_render = md.show_viewport = False
    bpy.ops.object.select_all(action="DESELECT")
    o.select_set(True)
    bpy.context.view_layer.objects.active = o
    bpy.ops.object.bake(type="EMIT", margin=8, use_clear=True)
    for slot in o.data.materials:
        if slot is not None and slot.use_nodes:
            slot.node_tree.nodes.remove(slot.node_tree.nodes.active)
    for md in o.modifiers:
        md.show_render = md.show_viewport = True
    return img


def line_colour(o):
    for s in o.data.materials:
        if s is not None and s.name.endswith("Line") and s.use_nodes:
            return game_rgb(s.node_tree.nodes["Emission"].inputs["Color"].default_value)
    return [0.2, 0.1, 0.05]


def needle():
    sc = bpy.context.scene
    sc.render.engine = "CYCLES"
    sc.cycles.samples = 16
    sc.cycles.use_denoising = False
    for c in bpy.data.collections:   # bake needs the objects enabled in the view layer
        c.hide_render = False
    m = Model()
    pieces = {}
    roots = [o for o in bpy.data.collections["New models, toon (balloon shader)"].objects
             if o.type == "MESH" and o.parent is None and o.name.startswith("toon copper_")]
    for root in roots:
        slot = root.name[len("toon copper_"):].replace("_lod0", "")
        rmx = root.matrix_world.to_3x3().to_4x4()
        inv = root.matrix_world.inverted()
        zs = [(rmx @ v.co).z for v in root.data.vertices]
        parts = []
        for o in [root] + sorted(root.children, key=lambda c: c.name):
            mx = rmx if o is root else rmx @ inv @ o.matrix_world   # the child in the root's frame
            pid = o.name.replace(" ", "_")
            thick = next((md.thickness for md in o.modifiers if md.type == "SOLIDIFY"), 0.03)
            if o.name.endswith("_inner"):   # plain dark framework, no UVs
                d = game_rgb(o.data.materials[0].node_tree.nodes["Color"].outputs[0].default_value)
                mid = m.material("copperDark", diffuse=d)
                verts, index = arrays(o.data, mx, set(range(len(o.data.polygons))), uv=False)
                parts.append((m.part(pid, verts, index, False), mid))
                lid = m.material("copperDarkLine", diffuse=(0, 0, 0), emissive=line_colour(o))
            else:
                res = 1024 if o is root else 512
                img = bake_colour(o, res)
                fname = "needle_" + pid + ".png"
                save_png(img, fname)
                mid = m.material("toonPainted_" + pid, texture=fname)
                outer = {p.index for p in o.data.polygons if p.material_index == 0}
                verts, index = arrays(o.data, mx, outer)
                parts.append((m.part(pid, verts, index, True), mid))
                hole = {p.index for p in o.data.polygons if p.material_index != 0}
                if hole:   # the holes' walls and the cavity: near black (needle inside)
                    verts, index = arrays(o.data, mx, hole, uv=False)
                    d = game_rgb(bpy.data.materials["needle inside"].node_tree.nodes["Color"].outputs[0].default_value)
                    parts.append((m.part(pid + "_hole", verts, index, False), m.material("copperInside", diffuse=d)))
                lid = m.material("toonPainted_" + pid + "Line", diffuse=(0, 0, 0), emissive=line_colour(o))
            verts, index = shell(o.data, mx, thick)
            parts.append((m.part(pid + "_line", verts, index, False), lid))
            print("PIECE", o.name, flush=True)
        pieces[slot] = (max(zs) - min(zs), min(zs), parts)
    m.write("needle", pieces, NEEDLE_STACK)


pillar()
needle()
