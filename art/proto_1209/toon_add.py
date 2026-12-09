"""Toon copies (the balloon's shader from art/showcase.py: toon() + line() inverted hull) of the new models."""
import bpy, math, os
from mathutils import Vector
ROOT = "/home/nick/Projects/sky-surf"
src = open(ROOT + "/art/showcase.py").read()
g = {"bpy": bpy, "os": os, "math": math, "ROOT": ROOT}
exec(src[src.index("def toon("):src.index("STONE = mat(")], g)
toon, line = g["toon"], g["line"]
newc = bpy.data.collections["New models (2026-12-09)"]
col = bpy.data.collections.new("New models, toon (balloon shader)"); bpy.context.scene.collection.children.link(col)
DY = -40.0
def textured_toon(name, image):
    m = toon(name, (1, 1, 1)); nt = m.node_tree
    rgb = next(n for n in nt.nodes if n.type == "RGB")
    img = nt.nodes.new("ShaderNodeTexImage"); img.image = image
    for l in list(rgb.outputs[0].links):
        nt.links.new(img.outputs["Color"], l.to_socket)
    nt.nodes.remove(rgb); return m
def outline(o, thick):
    k = len(o.data.materials)
    s = o.modifiers.new("toon line", "SOLIDIFY"); s.thickness = thick; s.offset = 1; s.use_flip_normals = True
    s.material_offset = k; s.use_rim = False
# The game writes these colours to the screen as is (sRGB); Blender's Standard view would lift linear ones,
# so each is raised to 2.2 here, and the line made 0.4 x the colour on screen.
LINE_K = 0.65   # outline = 0.65 x the colour on screen (0.4 read too dark)
G = lambda rgb: tuple(x ** 2.2 for x in rgb)
C_COPPER = toon("needle copper", G((0.5, 0.27, 0.15))); C_DARK = toon("needle copperDark", G((0.32, 0.18, 0.11)))
C_IN = toon("needle inside", G((0.07, 0.04, 0.03)))
def toonify(src, name):
    """The painted material's own colour (whatever feeds its Base Color) through the toon bands."""
    m = src.copy(); m.name = name; nt = m.node_tree
    b = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED"); colour = b.inputs["Base Color"].links[0].from_socket
    out = next(n for n in nt.nodes if n.type == "OUTPUT_MATERIAL")
    t = toon("_tmp", (1, 1, 1)); tn = t.node_tree
    diff = nt.nodes.new("ShaderNodeBsdfDiffuse"); rgbn = nt.nodes.new("ShaderNodeShaderToRGB"); nt.links.new(diff.outputs[0], rgbn.inputs[0])
    ramp = nt.nodes.new("ShaderNodeValToRGB"); src_ramp = next(n for n in tn.nodes if n.type == "VALTORGB").color_ramp
    ramp.color_ramp.interpolation = "CONSTANT"; e = ramp.color_ramp.elements
    while len(e) < len(src_ramp.elements): e.new(0.5)
    for a, c in zip(e, src_ramp.elements): a.position, a.color = c.position, c.color
    nt.links.new(rgbn.outputs[0], ramp.inputs[0])
    mul = nt.nodes.new("ShaderNodeMix"); mul.data_type, mul.blend_type = "RGBA", "MULTIPLY"; mul.inputs["Factor"].default_value = 1
    nt.links.new(colour, mul.inputs[6]); nt.links.new(ramp.outputs[0], mul.inputs[7])
    em = nt.nodes.new("ShaderNodeEmission"); nt.links.new(mul.outputs[2], em.inputs[0]); nt.links.new(em.outputs[0], out.inputs[0])
    bpy.data.materials.remove(t); return m
C_COPPER = C_DARK  # unused: every piece now has its own copper (edge map)
TOONED = {"copper": C_COPPER, "inner_frame": C_DARK, "copper_inside": C_IN}
LINES = {}
def line_for(m, rgb):
    if m.name not in LINES: LINES[m.name] = line(m.name + "Line", tuple((LINE_K * x) ** 2.2 / 0.4 for x in rgb))
    return LINES[m.name]
RGB = {C_COPPER.name: (0.5, 0.27, 0.15), C_DARK.name: (0.32, 0.18, 0.11), C_IN.name: (0.07, 0.04, 0.03)}
copies = {}
for o in newc.objects:
    if o.type != "MESH" or not (o.name.startswith("copper_") or o.name.startswith("photo_") or o.name.endswith(("_frames", "_inner"))): continue
    c = o.copy(); c.data = o.data.copy(); c.name = "toon " + o.name; col.objects.link(c); copies[o] = c
    mats = list(c.data.materials)
    lines = []
    for m in mats:
        base = m.name if m.name.startswith("copper ") else m.name.split(".")[0]
        if base.startswith("copper ") and m.node_tree.nodes.get("edge map"):   # a piece's own copper (its baked edge map)
            if m.name not in TOONED: TOONED[m.name] = toonify(m, "toon " + m.name); RGB[TOONED[m.name].name] = (0.5, 0.27, 0.15)
            t = TOONED[m.name]; c.data.materials[len(lines)] = t; lines.append(line_for(t, RGB[t.name]))
        elif base in TOONED:
            t = TOONED[base]; c.data.materials[len(lines)] = t; lines.append(line_for(t, RGB[t.name]))
        else:   # a stamped stone piece: its painted texture through the toon bands
            img = next(n.image for n in m.node_tree.nodes if n.type == "TEX_IMAGE")
            t = textured_toon("toon " + m.name, img); c.data.materials[len(lines)] = t; lines.append(line_for(t, (0.6, 0.61, 0.63)))
    for l in lines: c.data.materials.append(l)
    outline(c, 0.06 if o.name.startswith("photo_") else 0.012 if o.name.endswith("_frames") else 0.03)
for o, c in copies.items():   # keep the needle's frames on their pieces
    if o.parent in copies: c.parent = copies[o.parent]
    elif o.parent is None: c.location = c.location + Vector((0, DY, 0))
for o in newc.objects:
    if o.type == "FONT" and "Surfer" not in o.data.body:
        cu = o.data.copy(); cu.body = o.data.body + " (toon)"; t = o.copy(); t.data = cu; t.location = o.location + Vector((0, DY, 0)); col.objects.link(t)
print("TOON", len(copies))
bpy.ops.wm.save_mainfile()
