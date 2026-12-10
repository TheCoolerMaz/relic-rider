package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Environment;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.IntAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.TimeUtils;

/**
 * The ground and the pillars as drawn: the flat plane or the globe's mesh (exactly what the board collides with),
 * a box per pillar the kits don't cover and the kit pillars (KitScenery), culled by distance, each in its stone.
 */
final class SceneryView implements Disposable {
    /** Metres per ground-detail texture repeat. */
    private static final float TILE = 20f;
    /** The hand-made pillars (art-brief.md): kits from art/pillars, merged per cell; null with -Pkit=false. */
    private final KitSet kitSet;
    private final Texture checker = Textures.groundDetail();   // ground detail (the shader colours the land)
    private final Array<Model> models = new Array<>();         // ground and boxes, rebuilt with the planet
    private ModelInstance ground;
    private KitScenery kitScenery;
    private final Array<ModelInstance> scenery = new Array<>();
    /** The pillars near the board this frame; the scenery rings near it join them (RingView.drawRings). */
    final Array<ModelInstance> visible = new Array<>();
    private final Array<Vector3> centres = new Array<>();
    private final FloatArray reach = new FloatArray();
    /** Each box's index in world.pillars (its stone: Kit.stonePick). */
    private final IntArray pillarIndex = new IntArray();
    private final float[] pylonDist = new float[WorldShader.PYLONS];

    SceneryView(KitSet kitSet) { this.kitSet = kitSet; }

    /** Ground and pillars for this world: the flat plane, or the globe. */
    void build(SkyWorld world, Planet planet) {
        for (Model m : models) m.dispose();
        models.clear();
        scenery.clear();
        pillarIndex.clear();
        centres.clear();
        reach.clear();
        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        IntAttribute noCull = IntAttribute.createCullFace(GL20.GL_NONE);
        Material groundMat = new Material("ground", TextureAttribute.createDiffuse(checker), noCull);
        Model groundModel = planet.isGlobe() ? buildPlanetMesh(mb, planet, groundMat, pn | Usage.TextureCoordinates)
                : buildFlatGround(mb, groundMat, pn | Usage.TextureCoordinates);
        models.add(groundModel);
        ground = new ModelInstance(groundModel);

        // Pillars: the kinds with a kit are stacked from hand-made pieces (KitScenery); the rest are
        // one unit box placed and scaled per instance (exactly the hitbox), banded and mossy-topped
        // by the world shader, each a slightly different stone.
        if (kitScenery != null) { kitScenery.dispose(); kitScenery = null; }
        if (kitSet != null) {
            long t0 = TimeUtils.millis();
            kitScenery = new KitScenery(kitSet, world.pillars, new Material("rock", ColorAttribute.createDiffuse(Color.WHITE)));
            Gdx.app.log("RelicRider", "kit pillars built in " + TimeUtils.timeSinceMillis(t0) + " ms");
        }
        Model box = mb.createBox(1, 1, 1, new Material("rock", ColorAttribute.createDiffuse(Color.WHITE)), pn);
        models.add(box);
        for (int pj = 0; pj < world.pillars.size; pj++) {
            SkyWorld.Pillar p = world.pillars.get(pj);
            if (kitSet != null && kitSet.kitFor(p) != null) continue;
            ModelInstance inst = new ModelInstance(box);
            p.transform(inst.transform);
            scenery.add(inst);
            pillarIndex.add(KitSet.stoneIndex(world.pillars, world.pillars.indexOf(p, true)));
            centres.add(new Vector3(p.base));
            reach.add(4000f + 4f * p.height);   // a 450 m monolith shows from 5.8 km
        }
    }

    /** Pillars get a stone from the theme's palette each (a fixed pick per pillar). */
    void tint(Theme theme) {
        for (int k = 0; k < scenery.size; k++) {
            Material m = scenery.get(k).materials.get(0);
            if ("rock".equals(m.id)) {
                int i = pillarIndex.get(k);   // the kit pillars (KitScenery) take the same stone by the same rule
                float[] stone = theme.stones[Kit.stonePick(i)];
                float v = Kit.stoneShade(i);
                m.set(ColorAttribute.createDiffuse(stone[0] * v, stone[1] * v, stone[2] * v, 1f));
            }
        }
    }

    /** This frame: the flat ground re-centred under the board in whole tiles, and in `visible` only the pillars near it (the globe has thousands). */
    void cull(Vector3 at, Planet planet) {
        if (!planet.isGlobe()) ground.transform.setToTranslation(MathUtils.floor(at.x / TILE) * TILE, 0,
                MathUtils.floor(at.z / TILE) * TILE);
        visible.clear();
        for (int k = 0; k < scenery.size; k++) {
            float cull = reach.get(k);
            if (!planet.isGlobe() || centres.get(k).dst2(at) < cull * cull) visible.add(scenery.get(k));
        }
    }

    /** Ground, the visible boxes (and rings) and the kit pillars (inside modelBatch.begin/end). */
    void render(ModelBatch modelBatch, Environment env, Camera cam) {
        modelBatch.render(ground, env);
        modelBatch.render(visible, env);
        if (kitScenery != null) {
            kitScenery.update(cam);
            modelBatch.render(kitScenery, env);
        }
    }

    /** The bases of the pillars nearest `at`, for the circuit traces' glow (unused slots far away). */
    void nearestPylons(SkyWorld world, Vector3 at) {
        float[] out = WorldShader.pylons, best = pylonDist;
        java.util.Arrays.fill(best, Float.MAX_VALUE);
        java.util.Arrays.fill(out, 1e6f);
        for (int pj = 0; pj < world.pillars.size; pj++) {
            SkyWorld.Pillar p = world.pillars.get(pj);
            if (p.kind == SkyWorld.LINTEL) continue;   // its base is in the air
            float d = p.base.dst2(at);
            if (d >= best[best.length - 1]) continue;
            int i = best.length - 1;
            while (i > 0 && best[i - 1] > d) {
                best[i] = best[i - 1];
                out[i * 3] = out[i * 3 - 3]; out[i * 3 + 1] = out[i * 3 - 2]; out[i * 3 + 2] = out[i * 3 - 1];
                i--;
            }
            best[i] = d;
            out[i * 3] = p.base.x; out[i * 3 + 1] = p.base.y; out[i * 3 + 2] = p.base.z;
        }
    }

    // A grid, not one quad: DefaultShader fogs per vertex, so a 4-corner plane would be fully
    // fogged everywhere. UVs are in tiles so the texture lines up across cells. Re-centred under
    // the board in whole tiles each frame so it never ends.
    private static Model buildFlatGround(ModelBuilder mb, Material mat, long attrs) {
        float g = 2000f, cell = 50f;
        mb.begin();
        MeshPartBuilder gp = mb.part("ground", GL20.GL_TRIANGLES, attrs, mat);
        for (float x = -g; x < g; x += cell) {
            for (float z = -g; z < g; z += cell) {
                gp.setUVRange(x / TILE, (z + cell) / TILE, (x + cell) / TILE, z / TILE);
                gp.rect(x, 0, z + cell, x + cell, 0, z + cell, x + cell, 0, z, x, 0, z, 0, 1, 0);
            }
        }
        return mb.end();
    }

    /**
     * A cube-sphere: each cube face is a 128 x 128 grid pushed out onto the sphere (cells ~60 m
     * on a 5 km planet, so the facets sit within ~0.1 m of the true surface), or onto the terrain's
     * nodes when the planet has relief (the same nodes the flight model collides with, so the board
     * skims exactly what is drawn). Each face is split into 2 x 2 parts to stay under the 16-bit
     * vertex limit. UVs per face, in checker tiles.
     */
    private static Model buildPlanetMesh(ModelBuilder mb, Planet planet, Material mat, long attrs) {
        final int n = Terrain.N, tiles = 2, per = n / tiles;
        float repeat = planet.radius * MathUtils.PI / 2f / TILE;   // tiles across one face
        MeshPartBuilder.VertexInfo[] v = new MeshPartBuilder.VertexInfo[4];
        for (int k = 0; k < 4; k++) v[k] = new MeshPartBuilder.VertexInfo();
        Vector3 dir = new Vector3(), pos = new Vector3(), nor = new Vector3();
        int[][] corner = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        Terrain terrain = planet.terrain;
        mb.begin();
        for (int f = 0; f < 6; f++) {
            float[][] fa = Terrain.FACES[f];
            for (int ty = 0; ty < tiles; ty++) for (int tx = 0; tx < tiles; tx++) {
                MeshPartBuilder part = mb.part("planet" + f + "_" + tx + "_" + ty, GL20.GL_TRIANGLES, attrs, mat);
                for (int j = 0; j < per; j++) for (int i = 0; i < per; i++) {
                    for (int k = 0; k < 4; k++) {
                        int gi = tx * per + i + corner[k][0], gj = ty * per + j + corner[k][1];
                        if (terrain != null) {
                            terrain.node(f, gi, gj, pos, nor);
                            pos.add(planet.centre);
                        } else {
                            float u = 2f * gi / n - 1f, w = 2f * gj / n - 1f;
                            dir.set(fa[0][0] + fa[1][0] * u + fa[2][0] * w, fa[0][1] + fa[1][1] * u + fa[2][1] * w,
                                    fa[0][2] + fa[1][2] * u + fa[2][2] * w).nor();
                            planet.pointAbove(dir, 0, pos);
                            nor.set(dir);
                        }
                        v[k].setPos(pos).setNor(nor).setUV((float) gi / n * repeat, (float) gj / n * repeat);
                    }
                    part.rect(v[0], v[1], v[2], v[3]);
                }
            }
        }
        return mb.end();
    }

    @Override public void dispose() {
        for (Model m : models) m.dispose();
        if (kitScenery != null) kitScenery.dispose();
        checker.dispose();
    }
}
