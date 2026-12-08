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
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.SphereShapeBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.CapsuleShapeBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.EllipseShapeBuilder;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Interpolation;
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
    // Dogfight mode (dogfight-brief.md)
    private Dogfight dogfight;
    private Model sphereModel, tracerModel, turretModel, barrelModel;
    private final Array<ModelInstance> targetInsts = new Array<>(), barrelInsts = new Array<>();
    private final Array<ModelInstance> fxDraw = new Array<>(), fxPool = new Array<>();
    private final Array<Fx> fx = new Array<>();
    private boolean fireArmed;          // the click that grabs the mouse doesn't fire
    private float trauma, viewTime, hurtFlash, hurtAge = 99f;
    private final Vector3 hurtFrom = new Vector3(), pip = new Vector3(), tmpV = new Vector3();
    private static final Color TURRET = new Color(0.55f, 0.14f, 0.1f, 1f), TURRET_DEAD = new Color(0.08f, 0.08f, 0.08f, 1f),
            BALLOON = new Color(0.9f, 0.25f, 0.2f, 1f), WARN = new Color(1f, 0.45f, 0.05f, 1f),
            TRACER = new Color(1f, 0.7f, 0.05f, 1f), SHELL = new Color(1f, 0.3f, 0.15f, 1f),
            PUFF = new Color(0.22f, 0.22f, 0.24f, 1f), FIRE = new Color(1f, 0.6f, 0.15f, 1f), SPARK = new Color(1f, 1f, 0.8f, 1f),
            DUST = new Color(0.55f, 0.52f, 0.45f, 1f), MARK = new Color(0.9f, 0.15f, 0.1f, 1f),
            ENEMY_TRACER = new Color(1f, 0.2f, 0.35f, 1f), ENEMY_MARK = new Color(1f, 0.25f, 0.6f, 1f);
    // Pursuers: the player's board, dark, with a red rider. Drawn between their last two steps.
    private Model boardModel;
    private final Array<ModelInstance> enemyInsts = new Array<>();
    private final Quaternion enemyRot = new Quaternion();

    /** A view-only effect: a sphere that grows from r0 to r1 and fades over its life. */
    private static final class Fx {
        final Vector3 pos = new Vector3();
        final Color color = new Color();
        float age, life, r0, r1, alpha;
        boolean glow;
    }

    // Main menu: boots into it over the paused world; Esc opens it in flight.
    private final MainMenu menu = new MainMenu();
    private boolean menuOpen, inGame, wasCaught, draggingSlider;
    private com.badlogic.gdx.Preferences prefs;   // per-player settings (mouse sensitivity); null in captures and scripted runs
    private int menuFrames;
    private GameMode mode, fileMode;   // what is being flown; what tunables.json last said
    private static final Color MENU_DIM = new Color(0.03f, 0.05f, 0.08f, 0.55f), MENU_PANEL = new Color(0.09f, 0.11f, 0.15f, 0.94f),
            MENU_ROW = new Color(0.17f, 0.21f, 0.28f, 1f), MENU_ACCENT = new Color(1f, 0.72f, 0.2f, 1f),
            MENU_TEXT = new Color(0.95f, 0.96f, 0.98f, 1f), MENU_MUTED = new Color(0.66f, 0.71f, 0.79f, 1f);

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
        spawnBoard();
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
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);   // scaled up in the menu
        // Captures and scripted runs boot straight into flight; -Pmenu=true captures the menu.
        menuOpen = Boolean.getBoolean("skysurf.menu") || (shotPath == null && script == null);
        inGame = !menuOpen;
        if (menuOpen) menu.open(false, mode, canQuit());
        // The player's own settings, kept by libGDX (a file in ~/.prefs on desktop, localStorage on
        // the web). Captures and scripted runs leave them out, so they stay reproducible.
        if (shotPath == null && script == null) {
            prefs = Gdx.app.getPreferences("sky-surf");
            menu.setStep(prefs.getInteger("mouseSensitivityStep", 0));
        }

        if (shotPath == null) {
            // The wind streams samples from a thread through an AudioDevice: neither exists in the browser.
            if (Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL) {
                try { wind = new WindAudio(); } catch (Throwable e) { Gdx.app.error("SkySurf", "no audio: " + e); }
            }
            // Scripted runs leave the mouse alone; browsers only allow pointer lock after a click.
            if (script == null && !menuOpen && Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL)
                Gdx.input.setCursorCatched(true);
        }
        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override public boolean touchDragged(int x, int y, int pointer) {
                if (menuOpen && draggingSlider) setSensitivity(menu.stepAt(x));
                return true;
            }
            @Override public boolean touchUp(int x, int y, int pointer, int button) {
                draggingSlider = false;
                return true;
            }
            @Override public boolean keyDown(int key) {
                if (menuOpen) return menuKey(key);
                if (key == Input.Keys.ESCAPE) openMenu();
                return true;
            }
            @Override public boolean mouseMoved(int x, int y) {
                if (menuOpen) {   // hover moves the selection
                    int i = menu.itemAt(x, Gdx.graphics.getHeight() - y);
                    if (i >= 0) menu.selected = i;
                }
                return true;
            }
            @Override public boolean touchDown(int x, int y, int pointer, int button) {
                if (menuOpen) {
                    int i = menu.itemAt(x, Gdx.graphics.getHeight() - y);
                    if (i >= 0 && button == Input.Buttons.LEFT) {
                        menu.selected = i;
                        if (menu.current() == MainMenu.Item.SENSITIVITY) {   // click or drag on the bar sets it
                            draggingSlider = menu.onTrack(x);
                            if (draggingSlider) setSensitivity(menu.stepAt(x));
                        } else activate(menu.current());
                    }
                    return true;
                }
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
            String dogfightOverride = System.getProperty("skysurf.dogfight");   // capture runs: -Pdogfight=true
            if (dogfightOverride != null) tunables.dogfight = Boolean.parseBoolean(dogfightOverride);
            String pursuitOverride = System.getProperty("skysurf.pursuit");   // capture runs: -Ppursuit=true
            if (pursuitOverride != null) { tunables.pursuit = Boolean.parseBoolean(pursuitOverride); tunables.dogfight |= tunables.pursuit; }
            // The menu's pick wins, unless the file's own race/dogfight keys changed since the last load.
            GameMode fromFile = GameMode.of(tunables);
            if (mode == null || fromFile != fileMode) mode = fromFile;
            fileMode = fromFile;
            mode.apply(tunables);
            flash("tunables reloaded");
            if (builtRadius >= 0 && (tunables.planetRadius != builtRadius || !raceSignature().equals(builtRace))) {
                buildWorld();   // flat <-> globe, a new size, race on/off or a new track
                spawnBoard();
                if (race != null) spawnAtStart();
                snapshot();
                chase.snap();
                flash((tunables.planetRadius > 0 ? "globe, radius " + (int) tunables.planetRadius + " m" : "flat world")
                        + (dogfight != null ? ", dogfight" : race != null ? ", race" : ", free flight"));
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
        boardModel = mb.end();
        models.add(boardModel);
        boardInst = new ModelInstance(boardModel);
        // Ghost of the best lap: the same board, translucent cyan.
        ghostInst = new ModelInstance(boardModel);
        for (Material m : ghostInst.materials) {
            m.set(ColorAttribute.createDiffuse(0.3f, 0.9f, 1f, 1f));
            m.set(new BlendingAttribute(0.35f));
        }

        // Dogfight: a unit sphere (balloons, effects), a unit box (tracers), a turret and its barrel.
        sphereModel = mb.createSphere(2f, 2f, 2f, 20, 14, new Material(ColorAttribute.createDiffuse(Color.WHITE),
                ColorAttribute.createEmissive(Color.BLACK), new BlendingAttribute(1f)), pn);
        models.add(sphereModel);
        tracerModel = mb.createBox(1f, 1f, 1f, new Material(ColorAttribute.createDiffuse(TRACER),
                ColorAttribute.createEmissive(TRACER)), pn);
        models.add(tracerModel);
        mb.begin();
        MeshPartBuilder tb = mb.part("turret", GL20.GL_TRIANGLES, pn, new Material(ColorAttribute.createDiffuse(TURRET),
                ColorAttribute.createEmissive(Color.BLACK)));
        BoxShapeBuilder.build(tb, 0, -1f, 0, 7f, 3f, 7f);        // squat base on the pillar top (top at -2.5 m)
        SphereShapeBuilder.build(tb, 4.4f, 3.6f, 4.4f, 12, 8);   // dome
        turretModel = mb.end();
        models.add(turretModel);
        barrelModel = mb.createBox(0.7f, 0.7f, 6f, new Material(ColorAttribute.createDiffuse(TURRET),
                ColorAttribute.createEmissive(Color.BLACK)), pn);
        models.add(barrelModel);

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
        dogfight = tunables.dogfight ? new Dogfight(world, tunables) : null;   // clears pillars round its balloons
        track = tunables.race && dogfight == null ? new RaceTrack(planet, 11L, tunables) : null;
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
        targetInsts.clear();
        barrelInsts.clear();
        fx.clear();
        if (dogfight != null) for (Dogfight.Target g : dogfight.targets) {
            ModelInstance inst = new ModelInstance(g.kind == Dogfight.TURRET ? turretModel : sphereModel);
            targetInsts.add(inst);
            barrelInsts.add(g.kind == Dogfight.TURRET ? new ModelInstance(barrelModel) : null);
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

    /**
     * The free-flight / dogfight spawn. Capture runs can turn it with -PspawnHeading=<deg> (+ = right
     * of the spawn run), e.g. to fly straight at a turret cluster.
     */
    private void spawnBoard() {
        board.reset(tunables);
        String heading = System.getProperty("skysurf.spawnHeading");
        if (heading == null) return;
        Quaternion q = new Quaternion(board.localUp, -Float.parseFloat(heading));   // negative about up = nose right
        board.rot.mulLeft(q);
        board.rot.nor();
        board.vel.mul(q);
        board.updateAxes();
    }

    private boolean canQuit() { return Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL; }

    /** Menu keys arrive as events, so a tap shorter than a frame still counts. */
    private boolean menuKey(int key) {
        switch (key) {
            case Input.Keys.UP: case Input.Keys.W: menu.move(-1); break;
            case Input.Keys.DOWN: case Input.Keys.S: menu.move(1); break;
            case Input.Keys.ENTER: case Input.Keys.NUMPAD_ENTER: case Input.Keys.SPACE: activate(menu.current()); break;
            case Input.Keys.ESCAPE: if (inGame) closeMenu(); break;
            case Input.Keys.LEFT: case Input.Keys.A: case Input.Keys.RIGHT: case Input.Keys.D:
                if (menu.current() == MainMenu.Item.SENSITIVITY)
                    setSensitivity(menu.sensStep + (key == Input.Keys.LEFT || key == Input.Keys.A ? -1 : 1));
                break;
            case Input.Keys.NUM_1: case Input.Keys.NUM_2: case Input.Keys.NUM_3: case Input.Keys.NUM_4: {
                int i = menu.indexOfMode(key - Input.Keys.NUM_1 + 1);
                if (i >= 0) { menu.selected = i; activate(menu.current()); }
                break;
            }
            default: break;
        }
        return true;
    }

    private void activate(MainMenu.Item item) {
        if (item == MainMenu.Item.RESUME) closeMenu();
        else if (item == MainMenu.Item.QUIT) Gdx.app.exit();
        else if (item != MainMenu.Item.SENSITIVITY) startMode(MainMenu.modeOf(item));
    }

    /** Set the mouse sensitivity step and save it straight away (a browser tab can close without warning). */
    private void setSensitivity(int step) {
        if (!menu.setStep(step) || prefs == null) return;
        prefs.putInteger("mouseSensitivityStep", menu.sensStep);
        prefs.flush();
    }

    /** Pause and show the menu, with the mouse freed. */
    private void openMenu() {
        if (script != null || (shotPath != null && !Boolean.getBoolean("skysurf.menu"))) return;
        menuOpen = true;
        menu.open(inGame, mode, canQuit());
        Gdx.input.setCursorCatched(false);
    }

    private void closeMenu() {
        menuOpen = false;
        inGame = true;
        fireArmed = false;   // the click or key that closed the menu doesn't fire
        pendingMouseX = pendingMouseY = 0;
        accumulator = 0;
        if (shotPath == null && script == null && Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL)
            Gdx.input.setCursorCatched(true);   // the browser grabs on the click itself
    }

    /** Fly a mode from its start (picking the mode already flown restarts it). */
    private void startMode(GameMode m) {
        mode = m;
        m.apply(tunables);
        if (!raceSignature().equals(builtRace)) buildWorld();
        if (dogfight != null) { dogfight.restart(tunables); spawnBoard(); }
        else if (race != null) { race.restart(); spawnAtStart(); }
        else spawnBoard();
        fx.clear();
        snapshot();
        chase.snap();
        closeMenu();
        flash(m.label);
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
            mx *= tunables.mouseScale * menu.sensitivity();   // the units the sensitivities were tuned in, times the player's own setting
            my *= tunables.mouseScale * menu.sensitivity();
            mouseApplied += Math.abs(mx);   // what the board gets, after any scaling
            pendingMouseX += mx;
            pendingMouseY -= my;   // screen y grows downward
        }
    }

    private void fillLiveInput() {
        input.thrust = Gdx.input.isKeyPressed(Input.Keys.W);
        input.tail = (Gdx.input.isKeyPressed(Input.Keys.D) ? 1 : 0) - (Gdx.input.isKeyPressed(Input.Keys.A) ? 1 : 0);
        // Left mouse fires, only once the pointer is grabbed and the grabbing click has been let go.
        boolean caught = Gdx.input.isCursorCatched(), down = Gdx.input.isButtonPressed(Input.Buttons.LEFT);
        if (!caught) fireArmed = false;
        else if (!down) fireArmed = true;
        input.fire = caught && down && fireArmed;
        input.mouseDx = pendingMouseX;   // the whole frame's mouse motion goes into one step
        input.mouseDy = pendingMouseY;
        pendingMouseX = pendingMouseY = 0;
    }

    private void resetBoard(String why) {
        if (dogfight != null) {
            dogfight.restart(tunables);
            spawnBoard();
            fx.clear();
            why = "wave restarted";
        } else if (race == null) spawnBoard();
        else if (why.equals("reset")) { race.restart(); spawnAtStart(); why = "race restarted"; }
        else respawnAtLastGate();
        snapshot();
        chase.snap();
        resets++;
        flash(why);
    }

    private String raceSignature() {
        Tunables t = tunables;
        return t.race + "/" + t.dogfight + "/" + t.pursuit + "/" + t.dogfightTurrets + "/" + t.dogfightBalloons + "/" + t.targetHitRadius
                + "/" + t.raceGates + "/" + t.raceLoopRadius + "/" + t.raceWobble + "/" + t.raceMinHeight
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
        if (menuOpen) {   // the world waits: no polled keys, mouse motion dropped
            mouse.takeX();
            mouse.takeY();
            accumulator = 0;
        } else gatherInput();
        // The browser drops pointer lock on Esc or a tab switch: treat that as opening the menu.
        boolean caught = Gdx.input.isCursorCatched();
        if (!menuOpen && inGame && wasCaught && !caught) openMenu();
        wasCaught = caught;

        accumulator += Math.min(delta, 0.25f);
        while (!menuOpen && accumulator >= STEP && (shotPath == null || stepCount < shotStep)) {
            snapshot();
            if (script != null) script.fill(stepCount * STEP, input); else fillLiveInput();
            stepCount++;
            if (dogfight != null && dogfight.dead) {   // shot down: the wreck waits out the pause
                dogfight.step(board, false, tunables, STEP);
                if (dogfight.takeRespawn()) {
                    spawnBoard();
                    snapshot();
                    chase.snap();
                    fx.clear();
                    flash("wave restarted");
                }
                accumulator -= STEP;
                continue;
            }
            board.step(input, tunables, STEP);
            boolean crash = board.crashed, pillar = !crash && world.hitsPillarAlong(prevPos, board.pos, 0.6f);
            if (dogfight != null) {
                if (crash || pillar) dogfight.die(board.pos);
                else dogfight.step(board, input.fire, tunables, STEP);
            } else if (crash) resetBoard("crashed into the ground");
            else if (pillar) resetBoard("hit a pillar");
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
        if (wind != null) wind.setSpeed(menuOpen || (dogfight != null && dogfight.dead) ? 0f : board.speed);
        viewTime += delta;
        if (dogfight != null) {
            takeDogfightEvents();
            shakeCamera(delta);
        }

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
        if (dogfight == null || !dogfight.dead) modelBatch.render(boardInst, env);
        if (dogfight != null) renderDogfight(delta, alpha);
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
        if (dogfight == null || !dogfight.dead) modelBatch.render(shadow);
        modelBatch.end();
        if (menuOpen) drawMenu();
        else {
            if (race != null) drawGateMarker();
            if (dogfight != null) drawDogfightOverlay(delta);
            drawHud(delta);
        }

        if (shotPath != null && (stepCount >= shotStep || (menuOpen && ++menuFrames > 5))) {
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
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        shapes.setProjectionMatrix(hudMatrix.setToOrtho2D(0, 0, w, h));
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        drawMarker(track.gates.get(race.next).centre, GATE_NEXT, 8f, 12f);
        shapes.end();
    }

    /**
     * A dot on a world point, pinned to the screen edge when it is off screen or behind (then
     * drawn at `offSize`). Call between shapes.begin(Filled) and end.
     */
    private void drawMarker(Vector3 world, Color c, float size, float offSize) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        boolean behind = marker.set(world).sub(chase.cam.position).dot(chase.cam.direction) < 0;
        chase.cam.project(marker.set(world));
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
        float r = off ? offSize : size;
        shapes.setColor(c);
        shapes.circle(x, y, r);
        shapes.setColor(Color.BLACK);
        shapes.circle(x, y, r * 0.4f);
    }

    // ---- Dogfight view (dogfight-brief.md) ------------------------------------------------------

    private Fx addFx(Vector3 pos, Color c, float r0, float r1, float life, float alpha, boolean glow) {
        Fx f = new Fx();
        f.pos.set(pos);
        f.color.set(c);
        f.r0 = r0; f.r1 = r1; f.life = life; f.alpha = alpha; f.glow = glow;
        fx.add(f);
        return f;
    }

    /** Sounds and effects for what the dogfight reported since the last frame. */
    private void takeDogfightEvents() {
        for (Dogfight.Event e : dogfight.events) {
            float dist = e.pos.dst(board.pos);
            switch (e.type) {
                case Dogfight.EV_FIRE:
                    if (wind != null) wind.fire();
                    break;
                case Dogfight.EV_HIT:
                    addFx(e.pos, SPARK, 0.5f, 2.5f, 0.12f, 1f, true);
                    break;
                case Dogfight.EV_DOWN:
                    addFx(e.pos, FIRE, 3f, 20f, 0.7f, 0.95f, true);
                    addFx(e.pos, PUFF, 5f, 16f, 2f, 0.8f, false);
                    if (wind != null) wind.boom(MathUtils.clamp(1.2f - dist / 900f, 0.25f, 1f));
                    flash(tunables.pursuit ? "pursuer down" : "target down");
                    break;
                case Dogfight.EV_BURST:
                    addFx(e.pos, FIRE, 0.5f, 4f, 0.12f, 1f, true);
                    addFx(e.pos, PUFF, 1.5f, tunables.flakBlastRadius, 1.4f, 0.85f, false);
                    if (wind != null && dist < 500f) wind.boom(0.6f * (1f - dist / 500f));
                    break;
                case Dogfight.EV_PLAYER_HIT:
                    // A burst's shells land within ~0.5 s: shake and flash once per burst, not per
                    // shell (game-feel budget: no more than ~2 flashes a second).
                    if (hurtAge >= 0.5f) {
                        trauma = Math.min(1f, trauma + 0.55f);
                        hurtFlash = 0.35f;
                    }
                    hurtAge = 0f;
                    hurtFrom.set(e.dir);
                    break;
                case Dogfight.EV_PLAYER_DOWN:
                    addFx(e.pos, FIRE, 2f, 24f, 0.9f, 0.95f, true);
                    addFx(e.pos, PUFF, 4f, 20f, 2.2f, 0.85f, false);
                    trauma = 1f;
                    if (wind != null) wind.boom(1f);
                    flash("shot down - the wave restarts");
                    break;
                case Dogfight.EV_STOP:
                    if (dist < 1500f) addFx(e.pos, DUST, 0.3f, 2.5f, 0.35f, 0.7f, false);
                    break;
                case Dogfight.EV_ENEMY_FIRE:
                    if (dist < 1500f) addFx(e.pos, FIRE, 0.3f, 1.5f, 0.06f, 1f, true);
                    if (wind != null && dist < 900f) wind.enemyShot(0.8f * (1f - dist / 900f));
                    break;
                case Dogfight.EV_WAVE:
                    flash("wave " + dogfight.wave + ": " + dogfight.wave + " pursuers incoming");
                    break;
                case Dogfight.EV_FLAK_FIRE:
                    addFx(e.pos, FIRE, 0.5f, 3f, 0.1f, 1f, true);
                    break;
                case Dogfight.EV_CLEARED:
                    flash("wave cleared in " + clock(dogfight.lastTime) + (dogfight.best == dogfight.lastTime ? "  BEST" : "")
                            + "   R to fly it again");
                    break;
                default:
                    break;
            }
        }
        dogfight.clearEvents();
    }

    /**
     * Flak hits rock the view (game-feel trauma: squared, decaying, smooth sines at unrelated
     * rates, so the shake speed doesn't follow the frame rate). Rotation only: the camera is
     * rebuilt from the board each frame, so nothing is left behind. hitShake 0 turns it off.
     */
    private void shakeCamera(float delta) {
        trauma = Math.max(0f, trauma - 1.6f * delta);
        float k = trauma * trauma * tunables.hitShake;
        if (k <= 0f) return;
        float yaw = 2.5f * k * (MathUtils.sin(viewTime * 37f) * 0.6f + MathUtils.sin(viewTime * 23.3f + 1.7f) * 0.4f);
        float pitch = 2.5f * k * (MathUtils.sin(viewTime * 31f + 0.5f) * 0.6f + MathUtils.sin(viewTime * 19.1f + 2.9f) * 0.4f);
        tmpV.set(chase.cam.direction).crs(chase.cam.up).nor();   // camera right
        chase.cam.direction.rotate(chase.cam.up, yaw).rotate(tmpV, pitch).nor();
        chase.cam.up.rotate(tmpV, pitch).nor();
        chase.cam.update();
    }

    /** Targets, rounds, shells and effects. Inside modelBatch.begin/end. */
    private void renderDogfight(float delta, float alpha) {
        int enemies = 0;
        for (int i = 0; i < dogfight.targets.size; i++) {
            Dogfight.Target g = dogfight.targets.get(i);
            if (g.kind == Dogfight.PURSUER) {   // added per wave, after the fixed targets
                if (!g.alive) continue;
                while (enemyInsts.size <= enemies) {
                    ModelInstance e = new ModelInstance(boardModel);
                    for (Material m : e.materials) m.set(ColorAttribute.createEmissive(Color.BLACK));
                    ((ColorAttribute) e.materials.get(0).get(ColorAttribute.Diffuse)).color.set(0.16f, 0.16f, 0.18f, 1f);
                    ((ColorAttribute) e.materials.get(2).get(ColorAttribute.Diffuse)).color.set(0.85f, 0.1f, 0.15f, 1f);
                    enemyInsts.add(e);
                }
                ModelInstance e = enemyInsts.get(enemies++);
                enemyRot.set(g.body.body.rot);
                // 2.5x: the size of its 6 m hitbox, and visible at gun range (a 2.4 m board is ~3 px at 400 m).
                e.transform.set(sp.set(g.prevPos).lerp(g.pos, alpha), enemyRot).scale(2.5f, 2.5f, 2.5f);
                for (Material m : e.materials)
                    ((ColorAttribute) m.get(ColorAttribute.Emissive)).color.set(g.hitFlash > 0f ? Color.WHITE : Color.BLACK);
                modelBatch.render(e, env);
                continue;
            }
            ModelInstance inst = targetInsts.get(i), barrel = barrelInsts.get(i);
            Material mat = inst.materials.get(0);
            Color diffuse = ((ColorAttribute) mat.get(ColorAttribute.Diffuse)).color;
            Color glow = ((ColorAttribute) mat.get(ColorAttribute.Emissive)).color.set(Color.BLACK);
            if (g.kind == Dogfight.BALLOON) {
                if (!g.alive) continue;
                inst.transform.setToTranslationAndScaling(g.pos, tmpV.set(g.radius, g.radius, g.radius));
                diffuse.set(BALLOON);
            } else {
                // Upright on the pillar top; the barrel points where the turret is aiming.
                hf.set(1, 0, 0);
                if (Math.abs(hf.dot(g.up)) > 0.9f) hf.set(0, 0, 1);
                sx.set(g.up).crs(hf).nor();
                sz.set(sx).crs(g.up).nor();
                Basis.set(inst.transform, sx, g.up, sz, g.pos);
                diffuse.set(g.alive ? TURRET : TURRET_DEAD);
                if (g.alive && g.state == Dogfight.WARN)   // the telegraph: ramps up over the glow
                    glow.set(WARN).mul(1f - g.timer / Math.max(0.01f, tunables.flakWarn));
                else if (g.alive && g.state == Dogfight.BURST) glow.set(WARN);
            }
            if (g.hitFlash > 0f) glow.set(Color.WHITE);
            modelBatch.render(inst, env);
            if (barrel != null && g.alive) {
                Material bm = barrel.materials.get(0);
                ((ColorAttribute) bm.get(ColorAttribute.Diffuse)).color.set(TURRET);
                ((ColorAttribute) bm.get(ColorAttribute.Emissive)).color.set(glow);
                sz.set(g.aim).scl(-1f);   // the barrel box runs along z; its -z end points out
                hf.set(Math.abs(sz.dot(g.up)) > 0.95f ? sx : g.up);
                sx.set(hf).crs(sz).nor();
                by.set(sz).crs(sx).nor();
                sp.set(g.pos).mulAdd(g.up, 1.5f).mulAdd(g.aim, 3.5f);
                Basis.set(barrel.transform, sx, by, sz, sp);
                modelBatch.render(barrel, env);
            }
        }

        // Rounds and shells as streaks along their flight, wider with distance so they stay visible.
        fxDraw.clear();
        int used = 0;
        for (Rounds.Round r : dogfight.rounds.live) {
            ModelInstance inst = pooled(used++, tracerModel);
            boolean flak = r.kind == Rounds.FLAK, enemy = r.kind == Rounds.ENEMY;
            // 30 m: a round covers ~17 m a frame at 60 fps, so the streaks join up into a line.
            // The tail stops at the gun (player rounds: the board's position now, not where it fired
            // from, which the camera has flown into a few frames later).
            sz.set(r.vel).nor().scl(-1f);
            float len = Math.min(flak ? 10f : 30f, flak || enemy ? r.pos.dst(r.origin) : -tmpV.set(r.pos).sub(board.pos).dot(sz));
            if (len < 0.5f) { used--; continue; }
            hf.set(Math.abs(sz.y) > 0.9f ? 1f : 0f, Math.abs(sz.y) > 0.9f ? 0f : 1f, 0f);
            sx.set(hf).crs(sz).nor();
            by.set(sz).crs(sx).nor();
            sp.set(r.pos).mulAdd(sz, len / 2f);
            float wdt = Math.max(0.03f, sp.dst(chase.cam.position) * (flak ? 0.007f : 0.005f));   // ~2.5 px at 720p, near or far
            Basis.set(inst.transform, sx, by, sz, sp).scale(wdt, wdt, len);
            Material m = inst.materials.get(0);
            Color c = flak ? SHELL : enemy ? ENEMY_TRACER : TRACER;
            ((ColorAttribute) m.get(ColorAttribute.Diffuse)).color.set(c);
            ((ColorAttribute) m.get(ColorAttribute.Emissive)).color.set(c);
            fxDraw.add(inst);
        }
        modelBatch.render(fxDraw, env);

        // Effects: grow fast, then fade.
        fxDraw.clear();
        for (int i = fx.size - 1; i >= 0; i--) {
            Fx f = fx.get(i);
            f.age += delta;
            if (f.age >= f.life) { fx.removeIndex(i); continue; }
            float a = f.age / f.life;
            float rad = f.r0 + (f.r1 - f.r0) * Interpolation.pow3Out.apply(Math.min(1f, a * 3f));
            ModelInstance inst = pooled(used++, sphereModel);
            inst.transform.setToTranslationAndScaling(f.pos, tmpV.set(rad, rad, rad));
            Material m = inst.materials.get(0);
            ((ColorAttribute) m.get(ColorAttribute.Diffuse)).color.set(f.color);
            ((ColorAttribute) m.get(ColorAttribute.Emissive)).color.set(f.glow ? f.color : Color.BLACK);
            ((BlendingAttribute) m.get(BlendingAttribute.Type)).opacity = f.alpha * (1f - Interpolation.pow2In.apply(a));
            fxDraw.add(inst);
        }
        modelBatch.render(fxDraw, env);
    }

    /** The i-th pooled instance, re-made if it was last used for another model. */
    private ModelInstance pooled(int i, Model model) {
        while (fxPool.size <= i) fxPool.add(new ModelInstance(model));
        ModelInstance inst = fxPool.get(i);
        if (inst.model != model) fxPool.set(i, inst = new ModelInstance(model));
        if (inst.materials.get(0).get(BlendingAttribute.Type) != null)
            ((BlendingAttribute) inst.materials.get(0).get(BlendingAttribute.Type)).opacity = 1f;
        return inst;
    }

    /** Pipper, turret markers, the hit arrow and the red edge. */
    private void drawDogfightOverlay(float delta) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        hurtAge += delta;
        hurtFlash = Math.max(0f, hurtFlash - delta);
        shapes.setProjectionMatrix(hudMatrix.setToOrtho2D(0, 0, w, h));
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        // Live turrets: dark red dots, orange and bigger while one is about to fire.
        for (Dogfight.Target g : dogfight.targets) {
            if (!g.alive || g.kind != Dogfight.TURRET) continue;
            boolean firing = g.state == Dogfight.WARN || g.state == Dogfight.BURST;
            drawMarker(g.pos, firing ? WARN : MARK, firing ? 7f : 5f, firing ? 12f : 9f);
        }
        // Pursuers: pink dots, pinned to the screen edge when off screen or behind.
        for (Dogfight.Target g : dogfight.targets)
            if (g.alive && g.kind == Dogfight.PURSUER) drawMarker(g.pos, ENEMY_MARK, 5f, 10f);
        // Where the rounds meet a locked pursuer: put the pipper on this diamond.
        if (!dogfight.dead && dogfight.locked != null && dogfight.locked.kind == Dogfight.PURSUER && dogfight.haveLead
                && marker.set(dogfight.lead).sub(chase.cam.position).dot(chase.cam.direction) > 0) {
            chase.cam.project(marker.set(dogfight.lead));
            for (int k = 0; k < 2; k++) {
                float r = k == 0 ? 8f : 6f;
                shapes.setColor(k == 0 ? Color.BLACK : MENU_ACCENT);
                shapes.triangle(marker.x - r, marker.y, marker.x + r, marker.y, marker.x, marker.y + r);
                shapes.triangle(marker.x - r, marker.y, marker.x + r, marker.y, marker.x, marker.y - r);
            }
        }
        // Where the last hit came from: a red wedge around the centre, fading over a second.
        if (hurtAge < 1.2f && !dogfight.dead) {
            float a = 1f - hurtAge / 1.2f;
            tmpV.set(hurtFrom);
            float sxv = tmpV.dot(sx.set(chase.cam.direction).crs(chase.cam.up).nor());
            float syv = tmpV.dot(chase.cam.up);
            float ang = MathUtils.atan2(syv, sxv);
            float cx = w / 2f, cy = h / 2f, r0 = Math.min(w, h) * 0.16f;
            shapes.setColor(0.9f, 0.1f, 0.05f, 0.85f * a);
            float spread = 0.22f;
            shapes.triangle(cx + MathUtils.cos(ang) * (r0 + 26), cy + MathUtils.sin(ang) * (r0 + 26),
                    cx + MathUtils.cos(ang - spread) * r0, cy + MathUtils.sin(ang - spread) * r0,
                    cx + MathUtils.cos(ang + spread) * r0, cy + MathUtils.sin(ang + spread) * r0);
        }
        // Red edge when hit.
        if (hurtFlash > 0f) {
            float a = 0.45f * hurtFlash / 0.35f, e = Math.min(w, h) * 0.05f;
            Color in = new Color(0.8f, 0f, 0f, a), out = new Color(0.8f, 0f, 0f, 0f);
            shapes.rect(0, 0, w, e, in, in, out, out);
            shapes.rect(0, h - e, w, e, out, out, in, in);
            shapes.rect(0, 0, e, h, in, out, out, in);
            shapes.rect(w - e, 0, e, h, out, in, in, out);
        }
        shapes.end();

        // The pipper: where the rounds will be at the nearest target ahead's range (or 400 m).
        if (!dogfight.dead) {
            // Ranged on the locked target (or 400 m). Green when the rounds will hit it: inside the
            // hitbox, or with the nose inside the assist cone, which sends them straight at it.
            Dogfight.Target aimed = dogfight.locked;
            float range = aimed != null ? aimed.pos.dst(board.pos) : 400f;
            Dogfight.pipper(board, tunables, range, pip);
            boolean onTarget = false;
            if (aimed != null) {
                float off = dogfight.lockedOffDeg(board, tunables);
                Vector3 meet = aimed.kind == Dogfight.PURSUER && dogfight.haveLead ? dogfight.lead : aimed.pos;
                onTarget = pip.dst(meet) <= aimed.radius || (off >= 0f && off <= tunables.gunAssistDeg);
                drawLockBracket(aimed, onTarget);
            }
            boolean behind = hf.set(pip).sub(chase.cam.position).dot(chase.cam.direction) < 0;
            if (!behind) {
                chase.cam.project(marker.set(pip));
                shapes.begin(ShapeRenderer.ShapeType.Line);
                Color c = dogfight.gun.overheated() ? WARN : onTarget ? GATE_NEXT : Color.WHITE;
                for (int k = 0; k < 2; k++) {   // a dark ring under a bright one reads on sky and ground
                    shapes.setColor(k == 0 ? Color.BLACK : c);
                    float rr = k == 0 ? 13f : 12f;
                    shapes.circle(marker.x, marker.y, rr, 24);
                    shapes.line(marker.x - rr - 6, marker.y, marker.x - rr + 3, marker.y);
                    shapes.line(marker.x + rr - 3, marker.y, marker.x + rr + 6, marker.y);
                    shapes.line(marker.x, marker.y + rr - 3, marker.x, marker.y + rr + 6);
                }
                shapes.end();
                shapes.begin(ShapeRenderer.ShapeType.Filled);
                shapes.setColor(c);
                shapes.circle(marker.x, marker.y, 2f);
                shapes.end();
            }
        }
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    /** Corner brackets round the locked target, sized to its hitbox on screen (at least 18 px). */
    private void drawLockBracket(Dogfight.Target g, boolean onTarget) {
        if (marker.set(g.pos).sub(chase.cam.position).dot(chase.cam.direction) <= 0) return;
        chase.cam.project(marker.set(g.pos));
        float x = marker.x, y = marker.y;
        chase.cam.project(marker.set(g.pos).mulAdd(chase.cam.up, g.radius));
        float r = Math.max(18f, Math.abs(marker.y - y) * 1.4f), l = r * 0.45f;
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (int k = 0; k < 2; k++) {   // dark under bright, so it reads on sky and ground
            shapes.setColor(k == 0 ? Color.BLACK : onTarget ? GATE_NEXT : MENU_ACCENT);
            float wdt = k == 0 ? 4f : 2f;
            for (int sxs = -1; sxs <= 1; sxs += 2) for (int sys = -1; sys <= 1; sys += 2) {
                float cx = x + sxs * r, cy = y + sys * r;
                shapes.rectLine(cx, cy, cx - sxs * l, cy, wdt);
                shapes.rectLine(cx, cy, cx, cy - sys * l, wdt);
            }
        }
        shapes.end();
    }

    /** Wave line and the hull and heat bars, top-left under the flight readout. */
    private void drawDogfightText(int h) {
        font.getData().setScale(1.4f);
        String line;
        if (dogfight.dead) line = "SHOT DOWN";
        else if (dogfight.cleared) line = String.format("CLEARED %s    best %s    R to fly it again",
                clock(dogfight.lastTime), clock(dogfight.best));
        else if (tunables.pursuit) line = dogfight.spawnPending
                ? String.format("WAVE %d/%d in %.0f s    %s    best %s", dogfight.wave, tunables.pursuitWaves,
                        Math.ceil(dogfight.waveTimer), clock(dogfight.time), clock(dogfight.best))
                : String.format("WAVE %d/%d    PURSUERS %d    %s    best %s", dogfight.wave, tunables.pursuitWaves,
                        dogfight.pursuersAlive(), clock(dogfight.time), clock(dogfight.best));
        else line = String.format("TURRETS %d/%d    %s    best %s",
                dogfight.turretsAlive(), dogfight.turretCount(), clock(dogfight.time), clock(dogfight.best));
        font.draw(batch, line, 10, h - 75);
        font.getData().setScale(1f);
        batch.end();
        int w = Gdx.graphics.getWidth();
        shapes.setProjectionMatrix(hudMatrix.setToOrtho2D(0, 0, w, h));
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        float hull = MathUtils.clamp(dogfight.hp / Math.max(1f, tunables.playerHp), 0f, 1f);
        float heat = MathUtils.clamp(dogfight.gun.heat / Math.max(0.01f, tunables.gunHeatTime), 0f, 1f);
        bar(60, h - 118, hull, hull > 0.35f ? GATE_NEXT : MARK);
        bar(60, h - 136, heat, dogfight.gun.overheated() ? MARK : WARN);
        shapes.end();
        batch.begin();
        font.setColor(Color.BLACK);
        font.draw(batch, "hull", 10, h - 106);
        font.draw(batch, dogfight.gun.overheated() ? "gun  OVERHEATED" : "gun", 10, h - 124);
    }

    private void bar(float x, float y, float fill, Color c) {
        float bw = 200f, bh = 10f;
        shapes.setColor(0f, 0f, 0f, 1f);
        shapes.rect(x - 1, y - 1, bw + 2, bh + 2);
        shapes.setColor(0.25f, 0.25f, 0.25f, 1f);
        shapes.rect(x, y, bw, bh);
        shapes.setColor(c);
        shapes.rect(x, y, bw * fill, bh);
    }

    private final com.badlogic.gdx.graphics.g2d.GlyphLayout glyphs = new com.badlogic.gdx.graphics.g2d.GlyphLayout();

    /**
     * The main menu over the dimmed, paused world: title, one row per choice (name, one line on
     * what it is), the selected row lit with an accent bar, keys along the bottom.
     */
    private void drawMenu() {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        menu.layout(w, h);
        float k = menu.scale, pad = 24f * k;
        hudMatrix.setToOrtho2D(0, 0, w, h);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(hudMatrix);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(MENU_DIM);
        shapes.rect(0, 0, w, h);
        shapes.setColor(MENU_PANEL);
        shapes.rect(menu.panelX, menu.panelY, menu.panelW, menu.panelH);
        float y0 = menu.rowY(menu.selected);
        shapes.setColor(MENU_ROW);
        shapes.rect(menu.panelX, y0, menu.panelW, menu.rowH);
        shapes.setColor(MENU_ACCENT);
        shapes.rect(menu.panelX, y0, 5f * k, menu.rowH);
        int si = menu.items.indexOf(MainMenu.Item.SENSITIVITY, true);
        if (si >= 0) {   // the slider: a track, filled up to the knob, a tick at 100%
            float cy = menu.rowY(si) + menu.rowH / 2f, th = 4f * k, knob = menu.stepX(menu.sensStep);
            boolean lit = si == menu.selected;
            shapes.setColor(MENU_MUTED.r * 0.45f, MENU_MUTED.g * 0.45f, MENU_MUTED.b * 0.45f, 1f);
            shapes.rect(menu.trackX0, cy - th / 2f, menu.trackX1 - menu.trackX0, th);
            shapes.setColor(lit ? MENU_ACCENT : MENU_MUTED);
            shapes.rect(menu.trackX0, cy - th / 2f, knob - menu.trackX0, th);
            shapes.setColor(MENU_MUTED);
            shapes.rect(menu.stepX(0) - k, cy - 9f * k, 2f * k, 18f * k);
            shapes.setColor(lit ? MENU_ACCENT : MENU_TEXT);
            shapes.circle(knob, cy, 8f * k, 20);
        }
        shapes.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);

        batch.setProjectionMatrix(hudMatrix);
        batch.begin();
        float left = menu.panelX + pad, top = menu.panelY + menu.panelH;
        font.getData().setScale(2.2f * k);
        font.setColor(MENU_TEXT);
        font.draw(batch, "Sky Surf", left, top - pad);
        font.getData().setScale(1f * k);
        font.setColor(MENU_MUTED);
        font.draw(batch, inGame ? "Paused" : "Pick a mode", left, top - pad - 44f * k);
        for (int i = 0; i < menu.items.size; i++) {
            MainMenu.Item item = menu.items.get(i);
            GameMode m = MainMenu.modeOf(item);
            float ry = menu.rowY(i) + menu.rowH;
            boolean sens = item == MainMenu.Item.SENSITIVITY;
            String name = m != null ? m.label : item == MainMenu.Item.RESUME ? "Resume" : sens ? "Mouse sensitivity" : "Quit";
            String blurb = m != null ? m.blurb : item == MainMenu.Item.RESUME ? "Back to the " + mode.label.toLowerCase()
                    : sens ? "Lower it if the board turns too far" : "Close the game";
            font.getData().setScale(1.45f * k);
            font.setColor(i == menu.selected ? MENU_ACCENT : MENU_TEXT);
            font.draw(batch, name, left, ry - 12f * k);
            font.getData().setScale(0.95f * k);
            font.setColor(MENU_MUTED);
            font.draw(batch, blurb, left, ry - 38f * k);
            if (sens) {
                font.getData().setScale(1.1f * k);
                font.setColor(i == menu.selected ? MENU_ACCENT : MENU_TEXT);
                font.draw(batch, MainMenu.label(menu.sensStep), menu.trackX1 + 16f * k, menu.rowY(i) + menu.rowH / 2f + 8f * k);
            }
            String tag = m != null ? (m == menu.playing ? "flying now   " : "") + (m.ordinal() + 1) : "";
            if (!tag.isEmpty()) {
                glyphs.setText(font, tag);
                font.draw(batch, tag, menu.panelX + menu.panelW - pad - glyphs.width, ry - 14f * k);
            }
        }
        font.getData().setScale(0.95f * k);
        font.setColor(MENU_MUTED);
        String keys = menu.current() == MainMenu.Item.SENSITIVITY ? "Left/Right or drag the bar to set    Up/Down to move"
                : "Up/Down or 1-4 to choose    Enter or click to fly";
        font.draw(batch, keys + (inGame ? "    Esc to resume" : ""), left, menu.panelY + menu.footerH / 2f + 7f * k);
        font.getData().setScale(1f);
        font.setColor(Color.BLACK);
        batch.end();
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
        font.draw(batch, "W thrust   mouse roll/pitch (+ a little turn)   A/D push tail   "
                + (dogfight != null ? "left mouse fire   R restart wave" : "R reset/restart race")
                + "   F5 reload tunables.json   Esc menu"
                + (Gdx.input.isCursorCatched() || shotPath != null ? "" : "   (click to grab mouse)"), 10, h - 30);
        if (statusTime > 0) {
            statusTime -= delta;
            font.draw(batch, status, 10, h - 50);
        }
        if (dogfight != null) drawDogfightText(h);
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
