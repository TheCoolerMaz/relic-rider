"""The balloon frame (toon material "copper": straps, crown, neck) takes the needle's copper colour, keeping its
toon bands and its rust tint; Geometry Position so the noise is in metres on the scaled prop."""
import bpy, sys
sys.path.insert(0, "/home/nick/Projects/sky-surf/art/proto_1209")
import copper as CU
m = bpy.data.materials["copper"]; nt = m.node_tree
rgb = next(n for n in nt.nodes if n.type == "RGB")
pos = nt.nodes.new("ShaderNodeNewGeometry").outputs["Position"]
col, _ = CU.colour(nt, pos)
for l in list(rgb.outputs[0].links): nt.links.new(col, l.to_socket)
nt.nodes.remove(rgb)
users = [o.name for o in bpy.data.objects if o.type == "MESH" and any(s.material == m for s in o.material_slots)]
print("BALLOON COPPER on", users)
bpy.ops.wm.save_mainfile()
