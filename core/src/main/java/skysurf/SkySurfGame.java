package skysurf;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g3d.Environment;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.DepthTestAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.IntAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.BoxShapeBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.CapsuleShapeBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.EllipseShapeBuilder;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.reflect.ClassReflection;
import com.badlogic.gdx.utils.reflect.Field;
import com.badlogic.gdx.utils.reflect.ReflectionException;
import java.util.zip.Deflater;

/** Boots straight into flight. Greybox everything; the flight model is what is under test. */
public final class SkySurfGame extends ApplicationAdapter {
    private static final float STEP = 1f / 60f;
    private static final float TILE = 20f;   // metres per checker texture repeat
    private static final Color SKY = new Color(0.62f, 0.75f, 0.90f, 1f);

    private Tunables tunables = new Tunables();
    /** Desktop: libGDX's per-frame deltas (they add up every event). The web launcher passes its own. */
    private final MouseMotion mouse;
    /** Log the mouse readout and zero it (R, F8). */
    private void reportMouse() {
        mouse.report(String.format("mouse readout x=%.0f y=%.0f mode=%s, applied x=%.0f",
                mouseTravel, mouseTravelY, mouse.mode(), mouseApplied));
        mouseTravel = mouseTravelY = mouseApplied = 0;
    }

    /** Mouse distance received since R, in the backend's raw units: compare desktop and web. */
    private float mouseTravel, mouseTravelY, mouseApplied;

    public SkySurfGame() {
        this(new MouseMotion() {
            @Override public float takeX() { return Gdx.input.getDeltaX(); }
            @Override public float takeY() { return Gdx.input.getDeltaY(); }
        });
    }

    public SkySurfGame(MouseMotion mouse) { this.mouse = mouse; }
    private final FlightModel board = new FlightModel();
    private final BoardInput input = new BoardInput();
    private SkyWorld world;
    private ScriptedInput script;
    private String shotPath;
    private int shotStep;

    private float accumulator;
    private int stepCount, resets;
    private float pendingMouseX, pendingMouseY;
    private final Vector3 prevPos = new Vector3(), drawPos = new Vector3();
    private final Quaternion prevRot = new Quaternion(), drawRot = new Quaternion();
    private String status = "";
    private float statusTime;

    private ModelBatch modelBatch;
    private Environment env;
    private ChaseCamera chase;
    private final Array<Model> models = new Array<>();        // board and shadow
    private final Array<Model> worldModels = new Array<>();   // ground and scenery, rebuilt with the planet
    private final Array<ModelInstance> scenery = new Array<>(), visible = new Array<>();
    private final Array<Vector3> sceneryCentres = new Array<>();
    private float builtRadius = -1f;
    private String builtRace = "";

    // Race mode (race-brief.md)
    private RaceTrack track;
    private Race race;
    private final Array<ModelInstance> gateInsts = new Array<>();
    private ModelInstance ghostInst;
    private ShapeRenderer shapes;
    private final Vector3 ghostPos = new Vector3(), marker = new Vector3();
    private final Quaternion ghostRot = new Quaternion();
    private static final Color GATE_NEXT = new Color(0.2f, 0.95f, 0.3f, 1f), GATE_START = new Color(1f, 0.85f, 0.1f, 1f),
            GATE_AHEAD = new Color(0.95f, 0.95f, 0.95f, 1f), GATE_DONE = new Color(0.45f, 0.45f, 0.5f, 1f);
    private final Vector3 lu = new Vector3(), hf = new Vector3(), sx = new Vector3(), sz = new Vector3(), sp = new Vector3();
    private ModelInstance ground, boardInst, shadow;
    private Texture checker;
    private SpriteBatch batch;
    private BitmapFont font;
    private final Matrix4 hudMatrix = new Matrix4();
    private WindAudio wind;

    @Override public void create() {
        shotPath = System.getProperty("skysurf.shot");
        shotStep = Math.round(Float.parseFloat(System.getProperty("skysurf.shotAt", "3")) / STEP);
        String s = System.getProperty("skysurf.script");
        if (s != null && !s.isEmpty()) script = new ScriptedInput(s);

        reloadTunables();
        board.reset(tunables);
        snapshot();

        modelBatch = new ModelBatch(new DistanceSorter());   // the default's int maths breaks in the browser
        env = new Environment();
        env.set(new ColorAttribute(ColorAttribute.AmbientLight, 0.55f, 0.58f, 0.65f, 1f));
        env.set(new ColorAttribute(ColorAttribute.Fog, SKY));
        env.add(new DirectionalLight().set(0.75f, 0.75f, 0.7f, -0.4f, -1f, -0.3f));
        chase = new ChaseCamera(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        buildModels();
        buildWorld();
        if (race != null) spawnAtStart();
        shapes = new ShapeRenderer();

        batch = new SpriteBatch();
        font = new BitmapFont();

        if (shotPath == null) {
            // The wind streams samples from a thread through an AudioDevice: neither exists in the browser.
            if (Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL) {
                try { wind = new WindAudio(); } catch (Throwable e) { Gdx.app.error("SkySurf", "no audio: " + e); }
            }
            // Scripted runs leave the mouse alone; browsers only allow pointer lock after a click.
            if (script == null && Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL)
                Gdx.input.setCursorCatched(true);
        }
        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override public boolean keyDown(int key) {
                if (key == Input.Keys.ESCAPE) Gdx.input.setCursorCatched(false);
                return true;
            }
            @Override public boolean touchDown(int x, int y, int pointer, int button) {
                if (shotPath == null && script == null && !mouse.grabsOnClick()) Gdx.input.setCursorCatched(true);
                return true;
            }
        });
        Gdx.app.log("SkySurf", "ready");
    }

    private void reloadTunables() {
        FileHandle f = Gdx.files.internal("tunables.json");
        if (!f.exists()) return;
        try {
            Json json = new Json();
            json.setIgnoreUnknownFields(true);
            tunables = json.fromJson(Tunables.class, f);
            String planetOverride = System.getProperty("skysurf.planetRadius");   // capture runs: -Pplanet=<radius>
            if (planetOverride != null) tunables.planetRadius = Float.parseFloat(planetOverride);
            flash("tunables reloaded");
            if (builtRadius >= 0 && (tunables.planetRadius != builtRadius || !raceSignature().equals(builtRace))) {
                buildWorld();   // flat <-> globe, a new size, race on/off or a new track
                board.reset(tunables);
                if (race != null) spawnAtStart();
                snapshot();
                chase.snap();
                flash((tunables.planetRadius > 0 ? "globe, radius " + (int) tunables.planetRadius + " m" : "flat world")
                        + (race != null ? ", race" : ", free flight"));
            }
        } catch (Exception e) {
            flash("tunables.json error: " + e.getMessage());
            Gdx.app.error("SkySurf", "tunables", e);
        }
    }

    private void flash(String msg) { status = msg; statusTime = 3f; Gdx.app.log("SkySurf", msg); }

    private void buildModels() {
        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        IntAttribute noCull = IntAttribute.createCullFace(GL20.GL_NONE);

        // Checkered ground, re-centred under the board in whole tiles so it never ends.
        Pixmap pm = new Pixmap(64, 64, Pixmap.Format.RGBA8888);
        pm.setColor(0.42f, 0.55f, 0.40f, 1f); pm.fill();
        pm.setColor(0.36f, 0.48f, 0.35f, 1f); pm.fillRectangle(0, 0, 32, 32); pm.fillRectangle(32, 32, 32, 32);
        pm.setColor(0.30f, 0.40f, 0.30f, 1f); pm.drawRectangle(0, 0, 64, 64);
        checker = new Texture(pm, true);
        pm.dispose();
        checker.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
        checker.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
        checker.setAnisotropicFilter(8f);
        // Board: deck, red nose, fin, and a capsule rider.
        mb.begin();
        MeshPartBuilder deck = mb.part("deck", GL20.GL_TRIANGLES, pn, new Material(ColorAttribute.createDiffuse(0.95f, 0.95f, 0.9f, 1f)));
        BoxShapeBuilder.build(deck, 0, 0, 0.12f, 0.84f, 0.1f, 2.16f);   // 2.43 m nose to tail incl. nose
        MeshPartBuilder noseP = mb.part("nose", GL20.GL_TRIANGLES, pn, new Material(ColorAttribute.createDiffuse(0.9f, 0.2f, 0.15f, 1f)));
        BoxShapeBuilder.build(noseP, 0, 0, -1.08f, 0.7f, 0.1f, 0.3f);
        BoxShapeBuilder.build(noseP, 0, -0.17f, 0.96f, 0.04f, 0.25f, 0.36f);
        mb.node().translation.set(0, 0.25f, 0.12f);   // stands on the deck top (y 0.05)
        MeshPartBuilder rider = mb.part("rider", GL20.GL_TRIANGLES, pn, new Material(ColorAttribute.createDiffuse(0.2f, 0.3f, 0.6f, 1f)));
        CapsuleShapeBuilder.build(rider, 0.15f, 0.4f, 12);
        Model boardModel = mb.end();
        models.add(boardModel);
        boardInst = new ModelInstance(boardModel);
        // Ghost of the best lap: the same board, translucent cyan.
        ghostInst = new ModelInstance(boardModel);
        for (Material m : ghostInst.materials) {
            m.set(ColorAttribute.createDiffuse(0.3f, 0.9f, 1f, 1f));
            m.set(new BlendingAttribute(0.35f));
        }

        // Drop shadow: the cheapest altitude cue there is.
        mb.begin();
        MeshPartBuilder shp = mb.part("shadow", GL20.GL_TRIANGLES, pn, new Material(
                ColorAttribute.createDiffuse(Color.BLACK), new BlendingAttribute(0.4f),
                new DepthTestAttribute(GL20.GL_LEQUAL, false), noCull));
        EllipseShapeBuilder.build(shp, 1.26f, 2.64f, 24, Vector3.Zero, Vector3.Y);
        Model shadowModel = mb.end();
        models.add(shadowModel);
        shadow = new ModelInstance(shadowModel);
    }

    /** Ground and scenery for the current planetRadius: the flat plane, or a globe. */
    private void buildWorld() {
        for (Model m : worldModels) m.dispose();
        worldModels.clear();
        scenery.clear();
        sceneryCentres.clear();
        builtRadius = tunables.planetRadius;
        Planet planet = new Planet().set(builtRadius);
        world = new SkyWorld(7L, planet);
        builtRace = raceSignature();
        track = tunables.race ? new RaceTrack(planet, 11L, tunables) : null;
        race = track != null ? new Race(track) : null;
        if (track != null)   // keep the gates clear
            for (RaceTrack.Gate g : track.gates) world.clearAround(g.centre, g.radius + 20f);

        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        IntAttribute noCull = IntAttribute.createCullFace(GL20.GL_NONE);
        Material groundMat = new Material(TextureAttribute.createDiffuse(checker), noCull);
        Model groundModel = planet.isGlobe() ? buildPlanetMesh(mb, planet, groundMat, pn | Usage.TextureCoordinates)
                : buildFlatGround(mb, groundMat, pn | Usage.TextureCoordinates);
        worldModels.add(groundModel);
        ground = new ModelInstance(groundModel);

        // Pillars: one unit box, placed and scaled per instance, slightly varied in colour.
        Model box = mb.createBox(1, 1, 1, new Material(ColorAttribute.createDiffuse(Color.WHITE)), pn);
        worldModels.add(box);
        int i = 0;
        for (SkyWorld.Pillar p : world.pillars) {
            ModelInstance inst = new ModelInstance(box);
            p.transform(inst.transform);
            float v = 0.55f + 0.15f * MathUtils.sin(i++ * 2.39f);
            inst.materials.get(0).set(ColorAttribute.createDiffuse(v, v * 0.95f, v * 1.05f, 1f));
            scenery.add(inst);
            sceneryCentres.add(new Vector3(p.base));
        }

        // Rings: flat annuli, visible from both sides.
        mb.begin();
        MeshPartBuilder rp = mb.part("ring", GL20.GL_TRIANGLES, pn,
                new Material(ColorAttribute.createDiffuse(1f, 0.55f, 0.15f, 1f), noCull));
        EllipseShapeBuilder.build(rp, SkyWorld.RING_OUTER * 2, SkyWorld.RING_OUTER * 2,
                SkyWorld.RING_INNER * 2, SkyWorld.RING_INNER * 2, 40, Vector3.Zero, Vector3.Z);
        Model ring = mb.end();
        worldModels.add(ring);
        // Race gates: big upright rings facing along the track, coloured by state each frame.
        gateInsts.clear();
        if (track != null) {
            mb.begin();
            MeshPartBuilder gp = mb.part("gate", GL20.GL_TRIANGLES, pn,
                    new Material(ColorAttribute.createDiffuse(Color.WHITE), noCull));
            float r = tunables.raceGateRadius;
            EllipseShapeBuilder.build(gp, r * 2, r * 2, (r - 1.5f) * 2, (r - 1.5f) * 2, 48, Vector3.Zero, Vector3.Z);
            Model gateModel = mb.end();
            worldModels.add(gateModel);
            Vector3 x = new Vector3();
            for (RaceTrack.Gate g : track.gates) {
                ModelInstance inst = new ModelInstance(gateModel);
                Basis.set(inst.transform, x.set(g.up).crs(g.forward).nor(), g.up, g.forward, g.centre);
                gateInsts.add(inst);
            }
        }
        if (track == null) for (Matrix4 m : world.rings) {   // scenery rings only in free flight
            ModelInstance inst = new ModelInstance(ring);
            inst.transform.set(m);
            scenery.add(inst);
            sceneryCentres.add(m.getTranslation(new Vector3()));
        }

        // The globe's horizon hides the far side, so the view can reach much further than the
        // flat world's fogged 1.6 km.
        chase.cam.far = planet.isGlobe() ? 30000f : 1600f;
        Gdx.app.log("SkySurf", (planet.isGlobe() ? "globe r=" + (int) builtRadius : "flat") + ": "
                + world.pillars.size + " pillars, " + world.rings.size + " rings");
    }

    // A grid, not one quad: DefaultShader fogs per vertex, so a 4-corner plane would be fully
    // fogged everywhere. UVs are in tiles so the texture lines up across cells. Re-centred under
    // the board in whole tiles each frame so it never ends.
    private Model buildFlatGround(ModelBuilder mb, Material mat, long attrs) {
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
     * on a 5 km planet, so the facets sit within ~0.1 m of the true surface). Each face is split
     * into 2 x 2 parts to stay under the 16-bit vertex limit. UVs per face, in checker tiles.
     */
    private Model buildPlanetMesh(ModelBuilder mb, Planet planet, Material mat, long attrs) {
        final int n = 128, tiles = 2, per = n / tiles;
        float repeat = planet.radius * MathUtils.PI / 2f / TILE;   // tiles across one face
        Vector3[][] faces = {
                {new Vector3(1, 0, 0), new Vector3(0, 0, -1), new Vector3(0, 1, 0)},
                {new Vector3(-1, 0, 0), new Vector3(0, 0, 1), new Vector3(0, 1, 0)},
                {new Vector3(0, 1, 0), new Vector3(1, 0, 0), new Vector3(0, 0, -1)},
                {new Vector3(0, -1, 0), new Vector3(1, 0, 0), new Vector3(0, 0, 1)},
                {new Vector3(0, 0, 1), new Vector3(1, 0, 0), new Vector3(0, 1, 0)},
                {new Vector3(0, 0, -1), new Vector3(-1, 0, 0), new Vector3(0, 1, 0)}};
        MeshPartBuilder.VertexInfo[] v = new MeshPartBuilder.VertexInfo[4];
        for (int k = 0; k < 4; k++) v[k] = new MeshPartBuilder.VertexInfo();
        Vector3 dir = new Vector3(), pos = new Vector3();
        int[][] corner = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        mb.begin();
        for (int f = 0; f < 6; f++) {
            Vector3 nrm = faces[f][0], a = faces[f][1], b = faces[f][2];
            for (int ty = 0; ty < tiles; ty++) for (int tx = 0; tx < tiles; tx++) {
                MeshPartBuilder part = mb.part("planet" + f + "_" + tx + "_" + ty, GL20.GL_TRIANGLES, attrs, mat);
                for (int j = 0; j < per; j++) for (int i = 0; i < per; i++) {
                    for (int k = 0; k < 4; k++) {
                        int gi = tx * per + i + corner[k][0], gj = ty * per + j + corner[k][1];
                        float u = 2f * gi / n - 1f, w = 2f * gj / n - 1f;
                        dir.set(nrm).mulAdd(a, u).mulAdd(b, w).nor();
                        planet.pointAbove(dir, 0, pos);
                        v[k].setPos(pos).setNor(dir).setUV((float) gi / n * repeat, (float) gj / n * repeat);
                    }
                    part.rect(v[0], v[1], v[2], v[3]);
                }
            }
        }
        return mb.end();
    }

    private void snapshot() { prevPos.set(board.pos); prevRot.set(board.rot); }

    private void gatherInput() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.F5)) reloadTunables();
        if (Gdx.input.isKeyJustPressed(Input.Keys.R)) { reportMouse(); resetBoard("reset"); }
        if (Gdx.input.isKeyJustPressed(Input.Keys.F8)) { reportMouse(); mouse.toggleRaw(); }
        float mx = mouse.takeX(), my = mouse.takeY();   // always taken, so motion while released is dropped
        if (Gdx.input.isCursorCatched()) {
            mouseTravel += Math.abs(mx);   // raw counts, before any scaling: the HUD calibration readout
            mouseTravelY += Math.abs(my);
            if (Gdx.app.getType() == com.badlogic.gdx.Application.ApplicationType.WebGL && !mouse.isRaw()) {
                mx *= tunables.webMouseScale;
                my *= tunables.webMouseScale;
            }
            mx *= tunables.mouseScale;      // the units the sensitivities were tuned in
            my *= tunables.mouseScale;
            mouseApplied += Math.abs(mx);   // what the board gets, after any scaling
            pendingMouseX += mx;
            pendingMouseY -= my;   // screen y grows downward
        }
    }

    private void fillLiveInput() {
        input.thrust = Gdx.input.isKeyPressed(Input.Keys.W);
        input.tail = (Gdx.input.isKeyPressed(Input.Keys.D) ? 1 : 0) - (Gdx.input.isKeyPressed(Input.Keys.A) ? 1 : 0);
        input.mouseDx = pendingMouseX;   // the whole frame's mouse motion goes into one step
        input.mouseDy = pendingMouseY;
        pendingMouseX = pendingMouseY = 0;
    }

    private void resetBoard(String why) {
        if (race == null) board.reset(tunables);
        else if (why.equals("reset")) { race.restart(); spawnAtStart(); why = "race restarted"; }
        else respawnAtLastGate();
        snapshot();
        chase.snap();
        resets++;
        flash(why);
    }

    private String raceSignature() {
        Tunables t = tunables;
        return t.race + "/" + t.raceGates + "/" + t.raceLoopRadius + "/" + t.raceWobble + "/" + t.raceMinHeight
                + "/" + t.raceMaxHeight + "/" + t.raceGateRadius;
    }

    /** 300 m before the start/finish gate, lined up with it, at spawn speed. */
    private void spawnAtStart() {
        RaceTrack.Gate g = track.gates.first();
        board.resetTo(tunables, new Vector3(g.centre).mulAdd(g.forward, -300f), g.forward, tunables.spawnSpeed);
    }

    /** Just past the last gate passed (the clock keeps running), or back to the start. */
    private void respawnAtLastGate() {
        if (race.lastPassed < 0) { spawnAtStart(); return; }
        RaceTrack.Gate g = track.gates.get(race.lastPassed);
        board.resetTo(tunables, new Vector3(g.centre).mulAdd(g.forward, 20f), g.forward, tunables.raceRespawnSpeed);
    }

    @Override public void render() {
        float delta = Gdx.graphics.getDeltaTime();
        gatherInput();

        accumulator += Math.min(delta, 0.25f);
        while (accumulator >= STEP && (shotPath == null || stepCount < shotStep)) {
            snapshot();
            if (script != null) script.fill(stepCount * STEP, input); else fillLiveInput();
            board.step(input, tunables, STEP);
            stepCount++;
            if (board.crashed) resetBoard("crashed into the ground");
            else if (world.hitsPillarAlong(prevPos, board.pos, 0.6f)) resetBoard("hit a pillar");
            else if (race != null) {
                String msg = race.update(prevPos, board.pos, board.rot, stepCount * STEP);
                if (msg != null) flash(msg);
            }
            accumulator -= STEP;
        }
        float alpha = shotPath != null ? 1f : accumulator / STEP;
        drawPos.set(prevPos).lerp(board.pos, alpha);
        drawRot.set(prevRot).slerp(board.rot, alpha);

        Planet planet = board.planet;
        planet.upAt(drawPos, lu);
        chase.update(drawPos, drawRot, board.vel, board.speed, lu, planet, tunables, delta);
        if (wind != null) wind.setSpeed(board.speed);

        boardInst.transform.set(drawPos, drawRot);
        // Shadow on the ground straight below, along local up, facing the board's heading.
        float alt = planet.altitude(drawPos);
        sp.set(drawPos).mulAdd(lu, 0.15f - alt);
        hf.set(0, 0, -1).mul(drawRot);
        hf.mulAdd(lu, -hf.dot(lu));
        if (hf.len2() < 1e-6f) hf.set(1, 0, 0).mul(drawRot).crs(lu);
        sz.set(hf).nor().scl(-1f);
        sx.set(lu).crs(sz);
        Basis.set(shadow.transform, sx, lu, sz, sp);
        ((BlendingAttribute) shadow.materials.get(0).get(BlendingAttribute.Type)).opacity =
                0.45f * MathUtils.clamp(1f - alt / 150f, 0f, 1f);
        if (!planet.isGlobe()) ground.transform.setToTranslation(MathUtils.floor(drawPos.x / TILE) * TILE, 0,
                MathUtils.floor(drawPos.z / TILE) * TILE);

        // Only draw scenery near the board (the globe has thousands of pillars).
        visible.clear();
        float cull = planet.isGlobe() ? 4000f : Float.MAX_VALUE;
        for (int k = 0; k < scenery.size; k++)
            if (sceneryCentres.get(k).dst2(drawPos) < cull * cull) visible.add(scenery.get(k));

        ScreenUtils.clear(SKY, true);
        modelBatch.begin(chase.cam);
        modelBatch.render(ground, env);
        modelBatch.render(visible, env);
        modelBatch.render(boardInst, env);
        if (race != null) {
            for (int k = 0; k < gateInsts.size; k++) {
                Color c = k == race.next ? GATE_NEXT : k == 0 ? GATE_START
                        : race.timing && k < race.next ? GATE_DONE : GATE_AHEAD;
                ((ColorAttribute) gateInsts.get(k).materials.get(0).get(ColorAttribute.Diffuse)).color.set(c);
                billboard(gateInsts.get(k), track.gates.get(k).centre);
            }
            modelBatch.render(gateInsts, env);
            int ghostStep = Math.round(race.lapTime(stepCount * STEP) / STEP);
            if (race.timing && race.ghostPose(ghostStep, ghostPos, ghostRot)) {
                ghostInst.transform.set(ghostPos, ghostRot);
                modelBatch.render(ghostInst, env);
            }
        }
        modelBatch.render(shadow);
        modelBatch.end();
        if (race != null) drawGateMarker();
        drawHud(delta);

        if (shotPath != null && stepCount >= shotStep) {
            saveFrame(Gdx.files.absolute(shotPath));
            Gdx.app.log("SkySurf", "shot saved " + shotPath);
            Gdx.app.exit();
        }
    }

    private final Vector3 bx = new Vector3(), by = new Vector3(), bz = new Vector3();

    /**
     * Turn a ring (mesh facing +Z) parallel to the screen. Facing the camera's position instead
     * left rings near the edge of the wide view stretched into ellipses; parallel to the image
     * plane, a circle always projects as a circle.
     */
    private void billboard(ModelInstance inst, Vector3 centre) {
        bz.set(chase.cam.direction).scl(-1f);
        bx.set(chase.cam.up).crs(bz).nor();
        by.set(bz).crs(bx);
        Basis.set(inst.transform, bx, by, bz, centre);
    }

    /** A green dot on the next gate, pinned to the screen edge when it is off screen or behind. */
    private void drawGateMarker() {
        RaceTrack.Gate g = track.gates.get(race.next);
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        boolean behind = marker.set(g.centre).sub(chase.cam.position).dot(chase.cam.direction) < 0;
        chase.cam.project(marker.set(g.centre));
        float x = marker.x, y = marker.y, cx = w / 2f, cy = h / 2f;
        if (behind) { x = 2 * cx - x; y = 2 * cy - y; }
        float m = 30f;
        boolean off = behind || x < m || x > w - m || y < m || y > h - m;
        if (off) {   // push it out along its direction from the centre to the screen edge
            float dx = x - cx, dy = y - cy;
            float sc = Math.min((cx - m) / Math.max(1e-3f, Math.abs(dx)), (cy - m) / Math.max(1e-3f, Math.abs(dy)));
            x = cx + dx * sc;
            y = cy + dy * sc;
        }
        shapes.setProjectionMatrix(hudMatrix.setToOrtho2D(0, 0, w, h));
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(GATE_NEXT);
        shapes.circle(x, y, off ? 12f : 8f);
        shapes.setColor(Color.BLACK);
        shapes.circle(x, y, off ? 5f : 3f);
        shapes.end();
    }

    private static String clock(float s) {
        if (s < 0) return "--:--.--";
        int m = (int) (s / 60);
        return String.format("%d:%05.2f", m, s - m * 60);
    }

    private void drawHud(float delta) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        hudMatrix.setToOrtho2D(0, 0, w, h);
        batch.setProjectionMatrix(hudMatrix);
        batch.begin();
        font.setColor(Color.BLACK);
        String flags = (board.onGround ? "  GROUND" : "")
                + (input.thrust ? "  THRUST" : "") + (input.tail < 0 ? "  A" : input.tail > 0 ? "  D" : "");
        font.draw(batch, String.format("mouse since R: x %.0f  y %.0f  (to the board: x %.0f)", mouseTravel, mouseTravelY, mouseApplied), w - 420, h - 10);
        font.draw(batch, mouse.mode() + "  [F8 switch]", w - 420, h - 30);
        font.draw(batch, String.format("speed %.0f m/s   climb %+.0f m/s   alt %.0f m   pitch %+.0f   roll %+.0f   slip %.0f   resets %d   fps %d%s",
                board.speed, board.climbRate, board.altitude - FlightModel.GROUND_CLEARANCE, board.pitchDeg, board.rollDeg, board.slipDeg,
                resets, Gdx.graphics.getFramesPerSecond(), flags), 10, h - 10);
        font.draw(batch, "W thrust   mouse roll/pitch (+ a little turn)   A/D push tail   R reset/restart race   F5 reload tunables.json   Esc free mouse"
                + (Gdx.input.isCursorCatched() || shotPath != null ? "" : "   (click to grab mouse)"), 10, h - 30);
        if (statusTime > 0) {
            statusTime -= delta;
            font.draw(batch, status, 10, h - 50);
        }
        if (race != null) {
            RaceTrack.Gate g = track.gates.get(race.next);
            font.getData().setScale(1.4f);
            font.draw(batch, String.format("LAP %s    last %s    best %s    gate %d/%d  %.0f m%s",
                    race.timing ? clock(race.lapTime(stepCount * STEP)) : "  ready ", clock(race.lastLap), clock(race.bestLap),
                    race.next == 0 && race.timing ? track.gates.size : race.next + (race.timing ? 0 : 1), track.gates.size,
                    g.centre.dst(board.pos), race.timing ? "" : "   fly through the yellow-green gate to start"),
                    10, h - 75);
            font.getData().setScale(1f);
        }
        // Every tunable, bottom-left, so a playtest screenshot records the numbers in use.
        StringBuilder sb = new StringBuilder();
        int n = 0;
        // libGDX's reflection, not java.lang.reflect, so the browser build can list them too.
        for (Field f : ClassReflection.getFields(Tunables.class)) {
            try {
                Object v = f.get(tunables);
                sb.append(f.getName()).append(' ').append(v instanceof Float ? trim((Float) v) : v);
            } catch (ReflectionException ignored) { }
            sb.append(++n % 6 == 0 ? "\n" : "   ");
        }
        font.getData().setScale(0.85f);
        font.draw(batch, sb, 10, 10 + 16 * ((n + 5) / 6));
        font.getData().setScale(1f);
        batch.end();
    }

    private static String trim(float v) {
        return v == (int) v ? Integer.toString((int) v) : Float.toString(v);
    }

    private static void saveFrame(FileHandle out) {
        int w = Gdx.graphics.getBackBufferWidth(), h = Gdx.graphics.getBackBufferHeight();
        Pixmap pixmap = Pixmap.createFromFrameBuffer(0, 0, w, h);
        java.nio.ByteBuffer px = pixmap.getPixels();
        for (int i = 3; i < px.limit(); i += 4) px.put(i, (byte) 255);
        PixmapIO.writePNG(out, pixmap, Deflater.DEFAULT_COMPRESSION, true);
        pixmap.dispose();
    }

    @Override public void resize(int width, int height) { chase.resize(width, height); }

    @Override public void dispose() {
        if (wind != null) wind.dispose();
        modelBatch.dispose();
        for (Model m : models) m.dispose();
        for (Model m : worldModels) m.dispose();
        checker.dispose();
        batch.dispose();
        if (shapes != null) shapes.dispose();
        font.dispose();
    }
}
