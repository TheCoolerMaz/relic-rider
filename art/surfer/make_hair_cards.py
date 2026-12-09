"""The hair-card atlas: four columns of rendered strands on transparency, root at the top, tip at the bottom.
  0 dense clump   1 medium   2 sparse   3 flyaway wisps
Grey strands (root darker), tinted by the hair material, so one atlas serves any colour.

    blender -b --factory-startup -P make_hair_cards.py -- hair_cards.png
    python3 make_hair_cards.py hair_cards.png      (shades root to tip, downsamples)
"""
import math, random, sys
if 'bpy' not in sys.modules and '--' not in sys.argv:   # second step, system python: shade and downsample
    from PIL import Image
    OUT = sys.argv[1]; rnd = random.Random(7)
    im = Image.open(OUT + '.tmp.png').convert('RGBA'); RES = im.width; px = im.load()
    noise = [0.75 + 0.25 * rnd.random() for _ in range(RES)]
    for y in range(RES):
        shade = 0.45 + 0.55 * min(1.0, (y / RES) / 0.35)   # root (top) darker
        for x in range(RES):
            r, g, b, a = px[x, y]
            if a: v = int(255 * shade * noise[x]); px[x, y] = (v, v, v, a)
    im.resize((RES // 2, RES // 2), Image.LANCZOS).save(OUT)
    import os; os.remove(OUT + '.tmp.png'); print('CARDS', OUT); sys.exit()
import bpy

OUT = sys.argv[sys.argv.index('--') + 1]
RES = 2048                       # rendered at 2x, downsampled to 1024 for clean thin strands
rnd = random.Random(7)
sc = bpy.context.scene
for o in list(sc.objects): bpy.data.objects.remove(o)

mat = bpy.data.materials.new('strand'); mat.use_nodes = True; nt = mat.node_tree; nt.nodes.clear()
out = nt.nodes.new('ShaderNodeOutputMaterial'); em = nt.nodes.new('ShaderNodeEmission')
attr = nt.nodes.new('ShaderNodeAttribute'); attr.attribute_type = 'OBJECT'; attr.attribute_name = 'tone'
nt.links.new(attr.outputs['Fac'], em.inputs['Strength']); em.inputs['Color'].default_value = (1, 1, 1, 1)
nt.links.new(em.outputs['Emission'], out.inputs['Surface'])

# (strands, root spread, clumps, clump pull, length range, wave)
COLS = [(520, 0.92, 5, 0.55, (0.80, 0.97), 0.006),
        (260, 0.85, 4, 0.60, (0.70, 0.96), 0.008),
        (110, 0.80, 3, 0.45, (0.45, 0.92), 0.012),
        (28, 0.55, 2, 0.20, (0.35, 0.95), 0.030)]
segs = 28
for c, (n, spread, nclump, pull, (l0, l1), wave) in enumerate(COLS):
    x0, w = c * 0.25, 0.25
    clumps = [x0 + w * (0.2 + 0.6 * rnd.random()) for _ in range(nclump)]
    cu = bpy.data.curves.new(f'col{c}', 'CURVE'); cu.dimensions = '3D'; cu.bevel_depth = 0.0006; cu.bevel_resolution = 0
    for k in range(n):
        rx = x0 + w * (0.5 + spread * (rnd.random() - 0.5))
        cx = min(clumps, key=lambda q: abs(q - rx)); L = rnd.uniform(l0, l1)
        ph, fr = rnd.uniform(0, 6.28), rnd.uniform(2, 5)
        sp = cu.splines.new('POLY'); sp.points.add(segs - 1)
        for i, p in enumerate(sp.points):
            t = i / (segs - 1)
            x = rx + (cx - rx) * pull * t ** 1.4 + wave * math.sin(ph + fr * t * 3.14) * t
            p.co = (x, 0.985 - L * t, 0, 1); p.radius = 1.0 - 0.75 * t
    # three tone layers per column: each strand group its own brightness, the root darker via a second pass
    ob = bpy.data.objects.new(f'col{c}', cu); sc.collection.objects.link(ob); cu.materials.append(mat)
    ob['tone'] = 1.0

cd = bpy.data.cameras.new('cam'); cd.type = 'ORTHO'; cd.ortho_scale = 1.0
cam = bpy.data.objects.new('cam', cd); sc.collection.objects.link(cam); cam.location = (0.5, 0.5, 1); sc.camera = cam
sc.render.engine = 'BLENDER_EEVEE_NEXT' if 'BLENDER_EEVEE_NEXT' in [e.identifier for e in bpy.types.RenderSettings.bl_rna.properties['engine'].enum_items] else 'BLENDER_EEVEE'
sc.render.resolution_x = sc.render.resolution_y = RES; sc.render.film_transparent = True
sc.view_settings.view_transform = 'Standard'
sc.render.image_settings.color_mode = 'RGBA'
tmp = OUT + '.tmp.png'; sc.render.filepath = tmp; bpy.ops.render.render(write_still=True)

print('CARDS raw', tmp)
