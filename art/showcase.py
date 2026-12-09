"""Gather every model of the art pass into art/showcase.blend, to look at (not an export source).

    blender -b -P art/showcase.py -- <dir of assembled .obj>

- "Pillars, as the game stacks them": one example of each kind, assembled by the game's own code
  (Kit.emit at full detail, world seed 7: arches, towers and groves whole), stone / glyph band /
  metal faces coloured apart. Dumped to OBJ by a throwaway class that runs Kit and KitSet.
- "Props, at game size": turret with its barrel, balloon, core in its gyro rings and shield, beam.
- "Kit pieces": every piece of every kit, all classes and both LODs (from art/pillars/pillars.blend),
  hidden: tick it in the outliner to see them.
The sources stay art/pillars/pillars.blend and art/props/props.blend.
"""
import math
import os
import sys

import bpy
from mathutils import Matrix

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
objdir = sys.argv[sys.argv.index("--") + 1]


def textured(base, png):
    """A copy of `base` multiplied by 2 x a detail map, as WorldShader does (art/props/tile.py)."""
    m = base.copy()
    m.name = base.name + "Tex"
    nt = m.node_tree
    bsdf = nt.nodes.get("Principled BSDF")
    img = nt.nodes.new("ShaderNodeTexImage")
    img.image = bpy.data.images.load(os.path.join(ROOT, "assets", "models", png), check_existing=True)
    img.image.colorspace_settings.name = "Non-Color"
    img.image.pack()
    img.interpolation = "Cubic"
    mix = nt.nodes.new("ShaderNodeMix")
    mix.data_type, mix.blend_type = "RGBA", "MULTIPLY"
    mix.inputs["Factor"].default_value = 1.0
    mix.inputs[6].default_value = bsdf.inputs["Base Color"].default_value
    two = nt.nodes.new("ShaderNodeVectorMath")
    two.operation = "SCALE"
    two.inputs["Scale"].default_value = 2.0
    nt.links.new(img.outputs["Color"], two.inputs[0])
    nt.links.new(two.outputs["Vector"], mix.inputs[7])
    nt.links.new(mix.outputs[2], bsdf.inputs["Base Color"])
    return m


def mat(name, rgb, emit=0.0, alpha=1.0):
    m = bpy.data.materials.get(name) or bpy.data.materials.new(name)
    m.use_nodes = True
    b = m.node_tree.nodes.get("Principled BSDF")
    b.inputs["Base Color"].default_value = (*rgb, 1)
    b.inputs["Roughness"].default_value = 0.8
    if emit:
        b.inputs["Emission Color"].default_value = (*rgb, 1)
        b.inputs["Emission Strength"].default_value = emit
    if alpha < 1:
        b.inputs["Alpha"].default_value = alpha
        m.surface_render_method = "BLENDED"
    m.diffuse_color = (*rgb, alpha)
    return m


def toon(name, rgb, png=None, line_floor=0.42, emit=0.0, tinted=False, alpha=None):
    """The game's toon look for the balloon (WorldShader kindToon): light in three flat bands, no
    shine, the detail map's lines a darker shade of the colour (floored at line_floor), not black."""
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    diff = nt.nodes.new("ShaderNodeBsdfDiffuse")
    rgbn = nt.nodes.new("ShaderNodeShaderToRGB")
    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.interpolation = "CONSTANT"
    e = ramp.color_ramp.elements
    e[0].position, e[0].color = 0.0, (0.42, 0.42, 0.42, 1)
    e[1].position, e[1].color = 0.12, (0.72, 0.72, 0.72, 1)
    e.new(0.35).color = (1, 1, 1, 1)
    base = nt.nodes.new("ShaderNodeRGB")
    base.outputs[0].default_value = (*rgb, 1)
    colour = base.outputs[0]
    if png:
        img = nt.nodes.new("ShaderNodeTexImage")
        img.image = bpy.data.images.load(os.path.join(ROOT, "assets", "models", png), check_existing=True)
        img.image.colorspace_settings.name = "Non-Color"
        img.image.pack()
        two = nt.nodes.new("ShaderNodeMath")
        two.operation = "MULTIPLY"
        two.inputs[1].default_value = 2.0
        floor = nt.nodes.new("ShaderNodeMath")
        floor.operation = "MAXIMUM"
        floor.inputs[1].default_value = line_floor
        sep = nt.nodes.new("ShaderNodeSeparateColor")   # R: lines and paper; G: the shade (0.5 = none)
        nt.links.new(img.outputs["Color"], sep.inputs[0])
        nt.links.new(sep.outputs[0], two.inputs[0])
        nt.links.new(two.outputs[0], floor.inputs[0])
        shade = nt.nodes.new("ShaderNodeMath")
        shade.operation = "MULTIPLY"
        shade.inputs[1].default_value = 2.0
        nt.links.new(sep.outputs[1], shade.inputs[0])
        both = nt.nodes.new("ShaderNodeMath")
        both.operation = "MULTIPLY"
        nt.links.new(floor.outputs[0], both.inputs[0])
        nt.links.new(shade.outputs[0], both.inputs[1])
        detail = nt.nodes.new("ShaderNodeMix")
        detail.data_type, detail.blend_type = "RGBA", "MULTIPLY"
        detail.inputs["Factor"].default_value = 1.0
        nt.links.new(colour, detail.inputs[6])
        nt.links.new(both.outputs[0], detail.inputs[7])
        colour = detail.outputs[2]
    if tinted:   # the per-corner "tint" (build.py: the copper's rust, the gem's orange facets)
        attr = nt.nodes.new("ShaderNodeAttribute")
        attr.attribute_type, attr.attribute_name = "GEOMETRY", "tint"
        # The game writes its colour to the screen as is; Blender's Standard view lifts it to sRGB, which
        # would wash a 0.5 tint out to ~0.73. Raised to 2.2 here, it darkens by the game's own ratio.
        gam = nt.nodes.new("ShaderNodeGamma")
        gam.inputs["Gamma"].default_value = 2.2
        nt.links.new(attr.outputs["Color"], gam.inputs["Color"])
        tm = nt.nodes.new("ShaderNodeMix")
        tm.data_type, tm.blend_type = "RGBA", "MULTIPLY"
        tm.inputs["Factor"].default_value = 1.0
        nt.links.new(colour, tm.inputs[6])
        nt.links.new(gam.outputs["Color"], tm.inputs[7])
        colour = tm.outputs[2]
    mul = nt.nodes.new("ShaderNodeMix")
    mul.data_type, mul.blend_type = "RGBA", "MULTIPLY"
    mul.inputs["Factor"].default_value = 1.0
    nt.links.new(diff.outputs[0], rgbn.inputs[0])
    nt.links.new(rgbn.outputs[0], ramp.inputs[0])
    nt.links.new(colour, mul.inputs[6])
    nt.links.new(ramp.outputs[0], mul.inputs[7])
    em = nt.nodes.new("ShaderNodeEmission")
    nt.links.new(mul.outputs[2], em.inputs[0])
    shader = em.outputs[0]
    if emit:
        add = nt.nodes.new("ShaderNodeAddShader")
        glow = nt.nodes.new("ShaderNodeEmission")
        glow.inputs[0].default_value = (*rgb, 1)
        glow.inputs[1].default_value = emit
        nt.links.new(em.outputs[0], add.inputs[0])
        nt.links.new(glow.outputs[0], add.inputs[1])
        shader = add.outputs[0]
    if alpha is not None:   # the tint's alpha x alpha (the shield's cells: clear middles, solid edges)
        a = nt.nodes.new("ShaderNodeMath")
        a.operation = "MULTIPLY"
        a.inputs[1].default_value = alpha
        nt.links.new(attr.outputs["Alpha"], a.inputs[0])
        clear = nt.nodes.new("ShaderNodeBsdfTransparent")
        mix = nt.nodes.new("ShaderNodeMixShader")
        nt.links.new(a.outputs[0], mix.inputs[0])
        nt.links.new(clear.outputs[0], mix.inputs[1])
        nt.links.new(shader, mix.inputs[2])
        shader = mix.outputs[0]
        m.surface_render_method = "BLENDED"
        m.use_backface_culling = False
    nt.links.new(shader, out.inputs[0])
    m.diffuse_color = (*rgb, 1)
    return m


def line(name, rgb):
    """A toon outline shell: unlit, 0.4 x its part's colour, back faces only (the hull is inverted)."""
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    em = nt.nodes.new("ShaderNodeEmission")
    em.inputs[0].default_value = (*(0.4 * x for x in rgb), 1)
    nt.links.new(em.outputs[0], out.inputs[0])
    m.use_backface_culling = True
    m.diffuse_color = (*(0.4 * x for x in rgb), 1)
    return m


STONE = mat("stone", (0.62, 0.57, 0.48))
BAND = mat("band", (0.2, 0.75, 0.8), emit=1.5)
METAL = mat("metal", (0.2, 0.19, 0.18))
PROP = {
    "turret": mat("turret", (0.55, 0.14, 0.1)), "turretMetal": mat("turretMetal", (0.16, 0.14, 0.13)),
    "turretGlow": mat("turretGlow", (1.0, 0.45, 0.05), emit=4), "balloon": mat("balloon", (0.9, 0.25, 0.2)),
    "balloonSeed": mat("balloonSeed", (1.0, 0.7, 0.3), emit=4), "bronze": mat("bronze", (0.42, 0.3, 0.16)),
    "core": mat("core", (0.2, 0.85, 0.95), emit=3), "coreBand": mat("coreBand", (0.2, 0.18, 0.16)),
    "gyro": mat("gyro", (0.55, 0.6, 0.55)), "shield": toon("shield", (1, 1, 1), tinted=True, alpha=0.7),
    "beam": mat("beam", (0.3, 0.85, 0.95), emit=2, alpha=0.4),
}
# The balloon, toon (2026-12-08): brighter red, old copper, a yellow gem; outlines a darker shade.
TOON_RGB = {"balloon": (1.0, 0.2, 0.13), "copper": (0.5, 0.27, 0.15), "copperDark": (0.32, 0.18, 0.11),
            "balloonSeed": (1.0, 0.82, 0.12), "silver": (0.48, 0.5, 0.53)}
for k, rgb in TOON_RGB.items():
    PROP[k] = toon(k, rgb, png={"balloon": "balloon_detail.png", "silver": "silver_detail.png"}.get(k), emit=0.6 if k == "balloonSeed" else 0.0,
                   tinted=k != "balloon")
    PROP[k + "Line"] = line(k + "Line", rgb)
PROP_TEX = {}


def collection(name, parent=None):
    c = bpy.data.collections.new(name)
    (parent or bpy.context.scene.collection).children.link(c)
    return c


def label(text, at, size, col):
    cu = bpy.data.curves.new(text, "FONT")
    cu.body = text
    cu.size = size
    cu.align_x = "CENTER"
    o = bpy.data.objects.new("label " + text, cu)
    o.location = at
    o.rotation_euler = (math.radians(90), 0, 0)
    o.data.materials.append(mat("label", (0.95, 0.95, 0.95)))
    col.objects.link(o)


def main():
    # Start clean but keep the default screen (so the file opens in a normal layout).
    for o in list(bpy.data.objects):
        bpy.data.objects.remove(o)
    scene = bpy.context.scene
    world = scene.world or bpy.data.worlds.new("World")
    scene.world = world
    world.color = (0.55, 0.7, 0.9)

    # ---- Pillars ----
    pillars = collection("Pillars, as the game stacks them")
    order = [("spire", "Spire"), ("needle", "Needle"), ("leaning", "Leaning spire (spire kit, shown upright)"),
             ("stump", "Stump"), ("grove", "Grove"), ("arch", "Arch"), ("tower", "Stepped tower"),
             ("mesa", "Mesa"), ("mesa_with_spire", "Mesa with its spire"), ("monolith", "Monolith (the hero, 434 m)")]
    x = 0.0
    tallest = 0.0
    for fname, title in order:
        before = set(bpy.data.objects)
        bpy.ops.wm.obj_import(filepath=os.path.join(objdir, fname + ".obj"), forward_axis="Y", up_axis="Z")
        new = [o for o in bpy.data.objects if o not in before]
        lo = [min((o.matrix_world @ v.co)[k] for o in new for v in o.data.vertices) for k in range(3)]
        hi = [max((o.matrix_world @ v.co)[k] for o in new for v in o.data.vertices) for k in range(3)]
        w = hi[0] - lo[0]
        cx = (hi[0] + lo[0]) / 2
        cy = (hi[1] + lo[1]) / 2
        for o in new:
            for c in o.users_collection:
                c.objects.unlink(o)
            pillars.objects.link(o)
            o.location.x += x + w / 2 - cx
            o.location.y -= cy
            for i, m in enumerate(o.data.materials):
                n = m.name.split(".")[0] if m else "stone"
                o.data.materials[i] = {"band": BAND, "metal": METAL}.get(n, STONE)
            o.data.polygons.foreach_set("use_smooth", [False] * len(o.data.polygons))
        label(title, (x + w / 2, -(hi[1] - lo[1]) / 2 - 20, hi[2] + 12), max(6.0, w * 0.12), pillars)
        tallest = max(tallest, hi[2])
        x += w + 60.0
    keep = {STONE, BAND, METAL, *PROP.values(), *PROP_TEX.values()}
    for m in list(bpy.data.materials):   # the importer's own copies
        if m.users == 0 and m not in keep and m.name != "label":
            bpy.data.materials.remove(m)

    # ---- Props ----
    props = collection("Props, at game size")
    with bpy.data.libraries.load(os.path.join(HERE, "props", "props.blend")) as (src, dst):
        dst.objects = list(src.objects)
    place = {   # prop: (location, scale)
        "turret": ((0, 0, 0), 1), "barrel": ((0, 3.5, 1.5), 1), "balloon": ((30, 0, 6), 6),
        "core": ((70, 0, 14), 4.5), "gyro": ((70, 0, 14), 0.8), "shield": ((70, 0, 14), 12), "beam": ((70, 0, 14 + 9 + 30), (4, 4, 60)),
    }
    py = -260.0
    for o in dst.objects:
        name = o.name.split("_")[0]
        props.objects.link(o)
        loc, s = place[name]
        o.location = (loc[0], loc[1] + py, loc[2])
        o.scale = s if isinstance(s, tuple) else (s, s, s)
        o.data.materials.clear()
        tex = {"turret": "turret_detail.png", "gyro": "ring.png"}.get(o["material"])   # the balloon's is in its toon material
        if tex and o.get("uv"):   # the detail maps, on the parts that carry UVs (as the game has them)
            PROP_TEX.setdefault(o["material"], textured(PROP[o["material"]], tex))
            o.data.materials.append(PROP_TEX[o["material"]])
        else:
            o.data.materials.append(PROP[o["material"]])
        if name == "gyro":   # the game turns two rings round the core: show them crossed
            o.rotation_euler = (0, 0, math.radians(35))
            g2 = o.copy()
            g2.scale = (0.511,) * 3   # the game's second ring (the designer's size, 2026-12-08)
            g2.rotation_euler = (math.radians(60), 0, math.radians(-30))
            props.objects.link(g2)
    # The generated high-poly models (to3d.py) the turret and balloon maps were baked from (bake.py),
    # fitted as the bake fitted them, beside each prop.
    import json
    high = collection("Generated high-poly (baked from)")
    for name, (loc, s), dx in (("turret", place["turret"], 12.0), ("balloon", place["balloon"], 14.0)):
        fit = os.path.join(ROOT, "shots", "art", "comfy", "bake", name + "_detail_fit.json")
        if not os.path.exists(fit):
            continue
        f = json.load(open(fit))
        glb = os.path.join(ROOT, "shots", "art", "comfy", "bake", os.path.basename(f["glb"]))
        before = set(bpy.data.objects)
        bpy.ops.import_scene.gltf(filepath=glb if os.path.exists(glb) else f["glb"])
        M = Matrix(f["matrix"])
        place_m = Matrix.Translation((loc[0] + dx, loc[1] + py, loc[2])) @ Matrix.Scale(s, 4)
        for o in set(bpy.data.objects) - before:
            for c in list(o.users_collection):
                c.objects.unlink(o)
            high.objects.link(o)
            if o.type == "MESH":
                o.data.transform(o.matrix_world)
                o.matrix_world = place_m @ M
            o.parent = None
        label("generated", (loc[0] + dx, py - 12, -5 if name == "turret" else -2), 2.2, high)   # under it
    label("Turret + barrel", (0, py - 12, 9), 3, props)
    label("Balloon", (30, py - 12, 17), 3, props)
    label("Core, gyro rings, shield, beam", (70, py - 20, 30), 4, props)

    # ---- Kit pieces (hidden) ----
    pieces = collection("Kit pieces (every piece, both LODs)")
    with bpy.data.libraries.load(os.path.join(HERE, "pillars", "pillars.blend")) as (src, dst):
        dst.objects = list(src.objects)
    for o in dst.objects:
        pieces.objects.link(o)
        o.location.y -= 700
        o.data.materials.clear()
        o.data.materials.append(STONE)
    bpy.context.view_layer.layer_collection.children[pieces.name].exclude = True

    # ---- View: solid shading in material colours, framed on the pillars ----
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type != "VIEW_3D":
                continue
            sp = area.spaces[0]
            sp.shading.type = "SOLID"
            sp.shading.color_type = "MATERIAL"
            sp.shading.light = "STUDIO"
            sp.shading.show_cavity = True
            sp.clip_start, sp.clip_end = 0.5, 20000
            sp.overlay.show_floor = False
            r = sp.region_3d
            r.view_location = (x / 2, -120, tallest * 0.3)
            r.view_distance = x * 0.75
            r.view_rotation = (0.75, 0.66, 0, 0)
            r.view_rotation.normalize()
    scene.render.engine = "BLENDER_EEVEE"
    bpy.ops.wm.save_as_mainfile(filepath=os.path.join(HERE, "showcase.blend"))
    print("SAVED showcase", len(pillars.objects), "pillar objects", len(props.objects), "props", len(pieces.objects), "pieces")


main()
