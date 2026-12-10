package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.g3d.loader.G3dModelLoader;
import com.badlogic.gdx.graphics.g3d.model.data.ModelData;
import com.badlogic.gdx.graphics.g3d.model.data.ModelMaterial;
import com.badlogic.gdx.graphics.g3d.model.data.ModelMesh;
import com.badlogic.gdx.utils.UBJsonReader;
import org.junit.Test;

/**
 * The dogfight props (art/props/build.py) against what the game does with them: each stays inside
 * the plain shape it replaces (so hits, which use the radii in Tunables, still land on what is
 * drawn), and its materials come in the order DogfightView and LevelView recolour them (materials.get(0) is the
 * one it tints; the turret's warning lights "turretGlow"; the shield and beam fade by opacity).
 */
public class PropsTest {
    static ModelData load(String name) {
        return new G3dModelLoader(new UBJsonReader()).loadModelData(new FileHandle(KitLoadTest.asset("models/" + name + ".g3db")));
    }

    /** Largest |x|, |y|, |z|, distance from the origin and from the z axis over every vertex (POSITION first). */
    static float[] extent(ModelData d) {
        float[] e = new float[5];
        for (ModelMesh m : d.meshes) {
            int stride = 0;
            for (com.badlogic.gdx.graphics.VertexAttribute a : m.attributes) stride += a.numComponents;
            for (int i = 0; i < m.vertices.length; i += stride) {
                float x = m.vertices[i], y = m.vertices[i + 1], z = m.vertices[i + 2];
                e[0] = Math.max(e[0], Math.abs(x));
                e[1] = Math.max(e[1], Math.abs(y));
                e[2] = Math.max(e[2], Math.abs(z));
                e[3] = Math.max(e[3], (float) Math.sqrt(x * x + y * y + z * z));
                e[4] = Math.max(e[4], (float) Math.sqrt(x * x + y * y));
            }
        }
        return e;
    }

    static float minY(ModelData d) {
        float lo = Float.MAX_VALUE;
        for (ModelMesh m : d.meshes) {
            int stride = 0;
            for (com.badlogic.gdx.graphics.VertexAttribute a : m.attributes) stride += a.numComponents;
            for (int i = 0; i < m.vertices.length; i += stride) lo = Math.min(lo, m.vertices[i + 1]);
        }
        return lo;
    }

    static void materials(ModelData d, String... ids) {
        assertEquals(ids.length, d.materials.size);
        for (int i = 0; i < ids.length; i++) {
            ModelMaterial m = d.materials.get(i);
            assertEquals(ids[i], m.id);
            assertNotNull(ids[i] + " needs an emissive colour (the game sets it)", m.emissive);
        }
    }

    @Test public void turretSitsOnItsPerchInsideTheOldBase() {
        ModelData d = load("turret");
        float[] e = extent(d);
        assertTrue("half width " + e[0], e[0] <= 3.5f + 1e-3f);
        assertTrue("half depth " + e[2], e[2] <= 3.5f + 1e-3f);
        assertEquals("stands on the pillar top 2.5 m below its origin", -2.5f, minY(d), 1e-3f);
        assertTrue("height " + e[1], e[1] <= 2.5f);
        materials(d, "turret", "turretMetal", "turretGlow", "bronze");
    }

    @Test public void barrelIsSixMetresAlongZ() {
        ModelData d = load("barrel");
        float[] e = extent(d);
        assertEquals(3f, e[2], 1e-3f);
        // No hitbox of its own (the turret is hit as a 6 m sphere): just not much fatter than the old 0.7 m box.
        assertTrue("thickness " + e[0] + " " + e[1], e[0] <= 0.55f && e[1] <= 0.55f);
        materials(d, "turret", "turretMetal", "turretGlow", "bronze");
    }

    /** Scaled by its hit radius (balloon), 4.5 m (core) or the shield radius: all inside the unit sphere. */
    @Test public void unitPropsStayInsideTheUnitSphere() {
        for (String n : new String[] {"core", "shield"}) assertTrue(n, extent(load(n))[3] <= 1f + 1e-3f);
        // The balloon: its gem (the designer's long one) hangs below the unit sphere; the hit sphere reaches it.
        float b = extent(load("balloon"))[3];
        assertTrue("balloon " + b + " inside its hit sphere", b <= Dogfight.BALLOON_REACH);
        assertTrue("BALLOON_REACH tracks the model (" + b + ")", b >= Dogfight.BALLOON_REACH - 0.05f);
        materials(load("balloon"), "balloon", "copper", "balloonSeed", "silver", "copperDark",
            "balloonLine", "copperLine", "balloonSeedLine", "silverLine", "copperDarkLine");
        materials(load("core"), "core", "coreBand");
        ModelData shield = load("shield");
        materials(shield, "shield");
        assertTrue("the shield is translucent (BlendingAttribute)", shield.materials.get(0).opacity < 1f);
    }

    @Test public void gyroIsTheSceneryRingsSize() {
        ModelData d = load("gyro");
        float[] e = extent(d);
        assertTrue("radius " + e[4], e[4] <= SkyWorld.RING_OUTER + 1e-3f);
        assertTrue("in the game's XY plane: depth " + e[2], e[2] <= (SkyWorld.RING_OUTER - SkyWorld.RING_INNER) / 2f + 1e-3f);
        materials(d, "gyro");
    }

    @Test public void beamIsAUnitColumn() {
        ModelData d = load("beam");
        float[] e = extent(d);
        assertEquals(0.5f, e[1], 1e-3f);
        assertTrue(e[0] <= 0.71f && e[2] <= 0.71f);
        materials(d, "beam");
        assertTrue(d.materials.get(0).opacity < 1f);
    }

    /** The detail maps (bake.py from the generated high-poly models; tile.py for the gyro): the turret's stone, the balloon's
     *  panels and the gyro's slabs carry a texture that exists, is a power of two (mipmaps on WebGL 1), and
     *  every mesh drawn with it has UVs (a textured material on a mesh without them fails to draw). */
    @Test public void texturedPropsHaveTheirMapAndUvs() throws Exception {
        String[][] want = {{"turret", "turret_detail", "turret"}, {"balloon", "balloon_detail", "balloon"}, {"gyro", "ring", "gyro"},
            {"balloon", "silver_detail", "silver"}};   // the balloon's decor: its dirt (designer, 2026-12-08)
        for (String[] w : want) {
            ModelData d = load(w[0]);
            ModelMaterial m0 = null;
            for (ModelMaterial mm : d.materials) if (mm.id.equals(w[2])) m0 = mm;
            assertNotNull(w[0] + " has " + w[2], m0);
            assertNotNull(w[0] + " has its map", m0.textures);
            String file = new java.io.File(m0.textures.get(0).fileName).getName();   // the loader joins it to the model's folder
            assertEquals(w[1] + ".png", file);
            java.awt.image.BufferedImage im = javax.imageio.ImageIO.read(KitLoadTest.asset("models/" + file));
            assertTrue(file + " power of two", Integer.bitCount(im.getWidth()) == 1 && Integer.bitCount(im.getHeight()) == 1);
            // A one-channel PNG loads as an alpha-only texture in libGDX: the shader's .r reads 0 (black props).
            assertEquals(file + " is RGB", 3, im.getColorModel().getNumColorComponents());
            for (com.badlogic.gdx.graphics.g3d.model.data.ModelNode n : d.nodes)
                for (com.badlogic.gdx.graphics.g3d.model.data.ModelNodePart np : n.parts) {
                    ModelMaterial mat = null;
                    for (ModelMaterial mm : d.materials) if (mm.id.equals(np.materialId)) mat = mm;
                    if (mat == null || mat.textures == null) continue;
                    boolean uv = false;
                    for (ModelMesh mesh : d.meshes)
                        for (com.badlogic.gdx.graphics.g3d.model.data.ModelMeshPart part : mesh.parts)
                            if (part.id.equals(np.meshPartId))
                                for (com.badlogic.gdx.graphics.VertexAttribute a : mesh.attributes)
                                    uv |= a.usage == com.badlogic.gdx.graphics.VertexAttributes.Usage.TextureCoordinates;
                    assertTrue(w[0] + ": " + np.meshPartId + " drawn with " + file + " has UVs", uv);
                }
        }
    }

    /** The balloon is toon-shaded (the designer, 2026-12-08: "lines should be a darker version of the colors
     *  not black"): every part has an outline shell "<mat>Line", unlit (diffuse black) and glowing at 0.4 x its
     *  part's colour, so never black; and WorldShader draws all of them, the envelope and the copper toon, the gem
     *  as the reflective gem. The map's own lines stop at TOON_LINE of the colour. */
    @Test public void balloonIsToonWithColouredLines() {
        ModelData d = load("balloon");
        int lines = 0;
        for (ModelMaterial m : d.materials) {
            if (!m.id.endsWith("Line")) continue;
            lines++;
            ModelMaterial part = null;
            for (int k = 0; k < d.materials.size; k++)   // by index: libGDX Array iterators do not nest
                if (d.materials.get(k).id.equals(m.id.substring(0, m.id.length() - 4))) part = d.materials.get(k);
            assertNotNull(m.id + " has its part", part);
            assertEquals(m.id + " unlit", 0f, m.diffuse.r + m.diffuse.g + m.diffuse.b, 1e-4f);
            assertEquals(m.id + " red", 0.4f * part.diffuse.r, m.emissive.r, 1e-3f);
            assertEquals(m.id + " green", 0.4f * part.diffuse.g, m.emissive.g, 1e-3f);
            assertEquals(m.id + " blue", 0.4f * part.diffuse.b, m.emissive.b, 1e-3f);
            assertTrue(m.id + " not black", Math.max(m.emissive.r, Math.max(m.emissive.g, m.emissive.b)) > 0.04f);
            assertTrue(m.id + " is toon", WorldShader.toon(m.id));
        }
        assertEquals("an outline per part material", 5, lines);
        assertTrue(WorldShader.toon("balloon") && WorldShader.toon("copper") && WorldShader.toon("copperDark"));
        assertFalse("the turret stays as it was", WorldShader.toon("turret") || WorldShader.toon("rock") || WorldShader.toon("gyro"));
        assertTrue(WorldShader.TOON_LINE > 0.3f);
    }

    /** Tints by material (COLOR, per vertex): each vertex's (distance from the envelope's centre, r, g, b, a, x, y, z). */
    static java.util.List<float[]> tints(ModelData d, String material) {
        java.util.List<float[]> out = new java.util.ArrayList<>();
        java.util.Set<String> parts = new java.util.HashSet<>();
        for (int n = 0; n < d.nodes.size; n++)
            for (com.badlogic.gdx.graphics.g3d.model.data.ModelNodePart np : d.nodes.get(n).parts)
                if (np.materialId.equals(material)) parts.add(np.meshPartId);
        for (int k = 0; k < d.meshes.size; k++) {
            ModelMesh mesh = d.meshes.get(k);
            if (!parts.contains(mesh.parts[0].id)) continue;
            int stride = 0, col = -1;
            for (com.badlogic.gdx.graphics.VertexAttribute a : mesh.attributes) {
                if (a.usage == com.badlogic.gdx.graphics.VertexAttributes.Usage.ColorUnpacked) col = stride;
                stride += a.numComponents;
            }
            assertTrue(material + " carries its tint", col >= 0);
            for (int v = 0; v < mesh.vertices.length; v += stride) {
                float x = mesh.vertices[v], y = mesh.vertices[v + 1] - 0.18f, z = mesh.vertices[v + 2];
                out.add(new float[] {(float) Math.sqrt(x * x + y * y + z * z), mesh.vertices[v + col], mesh.vertices[v + col + 1], mesh.vertices[v + col + 2],
                    mesh.vertices[v + col + 3], mesh.vertices[v], mesh.vertices[v + 1], mesh.vertices[v + 2]});
            }
        }
        return out;
    }

    /** The designer, 2026-12-08: "for copper parts a dark rusty gradient from parts touching the balloon
     *  outwards; for the gem an orange gradient in every flat plane, like light reflecting differently in
     *  every part". The copper is darkest at its envelope side and clean at its outer side; the gem's facets
     *  run from yellow to orange, each its own way. */
    @Test public void copperRustsTowardTheEnvelopeAndTheGemFacetsDiffer() {
        ModelData d = load("balloon");
        float rustIn = 0, rustOut = 0;
        int in = 0, out = 0;
        for (float[] v : tints(d, "copper")) {
            if (v[0] < 0.765f && v[0] > 0.74f) { rustIn += v[2]; in++; }   // touching the envelope
            if (v[0] > 0.8f && v[0] < 0.82f) { rustOut += v[2]; out++; }   // the straps' outer faces
        }
        assertTrue(in > 0 && out > 0);
        assertTrue("rusty at the envelope (" + rustIn / in + ")", rustIn / in < 0.55f);
        assertTrue("clean outward (" + rustOut / out + ")", rustOut / out > 0.95f);
        java.util.Set<Long> shades = new java.util.HashSet<>();
        float orange = 1f;
        for (float[] v : tints(d, "balloonSeed")) {
            shades.add((long) (v[2] * 100) * 1000 + (long) (v[3] * 100));
            orange = Math.min(orange, v[3]);
            assertEquals("red stays full", 1f, v[1], 1e-4f);
        }
        assertTrue("facets each their own gradient (" + shades.size() + " shades)", shades.size() > 20);
        assertTrue("some reach orange (" + orange + ")", orange < 0.4f);
        // The silver decor: tarnished dark at its base (like the copper), clean metal at its outermost faces.
        float dark = 1f, bright = 0f;
        for (float[] v : tints(d, "silver")) { dark = Math.min(dark, v[1]); bright = Math.max(bright, v[1]); }
        assertTrue("oxidised (" + dark + ")", dark < 0.6f);
        assertTrue("silver shows (" + bright + ")", bright > 0.95f);
    }

    /** The designer, 2026-12-08: the core's shield gets "the same toon shader and gradient mentality as the
     *  balloon, a greenish hue to the outside of the hexagons like emerald", then "more gradient, too sharp a
     *  hue". Toon-shaded; each cell nearly clear in its middle and pale, emerald and solid toward its edge,
     *  darker emerald at the edge; and no hard step: every point of a cell has one colour (the old edge band was
     *  its own ring of vertices, so the colour jumped where it met the emerald). */
    @Test public void shieldCellsAreClearInTheMiddleAndEmeraldAtTheEdge() {
        assertTrue(WorldShader.toon("shield"));
        java.util.List<float[]> t = tints(load("shield"), "shield");
        float clearest = 1f, solidest = 0f;
        float[] edge = null;
        for (float[] v : t) {
            clearest = Math.min(clearest, v[4]);
            if (v[4] > solidest) { solidest = v[4]; edge = v; }
        }
        assertTrue("middles nearly clear (" + clearest + ")", clearest < 0.2f);
        assertTrue("edges solid (" + solidest + ")", solidest > 0.9f);
        assertTrue("the edge is emerald: green over red and blue", edge[2] > 2f * edge[1] && edge[2] > 1.4f * edge[3]);
        boolean emerald = false;
        for (float[] v : t) emerald |= v[2] > 0.8f && v[1] < 0.3f && v[4] > 0.6f;
        assertTrue("an emerald ring before the edge band", emerald);
        java.util.Map<String, float[]> at = new java.util.HashMap<>();
        for (float[] v : t) {
            String key = Math.round(v[5] * 1e4f) + "," + Math.round(v[6] * 1e4f) + "," + Math.round(v[7] * 1e4f);
            float[] seen = at.putIfAbsent(key, v);
            if (seen != null)
                for (int c = 1; c <= 4; c++)
                    assertEquals("one colour at each point of a cell: no hard step", seen[c], v[c], 1e-3f);
        }
    }
}
