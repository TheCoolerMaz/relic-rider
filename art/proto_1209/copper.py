"""The copper of the needle prototype (2026-12-09), shared by the needle and the balloon frame in the showcase.

colour(nt, coord): builds the copper's colour network in node tree nt from a position socket in metres
(Object coordinates on unscaled pieces, Geometry Position on scaled props) and returns its colour output:
mottled warm copper, darker in the recesses (AO), small verdigris patches.
oxidise(nt, colour, coord): adds the collar gradient on top: from the piece's ends next to a collar
(object properties z_lo / z_hi, flags ox_lo / ox_hi) verdigris fading straight into the copper over FALL metres,
broken up by noise.
"""
import bpy

FALL = 0.9


def colour(nt, coord):
    n, L = nt.nodes, nt.links
    nz = n.new("ShaderNodeTexNoise"); nz.inputs["Scale"].default_value = 0.6; nz.inputs["Detail"].default_value = 8; L.new(coord, nz.inputs["Vector"])
    ramp = n.new("ShaderNodeValToRGB"); e = ramp.color_ramp.elements
    e[0].position = 0.35; e[0].color = (0.30, 0.13, 0.06, 1); e[1].position = 0.62; e[1].color = (0.92, 0.48, 0.27, 1)
    L.new(nz.outputs["Fac"], ramp.inputs[0])
    ao = n.new("ShaderNodeAmbientOcclusion"); ao.inputs["Distance"].default_value = 0.6
    aor = n.new("ShaderNodeMapRange"); aor.inputs["To Min"].default_value = 0.45; L.new(ao.outputs["AO"], aor.inputs["Value"])
    dark = n.new("ShaderNodeMix"); dark.data_type = "RGBA"; dark.blend_type = "MULTIPLY"
    L.new(aor.outputs[0], dark.inputs["Factor"]); L.new(ramp.outputs["Color"], dark.inputs[6]); dark.inputs[7].default_value = (0.35, 0.2, 0.12, 1)
    vg = n.new("ShaderNodeTexNoise"); vg.inputs["Scale"].default_value = 1.6; vg.inputs["Detail"].default_value = 6; L.new(coord, vg.inputs["Vector"])
    vr = n.new("ShaderNodeValToRGB"); vr.color_ramp.elements[0].position = 0.68; vr.color_ramp.elements[1].position = 0.74
    L.new(vg.outputs["Fac"], vr.inputs[0])
    inv = n.new("ShaderNodeMath"); inv.operation = "SUBTRACT"; inv.inputs[0].default_value = 1.0; L.new(ao.outputs["AO"], inv.inputs[1])
    vm = n.new("ShaderNodeMath"); vm.operation = "ADD"; L.new(vr.outputs["Color"], vm.inputs[0]); L.new(inv.outputs[0], vm.inputs[1])
    vc = n.new("ShaderNodeMath"); vc.operation = "MULTIPLY"; vc.inputs[1].default_value = 0.45; vc.use_clamp = True; L.new(vm.outputs[0], vc.inputs[0])
    green = n.new("ShaderNodeMix"); green.data_type = "RGBA"; L.new(vc.outputs[0], green.inputs["Factor"])
    L.new(dark.outputs[2], green.inputs[6]); green.inputs[7].default_value = (0.08, 0.22, 0.15, 1)
    green.label = "copper colour"
    return green.outputs[2], vc.outputs[0]


def _attr(nt, name):
    a = nt.nodes.new("ShaderNodeAttribute"); a.attribute_type = "OBJECT"; a.attribute_name = name
    return a.outputs["Fac"]


def oxidise(nt, col, coord):
    n, L = nt.nodes, nt.links
    sep = n.new("ShaderNodeSeparateXYZ"); L.new(coord, sep.inputs[0])
    # distance to each flagged end, in metres; an unflagged end is pushed far away
    def end_dist(zname, flag, sign):
        d = n.new("ShaderNodeMath"); d.operation = "SUBTRACT"
        if sign > 0: L.new(sep.outputs["Z"], d.inputs[0]); L.new(_attr(nt, zname), d.inputs[1])
        else: L.new(_attr(nt, zname), d.inputs[0]); L.new(sep.outputs["Z"], d.inputs[1])
        off = n.new("ShaderNodeMath"); off.operation = "MULTIPLY_ADD"   # (1 - flag) * 1000 + d
        nf = n.new("ShaderNodeMath"); nf.operation = "SUBTRACT"; nf.inputs[0].default_value = 1.0; L.new(_attr(nt, flag), nf.inputs[1])
        L.new(nf.outputs[0], off.inputs[0]); off.inputs[1].default_value = 1000.0; L.new(d.outputs[0], off.inputs[2])
        return off.outputs[0]
    lo = end_dist("z_lo", "ox_lo", +1); hi = end_dist("z_hi", "ox_hi", -1)
    dmin = n.new("ShaderNodeMath"); dmin.operation = "MINIMUM"; L.new(lo, dmin.inputs[0]); L.new(hi, dmin.inputs[1])
    # ragged edge: the front wanders by up to ~0.8 m
    br = n.new("ShaderNodeTexNoise"); br.inputs["Scale"].default_value = 0.9; br.inputs["Detail"].default_value = 6; L.new(coord, br.inputs["Vector"])
    wob = n.new("ShaderNodeMath"); wob.operation = "MULTIPLY_ADD"; L.new(br.outputs["Fac"], wob.inputs[0]); wob.inputs[1].default_value = 0.5; L.new(dmin.outputs[0], wob.inputs[2])
    cen = n.new("ShaderNodeMath"); cen.operation = "SUBTRACT"; L.new(wob.outputs[0], cen.inputs[0]); cen.inputs[1].default_value = 0.25   # noise centred on 0
    g = n.new("ShaderNodeMapRange"); g.inputs["From Min"].default_value = 0.0; g.inputs["From Max"].default_value = FALL
    g.inputs["To Min"].default_value = 1.0; g.inputs["To Max"].default_value = 0.0; g.interpolation_type = "SMOOTHSTEP"
    L.new(cen.outputs[0], g.inputs["Value"])
    # verdigris at the collar fading straight into the copper (no dark band), patchy at its edge
    vn = n.new("ShaderNodeTexNoise"); vn.inputs["Scale"].default_value = 2.5; vn.inputs["Detail"].default_value = 4; L.new(coord, vn.inputs["Vector"])
    jit = n.new("ShaderNodeMath"); jit.operation = "MULTIPLY_ADD"; L.new(vn.outputs["Fac"], jit.inputs[0]); jit.inputs[1].default_value = 0.6; L.new(g.outputs[0], jit.inputs[2])
    jit2 = n.new("ShaderNodeMath"); jit2.operation = "SUBTRACT"; L.new(jit.outputs[0], jit2.inputs[0]); jit2.inputs[1].default_value = 0.3
    amt = n.new("ShaderNodeMapRange"); amt.inputs["From Min"].default_value = 0.15; amt.inputs["From Max"].default_value = 0.85; amt.interpolation_type = "SMOOTHSTEP"
    L.new(jit2.outputs[0], amt.inputs["Value"])
    green = n.new("ShaderNodeMix"); green.data_type = "RGBA"; L.new(amt.outputs[0], green.inputs["Factor"])
    L.new(col, green.inputs[6]); green.inputs[7].default_value = (0.05, 0.12, 0.085, 1)
    green.label = "copper oxidised"
    return green.outputs[2], g.outputs[0]
