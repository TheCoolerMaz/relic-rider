import bpy
c = bpy.data.collections["New models (2026-12-09)"]
for o in c.objects:
    if o.type == "FONT": o.visible_shadow = False
s = bpy.data.objects.get("surfer") or next(o for o in c.objects if o.name.startswith("surfer") and o.type == "MESH")
print("UV", [u.name for u in s.data.uv_layers], [m.name for m in s.data.materials if m])
im = bpy.data.images.load("/home/nick/Projects/sky-surf/assets/models/surfer_skin.png", check_existing=True); im.pack()
m = bpy.data.materials.new("surfer_painted"); m.use_nodes = True; nt = m.node_tree
t = nt.nodes.new("ShaderNodeTexImage"); t.image = im
b = nt.nodes["Principled BSDF"]; nt.links.new(t.outputs["Color"], b.inputs["Base Color"]); b.inputs["Roughness"].default_value = 0.7
s.data.materials.clear(); s.data.materials.append(m)
bpy.ops.wm.save_mainfile()
print("FIXED")
