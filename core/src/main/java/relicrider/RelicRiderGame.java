package relicrider;

import static relicrider.Palette.GATE_NEXT;
import static relicrider.Palette.HEAL;
import static relicrider.Palette.MENU_ACCENT;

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
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.EllipseShapeBuilder;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ScreenUtils;
import java.util.zip.Deflater;

/**
 * The game: the fixed-step flight, what is being flown (Free flight's endless run, the campaign's levels, the file's
 * modes) and the switches between them, the menu's input, and the frame. The pure rules live in their own classes
 * (FlightModel, Dogfight, Race, Endless, LevelRun, MainMenu); what is drawn lives in the views, which read this
 * class's state: SceneryView (ground, pillars), RingView (rings, gates), DogfightView, LevelView, SurferRig (the
 * rider, the IK test), HudView and MenuView over the shared Overlay.
 */
public final class RelicRiderGame extends ApplicationAdapter {
    static final float STEP = 1f / 60f;
    /** Ring boost view effects: how long they last (s) and the FOV kick's peak (degrees, x MainMenu.SHAKE). */
    static final float BOOST_FX = 0.6f, BOOST_FOV = 6f;
    private float boostFx;
    private final Color boostColor = new Color();
    private static final Color SKY = new Color(0.62f, 0.75f, 0.90f, 1f);
    /** The visual type (colours and light), picked in the menu; -Plook=<name> in captures. View only. */
    Theme theme = Theme.named(System.getProperty("relicrider.look", "day"));
    /** The player's own pick (menu, Preferences `look`): Free flight's look. A level flies in its own (Level.look). */
    private Theme chosenLook = theme;
    private float fogBase = 1550f;

    Tunables tunables = new Tunables();
    private final TunablesFile tunablesFile = new TunablesFile();
    /** Desktop: libGDX's per-frame deltas (they add up every event). The web launcher passes its own. */
    final MouseMotion mouse;
    /** Log the mouse readout and zero it (R, F8). */
    private void reportMouse() {
        mouse.report(String.format("mouse readout x=%.0f y=%.0f mode=%s, applied x=%.0f",
                mouseTravel, mouseTravelY, mouse.mode(), mouseApplied));
        mouseTravel = mouseTravelY = mouseApplied = 0;
    }

    /** Mouse distance received since R, in the backend's raw units: compare desktop and web. */
    float mouseTravel, mouseTravelY, mouseApplied;

    public RelicRiderGame() {
        this(new MouseMotion() {
            @Override public float takeX() { return Gdx.input.getDeltaX(); }
            @Override public float takeY() { return Gdx.input.getDeltaY(); }
        });
    }

    public RelicRiderGame(MouseMotion mouse) { this.mouse = mouse; }
    final FlightModel board = new FlightModel();
    final BoardInput input = new BoardInput();
    SkyWorld world;
    ScriptedInput script;
    String shotPath;
    private Bench bench;   // -Pbench=<s> / ?bench=<s>: frame time, draw calls and triangles over a scripted flight
    private int shotStep;

    private float accumulator;
    int stepCount, resets;
    private float pendingMouseX, pendingMouseY;
    private final Vector3 prevPos = new Vector3();
    final Vector3 drawPos = new Vector3();
    private float prevEdge, drawEdge;   // the carve's lean, interpolated like the pose
    private final Quaternion prevRot = new Quaternion();
    final Quaternion drawRot = new Quaternion();

    ModelBatch modelBatch;
    private SkyDome sky;
    // The look (view only): clouds, particles, halos, motion lines, shake, the crash hold.
    private Billboards billboards;
    private Clouds clouds;
    final Particles particles = new Particles();
    private Trails trails;
    final Feel feel = new Feel();
    private Texture vignette, white;
    private float riderLean, lastRoll;
    /** The surfer on the board (or, without her file, the code-built rider stays) and the IK test. */
    final SurferRig rig = new SurferRig();
    /** A crash in free flight or a race: the world holds this long on the wreck before the reset. */
    private static final float CRASH_HOLD = 0.75f;
    private float crashHold, fadeIn;
    private String crashWhy;
    Environment env;
    ChaseCamera chase;
    private final Array<Model> models = new Array<>();   // board and shadow
    private float builtRadius = -1f, builtRelief = -1f;
    private String builtRace = "";

    // Race mode (race-brief.md)
    RaceTrack track;
    Race race;
    /** Free flight's endless run (race-brief.md, "Endless run"); its fight is also {@link #dogfight}. Null otherwise. */
    Endless endless;
    /** The endless run's best score as last saved to the player's Preferences. */
    private float endlessSaved;
    /** Local up at the drawn board this frame (the shadow and the rider's pose read it after the views run: theirs alone). */
    private final Vector3 lu = new Vector3();
    private final Vector3 hf = new Vector3(), sx = new Vector3(), sz = new Vector3(), sp = new Vector3(), gn = new Vector3(), tmpV = new Vector3();
    // Dogfight mode (dogfight-brief.md)
    Dogfight dogfight;
    private Model boardModel;
    private boolean fireArmed;          // the click that grabs the mouse doesn't fire
    /** Seconds of view time (the rings' turn, pulses, the shader's clock). */
    float viewTime;

    // Main menu: boots into it over the paused world; Esc opens it in flight.
    final MainMenu menu = new MainMenu();
    boolean menuOpen, inGame;
    private boolean wasCaught, draggingSlider;
    private com.badlogic.gdx.Preferences prefs;   // per-player settings (mouse sensitivity); null in captures and scripted runs
    private int menuFrames;
    // The boot menu's background: the board cruises level in the upper air (DemoFlight) until a mode or level starts.
    private final DemoFlight demo = new DemoFlight(board);
    private int demoSteps;
    private GameMode mode, fileMode;   // what is being flown; what tunables.json last said
    // Campaign (levels-brief.md): the level being flown (null in the menu's modes), its rings and relic.
    Level level;
    LevelRun levelRun;
    float levelPar = -1f;
    final float[] levelBest = new float[Level.ALL.length];

    private ModelInstance boardInst, shadow;
    /** The hand-made pillars (art-brief.md): kits from art/pillars, merged per cell; null with -Pkit=false. */
    private KitSet kitSet;
    // The views (see the class comment).
    final HudView hud = new HudView(this);
    Overlay overlay;
    private MenuView menuView;
    SceneryView scenery;
    RingView rings;
    private DogfightView dogfightView;
    LevelView levelView;
    WindAudio wind;
    private MusicPlayer music;
    /** How a track's file gets readable: the web launcher replaces this with a background fetch. */
    public Soundtrack.Fetch musicFetch = Soundtrack.ON_DISK;

    @Override public void create() {
        shotPath = System.getProperty("relicrider.shot");
        shotStep = Math.round(Float.parseFloat(System.getProperty("relicrider.shotAt", "3")) / STEP);
        String s = System.getProperty("relicrider.script");
        if (s != null && !s.isEmpty()) script = new ScriptedInput(s);
        if (!"false".equals(System.getProperty("relicrider.kit"))) kitSet = KitSet.load(Gdx.files.internal("models"));
        String b = System.getProperty("relicrider.bench");
        if (b != null) bench = new Bench(Float.parseFloat(b));

        reloadTunables();
        if (hud.status.equals("tunables reloaded")) hud.statusTime = 0f;   // that confirms F5; at boot it would sit on the menu or a level's intro card (errors still show)
        java.util.Arrays.fill(levelBest, -1f);
        String lv = System.getProperty("relicrider.level");   // capture runs: -Plevel=<1-9>
        if (lv != null) {
            level = Level.ALL[MathUtils.clamp(Integer.parseInt(lv.trim()) - 1, 0, Level.ALL.length - 1)];
            mode = level.mode();
            retune();
        }
        spawnBoard();
        snapshot();

        env = new Environment();
        env.set(new ColorAttribute(ColorAttribute.AmbientLight, 0.55f, 0.58f, 0.65f, 1f));
        env.set(new ColorAttribute(ColorAttribute.Fog, SKY));
        env.add(new DirectionalLight().set(0.75f, 0.75f, 0.7f, -0.4f, -1f, -0.3f));
        chase = new ChaseCamera(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        String viewDistance = System.getProperty("relicrider.viewDistance");   // captures: -PviewDistance=<x>
        if (viewDistance != null) chase.zoom = ChaseCamera.zoomed(Float.parseFloat(viewDistance), 0f);
        billboards = new Billboards(chase.cam);
        trails = new Trails();
        white = Textures.softDot();   // any texture: the veil and flashes draw a solid colour from its middle
        overlay = new Overlay(chase, theme);
        menuView = new MenuView(this);
        scenery = new SceneryView(kitSet);
        rings = new RingView(this);
        buildModels();
        if (level != null) levelView.introTime = 7f;
        buildWorld();
        if (race != null) spawnAtStart();
        if (endless != null) startEndless();

        // Captures and scripted runs boot straight into flight; -Pmenu=true captures the menu.
        String menuShot = System.getProperty("relicrider.menu", "false");   // -Pmenu=true, or -Pmenu=levels for the campaign page
        menuOpen = menuShot.equals("true") || menuShot.equals("levels") || (menuShot.startsWith("ik") && !menuShot.startsWith("ikfly"))
                || (shotPath == null && script == null);
        inGame = !menuOpen;
        if (menuOpen) menu.open(false, mode, levelIndex(), canQuit());
        // The player's own settings, kept by libGDX (a file in ~/.prefs on desktop, localStorage on
        // the web). Captures and scripted runs leave them out, so they stay reproducible.
        if (shotPath == null && script == null) {
            prefs = PlayerPrefs.open(Gdx.app);
            menu.setStep(prefs.getInteger("mouseSensitivityStep", 0));
            chase.zoom = ChaseCamera.zoomed(prefs.getFloat("viewDistance", 1f), 0f);
            for (MainMenu.Item v : VOLUMES) menu.setStep(v, prefs.getInteger(prefKey(v), Mix.STEPS));
            theme = Theme.named(prefs.getString("look", theme.label));
            menu.unlocked = MathUtils.clamp(prefs.getInteger("levelsUnlocked", 1), 1, Level.ALL.length);
            endlessSaved = prefs.getFloat("endlessBest", 0f);
            if (endless != null) endless.best = Math.max(endless.best, endlessSaved);
            for (int i = 0; i < Level.ALL.length; i++) {
                menu.done[i] = prefs.getBoolean("levelDone" + i, false);
                levelBest[i] = prefs.getFloat("levelBest" + i, -1f);
            }
        } else menu.unlocked = Level.ALL.length;   // captures and scripted runs: every level open
        if (menuOpen && menuShot.startsWith("ik") && rig.loaded()) {   // -Pmenu=ik, ik<n> for clip n (Surfer.CLIPS), ik<n>@<s> from s seconds in
            menu.openIkTest(Surfer.CLIPS.length);
            String[] a = menuShot.substring(2).split("@");
            if (!a[0].isEmpty()) menu.selected = 1 + Integer.parseInt(a[0]);
            if (a.length > 1) rig.ikShotTime = Float.parseFloat(a[1]);
            if (a.length > 2) rig.ikOrbit = Float.parseFloat(a[2]);   // ik<n>@<s>@<deg>: the view swung round the rider
        }
        if (menuShot.startsWith("ikfly") && rig.loaded()) {   // -Pmenu=ikfly[@yaw[@rise[@zoom]]]: in flight, the IK test's close view
            rig.ikFly = true;
            String[] a = menuShot.split("@");
            if (a.length > 1) rig.ikFlyYaw = Float.parseFloat(a[1]);
            if (a.length > 2) rig.ikFlyRise = Float.parseFloat(a[2]);
            if (a.length > 3) rig.ikFlyDist = Float.parseFloat(a[3]);
        }
        if (menuOpen && menuShot.equals("levels")) {   // the page as a player three levels in sees it
            menu.unlocked = 4;
            for (int i = 0; i < 3; i++) { menu.done[i] = true; levelBest[i] = 21.4f + i * 17.3f; }
            menu.openLevels();
        }
        chosenLook = theme;
        menu.look = chosenLook.index();   // the Free flight row shows its own look, not a level's
        if (level != null && System.getProperty("relicrider.look") == null) theme = level.look;   // -Plevel captures: the level's look unless -Plook says
        applyTheme(theme);
        if (demoing()) startDemo();   // after the look: the demo circles its sun

        music = new MusicPlayer(musicFetch);
        if (shotPath == null) {
            // The wind streams samples from a thread through an AudioDevice: neither exists in the browser.
            if (Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL) {
                try { wind = new WindAudio(); } catch (Throwable e) { Gdx.app.error("RelicRider", "no audio: " + e); }
            }
            music.on = true;
            // Scripted runs leave the mouse alone; browsers only allow pointer lock after a click.
            if (script == null && !menuOpen && Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL)
                Gdx.input.setCursorCatched(true);
        }
        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override public boolean touchDragged(int x, int y, int pointer) {
                if (menuOpen && draggingSlider) setSlider(menu.current(), menu.stepAt(menu.current(), x));
                return true;
            }
            @Override public boolean touchUp(int x, int y, int pointer, int button) {
                draggingSlider = false;
                return true;
            }
            @Override public boolean keyDown(int key) {
                if (menuOpen) return menuKey(key);
                if (key == Input.Keys.ESCAPE && rig.ikFly) { endIkFly(); return true; }
                if (key == Input.Keys.ESCAPE) toTitle();
                if ((key == Input.Keys.ENTER || key == Input.Keys.NUMPAD_ENTER) && levelRun != null && levelRun.complete) nextLevel();
                return true;
            }
            @Override public boolean scrolled(float amountX, float amountY) {
                if (menuOpen || amountY == 0f) return true;
                if (rig.ikFly) { rig.ikFlyDist = MathUtils.clamp(rig.ikFlyDist * (1f + 0.12f * amountY), 0.4f, 4f); return true; }
                chase.zoom = ChaseCamera.zoomed(chase.zoom, amountY);   // wheel toward you: further out
                if (prefs != null) { prefs.putFloat("viewDistance", chase.zoom); zoomUnsaved = ZOOM_SAVE; }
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
                        if (MainMenu.isSlider(menu.current())) {   // click or drag on the bar sets it
                            draggingSlider = menu.onTrack(x);
                            if (draggingSlider) setSlider(menu.current(), menu.stepAt(menu.current(), x));
                        } else if (menu.onLookValue(i, x)) setLook(1);   // Free flight's "<  Day  >": steps the look
                        else activate(menu.current());
                    }
                    return true;
                }
                if (shotPath == null && script == null && !mouse.grabsOnClick()) Gdx.input.setCursorCatched(true);
                return true;
            }
        });
        Gdx.app.log("RelicRider", "ready");
    }

    /** Fresh numbers from the file for the mode (and level) being flown: a level's own numbers last only while it is flown. */
    private void retune() {
        try {
            Tunables fresh = tunablesFile.read();
            if (fresh != null) { tunables = fresh; fileMode = GameMode.of(fresh); }   // a load like F5's
            else tunables = tunablesFile.lastGood();
        } catch (Exception e) {
            flash("tunables.json error: " + e.getMessage());
            Gdx.app.error("RelicRider", "tunables", e);
            tunables = tunablesFile.lastGood();   // not the last level's numbers, which were written into the old object
        }
        mode.apply(tunables);
        if (level != null) level.apply(tunables);
    }

    private void reloadTunables() {
        try {
            Tunables fresh = tunablesFile.read();
            if (fresh == null) return;
            tunables = fresh;
            // The menu's pick wins, unless the file's own race/dogfight keys changed since the last load.
            GameMode fromFile = GameMode.of(tunables);
            if (mode == null || fromFile != fileMode) { mode = fromFile; level = null; showLook(chosenLook); }
            fileMode = fromFile;
            mode.apply(tunables);
            if (level != null) level.apply(tunables);
            flash("tunables reloaded");
            if (builtRadius >= 0 && (tunables.planetRadius != builtRadius || tunables.terrainRelief != builtRelief
                    || !raceSignature().equals(builtRace))) {
                buildWorld();   // flat <-> globe, a new size or relief, race on/off or a new track
                spawnBoard();
                if (race != null) spawnAtStart();
                if (demoing()) startDemo();
                snapshot();
                chase.snap();
                flash((tunables.planetRadius > 0 ? "globe, radius " + (int) tunables.planetRadius + " m" : "flat world")
                        + (endless != null ? ", endless run" : dogfight != null ? ", dogfight" : race != null ? ", race" : ", free flight"));
            }
        } catch (Exception e) {
            flash("tunables.json error: " + e.getMessage());
            Gdx.app.error("RelicRider", "tunables", e);
        }
    }

    /** A message top centre (HudView.flash). */
    void flash(String msg) { hud.flash(msg); }

    /** The board, its rider, the best lap's ghost, the drop shadow, and the views that own their models. */
    private void buildModels() {
        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        IntAttribute noCull = IntAttribute.createCullFace(GL20.GL_NONE);

        // Board: a shaped surfboard (deck, accent nose, stripe and fin) and a crouched rider, in the theme's colours.
        boardModel = Meshes.board(mb, pn, new Material(ColorAttribute.createDiffuse(Color.WHITE)),
                new Material(ColorAttribute.createDiffuse(Color.WHITE)), new Material(ColorAttribute.createDiffuse(Color.WHITE)),
                new Material(ColorAttribute.createDiffuse(Color.WHITE)));
        paintBoard(boardModel.materials);
        models.add(boardModel);
        boardInst = new ModelInstance(boardModel);
        // The surfer's file, if there is one, replaces the code-built rider on the board (not the pursuers: they are hunters).
        rig.load(theme);
        if (rig.loaded()) hideOldRider(boardInst);
        menu.ikTest = rig.loaded() && "true".equals(System.getProperty("relicrider.ikTest"));   // dev only: -PikTest=true
        // Ghost of the best lap: the same board, translucent cyan.
        ModelInstance ghost = new ModelInstance(boardModel);
        if (rig.loaded()) hideOldRider(ghost);
        for (Material m : ghost.materials) {
            m.set(ColorAttribute.createDiffuse(0.3f, 0.9f, 1f, 1f));
            m.set(new BlendingAttribute(0.35f));
        }
        rings.ghost = ghost;
        dogfightView = new DogfightView(this, kitSet != null);
        levelView = new LevelView(this, kitSet != null);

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

    /** The world for the current tunables (planetRadius, relief, mode, level): its rules, then its ground, pillars and rings. */
    private void buildWorld() {
        builtRadius = tunables.planetRadius;
        builtRelief = tunables.terrainRelief;
        Planet planet = new Planet().set(builtRadius, builtRelief);
        world = new SkyWorld(7L, planet);
        builtRace = raceSignature();
        levelRun = level != null ? new LevelRun(level, world) : null;   // first: clears pillars round its rings and core
        endless = tunables.race && !tunables.dogfight && level == null ? new Endless(world, 11L, tunables) : null;   // places around the pillars, clears none
        if (endless != null) endless.best = endlessSaved;
        dogfight = endless != null ? endless.fight : tunables.dogfight ? new Dogfight(world, tunables, level) : null;   // clears pillars round its balloons
        track = tunables.race && dogfight == null ? new RaceTrack(planet, level != null ? level.trackSeed : 11L, tunables) : null;
        race = track != null ? new Race(track) : null;
        levelPar = level != null ? LevelRun.par(level, track) : -1f;
        if (track != null)   // keep the gates clear
            for (RaceTrack.Gate g : track.gates) world.clearAround(g.centre, g.radius + 20f);

        scenery.build(world, planet);
        dogfightView.clearPools();
        particles.clear();
        clouds = new Clouds(23L, planet, theme.cloudDensity);
        buildRings();

        // The globe's horizon hides the far side, so the view can reach much further than the
        // flat world's fogged 1.6 km.
        chase.cam.far = planet.isGlobe() ? 30000f : 1600f;
        fogBase = planet.isGlobe() ? 3800f : 1550f;   // scenery is culled at 4 km on the globe
        WorldShader.setFogEnd(fogBase * theme.fogScale);
        scenery.tint(theme);
        WorldShader.planetCentre.set(planet.centre);
        WorldShader.planetRadius = planet.radius;
        Gdx.app.log("RelicRider", (planet.isGlobe() ? "globe r=" + (int) builtRadius : "flat") + ": "
                + world.pillars.size + " pillars, " + world.rings.size + " rings");
    }

    /** Rings, gates and a level's rings in the look's shape. */
    private void buildRings() {
        rings.build();
        levelView.buildRings(rings.shape);
    }

    private static void hideOldRider(ModelInstance inst) {
        for (com.badlogic.gdx.graphics.g3d.model.NodePart np : inst.getNode(Meshes.RIDER).parts) np.enabled = false;
    }

    /** Fly (Free flight unless a flight is already on) with the IK test's close view. */
    private void startIkFly() {
        if (!inGame) startMode(MainMenu.modeOf(MainMenu.Item.RACE));
        rig.ikFly = true;
        closeMenu();
        flash("Close view: arrows turn, wheel zooms");
    }

    /** Back from the close view to the IK test page (the flight paused behind it), its row selected. */
    private void endIkFly() {
        rig.ikFly = false;
        chase.snap();
        openMenu();
        menu.openIkTest(Surfer.CLIPS.length);
        menu.selected = menu.items.indexOf(MainMenu.Item.IK_FLY, true);
    }

    /** Board materials 0 deck, 1 accent (nose, stripe, fin, helmet), 2 suit, 3 skin, in the theme's colours. */
    private void paintBoard(Array<Material> ms) {
        float[][] cs = {theme.deck, theme.accent, theme.suit, theme.skin};
        for (int i = 0; i < 4; i++) ((ColorAttribute) ms.get(i).get(ColorAttribute.Diffuse)).color.set(cs[i][0], cs[i][1], cs[i][2], 1f);
    }

    /** A level's rings surge the board like every other ring (FlightModel.boostThrough: once per pass). */
    private void levelRingBoosts() {
        LevelRun lr = levelRun;
        for (int k = 0; k < lr.heals.size; k++)
            if (LevelRun.passes(lr.heals.get(k).centre, lr.heals.get(k).radius, prevPos, board.pos)) ringBoost(1_000_000 + k, HEAL.r, HEAL.g, HEAL.b);
        for (int k = 0; k < lr.relays.size; k++)
            if (LevelRun.passes(lr.relays.get(k).centre, lr.relays.get(k).radius, prevPos, board.pos))
                ringBoost(1_100_000 + k, MENU_ACCENT.r, MENU_ACCENT.g, MENU_ACCENT.b);
        if (lr.home != null && LevelRun.passes(lr.home.centre, lr.home.radius, prevPos, board.pos)) ringBoost(1_200_000, HEAL.r, HEAL.g, HEAL.b);
    }

    /**
     * Switch the visual type: recompile the world and sky shaders with its numbers, recolour the
     * board, scenery, trails, dust, vignette and HUD. View only; the flight carries on.
     */
    private void applyTheme(Theme t) {
        theme = t;
        overlay.theme = t;
        if (modelBatch != null) modelBatch.dispose();
        modelBatch = new ModelBatch(new WorldShader.Provider(t), new DistanceSorter());   // the default sorter's int maths breaks in the browser
        if (sky != null) sky.dispose();
        sky = new SkyDome(t);
        if (vignette != null) vignette.dispose();
        vignette = Textures.vignette(t);
        trails.trailColor = t.trail;
        trails.streakColor = t.streak;
        trails.additive = t.trailAdditive;
        particles.dust = t.dust;
        WorldShader.setFogEnd(fogBase * t.fogScale);
        Palette.apply(t);
        if (boardModel != null) {
            paintBoard(boardModel.materials);
            paintBoard(boardInst.materials);
        }
        rig.paint(t);
        if (clouds != null && clouds.density != t.cloudDensity) clouds = new Clouds(23L, board.planet, t.cloudDensity);
        scenery.tint(t);
        if (world != null) buildRings();   // the look's ring shape
    }

    /**
     * The free-flight / dogfight spawn. Capture runs can turn it with -PspawnHeading=<deg> (+ = right
     * of the spawn run), e.g. to fly straight at a turret cluster.
     */
    private void spawnBoard() {
        board.reset(tunables);
        if (endless != null) { spawnEndless(); return; }
        if (spawnAtSunHeight()) return;
        String at = System.getProperty("relicrider.spawnAt");   // capture runs: -PspawnAt=<metres>,<bearing deg>
        if (at != null) {
            String[] da = at.split(",");
            float d = Float.parseFloat(da[0]), az = (da.length > 1 ? Float.parseFloat(da[1]) : 0f) * MathUtils.degRad;
            Vector3 p = board.planet.pointAtPolar(d, az, tunables.spawnAltitude, new Vector3());
            Vector3 ahead = board.planet.pointAtPolar(d + 50f, az, tunables.spawnAltitude, new Vector3()).sub(p).nor();
            board.resetTo(tunables, p, ahead, tunables.spawnSpeed);
        }
        String heading = System.getProperty("relicrider.spawnHeading");
        if (heading == null) return;
        Quaternion q = new Quaternion(board.localUp, -Float.parseFloat(heading));   // negative about up = nose right
        board.rot.mulLeft(q);
        board.rot.nor();
        board.vel.mul(q);
        board.updateAxes();
    }

    /**
     * Captures of day and night on the globe (-PspawnSun=<deg>): start where the look's fixed sun
     * stands that high (negative: below the horizon, night), facing toward it, at the spawn
     * altitude and speed. False when unset or on the flat world (always day there).
     */
    private boolean spawnAtSunHeight() {
        String want = System.getProperty("relicrider.spawnSun");
        if (want == null || !board.planet.isGlobe()) return false;
        Vector3 s = theme.sunAtPole;
        float e0 = (float) Math.atan2(s.y, Math.sqrt(s.x * s.x + s.z * s.z));
        float az = (float) Math.atan2(s.x, -s.z);   // the sun's compass bearing from the pole (0 = -Z, toward +X)
        float arc = e0 - Float.parseFloat(want) * MathUtils.degRad;   // the sun sinks 1 rad per R metres flown away from it
        Vector3 p = board.planet.pointAtPolar(Math.abs(arc) * board.planet.radius, arc >= 0f ? az + MathUtils.PI : az,
                tunables.spawnAltitude, new Vector3());
        Vector3 up = board.planet.upAt(p, new Vector3());
        Vector3 toward = new Vector3(s).mulAdd(up, -s.dot(up));
        if (toward.len2() < 1e-6f) toward.set(1f, 0f, 0f).mulAdd(up, -up.x);
        board.resetTo(tunables, p, toward.nor(), tunables.spawnSpeed);
        return true;
    }

    /** The boot menu is up: the demo flies behind it (nothing has been flown yet). */
    boolean demoing() { return menuOpen && !inGame; }

    /** The world waits behind the menu (a flight paused with Esc). */
    boolean paused() { return menuOpen && inGame; }

    /** In a flight with the menu closed but the pointer not yet grabbed (web: only a click on the page grabs it). */
    private boolean waitingForGrab() {
        return inGame && !menuOpen && mouse.grabsOnClick() && shotPath == null && script == null && !Gdx.input.isCursorCatched();
    }

    /** Desktop: the window lost focus (alt-tab) or was minimised: pause into the menu. */
    @Override public void pause() {
        if (inGame && !menuOpen) openMenu();
    }

    /** Put the board on the demo's path, high over the spawn, and the camera behind it. */
    private void startDemo() {
        demo.reset(tunables, theme.sunAtPole);
        clearEffects();
        snapshot();
        chase.snap();
    }

    /** One step of the demo flight. */
    private void stepDemo() {
        snapshot();
        demo.step(tunables, STEP);
        demoSteps++;
    }

    /**
     * The boot menu's framing (view offsets after the follow, like the shake: the follow never sees
     * them): the view swings up over the rider and looks down past it, so the planet's curved edge
     * crosses the screen below it (DemoFlight.viewPitch), then turns so the rider sits in the middle of the space right of the panel.
     */
    private void frameDemo(Vector3 at) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        if (w <= 0 || h <= 0) return;
        float pitch = DemoFlight.viewPitch(board.planet, at), orbit = Math.min(pitch, DemoFlight.ORBIT);
        Vector3 side = tmpV.set(chase.cam.direction).crs(chase.cam.up).nor();
        chase.cam.position.sub(at).rotate(side, -orbit).add(at);   // up over the rider
        chase.cam.direction.rotate(side, -pitch).nor();            // and looking down past it
        chase.cam.up.rotate(side, -pitch).nor();
        menu.layout(w, h);
        float x = (menu.panelX + menu.panelW + w) / 2f;                    // pixels from the left
        float ndc = MathUtils.clamp(2f * x / w - 1f, 0f, 0.8f);
        float halfV = chase.cam.fieldOfView * 0.5f * MathUtils.degRad;
        float tanHalfH = (float) Math.tan(halfV) * w / (float) h;
        float yaw = MathUtils.atan2(ndc * tanHalfH, 1f) * MathUtils.radDeg;  // + turns the view left: the board moves right
        chase.cam.direction.rotate(chase.cam.up, yaw).nor();
        chase.cam.update();
    }

    private boolean canQuit() { return Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL; }

    /** Menu keys arrive as events, so a tap shorter than a frame still counts. */
    private boolean menuKey(int key) {
        switch (key) {
            case Input.Keys.UP: case Input.Keys.W: menu.move(-1); break;
            case Input.Keys.DOWN: case Input.Keys.S: menu.move(1); break;
            case Input.Keys.ENTER: case Input.Keys.NUMPAD_ENTER: case Input.Keys.SPACE: activate(menu.current()); break;
            case Input.Keys.ESCAPE:
                if (menu.levelsPage || menu.ikPage) backToMain();
                else if (inGame) closeMenu();
                break;
            case Input.Keys.LEFT: case Input.Keys.A: case Input.Keys.RIGHT: case Input.Keys.D:
                if (MainMenu.isSlider(menu.current()))
                    setSlider(menu.current(), menu.step(menu.current()) + (key == Input.Keys.LEFT || key == Input.Keys.A ? -1 : 1));
                else if (menu.current() == MainMenu.Item.ORBIT) menu.orbit = !menu.orbit;
                else if (MainMenu.carriesLook(menu.current())) setLook(key == Input.Keys.LEFT || key == Input.Keys.A ? -1 : 1);
                break;
            case Input.Keys.NUM_1: case Input.Keys.NUM_2: case Input.Keys.NUM_3: case Input.Keys.NUM_4: case Input.Keys.NUM_5:
            case Input.Keys.NUM_6: case Input.Keys.NUM_7: case Input.Keys.NUM_8: case Input.Keys.NUM_9: {
                int i = menu.indexOfLevel(key - Input.Keys.NUM_1 + 1);   // the campaign page only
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
        else if (item == MainMenu.Item.CAMPAIGN) menu.openLevels();
        else if (item == MainMenu.Item.IK_TEST) menu.openIkTest(Surfer.CLIPS.length);
        else if (item == MainMenu.Item.CLIP && rig.canReplay()) rig.replay(menu);   // Enter plays the pick again, faded in from where it is
        else if (item == MainMenu.Item.BACK) backToMain();
        else if (item == MainMenu.Item.LEVEL) {
            int i = menu.levelAt(menu.selected);
            if (menu.isUnlocked(i)) startLevel(i);   // a locked row says what opens it
        }
        else if (item == MainMenu.Item.ORBIT) menu.orbit = !menu.orbit;
        else if (item == MainMenu.Item.IK_FLY) startIkFly();
        else if (!MainMenu.isSlider(item)) startMode(MainMenu.modeOf(item));
    }

    /** Switch to a look unless it is already on screen (a switch recompiles the world's shaders). */
    private void showLook(Theme t) {
        if (t != theme && sky != null) applyTheme(t);
    }

    /**
     * Step Free flight's look and save it. Shown at once behind the menu (the title's demo, a paused Free flight,
     * whose music then follows it); a paused level keeps its own look and the pick waits for the next Free flight.
     */
    private void setLook(int d) {
        if (!menu.cycleLook(d)) return;
        chosenLook = Theme.ALL[menu.look];
        if (level == null) applyTheme(chosenLook);
        if (demoing()) startDemo();   // the demo circles the new look's sun
        if (prefs == null) return;
        prefs.putString("look", theme.label);
        prefs.flush();
    }

    private static final MainMenu.Item[] VOLUMES = {MainMenu.Item.VOLUME, MainMenu.Item.MUSIC, MainMenu.Item.EFFECTS};

    /** The Preferences key of a slider row. */
    private static String prefKey(MainMenu.Item item) {
        switch (item) {
            case VOLUME: return "volumeMaster";
            case MUSIC: return "volumeMusic";
            case EFFECTS: return "volumeEffects";
            default: return "mouseSensitivityStep";
        }
    }

    /**
     * Set a slider row and save it straight away (a browser tab can close without warning). Volume
     * and Effects play a whoosh at the new level, since the wind is quiet while the menu is open.
     */
    private void setSlider(MainMenu.Item item, int step) {
        if (!menu.setStep(item, step)) return;
        if (wind != null && (item == MainMenu.Item.VOLUME || item == MainMenu.Item.EFFECTS)) {
            wind.synth.volume = menu.mix.effectsGain();
            wind.whoosh(0.6f);
        }
        if (prefs == null) return;
        prefs.putInteger(prefKey(item), menu.step(item));
        prefs.flush();
    }

    /** The campaign page back to the main page, with the Campaign row selected. */
    private void backToMain() {
        boolean fromIk = menu.ikPage;
        menu.open(inGame, mode, levelIndex(), canQuit());
        int row = fromIk ? menu.items.indexOf(MainMenu.Item.IK_TEST, true) : -1;   // the row is hidden unless -PikTest
        menu.selected = row >= 0 ? row : menu.items.indexOf(MainMenu.Item.CAMPAIGN, true);
    }

    private int levelIndex() { return level != null ? level.number - 1 : -1; }

    /**
     * Esc in flight (designer, 2026-12-09: "escape takes you to a main menu instead of just pausing"): the flight
     * or level ends and the boot menu returns, the demo flying behind it over a fresh run of the file's mode (no
     * turrets, rounds or pursuers left from the flight). Losing focus still only pauses (openMenu).
     */
    private void toTitle() {
        if (script != null || (shotPath != null && System.getProperty("relicrider.menu") == null)) return;
        rig.ikFly = false;
        level = null;
        mode = fileMode;
        showLook(chosenLook);
        retune();
        beginRun();
        inGame = false;
        menuOpen = true;
        menu.open(false, mode, -1, canQuit());
        Gdx.input.setCursorCatched(false);
        startDemo();
    }

    /** Pause and show the menu, with the mouse freed. */
    private void openMenu() {
        if (script != null || (shotPath != null && System.getProperty("relicrider.menu") == null)) return;
        menuOpen = true;
        menu.open(inGame, mode, levelIndex(), canQuit());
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
        rig.ikFly = false;
        mode = m;
        level = null;
        showLook(chosenLook);
        retune();
        beginRun();
        flash(m.label);
    }

    /** Fly level i of the campaign (index into Level.ALL) from its start. */
    private void startLevel(int i) {
        rig.ikFly = false;
        level = Level.ALL[i];
        mode = level.mode();
        showLook(level.look);
        retune();
        beginRun();
        levelView.introTime = 7f;
    }

    /** After a level is complete: the next one, or back to the campaign's page after the last. */
    private void nextLevel() {
        if (level.number < Level.ALL.length) startLevel(level.number);
        else { openMenu(); menu.openLevels(); }
    }

    /** Build what the mode or level needs (if it changed), put everything back and fly. */
    private void beginRun() {
        if (!raceSignature().equals(builtRace) || tunables.planetRadius != builtRadius || tunables.terrainRelief != builtRelief)
            buildWorld();   // also a new planet size or relief from the file: collision must match what is drawn
        crashHold = fadeIn = dogfightView.hurtFlash = 0f;   // a crash's hold mustn't carry into the new run and reset it

        saveEndlessBest();
        if (endless != null) startEndless();
        else if (dogfight != null) { dogfight.restart(tunables); spawnBoard(); }
        else if (race != null) { race.restart(); spawnAtStart(); }
        else spawnBoard();
        if (levelRun != null) levelRun.restart();
        clearEffects();
        snapshot();
        chase.snap();
        closeMenu();
        hud.hintTime = 9f;
        levelView.introTime = 0f;
    }

    /** A level was just completed: open the next, keep the best time (saved per player). */
    void saveLevel() {
        int i = level.number - 1;
        menu.done[i] = true;
        menu.unlocked = Math.max(menu.unlocked, Math.min(Level.ALL.length, i + 2));
        if (levelBest[i] < 0f || levelRun.result < levelBest[i]) levelBest[i] = levelRun.result;
        if (prefs == null) return;
        prefs.putInteger("levelsUnlocked", menu.unlocked);
        prefs.putBoolean("levelDone" + i, true);
        prefs.putFloat("levelBest" + i, levelBest[i]);
        prefs.flush();
    }

    private void snapshot() { prevPos.set(board.pos); prevRot.set(board.rot); prevEdge = board.edge; }

    /** The board broke up: debris and a jolt, the world holds on the wreck, then the reset. */
    private void startCrash(String why, boolean ground) {
        crashWhy = why;
        crashHold = CRASH_HOLD;
        // Puffs are flat sprites: lifted clear of the ground, or their lower half is cut off by it.
        board.planet.upAt(board.pos, lu);
        float lift = Math.max(0f, 4f - board.planet.altitude(board.pos));
        particles.crash(tmpV.set(board.pos).mulAdd(lu, lift), board.vel, ground);
        if (ground) particles.dust(tmpV.set(board.pos).mulAdd(lu, 4f), 6f);
        feel.add(0.85f);
        if (wind != null) wind.boom(0.8f);
    }

    /**
     * The rider leans toward the turn (A/D and the roll rate), and the rails leave vapour trails (thick while a turn bleeds speed);
     * view only, from the drawn pose.
     */
    private void animateRider(float delta, boolean shown) {
        float roll = board.rollDeg, rate = roll - lastRoll;
        if (rate > 180f) rate -= 360f; else if (rate < -180f) rate += 360f;
        rate /= Math.max(delta, 1e-3f);
        lastRoll = roll;
        float target = MathUtils.clamp(input.tail * 14f + rate * 0.05f, -20f, 20f);
        riderLean += (target - riderLean) * (1f - (float) Math.exp(-8f * delta));
        com.badlogic.gdx.graphics.g3d.model.Node rider = boardInst.getNode(Meshes.RIDER);
        rider.rotation.set(Vector3.Z, riderLean);
        boardInst.calculateTransforms();
        float edgeShare = tunables.edgeMax > 0f ? drawEdge / (tunables.edgeMax * MathUtils.degRad) : 0f;
        if (shown) trails.record(drawPos, drawRot, board.speed, board.turnShed, edgeShare,
                Trails.turning(board.rollDeg, edgeShare, input.tail), delta);
        else trails.clear();
    }

    /** Over the 3D view: edge darkening, the white veil inside a cloud, the crash flash and fade. */
    private void drawScreenFx(float delta) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        SpriteBatch batch = overlay.batch;
        batch.setProjectionMatrix(overlay.screen());
        batch.begin();
        batch.setColor(Color.WHITE);
        batch.draw(vignette, 0, 0, w, h);
        float veil = billboards.inCloud * 0.75f;
        float flash = crashHold > 0f ? 0.6f * MathUtils.clamp((crashHold - (CRASH_HOLD - 0.12f)) / 0.12f, 0f, 1f)
                + 0.85f * MathUtils.clamp(1f - crashHold / 0.25f, 0f, 1f) : 0f;   // a white pop, then white into the reset
        if (fadeIn > 0f) {
            flash = Math.max(flash, fadeIn / 0.45f * 0.85f);
            fadeIn = Math.max(0f, fadeIn - delta);
        }
        if (veil > 0.003f) {   // inside a cloud: the theme's cloud veil
            batch.setColor(theme.veil[0], theme.veil[1], theme.veil[2], veil);
            batch.draw(white, 0, 0, w, h, 0.5f, 0.5f, 0.5f, 0.5f);
        }
        if (flash > 0.003f) {
            batch.setColor(theme.flash[0], theme.flash[1], theme.flash[2], flash);
            batch.draw(white, 0, 0, w, h, 0.5f, 0.5f, 0.5f, 0.5f);
        }
        batch.setColor(Color.WHITE);
        batch.end();
    }

    /**
     * Flew through a ring or gate: the board's boost (FlightModel.boostThrough, which refuses the
     * same ring twice in a pass) and, if it took, the view's answer: a FOV kick, a halo round the
     * board, a whoosh and a rush of carve streaks. No shake: in a race it fires every ~1.5 s.
     */
    private void ringBoost(int id, float r, float g, float b) {
        if (!board.boostThrough(id, tunables)) return;
        boostFx = 1f;
        boostColor.set(r, g, b, 1f);
        trails.burst();
        if (wind != null) wind.whoosh(0.8f);
    }

    /** The FOV kick's shape over its life p 0..1: up in the first 15%, then eased back to 0. */
    static float boostKick(float p) {
        if (p <= 0f || p >= 1f) return 0f;
        if (p < 0.15f) return p / 0.15f;
        float q = 1f - (p - 0.15f) / 0.85f;
        return q * q;
    }

    private void clearEffects() {
        particles.clear();
        if (trails != null) trails.clear();
        boostFx = 0f;
    }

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
        boolean restart = why.equals("reset");   // R; anything else is a crash
        crashHold = 0f;   // R during a crash's hold resets once, not again when the hold runs out
        if (levelRun != null && restart) { levelRun.restart(); levelView.introTime = 0f; }
        else if (levelRun != null) levelRun.onDeath();
        if (endless != null) {
            saveEndlessBest();
            startEndless();
            clearEffects();
            why = "run restarted";
        } else if (dogfight != null) {
            dogfight.restart(tunables);
            spawnBoard();
            clearEffects();
            why = level != null ? "level restarted" : "wave restarted";
        } else if (race == null) { spawnBoard(); if (level != null && restart) why = "level restarted"; }
        else if (restart) { race.restart(); spawnAtStart(); why = level != null ? "level restarted" : "race restarted"; }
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
                + "/" + t.raceMaxHeight + "/" + t.raceGateRadius + "/" + t.endlessLegMin + "/" + t.endlessLegMax + "/" + t.endlessTurn
                + "/" + (level != null ? level.number : 0);
    }

    /** 300 m before the start/finish gate, lined up with it, at spawn speed. */
    private void spawnAtStart() {
        RaceTrack.Gate g = track.gates.first();
        board.resetTo(tunables, new Vector3(g.centre).mulAdd(g.forward, -300f), g.forward, tunables.spawnSpeed);
    }

    /**
     * The endless run: 300 m before its first gate, or after going down just past the last gate
     * flown by (through it or not), facing the next.
     */
    private void spawnEndless() {
        RaceTrack.Gate g = endless.behind();
        if (g == null) {
            g = endless.gate(0);
            board.resetTo(tunables, new Vector3(g.centre).mulAdd(g.forward, -300f), g.forward, tunables.spawnSpeed);
        } else {   // facing the next gate: a sharp turn after the last one no longer starts with a miss
            Vector3 toNext = new Vector3(endless.gate(endless.next).centre).sub(g.centre).nor();
            board.resetTo(tunables, new Vector3(g.centre).mulAdd(toNext, 20f), toNext, tunables.raceRespawnSpeed);
        }
    }

    /** One step of the endless run: the fight, the gates (a pass boosts and bursts its ring like a race gate's), the combo. */
    private void endlessStep() {
        int gate = endless.next;
        int r = endless.step(prevPos, board, input.fire, tunables, STEP);
        if (r == Endless.NONE) return;
        if (r == Endless.MISS) flash("Missed a gate");
        int flown = r == Endless.PASS ? gate : endless.next - 1;   // a skipped gate's miss may come with the next one flown
        if (r == Endless.PASS || endless.next - gate > 1) {
            ringBoost(-1 - flown, GATE_NEXT.r, GATE_NEXT.g, GATE_NEXT.b);
            rings.gatePassed = flown % Endless.SLOTS;
        }
    }

    /** The endless run from its first gate, the board lined up before it. */
    private void startEndless() {
        endless.restart(tunables);
        String skip = System.getProperty("relicrider.endlessGate");   // captures: -PendlessGate=<n> starts n gates into the run
        if (skip != null) for (int i = Integer.parseInt(skip); i > 0; i--) endless.pass(tunables);
        spawnBoard();
    }

    /** The endless run's best into the player's Preferences, if it beat what is there. */
    private void saveEndlessBest() {
        if (endless == null || prefs == null || endless.best <= endlessSaved) return;
        endlessSaved = endless.best;
        prefs.putFloat("endlessBest", endlessSaved);
        prefs.flush();
    }

    /** Just past the last gate passed (the clock keeps running), or back to the start. */
    private void respawnAtLastGate() {
        if (race.lastPassed < 0) { spawnAtStart(); return; }
        RaceTrack.Gate g = track.gates.get(race.lastPassed);
        board.resetTo(tunables, new Vector3(g.centre).mulAdd(g.forward, 20f), g.forward, tunables.raceRespawnSpeed);
    }

    /** Seconds until the view distance is written (a scroll's notches end in one write, not one each); 0 = saved. */
    private float zoomUnsaved;
    private static final float ZOOM_SAVE = 0.5f;

    @Override public void render() {
        if (bench != null && bench.frame()) {
            Gdx.app.log("RelicRider", bench.summary());
            bench = null;
            if (Gdx.app.getType() == com.badlogic.gdx.Application.ApplicationType.Desktop) Gdx.app.exit();
        }
        float delta = Gdx.graphics.getDeltaTime();
        if (zoomUnsaved > 0f && (zoomUnsaved -= delta) <= 0f) { zoomUnsaved = 0f; prefs.flush(); }
        if (menuOpen) {   // no polled keys, mouse motion dropped; a paused flight waits (the boot menu's demo flies on)
            mouse.takeX();
            mouse.takeY();
            if (paused()) accumulator = 0;
        } else gatherInput();
        // The browser drops pointer lock on Esc (the key never reaches the page) or a tab switch: Esc ends the
        // flight like the desktop's Esc, a lost focus only pauses.
        boolean caught = Gdx.input.isCursorCatched();
        if (!menuOpen && inGame && wasCaught && !caught) { if (mouse.lockLostToEsc()) toTitle(); else openMenu(); }
        wasCaught = caught;

        accumulator += Math.min(delta, 0.25f);
        while (demoing() && accumulator >= STEP && (shotPath == null || demoSteps < shotStep)) {
            stepDemo();
            accumulator -= STEP;
        }
        if (crashHold > 0f && !menuOpen) {   // the world holds on the wreck, then resets
            accumulator = 0f;
            crashHold -= delta;
            if (crashHold <= 0f) {
                crashHold = 0f;
                resetBoard(crashWhy);
                fadeIn = 0.45f;
            }
        }
        mouse.allowGrab(!menuOpen || menu.startsFlight(menu.itemAt(Gdx.input.getX(), Gdx.graphics.getHeight() - Gdx.input.getY()), Gdx.input.getX()));
        if (waitingForGrab()) accumulator = 0f;   // web: the flight waits for the click that grabs the pointer
        while (!menuOpen && crashHold <= 0f && accumulator >= STEP && (shotPath == null || stepCount < shotStep)) {
            step();
            accumulator -= STEP;
        }
        float alpha = shotPath != null ? 1f : accumulator / STEP;
        drawPos.set(prevPos).lerp(board.pos, alpha);
        drawRot.set(prevRot).slerp(board.rot, alpha);
        drawEdge = prevEdge + (board.edge - prevEdge) * alpha;
        draw(delta, alpha);

        if (bench != null) bench.endFrame();
        // A shot due within a second of a crash is taken 0.3 s into the crash hold, to show the wreck.
        boolean wreck = crashHold > 0f && crashHold <= CRASH_HOLD - 0.3f && stepCount >= shotStep - 60;
        if (shotPath != null && (stepCount >= shotStep || wreck || (demoing() ? demoSteps >= shotStep : menuOpen && ++menuFrames > 5))) {
            saveFrame(Gdx.files.absolute(shotPath));
            Gdx.app.log("RelicRider", "shot saved " + shotPath);
            Gdx.app.exit();
        }
    }

    /** One fixed step of the flight: the input, the board, and what the mode makes of where it went. */
    private void step() {
        snapshot();
        if (script != null) script.fill(stepCount * STEP, input); else fillLiveInput();
        stepCount++;
        if (dogfight != null && dogfight.dead) {   // shot down: the wreck waits out the pause
            if (endless != null) endless.step(prevPos, board, false, tunables, STEP);
            else dogfight.step(board, false, tunables, STEP);
            if (dogfight.takeRespawn()) {
                if (levelRun != null) levelRun.onDeath();
                spawnBoard();
                snapshot();
                chase.snap();
                clearEffects();
            }
            return;
        }
        board.step(input, tunables, STEP);
        boolean crash = board.crashed, pillar = !crash && world.hitsPillarAlong(prevPos, board.pos, 0.6f);
        if (dogfight != null) {
            if (crash || pillar) { dogfight.die(board.pos, Dogfight.DOWN_CRASH); saveEndlessBest(); }
            else if (endless != null) endlessStep();
            else dogfight.step(board, input.fire, tunables, STEP);
        } else if (crash || pillar) startCrash(crash ? "Crashed" : "Hit a pillar", crash);
        else if (race != null) {
            int gate = race.next;
            String msg = race.update(prevPos, board.pos, board.rot, stepCount * STEP);
            if (race.next != gate) {
                ringBoost(-1 - gate, GATE_NEXT.r, GATE_NEXT.g, GATE_NEXT.b);
                rings.gatePassed = gate;
            }
            if (msg != null) flash(msg);
        }
        if (track == null && levelRun == null && endless == null && !crash && !pillar && (dogfight == null || !dogfight.dead)) {   // scenery rings
            int ring = world.ringAlong(prevPos, board.pos);
            if (ring >= 0) {
                ringBoost(ring, theme.ringSpark[0], theme.ringSpark[1], theme.ringSpark[2]);
                rings.ringPassed = ring;
            }
        }
        if (levelRun != null && !crash && !pillar && (dogfight == null || !dogfight.dead)) {
            levelRingBoosts();
            levelView.events(levelRun.update(prevPos, board.pos, dogfight, race, tunables, STEP));
        }
        if (levelRun != null && dogfight != null && dogfight.core != null && stepCount == 30 && shotPath != null
                && "home".equals(System.getProperty("relicrider.levelStage"))) {   // captures: the heist with the core down, hunters cleared
            dogfight.core.alive = false;
        }
        if (levelRun != null && dogfight != null && levelRun.coreDown && stepCount == 32 && shotPath != null
                && "home".equals(System.getProperty("relicrider.levelStage"))) dogfight.clearNow();
        if (levelRun != null && stepCount == 60 && shotPath != null && Boolean.getBoolean("relicrider.levelDone")) {
            levelRun.finishNow(dogfight);   // captures: -PlevelDone=true shows the result card
            levelView.events(LevelRun.EV_COMPLETE);
        }
    }

    /** The frame from the drawn pose: camera, sound, the 3D world, halos and trails, then the HUD or the menu. */
    private void draw(float delta, float alpha) {
        Planet planet = board.planet;
        planet.upAt(drawPos, lu);
        boostFx = Math.max(0f, boostFx - delta / BOOST_FX);
        chase.fovKick = boostKick(1f - boostFx) * BOOST_FOV * MainMenu.SHAKE;
        chase.update(drawPos, drawRot, drawEdge, board.vel, board.speed, lu, planet, tunables, delta);
        if (wind != null) {
            wind.setSpeed(paused() || crashHold > 0f || (dogfight != null && dogfight.dead) ? 0f : board.speed);
            wind.synth.windGain = Mix.fromDb(tunables.windDb);
            wind.synth.volume = menu.mix.effectsGain();
        }
        music.update(delta, demoing() ? Soundtrack.MENU : Soundtrack.forLook(theme), paused(),
                menu.mix.musicGain() * Mix.fromDb(tunables.musicDb));
        viewTime += delta;
        if (dogfight != null) dogfightView.events();
        shakeCamera(delta);
        if (demoing() && !menu.ikPage) frameDemo(drawPos);
        if (!paused()) particles.update(delta, planet);

        boardInst.transform.set(drawPos, drawRot);
        if (menuOpen && menu.ikPage) {
            if (menu.orbit) rig.ikOrbit = (rig.ikOrbit + 30f * delta) % 360f;
            rig.framePage(chase.cam, boardInst.transform, drawRot, menu);
        } else if (rig.ikFly && !menuOpen) {
            rig.steerClose(delta);
            rig.frameClose(chase.cam, boardInst.transform, drawRot);
        }
        boolean boardShown = crashHold <= 0f && (dogfight == null || !dogfight.dead);
        if (!paused()) animateRider(delta, boardShown);
        rig.update(delta, menu, menuOpen && menu.ikPage, paused(), board, input, drawRot, lu, tunables);
        rig.place(boardInst.transform);
        placeShadow(planet);
        scenery.cull(drawPos, planet);
        if (!paused()) rings.passes(delta);
        rings.drawRings(delta, planet.isGlobe() ? 4000f : Float.MAX_VALUE);

        planet.upAt(chase.cam.position, WorldShader.viewUp);
        WorldShader.sunDir.set(theme.sunAtPole);   // fixed in the world: the far side of the globe is night
        float viewDay = Look.daylight(WorldShader.sunDir, WorldShader.viewUp);
        float[] hn = theme.nightHorizon, hd = theme.horizon;
        ScreenUtils.clear(hn[0] + (hd[0] - hn[0]) * viewDay, hn[1] + (hd[1] - hn[1]) * viewDay, hn[2] + (hd[2] - hn[2]) * viewDay, 1f, true);
        WorldShader.time = viewTime % 60f;   // wrapped: every pulse period divides 60 s
        if (theme.circuitBase + theme.circuitNear > 0f) scenery.nearestPylons(world, drawPos);
        sky.render(chase.cam);
        modelBatch.begin(chase.cam);
        scenery.render(modelBatch, env, chase.cam);
        if (boardShown) modelBatch.render(boardInst, env);
        if (boardShown) rig.render(modelBatch, env);
        if (dogfight != null) dogfightView.render(alpha);
        if (levelRun != null) levelView.render();
        if (race != null) rings.drawRace(delta);
        if (endless != null) rings.drawEndless(delta);
        if (boardShown) modelBatch.render(shadow);
        modelBatch.end();

        billboards.begin();
        billboards.clouds(clouds, fogBase, fogBase * theme.fogScale, theme, viewDay);
        billboards.particles(particles);
        if (dogfight != null) dogfightView.glows(billboards);
        if (boostFx > 0f && boardShown) {   // a halo bursting out round the board (the ring itself is already behind the camera)
            float p = 1f - boostFx;
            billboards.glow(drawPos, 4f + 14f * p, boostColor.r, boostColor.g, boostColor.b, 0.6f * boostFx * boostFx);
        }
        rings.glows(billboards);
        if (levelRun != null) levelView.glows(billboards);
        billboards.end();
        trails.render(chase.cam, board.vel, boardShown ? board.speed : 0f);
        drawScreenFx(delta);
        if (menuOpen) menuView.draw();
        else if (hud.shown) {
            if (race != null || endless != null) rings.drawGateMarker();
            if (levelRun != null) levelView.drawMarkers();
            if (dogfight != null) dogfightView.drawOverlay(delta);
            hud.draw(delta);
        }
    }

    /**
     * Shadow on the ground straight below, along local up, facing the board's heading. On a hillside it lies along
     * the slope (the ground's normal), lifted 0.15 m off it; it fades out by 150 m up.
     */
    private void placeShadow(Planet planet) {
        float alt = planet.altitude(drawPos);
        sp.set(drawPos).mulAdd(lu, -alt);
        planet.groundNormal(sp, gn);
        sp.mulAdd(gn, 0.15f);
        hf.set(0, 0, -1).mul(drawRot);
        hf.mulAdd(gn, -hf.dot(gn));
        if (hf.len2() < 1e-6f) hf.set(1, 0, 0).mul(drawRot).crs(gn);
        sz.set(hf).nor().scl(-1f);
        sx.set(gn).crs(sz);
        Basis.set(shadow.transform, sx, gn, sz, sp);
        ((BlendingAttribute) shadow.materials.get(0).get(BlendingAttribute.Type)).opacity =
                0.45f * MathUtils.clamp(1f - alt / 150f, 0f, 1f);
    }

    /**
     * Hits and crashes rock the view (Feel: trauma squared, smooth noise at a fixed rate, so the
     * shake speed doesn't follow the frame rate). Rotation only: the camera is rebuilt from the
     * board each frame, so nothing is left behind. The designer's hitShake times MainMenu.SHAKE
     * (half strength).
     */
    private void shakeCamera(float delta) {
        feel.motion = tunables.hitShake * MainMenu.SHAKE;
        feel.update(delta);
        float yaw = feel.yawDeg(), pitch = feel.pitchDeg();
        if (yaw == 0f && pitch == 0f) return;
        tmpV.set(chase.cam.direction).crs(chase.cam.up).nor();   // camera right
        chase.cam.direction.rotate(chase.cam.up, yaw).rotate(tmpV, pitch).nor();
        chase.cam.up.rotate(tmpV, pitch).nor();
        chase.cam.update();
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
        if (zoomUnsaved > 0f) prefs.flush();
        if (wind != null) wind.dispose();
        music.dispose();
        modelBatch.dispose();
        sky.dispose();
        billboards.dispose();
        trails.dispose();
        vignette.dispose();
        white.dispose();
        for (Model m : models) m.dispose();
        scenery.dispose();
        rig.dispose();
        rings.dispose();
        dogfightView.dispose();
        levelView.dispose();
        overlay.dispose();
    }
}
