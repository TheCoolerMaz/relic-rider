package relicrider;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.audio.Music;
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
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.BoxShapeBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.SphereShapeBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.EllipseShapeBuilder;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.reflect.ClassReflection;
import com.badlogic.gdx.utils.reflect.Field;
import com.badlogic.gdx.utils.reflect.ReflectionException;
import java.util.zip.Deflater;

/** The game: flight, the campaign and Free flight, and the view (world shader, sky, clouds, particles, HUD). */
public final class RelicRiderGame extends ApplicationAdapter {
    private static final float STEP = 1f / 60f;
    /** Ring boost view effects: how long they last (s) and the FOV kick's peak (degrees, x MainMenu.SHAKE). */
    static final float BOOST_FX = 0.6f, BOOST_FOV = 6f;
    private float boostFx;
    private final Color boostColor = new Color();
    private static final float TILE = 20f;   // metres per checker texture repeat
    private static final Color SKY = new Color(0.62f, 0.75f, 0.90f, 1f);
    /** The visual type (colours and light), picked in the menu; -Plook=<name> in captures. View only. */
    private Theme theme = Theme.named(System.getProperty("relicrider.look", "day"));
    /** The player's own pick (menu, Preferences `look`): Free flight's look. A level flies in its own (Level.look). */
    private Theme chosenLook = theme;
    private float fogBase = 1550f;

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

    public RelicRiderGame() {
        this(new MouseMotion() {
            @Override public float takeX() { return Gdx.input.getDeltaX(); }
            @Override public float takeY() { return Gdx.input.getDeltaY(); }
        });
    }

    public RelicRiderGame(MouseMotion mouse) { this.mouse = mouse; }
    private final FlightModel board = new FlightModel();
    private final BoardInput input = new BoardInput();
    private SkyWorld world;
    private ScriptedInput script;
    private String shotPath;
    private Bench bench;   // -Pbench=<s> / ?bench=<s>: frame time, draw calls and triangles over a scripted flight
    private int shotStep;

    private float accumulator;
    private int stepCount, resets;
    private float pendingMouseX, pendingMouseY;
    private final Vector3 prevPos = new Vector3(), drawPos = new Vector3();
    private float prevEdge, drawEdge;   // the carve's lean, interpolated like the pose
    private final Quaternion prevRot = new Quaternion(), drawRot = new Quaternion();
    private String status = "";
    private float statusTime;

    private ModelBatch modelBatch;
    private SkyDome sky;
    // The look (view only): clouds, particles, halos, motion lines, shake, the crash hold.
    private Billboards billboards;
    private Clouds clouds;
    private final Particles particles = new Particles();
    private Trails trails;
    private final Feel feel = new Feel();
    private Texture vignette, white;
    private float riderLean, lastRoll, lastHeading;
    /**
     * The surfer (assets/models/surfer.skin, art/surfer/export_surfer.py), drawn on the board in place of
     * Meshes' code-built rider when its file loads; null otherwise (the old rider stays).
     */
    private Surfer surfer;
    private SurferView surferView;
    /** Clock of the surfer's clips; the pitch it leans into (-1..1, + nose up); the nose's last elevation. */
    private float surferTime, riderPitch, surferLean;
    /**
     * The IK test: the row playing (a clip, or Surfer.CLIPS.length for all of them in turn), the clip on screen
     * and its clock, the clip it fades from (-1: none) and where that one stopped, the fade's clock, the idle
     * layer's clock, the step of the run through all clips, and the 360 view's angle.
     */
    private int ikClip = -1, ikPlay = Surfer.STANCE, ikFrom = -1, ikStep;
    private float ikTime, ikShotTime, ikFromTime, ikFade, ikIdle, ikOrbit;
    /**
     * The IK test's close view in flight (designer, 2026-12-09: fly with mouse and keys, change the angle): the
     * camera held on the rider in the board's frame, turned round her by the arrow keys (yaw, rise in degrees),
     * the wheel scaling its distance. Esc goes back to the IK test page.
     */
    private boolean ikFly;
    private float ikFlyYaw, ikFlyRise = 12f, ikFlyDist = 1f;
    /** Cross-fade between clips (s); a flip on its own row waits this long in the stance before it goes again. */
    private static final float IK_FADE = 0.35f, IK_FLIP_GAP = 0.6f;
    /** The run through all clips: clip, seconds held (the flip: its length). */
    private static final int[] IK_SEQ = {Surfer.STANCE, Surfer.RIGHT, Surfer.STANCE, Surfer.LEFT, Surfer.STANCE, Surfer.UP,
            Surfer.DOWN, Surfer.STANCE, Surfer.FLIP, Surfer.STANCE};
    private static final float[] IK_HOLD = {2f, 1.6f, 1.2f, 1.6f, 1.2f, 1.6f, 1.6f, 1.2f, -1f, 1.5f};
    private final Vector3 lastVel = new Vector3(), boardAccel = new Vector3(), noseV = new Vector3();
    private final Quaternion invRot = new Quaternion();
    /** A crash in free flight or a race: the world holds this long on the wreck before the reset. */
    private static final float CRASH_HOLD = 0.75f;
    private float crashHold, fadeIn;
    private String crashWhy;
    private Environment env;
    private ChaseCamera chase;
    private final Array<Model> models = new Array<>();        // board and shadow
    private final Array<Model> worldModels = new Array<>();   // ground and scenery, rebuilt with the planet
    private final Array<ModelInstance> scenery = new Array<>(), visible = new Array<>();
    private final Array<Vector3> sceneryCentres = new Array<>();
    private final com.badlogic.gdx.utils.FloatArray sceneryReach = new com.badlogic.gdx.utils.FloatArray();
    private float builtRadius = -1f, builtRelief = -1f;
    // Rings and gates in the look's shape (RingShape), rebuilt when the look changes.
    private final Array<Model> ringModels = new Array<>();
    private final Array<ModelInstance> ringInsts = new Array<>();
    private final Array<Vector3> ringCentres = new Array<>();
    /** Seconds since each ring / gate was flown through (large: long ago), for its flash and pop. */
    private float[] ringAge = new float[0], gateAge = new float[0];
    /** 0..1 per ring: lit while the board is lined up to fly through it within LOCK_AHEAD s. */
    private float[] ringLock = new float[0];
    private static final float LOCK_AHEAD = 0.4f, LOCK_RATE = 10f;
    private RingShape ringShape;
    /** Scenery ring bar width (the opening is inscribed in the boost's 9 m circle in every shape), and the gates' bar. */
    private static final float RING_BAR = SkyWorld.RING_OUTER - SkyWorld.RING_INNER, GATE_BAR = 1.5f;
    /** A ring's flash and pop after a pass: how long, how much bigger at the peak. */
    private static final float RING_FLASH = 0.6f, RING_POP = 0.18f;
    private final Vector3 ahead = new Vector3(), rax = new Vector3(), ray = new Vector3(), raz = new Vector3();
    private int gatePassed = -1, ringPassed = -1;   // the gate / ring the sim just counted, for the view's burst
    private String builtRace = "";

    // Race mode (race-brief.md)
    private RaceTrack track;
    private Race race;
    /** Free flight's endless run (race-brief.md, "Endless run"); its fight is also {@link #dogfight}. Null otherwise. */
    private Endless endless;
    /** The endless run's best score as last saved to the player's Preferences. */
    private float endlessSaved;
    private final Array<ModelInstance> gateInsts = new Array<>();
    private ModelInstance ghostInst;
    private ShapeRenderer shapes;
    private final Vector3 ghostPos = new Vector3(), marker = new Vector3();
    private final Quaternion ghostRot = new Quaternion();
    private static final Color GATE_NEXT = new Color(0.2f, 0.95f, 0.3f, 1f), GATE_START = new Color(1f, 0.85f, 0.1f, 1f),
            GATE_AHEAD = new Color(0.95f, 0.95f, 0.95f, 1f), GATE_DONE = new Color(0.45f, 0.45f, 0.5f, 1f);
    private final Vector3 lu = new Vector3(), hf = new Vector3(), sx = new Vector3(), sz = new Vector3(), sp = new Vector3(), gn = new Vector3();
    // Dogfight mode (dogfight-brief.md)
    private Dogfight dogfight;
    private Model sphereModel, tracerModel, turretModel, barrelModel, balloonModel;
    /** Turrets (with their barrels) and balloons drawn this frame, pooled by kind: the endless run adds and drops targets as it goes. */
    private final Array<ModelInstance> targetInsts = new Array<>(), barrelInsts = new Array<>(), balloonInsts = new Array<>();
    private final Array<ModelInstance> fxDraw = new Array<>(), fxPool = new Array<>();
    private boolean fireArmed;          // the click that grabs the mouse doesn't fire
    private float viewTime, hurtFlash, hurtAge = 99f;
    private final Vector3 hurtFrom = new Vector3(), pip = new Vector3(), tmpV = new Vector3();
    private final Color hurtIn = new Color();
    private static final Color HURT_OUT = new Color(0.8f, 0f, 0f, 0f);
    private static final Color TURRET = new Color(0.55f, 0.14f, 0.1f, 1f), TURRET_DEAD = new Color(0.08f, 0.08f, 0.08f, 1f),
            HUNTER = new Color(0.16f, 0.16f, 0.18f, 1f), HUNTER_GLOW = new Color(0.95f, 0.12f, 0.15f, 1f),
            BALLOON = new Color(1f, 0.2f, 0.13f, 1f), WARN = new Color(1f, 0.45f, 0.05f, 1f),
            SHIELD_GLOW = new Color(0.05f, 0.22f, 0.13f, 1f),   // the shield's own emerald light, so it reads at night
            TRACER = new Color(1f, 0.7f, 0.05f, 1f), SHELL = new Color(1f, 0.3f, 0.15f, 1f),
            FIRE = new Color(1f, 0.6f, 0.15f, 1f), MARK = new Color(0.9f, 0.15f, 0.1f, 1f),
            ENEMY_TRACER = new Color(1f, 0.2f, 0.35f, 1f), ENEMY_MARK = new Color(1f, 0.25f, 0.6f, 1f);
    // Pursuers: the player's board, dark, with a red rider. Drawn between their last two steps.
    private Model boardModel, hunterModel;
    private final Array<ModelInstance> enemyInsts = new Array<>();
    private final Quaternion enemyRot = new Quaternion();

    // Main menu: boots into it over the paused world; Esc opens it in flight.
    private final MainMenu menu = new MainMenu();
    private boolean menuOpen, inGame, wasCaught, draggingSlider;
    private com.badlogic.gdx.Preferences prefs;   // per-player settings (mouse sensitivity); null in captures and scripted runs
    private int menuFrames;
    // The boot menu's background: the board cruises level in the upper air (DemoFlight) until a mode or level starts.
    private final DemoFlight demo = new DemoFlight(board);
    private int demoSteps;
    private GameMode mode, fileMode;   // what is being flown; what tunables.json last said
    // Campaign (levels-brief.md): the level being flown (null in the menu's modes), its rings and relic.
    private Level level;
    private LevelRun levelRun;
    private float levelPar = -1f, introTime;
    private final float[] levelBest = new float[Level.ALL.length];
    private Model objRingModel;
    private ModelInstance coreInst, shieldInst, homeInst, beamInst;
    private final ModelInstance[] gyro = new ModelInstance[2], homeGyro = new ModelInstance[2];
    private float homeMarkX, homeMarkY;   // where the beacon's marker was drawn this frame (its label follows it)
    private boolean homeMarked, homeBeside;
    private final Vector3 homeRight = new Vector3();
    private final Array<ModelInstance> levelRingInsts = new Array<>();
    private final Matrix4 tmpM = new Matrix4();
    private static final Color HEAL = new Color(0.3f, 1f, 0.45f, 1f), SPENT = new Color(0.22f, 0.24f, 0.27f, 1f);
    private static final Color MENU_DIM = new Color(0.03f, 0.05f, 0.08f, 0.55f), MENU_PANEL = new Color(0.09f, 0.11f, 0.15f, 0.94f),
            MENU_ROW = new Color(0.17f, 0.21f, 0.28f, 1f), MENU_ACCENT = new Color(1f, 0.72f, 0.2f, 1f),
            MENU_TEXT = new Color(0.95f, 0.96f, 0.98f, 1f), MENU_MUTED = new Color(0.66f, 0.71f, 0.79f, 1f);

    private ModelInstance ground, boardInst, shadow;
    /** The hand-made pillars (art-brief.md): kits from art/pillars, merged per cell; null with -Pkit=false. */
    private KitSet kitSet;
    /** Each scenery instance's index in world.pillars (its stone: Kit.stonePick). */
    private final com.badlogic.gdx.utils.IntArray sceneryPillar = new com.badlogic.gdx.utils.IntArray();
    private KitScenery kitScenery;
    private Texture checker;
    private SpriteBatch batch;
    private Fonts fonts;
    private final Matrix4 hudMatrix = new Matrix4();
    private WindAudio wind;
    /** The soundtrack (Soundtrack): which track, its fades; the stream itself is {@link #music}. */
    private final Soundtrack soundtrack = new Soundtrack();
    /** How a track's file gets readable: the web launcher replaces this with a background fetch. */
    public Soundtrack.Fetch musicFetch = Soundtrack.ON_DISK;
    private boolean musicOn;
    private Music music;
    private int musicStarts;
    private final boolean[] musicFetched = new boolean[Soundtrack.TRACKS.length];
    private final boolean[] musicFetching = new boolean[Soundtrack.TRACKS.length];

    @Override public void create() {
        shotPath = System.getProperty("relicrider.shot");
        shotStep = Math.round(Float.parseFloat(System.getProperty("relicrider.shotAt", "3")) / STEP);
        String s = System.getProperty("relicrider.script");
        if (s != null && !s.isEmpty()) script = new ScriptedInput(s);
        if (!"false".equals(System.getProperty("relicrider.kit"))) kitSet = KitSet.load(Gdx.files.internal("models"));
        String b = System.getProperty("relicrider.bench");
        if (b != null) bench = new Bench(Float.parseFloat(b));

        reloadTunables();
        if (status.equals("tunables reloaded")) statusTime = 0f;   // that confirms F5; at boot it would sit on the menu or a level's intro card (errors still show)
        java.util.Arrays.fill(levelBest, -1f);
        String lv = System.getProperty("relicrider.level");   // capture runs: -Plevel=<1-9>
        if (lv != null) {
            level = Level.ALL[MathUtils.clamp(Integer.parseInt(lv.trim()) - 1, 0, Level.ALL.length - 1)];
            mode = level.mode();
            retune();
            introTime = 7f;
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
        buildModels();
        buildWorld();
        if (race != null) spawnAtStart();
        if (endless != null) startEndless();
        shapes = new ShapeRenderer();

        batch = new SpriteBatch();
        fonts = new Fonts();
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
        if (menuOpen && menuShot.startsWith("ik") && surfer != null) {   // -Pmenu=ik, ik<n> for clip n (Surfer.CLIPS), ik<n>@<s> from s seconds in
            menu.openIkTest(Surfer.CLIPS.length);
            String[] a = menuShot.substring(2).split("@");
            if (!a[0].isEmpty()) menu.selected = 1 + Integer.parseInt(a[0]);
            if (a.length > 1) ikShotTime = Float.parseFloat(a[1]);
            if (a.length > 2) ikOrbit = Float.parseFloat(a[2]);   // ik<n>@<s>@<deg>: the view swung round the rider
        }
        if (menuShot.startsWith("ikfly") && surfer != null) {   // -Pmenu=ikfly[@yaw[@rise[@zoom]]]: in flight, the IK test's close view
            ikFly = true;
            String[] a = menuShot.split("@");
            if (a.length > 1) ikFlyYaw = Float.parseFloat(a[1]);
            if (a.length > 2) ikFlyRise = Float.parseFloat(a[2]);
            if (a.length > 3) ikFlyDist = Float.parseFloat(a[3]);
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

        if (shotPath == null) {
            // The wind streams samples from a thread through an AudioDevice: neither exists in the browser.
            if (Gdx.app.getType() != com.badlogic.gdx.Application.ApplicationType.WebGL) {
                try { wind = new WindAudio(); } catch (Throwable e) { Gdx.app.error("RelicRider", "no audio: " + e); }
            }
            musicOn = true;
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
                if (key == Input.Keys.ESCAPE && ikFly) { endIkFly(); return true; }
                if (key == Input.Keys.ESCAPE) toTitle();
                if ((key == Input.Keys.ENTER || key == Input.Keys.NUMPAD_ENTER) && levelRun != null && levelRun.complete) nextLevel();
                return true;
            }
            @Override public boolean scrolled(float amountX, float amountY) {
                if (menuOpen || amountY == 0f) return true;
                if (ikFly) { ikFlyDist = MathUtils.clamp(ikFlyDist * (1f + 0.12f * amountY), 0.4f, 4f); return true; }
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

    /** tunables.json with the capture runs' overrides, or null if there is no file. Throws on a bad file. */
    private Tunables readTunables() {
        FileHandle f = Gdx.files.internal("tunables.json");
        if (!f.exists()) return null;
        String text = f.readString("UTF-8");
        Tunables read = parseTunables(text);
        lastGoodTunables = text;
        return read;
    }

    /** The text of the last tunables.json that parsed: a level's numbers are never kept past a bad or missing file. */
    private String lastGoodTunables;

    /** Fresh, unmodified numbers: the last good file, or the code defaults. */
    private Tunables lastGoodTunables() {
        return lastGoodTunables != null ? parseTunables(lastGoodTunables) : new Tunables();
    }

    private static Tunables parseTunables(String text) {
        Json json = new Json();
        json.setIgnoreUnknownFields(true);
        Tunables tunables = json.fromJson(Tunables.class, text);
        {
            String planetOverride = System.getProperty("relicrider.planetRadius");   // capture runs: -Pplanet=<radius>
            if (planetOverride != null) tunables.planetRadius = Float.parseFloat(planetOverride);
            String altOverride = System.getProperty("relicrider.spawnAlt");   // capture runs: -PspawnAlt=<m>
            if (altOverride != null) tunables.spawnAltitude = Float.parseFloat(altOverride);
            String dogfightOverride = System.getProperty("relicrider.dogfight");   // capture runs: -Pdogfight=true
            if (dogfightOverride != null) tunables.dogfight = Boolean.parseBoolean(dogfightOverride);
            String raceOverride = System.getProperty("relicrider.race");   // capture runs: -Prace=true
            if (raceOverride != null) { tunables.race = Boolean.parseBoolean(raceOverride); if (tunables.race) tunables.dogfight = false; }
            String pursuitOverride = System.getProperty("relicrider.pursuit");   // capture runs: -Ppursuit=true
            if (pursuitOverride != null) { tunables.pursuit = Boolean.parseBoolean(pursuitOverride); tunables.dogfight |= tunables.pursuit; }
        }
        return tunables;
    }

    /** Fresh numbers from the file for the mode (and level) being flown: a level's own numbers last only while it is flown. */
    private void retune() {
        try {
            Tunables fresh = readTunables();
            if (fresh != null) { tunables = fresh; fileMode = GameMode.of(fresh); }   // a load like F5's
            else tunables = lastGoodTunables();
        } catch (Exception e) {
            flash("tunables.json error: " + e.getMessage());
            Gdx.app.error("RelicRider", "tunables", e);
            tunables = lastGoodTunables();   // not the last level's numbers, which were written into the old object
        }
        mode.apply(tunables);
        if (level != null) level.apply(tunables);
    }

    private void reloadTunables() {
        try {
            Tunables fresh = readTunables();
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

    private void flash(String msg) { status = msg; statusTime = 3f; Gdx.app.log("RelicRider", msg); }

    private void buildModels() {
        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        IntAttribute noCull = IntAttribute.createCullFace(GL20.GL_NONE);

        // Ground detail (the shader colours the land), re-centred under the board in whole tiles so it never ends.
        checker = Textures.groundDetail();
        // Board: a shaped surfboard (deck, accent nose, stripe and fin) and a crouched rider, in the theme's colours.
        boardModel = Meshes.board(mb, pn, new Material(ColorAttribute.createDiffuse(Color.WHITE)),
                new Material(ColorAttribute.createDiffuse(Color.WHITE)), new Material(ColorAttribute.createDiffuse(Color.WHITE)),
                new Material(ColorAttribute.createDiffuse(Color.WHITE)));
        paintBoard(boardModel.materials);
        models.add(boardModel);
        boardInst = new ModelInstance(boardModel);
        loadSurfer();
        // Pursuers: a dark faceted hunter with a red halo and eye, not a surfer.
        hunterModel = Meshes.hunter(mb, pn, new Material(ColorAttribute.createDiffuse(HUNTER), ColorAttribute.createEmissive(Color.BLACK)),
                new Material(ColorAttribute.createDiffuse(HUNTER_GLOW), ColorAttribute.createEmissive(HUNTER_GLOW)));
        models.add(hunterModel);
        // Ghost of the best lap: the same board, translucent cyan.
        ghostInst = new ModelInstance(boardModel);
        if (surfer != null) hideOldRider(ghostInst);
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
        // The art pass's props (art/props/build.py), each standing in for the shape above at its size;
        // without the kits (-Pkit=false) the plain shapes stay.
        turretModel = prop("turret", turretModel);
        barrelModel = prop("barrel", barrelModel);
        balloonModel = prop("balloon", sphereModel);

        // Level rings (healing, relays, the home beacon) and the relic's gyroscope: the scenery ring's torus.
        mb.begin();
        MeshPartBuilder orp = mb.part("objring", GL20.GL_TRIANGLES, pn,
                new Material(ColorAttribute.createDiffuse(Color.WHITE), ColorAttribute.createEmissive(Color.BLACK)));
        Meshes.torus(orp, (SkyWorld.RING_OUTER + SkyWorld.RING_INNER) / 2f, (SkyWorld.RING_OUTER - SkyWorld.RING_INNER) / 2f, 40, 10);
        objRingModel = mb.end();
        models.add(objRingModel);
        coreInst = new ModelInstance(prop("core", sphereModel));
        shieldInst = new ModelInstance(prop("shield", sphereModel));
        // A column of light over the core (and the heist's beacon): the landmark seen from kilometres out.
        Model beam = mb.createBox(1f, 1f, 1f, new Material(ColorAttribute.createDiffuse(Color.WHITE),
                ColorAttribute.createEmissive(Color.BLACK), new BlendingAttribute(0.4f)), pn);
        models.add(beam);
        beamInst = new ModelInstance(prop("beam", beam));
        Model gyroModel = prop("gyro", objRingModel);
        for (int i = 0; i < gyro.length; i++) gyro[i] = new ModelInstance(gyroModel);
        for (int i = 0; i < homeGyro.length; i++) homeGyro[i] = new ModelInstance(gyroModel);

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
        sceneryPillar.clear();
        sceneryCentres.clear();
        sceneryReach.clear();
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

        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        IntAttribute noCull = IntAttribute.createCullFace(GL20.GL_NONE);
        Material groundMat = new Material("ground", TextureAttribute.createDiffuse(checker), noCull);
        Model groundModel = planet.isGlobe() ? buildPlanetMesh(mb, planet, groundMat, pn | Usage.TextureCoordinates)
                : buildFlatGround(mb, groundMat, pn | Usage.TextureCoordinates);
        worldModels.add(groundModel);
        ground = new ModelInstance(groundModel);

        // Pillars: the kinds with a kit are stacked from hand-made pieces (KitScenery); the rest are
        // one unit box placed and scaled per instance (exactly the hitbox), banded and mossy-topped
        // by the world shader, each a slightly different stone.
        if (kitScenery != null) { kitScenery.dispose(); kitScenery = null; }
        if (kitSet != null) {
            long t0 = com.badlogic.gdx.utils.TimeUtils.millis();
            kitScenery = new KitScenery(kitSet, world.pillars, new Material("rock", ColorAttribute.createDiffuse(Color.WHITE)));
            Gdx.app.log("RelicRider", "kit pillars built in " + com.badlogic.gdx.utils.TimeUtils.timeSinceMillis(t0) + " ms");
        }
        Model box = mb.createBox(1, 1, 1, new Material("rock", ColorAttribute.createDiffuse(Color.WHITE)), pn);
        worldModels.add(box);
        for (int pj = 0; pj < world.pillars.size; pj++) {
            SkyWorld.Pillar p = world.pillars.get(pj);
            if (kitSet != null && kitSet.kitFor(p) != null) continue;
            ModelInstance inst = new ModelInstance(box);
            p.transform(inst.transform);
            scenery.add(inst);
            sceneryPillar.add(KitSet.stoneIndex(world.pillars, world.pillars.indexOf(p, true)));
            sceneryCentres.add(new Vector3(p.base));
            sceneryReach.add(4000f + 4f * p.height);   // a 450 m monolith shows from 5.8 km
        }

        targetInsts.clear();
        barrelInsts.clear();
        particles.clear();
        clouds = new Clouds(23L, planet, theme.cloudDensity);
        balloonInsts.clear();
        buildRings();

        // The globe's horizon hides the far side, so the view can reach much further than the
        // flat world's fogged 1.6 km.
        chase.cam.far = planet.isGlobe() ? 30000f : 1600f;
        fogBase = planet.isGlobe() ? 3800f : 1550f;   // scenery is culled at 4 km on the globe
        WorldShader.setFogEnd(fogBase * theme.fogScale);
        tintScenery();
        WorldShader.planetCentre.set(planet.centre);
        WorldShader.planetRadius = planet.radius;
        Gdx.app.log("RelicRider", (planet.isGlobe() ? "globe r=" + (int) builtRadius : "flat") + ": "
                + world.pillars.size + " pillars, " + world.rings.size + " rings");
    }

    /** The bases of the pillars nearest `at`, for the circuit traces' glow (unused slots far away). */
    private void nearestPylons(Vector3 at) {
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

    private final float[] pylonDist = new float[WorldShader.PYLONS];

    /** The surfer's baked skin texture (models/surfer_skin.png), or null. */
    private com.badlogic.gdx.graphics.Texture surferSkin, hairAtlas;
    /** Her hair (models/surfer.hair, art/surfer/export_hair.py): the pigtails on chains in the airflow. Null without the file. */
    private Hair hair;
    private HairView hairView;
    private final Vector3 hairGravity = new Vector3(), hairAir = new Vector3();

    /** The surfer's file, if there is one: it replaces the code-built rider on the board (not the pursuers: they are hunters). */
    private void loadSurfer() {
        com.badlogic.gdx.files.FileHandle f = Gdx.files.internal("models/surfer.skin");
        try {
            if (!f.exists()) throw new IllegalStateException("no " + f.path());
            surfer = new Surfer(f.readBytes());
            // her baked skin (art/surfer/bake_skin.py): drawn in its own colours; without it, the theme's
            com.badlogic.gdx.files.FileHandle t = Gdx.files.internal("models/surfer_skin.png");
            if (surfer.uv != null && t.exists()) {
                surferSkin = new com.badlogic.gdx.graphics.Texture(t, true);
                surferSkin.setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.MipMapLinearLinear,
                        com.badlogic.gdx.graphics.Texture.TextureFilter.Linear);
            }
            surferView = new SurferView(surfer, surferSkin);
            surferView.paint(theme.suit, theme.skin);
            hideOldRider(boardInst);
            loadHair();
        } catch (RuntimeException e) {
            Gdx.app.log("RelicRider", "surfer not loaded, the old rider stays: " + e.getMessage());
            surfer = null;
            surferView = null;
        }
        menu.ikTest = surfer != null && "true".equals(System.getProperty("relicrider.ikTest"));   // dev only: -PikTest=true
    }

    private void loadHair() {
        com.badlogic.gdx.files.FileHandle f = Gdx.files.internal("models/surfer.hair"), t = Gdx.files.internal("models/surfer_hair.png");
        if (!f.exists() || !t.exists()) return;
        try {
            hair = new Hair(f.readBytes());
            hairAtlas = new com.badlogic.gdx.graphics.Texture(t, true);
            hairAtlas.setFilter(com.badlogic.gdx.graphics.Texture.TextureFilter.MipMapLinearLinear,
                    com.badlogic.gdx.graphics.Texture.TextureFilter.Linear);
            hairView = new HairView(hair, surfer, hairAtlas);
        } catch (RuntimeException e) {
            Gdx.app.log("RelicRider", "hair not loaded: " + e.getMessage());
            hair = null;
            hairView = null;
        }
    }

    private static void hideOldRider(ModelInstance inst) {
        for (com.badlogic.gdx.graphics.g3d.model.NodePart np : inst.getNode(Meshes.RIDER).parts) np.enabled = false;
    }

    /**
     * Pose the surfer: the IK test's clip while its page is open (even over a paused flight), else in flight
     * the stance leaning into the turn (the old rider's lean, A/D and the roll rate) and the pitch (the nose's
     * rate up or down), feet on the deck by IK, the soft parts on springs driven by the board's acceleration.
     */
    private void updateSurfer(float delta) {
        if (surfer == null) return;
        boolean ik = menuOpen && menu.ikPage;
        if (ik) {
            int row = menu.clipAt(menu.selected);
            boolean first = ikClip < 0;   // the page just opened: no fade in, the jiggle at rest
            if (first) { surfer.settle(); if (hair != null) hair.reset(surfer); ikIdle = 0f; ikPlay = Surfer.STANCE; if (row < 0) row = Surfer.STANCE; }
            if (row >= 0 && row != ikClip) {
                ikClip = row;
                ikStep = 0;
                ikSwitch(menu.isSequence(row) ? IK_SEQ[0] : row);
                if (first) { ikFrom = -1; ikTime = ikShotTime; }
            }
            ikTime += delta;
            ikFade += delta;
            ikIdle += delta;
            if (menu.isSequence(ikClip)) {
                float hold = IK_HOLD[ikStep] < 0f ? surfer.duration(IK_SEQ[ikStep]) : IK_HOLD[ikStep];
                if (ikTime >= hold) { ikStep = (ikStep + 1) % IK_SEQ.length; ikSwitch(IK_SEQ[ikStep]); }
            } else if (ikPlay == Surfer.FLIP && ikTime > surfer.duration(Surfer.FLIP) + IK_FLIP_GAP) ikTime = 0f;
            float tb = ikClipTime(ikPlay, ikTime);
            if (ikFrom >= 0 && ikFade < IK_FADE) surfer.poseBlend(ikFrom, ikFromTime, ikPlay, tb, ikFade / IK_FADE, ikIdle);
            else surfer.poseClip(ikPlay, tb, ikIdle);
            surfer.jiggle(delta, boardAccel.setZero());
            if (hair != null) hair.update(surfer, delta, hairGravity.setZero(), boardAccel, hairAir.setZero(), tunables);
        } else {
            if (ikClip >= 0) { ikClip = -1; surfer.settle(); if (hair != null) hair.reset(surfer); }
            if (paused()) return;
            surferTime += delta;
            noseV.set(0, 0, -1).mul(drawRot);
            float up = MathUtils.clamp(noseV.dot(lu), -1f, 1f);
            float elev = MathUtils.atan2(up, (float) Math.sqrt(1f - up * up)) * MathUtils.radDeg;
            // held banks and climbs hold their poses (Surfer.flightLean / flightPitch), eased in over ~0.17 s
            float ease = 1f - (float) Math.exp(-6f * delta);
            surferLean += (Surfer.flightLean(board.rollDeg, input.tail) - surferLean) * ease;
            riderPitch += (Surfer.flightPitch(elev) - riderPitch) * ease;
            surfer.poseFlight(surferTime, surferLean, riderPitch);
            // the board's acceleration, in its own frame
            if (delta > 0f) boardAccel.set(board.vel).sub(lastVel).scl(1f / delta).mul(invRot.set(drawRot).conjugate());
            lastVel.set(board.vel);
            surfer.jiggle(delta, boardAccel);
            if (hair != null) {
                // in board space: gravity as it differs from the rest pose's, and the air streaming past (minus the board's velocity)
                invRot.set(drawRot).conjugate();
                hairGravity.set(lu).scl(-9.81f).mul(invRot).add(0f, 9.81f, 0f);
                hairAir.set(board.vel).scl(-1f).mul(invRot);
                hair.update(surfer, delta, hairGravity, boardAccel, hairAir, tunables);
            }
        }
        surferView.upload();
        if (hairView != null) hairView.upload();
    }

    /** Cross-fade from what is on screen into clip c, from its start. */
    private void ikSwitch(int c) {
        ikFrom = ikClip >= 0 ? ikPlay : -1;
        ikFromTime = ikClipTime(ikPlay, ikTime);
        ikPlay = c;
        ikTime = 0f;
        ikFade = 0f;
    }

    /** A clip's own time at t on the IK test's clock: the flip holds its landing (the stance) after its end. */
    private float ikClipTime(int c, float t) { return c == Surfer.FLIP ? Math.min(t, surfer.duration(c)) : t; }

    /** Fly (Free flight unless a flight is already on) with the IK test's close view. */
    private void startIkFly() {
        if (!inGame) startMode(MainMenu.modeOf(MainMenu.Item.RACE));
        ikFly = true;
        closeMenu();
        flash("Close view: arrows turn, wheel zooms");
    }

    /** Back from the close view to the IK test page (the flight paused behind it), its row selected. */
    private void endIkFly() {
        ikFly = false;
        chase.snap();
        openMenu();
        menu.openIkTest(Surfer.CLIPS.length);
        menu.selected = menu.items.indexOf(MainMenu.Item.IK_FLY, true);
    }

    /**
     * The close view in flight: from the side she faces and a little ahead (the IK test's angle) turned by
     * ikFlyYaw about the deck's normal and raised by ikFlyRise, in the board's frame, so she stays put in
     * the middle of the screen while the world turns round her.
     */
    private void frameIkFly() {
        Matrix4 bt = boardInst.transform;
        float yaw = MathUtils.atan2(-2.0f, 3.4f) * MathUtils.radDeg + ikFlyYaw, r = 4.0f * ikFlyDist;
        float cr = MathUtils.cosDeg(ikFlyRise);
        Vector3 at = new Vector3(0f, 0.75f, -0.2f);
        Vector3 eye = new Vector3(cr * MathUtils.cosDeg(yaw), MathUtils.sinDeg(ikFlyRise), cr * MathUtils.sinDeg(yaw)).scl(r).add(at).mul(bt);
        at.mul(bt);
        Vector3 boardUp = new Vector3(0f, 1f, 0f).mul(invRot.set(drawRot)).nor();   // model-space +Y, the deck's normal
        chase.cam.position.set(eye);
        chase.cam.direction.set(at).sub(eye).nor();
        chase.cam.up.set(boardUp).mulAdd(chase.cam.direction, -boardUp.dot(chase.cam.direction)).nor();
        chase.cam.update();
    }

    /**
     * The IK test's view: close on the rider from the side she faces and a little ahead, the board level in
     * the frame, the rider in the middle of the space right of the panel.
     */
    private void frameIkTest() {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        if (w <= 0 || h <= 0) return;
        Matrix4 bt = boardInst.transform;
        // the 360 view: round the rider about the deck's normal, a turn every 12 s
        Vector3 eye = new Vector3(3.4f, 1.5f, -2.2f).sub(0f, 0.75f, -0.2f).rotate(ikOrbit, 0f, 1f, 0f).add(0f, 0.75f, -0.2f).mul(bt);
        Vector3 at = new Vector3(0f, 0.75f, -0.2f).mul(bt);
        Vector3 boardUp = new Vector3(0f, 1f, 0f).mul(invRot.set(drawRot)).nor();   // model-space +Y, the deck's normal
        chase.cam.position.set(eye);
        chase.cam.direction.set(at).sub(eye).nor();
        chase.cam.up.set(boardUp).mulAdd(chase.cam.direction, -boardUp.dot(chase.cam.direction)).nor();
        menu.layout(w, h);
        float x = (menu.panelX + menu.panelW + w) / 2f;
        float ndc = MathUtils.clamp(2f * x / w - 1f, 0f, 0.8f);
        float halfV = chase.cam.fieldOfView * 0.5f * MathUtils.degRad;
        float tanHalfH = (float) Math.tan(halfV) * w / (float) h;
        chase.cam.direction.rotate(chase.cam.up, MathUtils.atan2(ndc * tanHalfH, 1f) * MathUtils.radDeg).nor();
        chase.cam.update();
    }

    /** Board materials 0 deck, 1 accent (nose, stripe, fin, helmet), 2 suit, 3 skin, in the theme's colours. */
    private void paintBoard(Array<Material> ms) {
        float[][] cs = {theme.deck, theme.accent, theme.suit, theme.skin};
        for (int i = 0; i < 4; i++) ((ColorAttribute) ms.get(i).get(ColorAttribute.Diffuse)).color.set(cs[i][0], cs[i][1], cs[i][2], 1f);
    }

    /**
     * Scenery rings (free flight and dogfights; races have gates, levels their own rings) and race
     * gates, and a level's rings, in the look's shape. Every gate is drawn inside its pass radius (the race counts a pass within
     * raceGateRadius of the centre), so wherever you fly through what you see, it counts.
     */
    private void buildRings() {
        for (Model m : ringModels) m.dispose();
        ringModels.clear();
        ringInsts.clear();
        ringCentres.clear();
        gateInsts.clear();
        ringShape = theme.ringShape();
        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        if (track == null && levelRun == null && endless == null) {
            mb.begin();
            MeshPartBuilder rp = mb.part("ring", GL20.GL_TRIANGLES, pn,
                    new Material("ring", ColorAttribute.createDiffuse(Color.WHITE), ColorAttribute.createEmissive(Color.BLACK)));
            Meshes.ring(rp, ringShape, ringOpening() + RING_BAR / 2f, RING_BAR / 2f, 40, 10);
            Model ring = mb.end();
            ringModels.add(ring);
            for (Matrix4 m : world.rings) {
                ModelInstance inst = new ModelInstance(ring);
                inst.transform.set(m);
                ringInsts.add(inst);
                ringCentres.add(m.getTranslation(new Vector3()));
            }
        } else if (track != null || endless != null) {   // race gates: big upright rings facing the camera, coloured by state each frame
            mb.begin();
            MeshPartBuilder gp = mb.part("gate", GL20.GL_TRIANGLES, pn,
                    new Material("gate", ColorAttribute.createDiffuse(Color.WHITE), ColorAttribute.createEmissive(Color.BLACK)));
            float open = ringShape.openingWithin(tunables.raceGateRadius, GATE_BAR);
            Meshes.ring(gp, ringShape, open + GATE_BAR / 2f, GATE_BAR / 2f, 48, 8);
            Model gateModel = mb.end();
            ringModels.add(gateModel);
            int n = track != null ? track.gates.size : Endless.SLOTS;   // the endless run: one ring per slot, reused as gates are made
            for (int i = 0; i < n; i++) gateInsts.add(new ModelInstance(gateModel));
        }
        ringAge = new float[ringInsts.size];
        gateAge = new float[gateInsts.size];
        java.util.Arrays.fill(ringAge, 99f);
        ringLock = new float[ringInsts.size];
        java.util.Arrays.fill(gateAge, 99f);
        for (ModelInstance inst : ringInsts)
            inst.materials.get(0).set(ColorAttribute.createDiffuse(theme.ringDiffuse[0], theme.ringDiffuse[1], theme.ringDiffuse[2], 1f));
        // A level's healing and relay rings and the heist's beacon: the scenery ring's shape, scaled to each pass radius.
        levelRingInsts.clear();
        mb.begin();
        MeshPartBuilder lp = mb.part("objring", GL20.GL_TRIANGLES, pn,
                new Material(ColorAttribute.createDiffuse(Color.WHITE), ColorAttribute.createEmissive(Color.BLACK)));
        Meshes.ring(lp, ringShape, ringShape.openingWithin(SkyWorld.RING_OUTER, RING_BAR) + RING_BAR / 2f, RING_BAR / 2f, 40, 10);
        Model levelRing = mb.end();
        ringModels.add(levelRing);
        homeInst = new ModelInstance(levelRing);
        if (levelRun != null)
            for (int i = 0; i < levelRun.heals.size + levelRun.relays.size; i++) levelRingInsts.add(new ModelInstance(levelRing));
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

    /** The clockwork turn of every ring and gate now, degrees. */
    private float ringTurn() { return ringShape.tickTurn(viewTime, theme.ringTick); }

    /** A pass's pop: up within 0.05 s, eased back to exactly 1 by RING_FLASH. */
    private static float ringPop(float age) {
        if (age >= RING_FLASH) return 1f;
        float f = 1f - age / RING_FLASH;
        return 1f + RING_POP * Math.min(1f, age / 0.05f) * f * f;
    }

    private static float ringFlash(float age) {
        if (age >= RING_FLASH) return 0f;
        float f = 1f - age / RING_FLASH;
        return 1.2f * f * f;
    }

    /** Pose, pop and glow of the scenery rings near the board, added to `visible`. */
    private void drawRings(float delta, float cull) {
        float turn = ringTurn(), t = viewTime;
        float pulse = theme.ringPulse > 0f ? 1f + theme.ringPulseDepth * MathUtils.sin(MathUtils.PI2 * t / theme.ringPulse) : 1f;
        float[] gl = theme.ringGlow, sp = theme.ringSpark;
        for (int k = 0; k < ringInsts.size; k++) {
            if (!paused()) ringAge[k] += delta;
            if (ringCentres.get(k).dst2(drawPos) >= cull * cull) continue;
            ModelInstance inst = ringInsts.get(k);
            float pop = ringPop(ringAge[k]), flash = ringFlash(ringAge[k]) + 0.5f * ringLock[k];
            inst.transform.set(world.rings.get(k));
            if (turn != 0f) inst.transform.rotate(0f, 0f, 1f, turn);
            if (pop != 1f) inst.transform.scale(pop, pop, pop);
            float glow = pulse;
            if (theme.ringFlicker > 0f) glow *= 1f + theme.ringFlicker * (0.55f * MathUtils.sin(t * 7.1f + k * 1.7f)
                    + 0.3f * MathUtils.sin(t * 12.9f + k * 0.9f) + 0.15f * MathUtils.sin(t * 23.3f + k * 2.3f));
            ((ColorAttribute) inst.materials.get(0).get(ColorAttribute.Emissive)).color.set(
                    gl[0] * glow + sp[0] * flash, gl[1] * glow + sp[1] * flash, gl[2] * glow + sp[2] * flash, 1f);
            visible.add(inst);
        }
    }

    /**
     * View only: the ring or gate the sim just counted (the ring boost) flashes, pops and throws
     * its outline forward in light; scenery rings light up while the board is lined up to fly
     * through one within LOCK_AHEAD s.
     */
    private void ringPasses(float delta) {
        Vector3 carry = board.vel;
        float turn = ringTurn();
        if (gatePassed >= 0 && gatePassed < gateInsts.size) {
            gateAge[gatePassed] = 0f;
            Color c = gatePassed == 0 && track != null ? GATE_START : GATE_NEXT;
            rax.set(chase.cam.up).crs(raz.set(chase.cam.direction).scl(-1f)).nor();
            ray.set(raz).crs(rax);
            float open = ringShape.openingWithin(tunables.raceGateRadius, GATE_BAR);
            particles.ringBurst((track != null ? track.gates.get(gatePassed) : endless.slots.get(gatePassed)).centre, rax, ray, carry, ringShape, open + GATE_BAR / 2f,
                    turn, c.r, c.g, c.b);
        }
        gatePassed = -1;
        if (ringPassed >= 0 && ringPassed < ringInsts.size) {
            ringAge[ringPassed] = 0f;
            ringLock[ringPassed] = 0f;
            float[] m = world.rings.get(ringPassed).val, sp = theme.ringSpark;
            rax.set(m[Matrix4.M00], m[Matrix4.M10], m[Matrix4.M20]);
            ray.set(m[Matrix4.M01], m[Matrix4.M11], m[Matrix4.M21]);
            particles.ringBurst(ringCentres.get(ringPassed), rax, ray, carry, ringShape, ringOpening() + RING_BAR / 2f, turn,
                    sp[0], sp[1], sp[2]);
        }
        ringPassed = -1;
        float range = 30f + board.speed * LOCK_AHEAD;
        ahead.set(drawPos).mulAdd(board.vel, LOCK_AHEAD);
        for (int k = 0; k < ringInsts.size; k++) {
            boolean lock = ringCentres.get(k).dst2(drawPos) <= range * range
                    && SkyWorld.throughRing(world.rings.get(k), drawPos, ahead, SkyWorld.RING_INNER);
            ringLock[k] += ((lock ? 1f : 0f) - ringLock[k]) * Math.min(1f, LOCK_RATE * delta);
        }
    }

    /** A scenery ring's opening apothem: the shape inscribed in the ring boost's RING_INNER circle. */
    private float ringOpening() { return ringShape.openingWithin(SkyWorld.RING_INNER, 0f); }

    /** Pillars get a stone from the theme's palette each (a fixed pick per pillar). */
    private void tintScenery() {
        for (int k = 0; k < scenery.size; k++) {
            Material m = scenery.get(k).materials.get(0);
            if ("rock".equals(m.id)) {
                int i = sceneryPillar.get(k);   // the kit pillars (KitScenery) take the same stone by the same rule
                float[] stone = theme.stones[Kit.stonePick(i)];
                float v = Kit.stoneShade(i);
                m.set(ColorAttribute.createDiffuse(stone[0] * v, stone[1] * v, stone[2] * v, 1f));
            }
        }
    }

    /**
     * Switch the visual type: recompile the world and sky shaders with its numbers, recolour the
     * board, scenery, trails, dust, vignette and HUD. View only; the flight carries on.
     */
    private void applyTheme(Theme t) {
        theme = t;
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
        HUD_TEXT.set(t.hudText); HUD_MUTED.set(t.hudMuted); HUD_GOOD.set(t.hudGood); HUD_BAD.set(t.hudBad);
        HUD_TRACK.set(t.hudTrack); MENU_ACCENT.set(t.hudAccent); MENU_DIM.set(t.menuDim); MENU_PANEL.set(t.menuPanel);
        MENU_ROW.set(t.menuRow); MENU_TEXT.set(t.menuText); MENU_MUTED.set(t.menuMuted);
        if (boardModel != null) {
            paintBoard(boardModel.materials);
            paintBoard(boardInst.materials);
        }
        if (surferView != null) surferView.paint(t.suit, t.skin);
        if (clouds != null && clouds.density != t.cloudDensity) clouds = new Clouds(23L, board.planet, t.cloudDensity);
        tintScenery();
        if (world != null) buildRings();   // the look's ring shape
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
     * on a 5 km planet, so the facets sit within ~0.1 m of the true surface), or onto the terrain's
     * nodes when the planet has relief (the same nodes the flight model collides with, so the board
     * skims exactly what is drawn). Each face is split into 2 x 2 parts to stay under the 16-bit
     * vertex limit. UVs per face, in checker tiles.
     */
    private Model buildPlanetMesh(ModelBuilder mb, Planet planet, Material mat, long attrs) {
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
    private boolean demoing() { return menuOpen && !inGame; }

    /** The world waits behind the menu (a flight paused with Esc). */
    private boolean paused() { return menuOpen && inGame; }

    /** In a flight with the menu closed but the pointer not yet grabbed (web: only a click on the page grabs it). */
    private boolean waitingForGrab() {
        return inGame && !menuOpen && mouse.grabsOnClick() && shotPath == null && script == null && !Gdx.input.isCursorCatched();
    }

    /**
     * The soundtrack follows where the game is: the boot menu's track behind the demo, the look's
     * track in a flight, dipped while it is paused behind the menu. A new start (Soundtrack.starts)
     * drops the old stream at once (it has already faded out) and opens the new track from its top
     * once its file is readable (the web fetches it in the background first).
     */
    private void updateMusic(float delta) {
        if (!musicOn) return;
        soundtrack.want(demoing() ? Soundtrack.MENU : Soundtrack.forLook(theme));
        soundtrack.update(delta, paused());
        if (musicStarts != soundtrack.starts) {
            if (music != null) { music.dispose(); music = null; }
            int t = soundtrack.playing;
            if (!fetchTrack(t)) return;
            try {
                music = Gdx.audio.newMusic(Gdx.files.internal(Soundtrack.TRACKS[t]));
                music.setOnCompletionListener(m -> soundtrack.ended());
                music.setVolume(0f);
                music.play();
                Gdx.app.log("RelicRider", "music: " + Soundtrack.TRACKS[t]);
            } catch (Throwable e) {
                Gdx.app.error("RelicRider", "no music: " + e);
                musicOn = false;
                return;
            }
            musicStarts = soundtrack.starts;
            fetchTrack((t + 1) % Soundtrack.TRACKS.length);   // the web has the next one ready when this ends
        }
        if (music != null) music.setVolume(menu.mix.musicGain() * Mix.fromDb(tunables.musicDb) * soundtrack.gain());
    }

    /** True once track t's file is readable; the first call starts fetching it. */
    private boolean fetchTrack(int t) {
        if (!musicFetching[t]) {
            musicFetching[t] = true;
            musicFetch.fetch(Soundtrack.TRACKS[t], () -> musicFetched[t] = true);
        }
        return musicFetched[t];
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
        else if (item == MainMenu.Item.CLIP && surfer != null && ikClip >= 0) {   // Enter plays the pick again, faded in from where it is
            ikStep = 0;
            ikSwitch(menu.isSequence(ikClip) ? IK_SEQ[0] : ikClip);
        }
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
        ikFly = false;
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
        ikFly = false;
        mode = m;
        level = null;
        showLook(chosenLook);
        retune();
        beginRun();
        flash(m.label);
    }

    /** Fly level i of the campaign (index into Level.ALL) from its start. */
    private void startLevel(int i) {
        ikFly = false;
        level = Level.ALL[i];
        mode = level.mode();
        showLook(level.look);
        retune();
        beginRun();
        introTime = 7f;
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
        crashHold = fadeIn = hurtFlash = 0f;   // a crash's hold mustn't carry into the new run and reset it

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
        hintTime = 9f;
        introTime = 0f;
    }

    /** A level was just completed: open the next, keep the best time (saved per player). */
    private void saveLevel() {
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
        batch.setProjectionMatrix(hudMatrix.setToOrtho2D(0, 0, w, h));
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
        if (levelRun != null && restart) { levelRun.restart(); introTime = 0f; }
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
            gatePassed = flown % Endless.SLOTS;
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
                accumulator -= STEP;
                continue;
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
                    gatePassed = gate;
                }
                if (msg != null) flash(msg);
            }
            if (track == null && levelRun == null && endless == null && !crash && !pillar && (dogfight == null || !dogfight.dead)) {   // scenery rings
                int ring = world.ringAlong(prevPos, board.pos);
                if (ring >= 0) {
                    ringBoost(ring, theme.ringSpark[0], theme.ringSpark[1], theme.ringSpark[2]);
                    ringPassed = ring;
                }
            }
            if (levelRun != null && !crash && !pillar && (dogfight == null || !dogfight.dead)) {
                levelRingBoosts();
                levelEvents(levelRun.update(prevPos, board.pos, dogfight, race, tunables, STEP));
            }
            if (levelRun != null && dogfight != null && dogfight.core != null && stepCount == 30 && shotPath != null
                    && "home".equals(System.getProperty("relicrider.levelStage"))) {   // captures: the heist with the core down, hunters cleared
                dogfight.core.alive = false;
            }
            if (levelRun != null && dogfight != null && levelRun.coreDown && stepCount == 32 && shotPath != null
                    && "home".equals(System.getProperty("relicrider.levelStage"))) dogfight.clearNow();
            if (levelRun != null && stepCount == 60 && shotPath != null && Boolean.getBoolean("relicrider.levelDone")) {
                levelRun.finishNow(dogfight);   // captures: -PlevelDone=true shows the result card
                levelEvents(LevelRun.EV_COMPLETE);
            }
            accumulator -= STEP;
        }
        float alpha = shotPath != null ? 1f : accumulator / STEP;
        drawPos.set(prevPos).lerp(board.pos, alpha);
        drawRot.set(prevRot).slerp(board.rot, alpha);
        drawEdge = prevEdge + (board.edge - prevEdge) * alpha;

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
        updateMusic(delta);
        viewTime += delta;
        if (dogfight != null) takeDogfightEvents();
        shakeCamera(delta);
        if (demoing() && !menu.ikPage) frameDemo(drawPos);
        if (!paused()) particles.update(delta, planet);

        boardInst.transform.set(drawPos, drawRot);
        if (menuOpen && menu.ikPage) {
            if (menu.orbit) ikOrbit = (ikOrbit + 30f * delta) % 360f;
            frameIkTest();
        } else if (ikFly && !menuOpen) {
            float turn = 90f * delta, rise = 60f * delta;
            if (Gdx.input.isKeyPressed(Input.Keys.LEFT)) ikFlyYaw -= turn;
            if (Gdx.input.isKeyPressed(Input.Keys.RIGHT)) ikFlyYaw += turn;
            if (Gdx.input.isKeyPressed(Input.Keys.UP)) ikFlyRise = Math.min(80f, ikFlyRise + rise);
            if (Gdx.input.isKeyPressed(Input.Keys.DOWN)) ikFlyRise = Math.max(-40f, ikFlyRise - rise);
            frameIkFly();
        }
        boolean boardShown = crashHold <= 0f && (dogfight == null || !dogfight.dead);
        if (!paused()) animateRider(delta, boardShown);
        updateSurfer(delta);
        if (surferView != null) {
            surferView.inst.transform.set(boardInst.transform);
            if (hairView != null) hairView.inst.transform.set(boardInst.transform);
            if (ikClip >= 0) boardInst.transform.mul(surfer.skin[0]);   // the IK test's flip carries the board (the board bone's move from rest)
        }
        // Shadow on the ground straight below, along local up, facing the board's heading.
        // On a hillside it lies along the slope (the ground's normal), lifted 0.15 m off it.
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
        if (!planet.isGlobe()) ground.transform.setToTranslation(MathUtils.floor(drawPos.x / TILE) * TILE, 0,
                MathUtils.floor(drawPos.z / TILE) * TILE);

        // Only draw scenery near the board (the globe has thousands of pillars).
        visible.clear();
        for (int k = 0; k < scenery.size; k++) {
            float cull = sceneryReach.get(k);
            if (!planet.isGlobe() || sceneryCentres.get(k).dst2(drawPos) < cull * cull) visible.add(scenery.get(k));
        }
        if (!paused()) ringPasses(delta);
        drawRings(delta, planet.isGlobe() ? 4000f : Float.MAX_VALUE);

        planet.upAt(chase.cam.position, WorldShader.viewUp);
        WorldShader.sunDir.set(theme.sunAtPole);   // fixed in the world: the far side of the globe is night
        float viewDay = Look.daylight(WorldShader.sunDir, WorldShader.viewUp);
        float[] hn = theme.nightHorizon, hd = theme.horizon;
        ScreenUtils.clear(hn[0] + (hd[0] - hn[0]) * viewDay, hn[1] + (hd[1] - hn[1]) * viewDay, hn[2] + (hd[2] - hn[2]) * viewDay, 1f, true);
        WorldShader.time = viewTime % 60f;   // wrapped: every pulse period divides 60 s
        if (theme.circuitBase + theme.circuitNear > 0f) nearestPylons(drawPos);
        sky.render(chase.cam);
        modelBatch.begin(chase.cam);
        modelBatch.render(ground, env);
        modelBatch.render(visible, env);
        if (kitScenery != null) {
            kitScenery.update(chase.cam);
            modelBatch.render(kitScenery, env);
        }
        if (boardShown) modelBatch.render(boardInst, env);
        if (boardShown && surferView != null) modelBatch.render(surferView.inst, env);
        if (boardShown && hairView != null) modelBatch.render(hairView.inst, env);
        if (dogfight != null) renderDogfight(delta, alpha);
        if (levelRun != null) renderLevel();
        if (race != null) {
            for (int k = 0; k < gateInsts.size; k++) {
                Color c = k == race.next ? GATE_NEXT : k == 0 ? GATE_START
                        : race.timing && k < race.next ? GATE_DONE : GATE_AHEAD;
                Material gm = gateInsts.get(k).materials.get(0);
                ((ColorAttribute) gm.get(ColorAttribute.Diffuse)).color.set(c);
                if (!paused()) gateAge[k] += delta;
                float flash = ringFlash(gateAge[k]), pop = ringPop(gateAge[k]);
                Color fc = k == 0 ? GATE_START : GATE_NEXT;
                ((ColorAttribute) gm.get(ColorAttribute.Emissive)).color.set(c).mul(k == race.next ? 0.55f : 0.2f)
                        .add(fc.r * flash, fc.g * flash, fc.b * flash, 0f);
                ModelInstance gi = gateInsts.get(k);
                billboard(gi, track.gates.get(k).centre);
                float turn = ringTurn();
                if (turn != 0f) gi.transform.rotate(0f, 0f, 1f, turn);
                if (pop != 1f) gi.transform.scale(pop, pop, pop);
            }
            modelBatch.render(gateInsts, env);
            int ghostStep = Math.round(race.lapTime(stepCount * STEP) / STEP);
            if (race.timing && race.ghostPose(ghostStep, ghostPos, ghostRot)) {
                ghostInst.transform.set(ghostPos, ghostRot);
                modelBatch.render(ghostInst, env);
            }
        }
        if (endless != null) renderEndlessGates(delta);
        if (boardShown) modelBatch.render(shadow);
        modelBatch.end();

        billboards.begin();
        billboards.clouds(clouds, fogBase, fogBase * theme.fogScale, theme, viewDay);
        billboards.particles(particles);
        if (dogfight != null) for (Rounds.Round r : dogfight.rounds.live) {   // halos on rounds and shells
            Color c = r.kind == Rounds.FLAK ? SHELL : r.kind == Rounds.ENEMY ? ENEMY_TRACER : TRACER;
            float size = Math.max(1.2f, r.pos.dst(chase.cam.position) * 0.012f);
            billboards.glow(r.pos, size, c.r, c.g, c.b, 0.55f);
        }
        if (boostFx > 0f && boardShown) {   // a halo bursting out round the board (the ring itself is already behind the camera)
            float p = 1f - boostFx;
            billboards.glow(drawPos, 4f + 14f * p, boostColor.r, boostColor.g, boostColor.b, 0.6f * boostFx * boostFx);
        }
        if (endless != null) billboards.glow(endless.gate(endless.next).centre, tunables.raceGateRadius * 2.8f,
                GATE_NEXT.r, GATE_NEXT.g, GATE_NEXT.b, 0.12f + 0.05f * MathUtils.sin(viewTime * 5f));
        if (race != null) billboards.glow(track.gates.get(race.next).centre, tunables.raceGateRadius * 2.8f,
                GATE_NEXT.r, GATE_NEXT.g, GATE_NEXT.b, 0.12f + 0.05f * MathUtils.sin(viewTime * 5f));
        if (levelRun != null) levelGlows();
        billboards.end();
        trails.render(chase.cam, board.vel, boardShown ? board.speed : 0f);
        drawScreenFx(delta);
        if (menuOpen) drawMenu();
        else if (hudShown) {
            if (race != null || endless != null) drawGateMarker();
            if (levelRun != null) drawLevelMarkers();
            if (dogfight != null) drawDogfightOverlay(delta);
            drawHud(delta);
        }

        if (bench != null) bench.endFrame();
        // A shot due within a second of a crash is taken 0.3 s into the crash hold, to show the wreck.
        boolean wreck = crashHold > 0f && crashHold <= CRASH_HOLD - 0.3f && stepCount >= shotStep - 60;
        if (shotPath != null && (stepCount >= shotStep || wreck || (demoing() ? demoSteps >= shotStep : menuOpen && ++menuFrames > 5))) {
            saveFrame(Gdx.files.absolute(shotPath));
            Gdx.app.log("RelicRider", "shot saved " + shotPath);
            Gdx.app.exit();
        }
    }

    private final Vector3 bx = new Vector3(), by = new Vector3(), bz = new Vector3();

    /** The endless run's gates: the one just flown by, the next (green) and those made ahead; a slot's ring follows its gate. */
    private void renderEndlessGates(float delta) {
        endlessDrawn.clear();
        for (int i = Math.max(0, endless.next - 1); i < endless.made; i++) {
            int k = i % Endless.SLOTS;
            Color c = i == endless.next ? GATE_NEXT : i < endless.next ? GATE_DONE : GATE_AHEAD;
            ModelInstance gi = gateInsts.get(k);
            Material gm = gi.materials.get(0);
            ((ColorAttribute) gm.get(ColorAttribute.Diffuse)).color.set(c);
            if (!paused()) gateAge[k] += delta;
            float flash = ringFlash(gateAge[k]), pop = ringPop(gateAge[k]);
            ((ColorAttribute) gm.get(ColorAttribute.Emissive)).color.set(c).mul(i == endless.next ? 0.55f : 0.2f)
                    .add(GATE_NEXT.r * flash, GATE_NEXT.g * flash, GATE_NEXT.b * flash, 0f);
            billboard(gi, endless.slots.get(k).centre);
            float turn = ringTurn();
            if (turn != 0f) gi.transform.rotate(0f, 0f, 1f, turn);
            if (pop != 1f) gi.transform.scale(pop, pop, pop);
            endlessDrawn.add(gi);
        }
        modelBatch.render(endlessDrawn, env);
    }

    private final Array<ModelInstance> endlessDrawn = new Array<>();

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
        drawMarker((race != null ? track.gates.get(race.next) : endless.gate(endless.next)).centre, GATE_NEXT, 8f, 12f);
        shapes.end();
    }

    /**
     * A dot on a world point, pinned to the screen edge when it is off screen or behind (then
     * drawn at `offSize`). Call between shapes.begin(Filled) and end.
     */
    private void drawMarker(Vector3 world, Color c, float size, float offSize) { drawMarker(world, c, size, offSize, true); }

    /** As above; unpinned (`pin` false), a point off screen or behind is not drawn at all. */
    private float markX, markY;   // where drawMarker last drew

    private void drawMarker(Vector3 world, Color c, float size, float offSize, boolean pin) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        boolean behind = marker.set(world).sub(chase.cam.position).dot(chase.cam.direction) < 0;
        chase.cam.project(marker.set(world));
        float x = marker.x, y = marker.y, cx = w / 2f, cy = h / 2f;
        if (behind) { x = 2 * cx - x; y = 2 * cy - y; }
        float m = 30f;
        boolean off = behind || x < m || x > w - m || y < m || y > h - m;
        if (off && !pin) return;
        if (off) {   // push it out along its direction from the centre to the screen edge
            float dx = x - cx, dy = y - cy;
            float sc = Math.min((cx - m) / Math.max(1e-3f, Math.abs(dx)), (cy - m) / Math.max(1e-3f, Math.abs(dy)));
            x = cx + dx * sc;
            y = cy + dy * sc;
        }
        float r = off ? offSize : size;
        markX = x;
        markY = y;
        shapes.setColor(c);
        shapes.circle(x, y, r);
        shapes.setColor(Color.BLACK);
        shapes.circle(x, y, r * 0.4f);
    }

    // ---- Dogfight view (dogfight-brief.md) ------------------------------------------------------

    /** The target an EV_DOWN event is about (it has just died where the event happened), or null. */
    private Dogfight.Target downed(Vector3 at) {
        for (int ti = 0; ti < dogfight.targets.size; ti++) { Dogfight.Target g = dogfight.targets.get(ti); if (!g.alive && g.pos.dst2(at) < 1e-4f) return g; }
        return null;
    }

    /** Sounds and effects for what the dogfight reported since the last frame. */
    private void takeDogfightEvents() {
        for (Dogfight.Event e : dogfight.events) {
            float dist = e.pos.dst(board.pos);
            switch (e.type) {
                case Dogfight.EV_FIRE:
                    if (wind != null) wind.fire();
                    particles.muzzle(e.pos, board.vel, TRACER.r, TRACER.g, TRACER.b, 0.9f);
                    break;
                case Dogfight.EV_HIT:
                    particles.sparks(e.pos);
                    break;
                case Dogfight.EV_DOWN: {
                    Dogfight.Target g = downed(e.pos);
                    if (g != null && g.kind == Dogfight.CORE) {   // the level's EV_DESTROYED adds the rest
                        particles.explosion(e.pos, tmpV.setZero(), 1.8f);
                        particles.pop(e.pos, LevelRun.SHIELD_RADIUS, MENU_ACCENT.r, MENU_ACCENT.g, MENU_ACCENT.b);
                        break;
                    }
                    if (g != null && g.kind == Dogfight.BALLOON) particles.pop(e.pos, g.radius / Dogfight.BALLOON_REACH, BALLOON.r, BALLOON.g, BALLOON.b);
                    else particles.explosion(e.pos, g != null && g.kind == Dogfight.PURSUER ? tmpV.set(g.body.body.vel).scl(0.3f)
                            : tmpV.setZero(), g != null && g.kind == Dogfight.PURSUER ? 0.8f : 1f);
                    if (dist < 400f) feel.add(0.2f * (1f - dist / 400f));
                    if (wind != null) wind.boom(MathUtils.clamp(1.2f - dist / 900f, 0.25f, 1f));
                    String what = g != null && g.kind == Dogfight.PURSUER ? "Pursuer down" : g != null && g.kind == Dogfight.BALLOON ? "Balloon down"
                            : g != null && g.kind == Dogfight.TURRET && endless != null ? "Turret down" : "Target down";
                    flash(endless != null ? what + "  " + combo(endless.combo) : what);   // the combo it raised (Endless steps before the view takes events)
                    break;
                }
                case Dogfight.EV_SHIELD: {   // rounds on the sealed core: sparks on the shell, and why
                    particles.sparks(e.pos);
                    flash(level != null && level.relic == Level.Relic.RELAYS ? "Sealed: wake the relays" : "Shielded: down the turrets");
                    break;
                }
                case Dogfight.EV_BURST:
                    particles.flak(e.pos, tunables.flakBlastRadius);
                    if (wind != null && dist < 500f) wind.boom(0.6f * (1f - dist / 500f));
                    break;
                case Dogfight.EV_PLAYER_HIT:
                    // A burst's shells land within ~0.5 s: shake and flash once per burst, not per
                    // shell (game-feel budget: no more than ~2 flashes a second).
                    if (hurtAge >= 0.5f) {
                        feel.add(0.55f);
                        hurtFlash = 0.35f;
                    }
                    hurtAge = 0f;
                    hurtFrom.set(e.dir);
                    break;
                case Dogfight.EV_PLAYER_DOWN:
                    particles.explosion(e.pos, tmpV.set(board.vel).scl(0.3f), 1.1f);
                    feel.add(1f);
                    if (wind != null) wind.boom(1f);
                    flash(downWhy(true));   // the panel says what restarts
                    break;
                case Dogfight.EV_STOP:
                    if (dist < 1500f) particles.dust(tmpV.set(e.pos).mulAdd(board.planet.upAt(e.pos, lu), 1.5f), 2.5f);
                    break;
                case Dogfight.EV_ENEMY_FIRE:
                    if (dist < 1500f) particles.muzzle(e.pos, tmpV.setZero(), ENEMY_TRACER.r, ENEMY_TRACER.g, ENEMY_TRACER.b, 2f);
                    if (wind != null && dist < 900f) wind.enemyShot(0.8f * (1f - dist / 900f));
                    break;
                case Dogfight.EV_WAVE:
                    flash("Wave " + dogfight.wave);
                    break;
                case Dogfight.EV_FLAK_FIRE:
                    particles.muzzle(e.pos, tmpV.setZero(), FIRE.r, FIRE.g, FIRE.b, 3f);
                    break;
                case Dogfight.EV_CLEARED:
                    if (level != null) {   // the level says what clearing means
                        if (level.relic == Level.Relic.HEIST) flash("Hunters down: beacon open");
                        break;
                    }
                    flash("Cleared in " + clock(dogfight.lastTime) + (dogfight.best == dogfight.lastTime ? "  -  best" : ""));
                    break;
                default:
                    break;
            }
        }
        dogfight.clearEvents();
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

    /** Targets, rounds, shells and effects. Inside modelBatch.begin/end. */
    private void renderDogfight(float delta, float alpha) {
        int enemies = 0, turrets = 0, balloons = 0;
        for (int i = 0; i < dogfight.targets.size; i++) {
            Dogfight.Target g = dogfight.targets.get(i);
            if (g.kind == Dogfight.PURSUER) {   // added per wave, after the fixed targets
                if (!g.alive) continue;
                while (enemyInsts.size <= enemies) enemyInsts.add(new ModelInstance(hunterModel));
                ModelInstance e = enemyInsts.get(enemies++);
                enemyRot.set(g.body.body.rot);
                // Drawn at its true size (15 m, inside its 18 m hitbox): ~15 px at 400 m.
                e.transform.set(sp.set(g.prevPos).lerp(g.pos, alpha), enemyRot);
                boolean hit = g.hitFlash > 0f;
                ((ColorAttribute) e.materials.get(0).get(ColorAttribute.Emissive)).color.set(hit ? Color.WHITE : Color.BLACK);
                ((ColorAttribute) e.materials.get(1).get(ColorAttribute.Emissive)).color.set(hit ? Color.WHITE : HUNTER_GLOW);
                modelBatch.render(e, env);
                continue;
            }
            if (g.kind == Dogfight.CORE) continue;   // drawn with its level (renderLevel)
            if (g.kind == Dogfight.BALLOON && !g.alive) continue;
            ModelInstance inst, barrel = null;
            if (g.kind == Dogfight.BALLOON) {
                while (balloonInsts.size <= balloons) balloonInsts.add(new ModelInstance(balloonModel));
                inst = balloonInsts.get(balloons++);
            } else {
                while (targetInsts.size <= turrets) { targetInsts.add(new ModelInstance(turretModel)); barrelInsts.add(new ModelInstance(barrelModel)); }
                inst = targetInsts.get(turrets);
                barrel = barrelInsts.get(turrets++);
            }
            Material mat = inst.materials.get(0);
            Color diffuse = ((ColorAttribute) mat.get(ColorAttribute.Diffuse)).color;
            Color body = ((ColorAttribute) mat.get(ColorAttribute.Emissive)).color.set(Color.BLACK);
            // The warning lights the turret's vents (their own material), or all of it on the plain shape.
            Material vents = inst.getMaterial("turretGlow");
            Color glow = vents != null ? ((ColorAttribute) vents.get(ColorAttribute.Emissive)).color.set(Color.BLACK) : body;
            if (g.kind == Dogfight.BALLOON) {
                if (!g.alive) continue;
                float drawn = g.radius / Dogfight.BALLOON_REACH;   // the hit sphere reaches the gem's tip
                inst.transform.setToTranslationAndScaling(g.pos, tmpV.set(drawn, drawn, drawn));
                diffuse.set(BALLOON);
                Material line = inst.getMaterial("balloonLine");   // its toon outline: a darker red, not black
                if (line != null) ((ColorAttribute) line.get(ColorAttribute.Emissive)).color.set(BALLOON).mul(0.4f);
            } else {
                // Upright on the pillar top; the barrel points where the turret is aiming.
                hf.set(1, 0, 0);
                if (Math.abs(hf.dot(g.up)) > 0.9f) hf.set(0, 0, 1);
                sx.set(g.up).crs(hf).nor();
                sz.set(sx).crs(g.up).nor();
                Basis.set(inst.transform, sx, g.up, sz, g.pos);
                diffuse.set(g.alive ? TURRET : TURRET_DEAD);
                if (g.alive && g.state == Dogfight.WARN)   // the telegraph: ramps up over the glow
                    glow.set(WARN).mul(Math.max(vents != null ? 0.22f : 0f, 1f - g.timer / Math.max(0.01f, tunables.flakWarn)));
                else if (g.alive && g.state == Dogfight.BURST) glow.set(WARN);
                else if (g.alive && vents != null) glow.set(WARN).mul(0.22f);   // idle: the vents smoulder (the designer's pick)
            }
            if (g.hitFlash > 0f) { glow.set(Color.WHITE); body.set(Color.WHITE); }
            modelBatch.render(inst, env);
            if (barrel != null && g.alive) {
                Material bm = barrel.materials.get(0), bore = barrel.getMaterial("turretGlow");
                ((ColorAttribute) bm.get(ColorAttribute.Diffuse)).color.set(TURRET);
                ((ColorAttribute) bm.get(ColorAttribute.Emissive)).color.set(bore != null ? body : glow);
                if (bore != null) ((ColorAttribute) bore.get(ColorAttribute.Emissive)).color.set(glow);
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
        for (int ti = 0; ti < dogfight.targets.size; ti++) {
            Dogfight.Target g = dogfight.targets.get(ti);
            if (!g.alive || g.kind != Dogfight.TURRET) continue;
            boolean firing = g.state == Dogfight.WARN || g.state == Dogfight.BURST;
            drawMarker(g.pos, firing ? WARN : MARK, firing ? 7f : 5f, firing ? 12f : 9f);
        }
        // Pursuers: pink dots, pinned to the screen edge when off screen or behind.
        for (int ti = 0; ti < dogfight.targets.size; ti++) { Dogfight.Target g = dogfight.targets.get(ti); if (g.alive && g.kind == Dogfight.PURSUER) drawMarker(g.pos, ENEMY_MARK, 5f, 10f); }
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
            Color in = hurtIn.set(0.8f, 0f, 0f, a), out = HURT_OUT;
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

    // ---- Campaign view (levels-brief.md) --------------------------------------------------------

    /** Effects and messages for what the level reported this step. */
    private void levelEvents(int ev) {
        if (ev == 0) return;
        LevelRun lr = levelRun;
        if ((ev & LevelRun.EV_HEAL) != 0) {
            particles.pop(lr.eventAt, LevelRun.HEAL_RADIUS, HEAL.r, HEAL.g, HEAL.b);
            flash("Health +" + Math.round(level.healAmount));
        }
        if ((ev & LevelRun.EV_HEALTH_FULL) != 0) flash("Health full");
        if ((ev & LevelRun.EV_RELAY) != 0) {
            particles.pop(lr.eventAt, LevelRun.RELAY_RADIUS, MENU_ACCENT.r, MENU_ACCENT.g, MENU_ACCENT.b);
            flash("Relay " + lr.relaysLit() + "/" + lr.relays.size + " awake");
            if (wind != null) wind.boom(0.25f);
        }
        if ((ev & LevelRun.EV_UNSEALED) != 0) {
            flash(level.relic == Level.Relic.RELAYS ? "Seal broken" : "Shield down");
            if (wind != null) wind.boom(0.5f);
        }
        if ((ev & LevelRun.EV_DESTROYED) != 0) {
            feel.add(MathUtils.clamp(0.45f - lr.core.dst(board.pos) / 1500f, 0.15f, 0.4f));
            if (wind != null) wind.boom(1f);
            flash(level.relic == Level.Relic.HEIST ? "Core destroyed: hunters incoming" : "Core destroyed");
        }
        if ((ev & LevelRun.EV_HOME_SHUT) != 0) flash("Beacon shut: hunters still flying");
        if ((ev & LevelRun.EV_COMPLETE) != 0) {
            saveLevel();
            introTime = 0f;
            statusTime = 0f;   // the result card says it; a lap's message would only repeat it
            if (wind != null) wind.boom(0.4f);
        }
    }

    /** Healing and relay rings (facing the screen, as the gates do), the home beacon, and the relic. Inside modelBatch. */
    private void renderLevel() {
        LevelRun lr = levelRun;
        int k = 0;
        for (LevelRun.Ring r : lr.heals) {
            ModelInstance inst = levelRingInsts.get(k++);
            ringColour(inst, r.taken ? SPENT : HEAL, r.taken ? 0f : 0.55f);
            billboard(inst, r.centre);
            inst.transform.scale(r.radius / SkyWorld.RING_OUTER, r.radius / SkyWorld.RING_OUTER, r.radius / SkyWorld.RING_OUTER);
            modelBatch.render(inst, env);
        }
        for (LevelRun.Ring r : lr.relays) {
            ModelInstance inst = levelRingInsts.get(k++);
            ringColour(inst, r.taken ? MENU_ACCENT : tmpC.set(theme.ringDiffuse[0], theme.ringDiffuse[1], theme.ringDiffuse[2], 1f),
                    r.taken ? 0.8f : 0.15f);
            if (!r.taken) ((ColorAttribute) inst.materials.get(0).get(ColorAttribute.Emissive)).color.set(MENU_ACCENT).mul(0.25f);
            billboard(inst, r.centre);
            inst.transform.scale(r.radius / SkyWorld.RING_OUTER, r.radius / SkyWorld.RING_OUTER, r.radius / SkyWorld.RING_OUTER);
            modelBatch.render(inst, env);
        }
        if (lr.home != null) {
            // The beacon is an objective, so it wears the objective's accent (the core's, the relays'),
            // never the healing rings' green; and it is a gyroscope like the core, not a flat ring:
            // two rings turn inside it, slowly while it is shut, fast once it lets the board in.
            boolean open = lr.homeOpen(dogfight);
            float pulse = 0.75f + 0.25f * MathUtils.sin(viewTime * 5f);
            Color dull = tmpC.set(theme.ringDiffuse[0], theme.ringDiffuse[1], theme.ringDiffuse[2], 1f);
            if (open) ringColour(homeInst, MENU_ACCENT, pulse);
            else {
                ringColour(homeInst, dull, 0f);
                ((ColorAttribute) homeInst.materials.get(0).get(ColorAttribute.Emissive)).color.set(MENU_ACCENT).mul(lr.coreDown ? 0.3f : 0.12f);
            }
            billboard(homeInst, lr.home.centre);
            float sc = lr.home.radius / SkyWorld.RING_OUTER;
            homeInst.transform.scale(sc, sc, sc);
            modelBatch.render(homeInst, env);
            for (int i = 0; i < homeGyro.length; i++) {
                float gs = sc * (i == 0 ? 0.68f : 0.5f), spin = (open ? 90f : 20f) * (i == 0 ? 1f : -1.4f);
                homeGyro[i].transform.setToTranslation(lr.home.centre).rotate(lr.home.up, viewTime * spin)
                        .rotate(Vector3.X, 90f + i * 70f + viewTime * spin * 0.6f).scale(gs, gs, gs);
                if (open) ringColour(homeGyro[i], MENU_ACCENT, 0.6f * pulse);
                else {
                    ringColour(homeGyro[i], dull, 0f);
                    ((ColorAttribute) homeGyro[i].materials.get(0).get(ColorAttribute.Emissive)).color.set(MENU_ACCENT).mul(0.1f);
                }
                modelBatch.render(homeGyro[i], env);
            }
            // Nearly opaque when open: a thin gold over blue sky reads green, the healing rings' colour.
            if (lr.coreDown && !lr.complete) beam(lr.home.centre, lr.home.up, lr.home.radius, MENU_ACCENT, open ? 9f : 4f, open ? 0.85f : 0.25f);
        }
        if (!lr.hasCore || lr.coreDown) return;
        boolean sealed = lr.sealed(dogfight);
        // Its column of light: thin and faint while sealed, bright once it can be shot.
        beam(lr.core, lr.coreUp, 9f, MENU_ACCENT, sealed ? 4f : 7f, sealed ? 0.3f : 0.5f);   // ~3 px wide at 2 km
        // The core: a glowing sphere in a turning gyroscope, white for a moment when a round lands.
        Vector3 at = sp.set(lr.core);
        float pulse = 0.75f + 0.25f * MathUtils.sin(viewTime * 3f);
        coreInst.transform.setToTranslationAndScaling(at, tmpV.set(4.5f, 4.5f, 4.5f));
        boolean hit = dogfight != null && dogfight.core != null && dogfight.core.hitFlash > 0f;
        ringColour(coreInst, hit ? Color.WHITE : MENU_ACCENT, hit ? 1f : pulse);
        modelBatch.render(coreInst, env);
        for (int i = 0; i < gyro.length; i++) {
            // The gyroscope's rings, inside the 12 m shield: 9.5 m and, the designer's (2026-12-08), 6.1 m.
            float sc = i == 0 ? 0.8f : 0.511f;
            gyro[i].transform.setToTranslation(at).rotate(lr.coreUp, viewTime * (i == 0 ? 70f : -45f))
                    .rotate(Vector3.X, 90f + i * 60f + viewTime * (i == 0 ? 25f : 40f)).scale(sc, sc, sc);
            ringColour(gyro[i], tmpC.set(theme.ringDiffuse[0], theme.ringDiffuse[1], theme.ringDiffuse[2], 1f), 0f);
            ((ColorAttribute) gyro[i].materials.get(0).get(ColorAttribute.Emissive)).color.set(MENU_ACCENT).mul(0.35f);
            modelBatch.render(gyro[i], env);
        }
        if (sealed) {   // the shield: toon cells, clear in the middle, emerald and solid at the edge (their tint)
            shieldInst.transform.setToTranslationAndScaling(lr.core, tmpV.set(1f, 1f, 1f).scl(LevelRun.SHIELD_RADIUS));
            ringColour(shieldInst, Color.WHITE, 0f);
            ((ColorAttribute) shieldInst.materials.get(0).get(ColorAttribute.Emissive)).color.set(SHIELD_GLOW);
            ((BlendingAttribute) shieldInst.materials.get(0).get(BlendingAttribute.Type)).opacity = 0.62f + 0.08f * MathUtils.sin(viewTime * 2f);
            modelBatch.render(shieldInst, env);
        }
    }

    /** A translucent column of light `width` wide, from `from` (plus `lift` along up) 400 m up. */
    private void beam(Vector3 from, Vector3 up, float lift, Color c, float width, float opacity) {
        hf.set(Math.abs(up.x) < 0.9f ? 1f : 0f, Math.abs(up.x) < 0.9f ? 0f : 1f, 0f);
        bx.set(hf).crs(up).nor();
        bz.set(bx).crs(up).nor();
        float len = 400f;
        Basis.set(beamInst.transform, bx, up, bz, tmpV.set(from).mulAdd(up, lift + len / 2f)).scale(width, len, width);
        ringColour(beamInst, c, 1f);
        ((BlendingAttribute) beamInst.materials.get(0).get(BlendingAttribute.Type)).opacity = opacity;
        modelBatch.render(beamInst, env);
    }

    /** models/<name>.g3db (art/props), or `plain` without the art pass (-Pkit=false) or the file. */
    private Model prop(String name, Model plain) {
        com.badlogic.gdx.files.FileHandle f = Gdx.files.internal("models/" + name + ".g3db");
        if (kitSet == null || !f.exists()) return plain;
        // Mipmapped and repeating: the detail maps tile over the turret, balloon and gyro, and shimmer unfiltered at range.
        Model m = new com.badlogic.gdx.graphics.g3d.loader.G3dModelLoader(new com.badlogic.gdx.utils.UBJsonReader()).loadModel(f,
            new com.badlogic.gdx.graphics.g3d.utils.TextureProvider.FileTextureProvider(Texture.TextureFilter.MipMapLinearLinear,
                Texture.TextureFilter.Linear, Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat, true));
        models.add(m);
        return m;
    }

    /** Set an instance's first material to colour c, glowing at `glow` of it. */
    private static void ringColour(ModelInstance inst, Color c, float glow) {
        Material m = inst.materials.get(0);
        ((ColorAttribute) m.get(ColorAttribute.Diffuse)).color.set(c);
        ((ColorAttribute) m.get(ColorAttribute.Emissive)).color.set(c).mul(glow);
    }

    /** Halos: lit healing rings, the core, and the open beacon (between billboards.begin and end). */
    private void levelGlows() {
        LevelRun lr = levelRun;
        float pulse = 0.5f + 0.5f * MathUtils.sin(viewTime * 4f);
        for (LevelRun.Ring r : lr.heals)
            if (!r.taken) billboards.glow(r.centre, r.radius * 2.4f, HEAL.r, HEAL.g, HEAL.b, 0.07f + 0.04f * pulse);
        if (lr.hasCore && !lr.coreDown)
            billboards.glow(lr.core, lr.sealed(dogfight) ? 40f : 60f, MENU_ACCENT.r, MENU_ACCENT.g, MENU_ACCENT.b, 0.2f + 0.1f * pulse);
        if (lr.home != null && lr.coreDown)
            billboards.glow(lr.home.centre, lr.home.radius * (lr.homeOpen(dogfight) ? 3.2f : 2f), MENU_ACCENT.r, MENU_ACCENT.g, MENU_ACCENT.b,
                    lr.homeOpen(dogfight) ? 0.2f + 0.1f * pulse : 0.06f);
    }

    /**
     * Where to go: dark relays and the core (pinned to the screen edge), the beacon while the core
     * is down, and healing rings once the board is hurt (pinned only when it is low).
     */
    private void drawLevelMarkers() {
        LevelRun lr = levelRun;
        if (lr.complete) return;
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        shapes.setProjectionMatrix(hudMatrix.setToOrtho2D(0, 0, w, h));
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        if (dogfight != null && !dogfight.dead && dogfight.hp < tunables.playerHp) {
            boolean low = dogfight.hp < tunables.playerHp * 0.5f;
            for (LevelRun.Ring r : lr.heals) if (!r.taken) drawMarker(r.centre, HEAL, 5f, 9f, low);
        }
        for (LevelRun.Ring r : lr.relays) if (!r.taken) drawMarker(r.centre, MENU_ACCENT, 6f, 10f, true);
        // The core's marker leaves it once it is near and in view: the core and its beam show themselves.
        if (lr.hasCore && !lr.coreDown && !(lr.core.dst(board.pos) < 900f && inView(lr.core))) {
            boolean sealed = lr.sealed(dogfight);
            drawMarker(lr.core, sealed ? HUD_MUTED : MENU_ACCENT, sealed ? 5f : 8f, sealed ? 9f : 13f, true);
        }
        homeMarked = false;
        if (lr.home != null && lr.coreDown) {   // a ringed marker, labelled in the text pass (drawLevelText)
            boolean open = lr.homeOpen(dogfight);
            homeBeside = open && inView(lr.home.centre);
            if (homeBeside) {   // in view the beacon shows itself; only its label, beside its right edge (the rider sits in front of it)
                homeRight.set(chase.cam.direction).crs(chase.cam.up).nor();
                chase.cam.project(marker.set(lr.home.centre).mulAdd(homeRight, lr.home.radius + 4f));
                markX = Math.max(marker.x, w / 2f + 40f);
                markY = marker.y;
            } else if (open) {
                drawMarker(lr.home.centre, MENU_ACCENT, 13f, 17f, true);
                shapes.setColor(Color.BLACK);
                shapes.circle(markX, markY, 10f);
                shapes.setColor(MENU_ACCENT);
                shapes.circle(markX, markY, 7.5f);
                shapes.setColor(Color.BLACK);
                shapes.circle(markX, markY, 3f);
            } else drawMarker(lr.home.centre, HUD_MUTED, 6f, 9f, true);
            homeMarkX = markX;
            homeMarkY = markY;
            homeMarked = open;
        }
        shapes.end();
    }

    /** True if a world point is in front of the camera and on screen. */
    private boolean inView(Vector3 p) {
        if (marker.set(p).sub(chase.cam.position).dot(chase.cam.direction) <= 0) return false;
        chase.cam.project(marker.set(p));
        return marker.x >= 0 && marker.y >= 0 && marker.x <= Gdx.graphics.getWidth() && marker.y <= Gdx.graphics.getHeight();
    }

    /** What the level asks now, in one line under its panel. */
    private String objective() {
        LevelRun lr = levelRun;
        String o;
        switch (level.relic) {
            case RELAYS: o = lr.sealed(dogfight) ? "Fly through every relay" : "Destroy the core" + coreLeft(); break;
            case GUARDED: o = lr.sealed(dogfight) ? "Down every turret" : "Destroy the core" + coreLeft(); break;
            case HEIST:
                o = !lr.coreDown ? "Destroy the core" + coreLeft()
                        : lr.homeOpen(dogfight) ? "Fly home through the beacon" /* its marker gives the distance */ : "Shoot down the hunters, then fly home";
                break;
            default:
                o = level.kind == Level.Kind.RACE ? "" : dogfight != null && dogfight.turretCount() > 0 ? "Down every turret"
                        : dogfight != null && dogfight.balloonCount() > 0 ? "Pop every balloon" : "Shoot down every pursuer";
                break;
        }
        return o;
    }

    /** ": 64% left" once the core has taken a round, else "". */
    private String coreLeft() {
        Dogfight.Target c = dogfight != null ? dogfight.core : null;
        if (c == null || c.hp >= tunables.coreHp) return "";
        return ": " + Math.max(1, Math.round(100f * c.hp / tunables.coreHp)) + "% left";
    }

    /** The level's name, the intro card while it is new, and the result card once it is complete. */
    /** "640 m" or "1.4 km" from the board. */
    private String distance(Vector3 p) {
        float d = p.dst(board.pos);
        return d < 1000f ? Math.round(d / 10f) * 10 + " m" : String.format(java.util.Locale.ROOT, "%.1f km", d / 1000f);
    }

    private void drawLevelText(int w, int h, float k, float m, float delta) {
        LevelRun lr = levelRun;
        if (homeMarked && !lr.complete) {   // the open beacon's marker says what it is
            String label = "Home  " + distance(lr.home.centre);
            if (homeBeside) fonts.draw(batch, fonts.ui, label, homeMarkX + 8f * k, homeMarkY + 7f * k, 16f * k, MENU_ACCENT, Align.left);
            else {
                boolean below = homeMarkY > h - 60f * k;   // under a marker pinned to the top edge, else above
                float ly = below ? homeMarkY - 24f * k : homeMarkY + 28f * k;
                float lx = MathUtils.clamp(homeMarkX, 60f * k, w - 60f * k);
                fonts.draw(batch, fonts.ui, label, lx, ly, 16f * k, MENU_ACCENT, Align.center);
            }
        }
        float lw = fonts.draw(batch, fonts.ui, "Level " + level.number + " of " + Level.ALL.length, m, h - m, 15f * k, HUD_MUTED, Align.left);
        fonts.draw(batch, fonts.ui, level.name, m + lw + 10f * k, h - m, 15f * k, HUD_TEXT, Align.left);
        introTime = Math.max(0f, introTime - delta);
        float cy = h * 0.70f;
        if (lr.complete) {
            boolean last = level.number == Level.ALL.length;
            fonts.draw(batch, fonts.display, last ? "Campaign complete" : "Level complete", w / 2f, cy + 40f * k, 40f * k, HUD_GOOD, Align.center);
            String time = (level.kind == Level.Kind.RACE ? "Lap " : "Time ") + clock(lr.result)
                    + (levelPar > 0f ? "     Par " + clock(levelPar) + (lr.result <= levelPar ? ", beaten" : "") : "")
                    + "     Best " + clock(levelBest[level.number - 1]);
            fonts.draw(batch, fonts.ui, time, w / 2f, cy - 6f * k, 20f * k, HUD_TEXT, Align.center);
            fonts.draw(batch, fonts.ui, (last ? "Enter  Campaign" : "Enter  Next: " + Level.ALL[level.number].name)
                    + "        R  Fly it again        Esc  Menu", w / 2f, cy - 38f * k, 17f * k, HUD_MUTED, Align.center);
        } else if (introTime > 0f) {
            float a = MathUtils.clamp(introTime / 1f, 0f, 1f);
            fonts.draw(batch, fonts.display, level.name, w / 2f, cy + 30f * k, 40f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, a), Align.center);
            fonts.draw(batch, fonts.ui, level.intro, w / 2f, cy - 14f * k, 19f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, a), Align.center);
        }
    }

    // ---- HUD and menu (ui-design: one hero per mode, quiet labels, text outlined over the world) ----

    // Palette: text, muted text, accent (amber), good (green), danger (red); panels are dark glass.
    private static final Color HUD_TEXT = new Color(0.97f, 0.98f, 1f, 1f), HUD_MUTED = new Color(0.84f, 0.89f, 0.96f, 0.9f),
            HUD_GOOD = new Color(0.45f, 0.95f, 0.5f, 1f), HUD_BAD = new Color(1f, 0.38f, 0.3f, 1f),
            HUD_TRACK = new Color(0.05f, 0.08f, 0.13f, 0.5f);
    private final Color tmpC = new Color();
    /** Captures: -Phud=false leaves out the HUD and markers (cover art and screenshots for the store page). */
    private final boolean hudShown = !"false".equals(System.getProperty("relicrider.hud"));
    private float hintTime = 9f;   // the controls strip shows for this long after a mode starts
    private boolean debugHud = Boolean.getBoolean("relicrider.debug");

    /** HUD scale: 1 at 720p, up to 2.5 at 4K (as the menu). */
    private static float hudScale(int h) { return MathUtils.clamp(h / 720f, 1f, 2.5f); }

    /** A filled rectangle with round corners (between shapes.begin(Filled) and end). */
    private void roundRect(float x, float y, float w, float h, float r, Color c) {
        r = Math.min(r * theme.corner, Math.min(w, h) / 2f);
        if (r < 0.5f) { shapes.setColor(c); shapes.rect(x, y, w, h); return; }
        shapes.setColor(c);
        shapes.rect(x + r, y, w - 2 * r, h);
        shapes.rect(x, y + r, r, h - 2 * r);
        shapes.rect(x + w - r, y + r, r, h - 2 * r);
        int seg = Math.max(6, (int) (r * 1.5f));
        shapes.arc(x + r, y + r, r, 180f, 90f, seg);
        shapes.arc(x + w - r, y + r, r, 270f, 90f, seg);
        shapes.arc(x + w - r, y + h - r, r, 0f, 90f, seg);
        shapes.arc(x + r, y + h - r, r, 90f, 90f, seg);
    }

    /** A thin rounded bar filled to `fill` (0..1). */
    private void meter(float x, float y, float w, float h, float fill, Color c) {
        roundRect(x, y, w, h, h / 2f, HUD_TRACK);
        if (fill > 0.01f) roundRect(x, y, Math.max(h, w * MathUtils.clamp(fill, 0f, 1f)), h, h / 2f, c);
    }

    private static String sentence(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private void drawHud(float delta) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        float k = hudScale(h), m = 24f * k;
        hudMatrix.setToOrtho2D(0, 0, w, h);
        shapes.setProjectionMatrix(hudMatrix);
        batch.setProjectionMatrix(hudMatrix);
        if (Gdx.input.isKeyJustPressed(Input.Keys.F3)) debugHud = !debugHud;
        hintTime = Math.max(0f, hintTime - delta);
        if (statusTime > 0) statusTime -= delta;

        // Bars and chips first (shapes), then every word on top (one text pass).
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        float speedFill = board.speed / Math.max(1f, tunables.maxThrust);
        float sw = 220f * k, sx0 = w / 2f - sw / 2f, sy0 = m;
        meter(sx0, sy0, sw, 5f * k, speedFill, input.thrust ? MENU_ACCENT : HUD_MUTED);
        float panelY = h - m - (level != null ? 28f * k : 0f);   // a level's name sits above its panel
        if (dogfight != null && showMeters()) {
            float health = MathUtils.clamp(dogfight.hp / Math.max(1f, tunables.playerHp), 0f, 1f);
            float heat = MathUtils.clamp(dogfight.gun.heat / Math.max(0.01f, tunables.gunHeatTime), 0f, 1f);
            float bx = m + 64f * k, bw = 150f * k;   // clear of the widest label, "Health"
            meter(bx, panelY - 104f * k, bw, 7f * k, health, health > 0.35f ? HUD_GOOD : HUD_BAD);
            meter(bx, panelY - 128f * k, bw, 7f * k, heat, dogfight.gun.overheated() ? HUD_BAD : MENU_ACCENT);
        }
        float hintA = MathUtils.clamp(hintTime / 1.5f, 0f, 1f);
        if (hintA > 0f) keyChips(w, k, hintA, true);
        if (debugHud) roundRect(w - m - DEBUG_W * k - 8f * k, h - m - debugHeight(k) - 8f * k, DEBUG_W * k + 16f * k,
                debugHeight(k) + 16f * k, 8f * k, theme.hudDebug);
        shapes.end();

        batch.begin();
        fonts.begin(batch);
        // Speed (always) and altitude: bottom centre, above the speed bar.
        String spd = String.valueOf(Math.round(board.speed));
        float numW = fonts.width(fonts.display, spd, 46f * k);
        fonts.draw(batch, fonts.display, spd, w / 2f + numW / 2f - 26f * k, sy0 + 62f * k, 46f * k, HUD_TEXT, Align.right);
        fonts.draw(batch, fonts.ui, "m/s", w / 2f + numW / 2f - 20f * k, sy0 + 44f * k, 17f * k, HUD_MUTED, Align.left);
        // In the ceiling's band (where climbs start to flatten) the label says so, in the accent.
        boolean thin = tunables.ceiling > 0f && tunables.dogfight && board.altitude > tunables.ceiling - tunables.ceilingBand;
        fonts.draw(batch, fonts.ui, thin ? "ceiling " + Math.round(tunables.ceiling) + " m" : "alt", sx0 + sw + 16f * k, sy0 + 34f * k,
                14f * k, thin ? MENU_ACCENT : HUD_MUTED, Align.left);
        fonts.draw(batch, fonts.ui, Math.round(Math.max(0f, board.altitude - FlightModel.GROUND_CLEARANCE)) + " m",
                sx0 + sw + 16f * k, sy0 + 18f * k, 19f * k, thin ? MENU_ACCENT : HUD_TEXT, Align.left);
        if (Math.abs(board.slipDeg) >= 3f)
            fonts.draw(batch, fonts.ui, "slip " + Math.round(Math.abs(board.slipDeg)) + "°", sx0 - 16f * k, sy0 + 18f * k, 17f * k, HUD_MUTED, Align.right);

        if (race != null) drawRacePanel(m, panelY, k);
        if (endless != null) drawEndlessPanel(m, panelY, k);
        else if (dogfight != null) drawDogfightPanel(m, panelY, k);
        if (levelRun != null) {
            float oy = panelY - (race != null ? 128f : dogfight != null ? (showMeters() ? 152f : 76f) : 76f) * k;
            if (!levelRun.complete) {   // what to do (accent), then the rings left (green), each on its own short line
                String o = objective();
                if (!o.isEmpty()) { fonts.draw(batch, fonts.ui, o, m, oy, 16f * k, MENU_ACCENT, Align.left); oy -= 22f * k; }
                if (levelRun.heals.size > 0)
                    fonts.draw(batch, fonts.ui, "Mending rings: " + levelRun.healsLeft() + " left", m, oy, 16f * k, HUD_GOOD, Align.left);
            }
            drawLevelText(w, h, k, m, delta);
        }

        // The latest event, top centre, fading out over its last 0.6 s.
        if (statusTime > 0 && !status.isEmpty()) {
            float a = MathUtils.clamp(statusTime / 0.6f, 0f, 1f);
            fonts.draw(batch, fonts.display, sentence(status), w / 2f, h - m - 4f * k, 28f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, a), Align.center);
        }
        if (!Gdx.input.isCursorCatched() && shotPath == null && script == null)
            fonts.draw(batch, fonts.display, "Click to fly", w / 2f, h / 2f - 60f * k, 30f * k, HUD_TEXT, Align.center);
        if (hintA > 0f) keyChips(w, k, hintA, false);
        if (debugHud) drawDebugText(w, h, k, m);
        fonts.end(batch);
        batch.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    /** Lap clock (the hero), gate and distance, last and best laps: top left. */
    private void drawRacePanel(float x, float top, float k) {
        RaceTrack.Gate g = track.gates.get(race.next);
        int gate = race.next == 0 && race.timing ? track.gates.size : race.next + (race.timing ? 0 : 1);
        fonts.draw(batch, fonts.ui, "Lap", x, top, 16f * k, HUD_MUTED, Align.left);
        fonts.draw(batch, fonts.display, race.timing ? clock(race.lapTime(stepCount * STEP)) : "Ready", x, top - 18f * k, 46f * k, HUD_TEXT, Align.left);
        float gw = fonts.draw(batch, fonts.ui, "Gate " + gate + "/" + track.gates.size, x, top - 72f * k, 20f * k, HUD_TEXT, Align.left);
        fonts.draw(batch, fonts.ui, Math.round(g.centre.dst(board.pos)) + " m", x + gw + 12f * k, top - 72f * k, 20f * k, HUD_MUTED, Align.left);
        String times = "Last " + clock(race.lastLap) + "     Best " + clock(race.bestLap) + (levelPar > 0f ? "     Par " + clock(levelPar) : "");
        fonts.draw(batch, fonts.ui, race.timing ? times : "Fly through the green gate to start" + (levelPar > 0f ? "     Par " + clock(levelPar) : ""),
                x, top - 100f * k, 16f * k, HUD_MUTED, Align.left);
    }

    /** Why the player went down, as the banner (long) and the panel's headline say it. */
    private String downWhy(boolean full) {
        return dogfight.downCause == Dogfight.DOWN_RAM ? (full ? "Rammed by a pursuer" : "Rammed")
                : dogfight.downCause == Dogfight.DOWN_CRASH ? "Crashed" : "Shot down";
    }

    /** Wave or turret count (the hero), the clock, and the health and gun meters: top left. */
    private void drawDogfightPanel(float x, float top, float k) {
        String hero, sub;
        Color heroC = HUD_TEXT;
        boolean whole = level != null && (level.kind == Level.Kind.DOGFIGHT || level.relic == Level.Relic.HEIST);
        if (dogfight.dead && !dogfight.ceaseFire) { hero = downWhy(false); sub = whole ? "The level restarts" : "The wave restarts"; heroC = HUD_BAD; }
        else if (levelRun != null && levelRun.complete) {
            hero = "Complete";
            heroC = HUD_GOOD;
            sub = clock(levelRun.result) + "     Best " + clock(levelBest[level.number - 1]);
        } else if (dogfight.cleared && levelRun != null) {   // the heist: hunters down, the core still to bring home
            hero = "Hunters down";
            heroC = HUD_GOOD;
            sub = clock(levelRun.time);
        } else if (dogfight.wavesHeld) {
            hero = "Turrets " + dogfight.turretsAlive() + "/" + dogfight.turretCount();
            sub = clock(levelRun != null ? levelRun.time : dogfight.time);
        } else if (dogfight.cleared) {
            hero = "Cleared";
            heroC = HUD_GOOD;
            sub = clock(dogfight.lastTime) + "     Best " + clock(dogfight.best) + "     R to fly it again";
        } else if (tunables.pursuit) {
            hero = "Wave " + dogfight.wave + "/" + tunables.pursuitWaves;
            sub = dogfight.spawnPending ? "Next wave in " + (int) Math.ceil(dogfight.waveTimer) + " s"
                    : dogfight.pursuersAlive() + (dogfight.pursuersAlive() == 1 ? " pursuer left" : " pursuers left");
        } else {
            boolean balloons = dogfight.turretCount() == 0 && dogfight.balloonCount() > 0;
            hero = level != null && level.relic == Level.Relic.RELAYS
                    ? (levelRun.sealed(dogfight) ? "Relays " + levelRun.relaysLit() + "/" + levelRun.relays.size : "Seal broken")
                    : balloons ? "Balloons " + dogfight.balloonsAlive() + "/" + dogfight.balloonCount()
                    : "Turrets " + dogfight.turretsAlive() + "/" + dogfight.turretCount();
            float best = level != null ? levelBest[level.number - 1] : dogfight.best;
            sub = clock(levelRun != null ? levelRun.time : dogfight.time) + "     Best " + clock(best);
        }
        fonts.draw(batch, fonts.display, hero, x, top, 38f * k, heroC, Align.left);
        if (tunables.pursuit && !dogfight.dead && !dogfight.cleared && !dogfight.wavesHeld) sub += "     " + clock(levelRun != null ? levelRun.time : dogfight.time);
        fonts.draw(batch, fonts.ui, sub, x, top - 46f * k, 17f * k, HUD_MUTED, Align.left);
        drawMeterLabels(x, top, k);
    }

    /** Score and combo (the hero), the next gate, its distance and the best: top left, the meters under them. */
    private void drawEndlessPanel(float x, float top, float k) {
        if (dogfight.dead) {
            fonts.draw(batch, fonts.display, downWhy(false), x, top, 38f * k, HUD_BAD, Align.left);
            fonts.draw(batch, fonts.ui, "Combo lost     Score " + (int) endless.score, x, top - 46f * k, 17f * k, HUD_MUTED, Align.left);
            return;
        }
        fonts.draw(batch, fonts.ui, "Score", x, top, 16f * k, HUD_MUTED, Align.left);
        float sw = fonts.draw(batch, fonts.display, String.valueOf((int) endless.score), x, top - 18f * k, 38f * k, HUD_TEXT, Align.left);
        if (endless.combo > 1f) fonts.draw(batch, fonts.display, combo(endless.combo), x + sw + 14f * k, top - 18f * k, 38f * k, MENU_ACCENT, Align.left);
        RaceTrack.Gate g = endless.gate(endless.next);
        fonts.draw(batch, fonts.ui, "Gate " + (endless.next + 1) + "     " + Math.round(g.centre.dst(board.pos)) + " m     Best " + (int) endless.best,
                x, top - 64f * k, 17f * k, HUD_MUTED, Align.left);
        drawMeterLabels(x, top, k);
    }

    /** "x2.5", "x3": the combo as the panel and the flashes say it. */
    static String combo(float c) {
        return Math.abs(c - Math.round(c)) < 0.01f ? "x" + Math.round(c) : String.format(java.util.Locale.ROOT, "x%.1f", c);
    }

    /** The health and gun meters' labels (the bars are drawn in the shapes pass), while they show. */
    private void drawMeterLabels(float x, float top, float k) {
        if (!showMeters()) return;
        fonts.draw(batch, fonts.ui, "Health", x, top - 92f * k, 16f * k, HUD_MUTED, Align.left);
        boolean hot = dogfight.gun.overheated();
        fonts.draw(batch, fonts.ui, "Gun", x, top - 116f * k, 16f * k, hot ? HUD_BAD : HUD_MUTED, Align.left);
        if (hot) fonts.draw(batch, fonts.ui, "Overheated", x + 226f * k, top - 116f * k, 16f * k, HUD_BAD, Align.left);
    }

    /** Health and gun meters show while there is fighting to do (a heist keeps them until the core is home). */
    private boolean showMeters() {
        if (dogfight == null || dogfight.dead) return false;
        if (levelRun != null) return !levelRun.complete;
        return !dogfight.cleared;
    }

    /**
     * The controls, as key caps along the bottom left, for the first seconds of a flight. Called
     * twice: the caps in the shapes pass, their words in the text pass.
     */
    private static final String[][] KEYS_DOGFIGHT = {{"W", "Thrust"}, {"Mouse", "Roll and pitch"}, {"A D", "Carve"}, {"Wheel", "View"}, {"Click", "Fire"}, {"R", "Restart"}, {"Esc", "Menu"}},
            KEYS_RESTART = {{"W", "Thrust"}, {"Mouse", "Roll and pitch"}, {"A D", "Carve"}, {"Wheel", "View"}, {"R", "Restart"}, {"Esc", "Menu"}},
            KEYS_RESET = {{"W", "Thrust"}, {"Mouse", "Roll and pitch"}, {"A D", "Carve"}, {"Wheel", "View"}, {"R", "Reset"}, {"Esc", "Menu"}};

    private void keyChips(int w, float k, float alpha, boolean caps) {
        String[][] keys = dogfight != null ? KEYS_DOGFIGHT : race != null || level != null ? KEYS_RESTART : KEYS_RESET;
        float total = 0f;   // shrink the strip to fit a narrow window
        for (String[] kv : keys)
            total += fonts.width(fonts.ui, kv[0], 15f * k) + 23f * k + fonts.width(fonts.ui, kv[1], 16f * k) + 18f * k;
        float y = 24f * k + 84f * k;
        k *= Math.min(1f, (w - 48f * k) / total);
        float x = 24f * k, ch = 24f * k, gap = 18f * k;
        for (String[] kv : keys) {
            float kw = fonts.width(fonts.ui, kv[0], 15f * k) + 16f * k;
            if (caps) roundRect(x, y, kw, ch, 5f * k, tmpC.set(theme.hudChip).mul(1f, 1f, 1f, alpha));
            else {
                fonts.draw(batch, fonts.ui, kv[0], x + kw / 2f, y + ch - 4f * k, 15f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, alpha), Align.center);
            }
            float lw = fonts.width(fonts.ui, kv[1], 16f * k);
            if (!caps) fonts.draw(batch, fonts.ui, kv[1], x + kw + 7f * k, y + ch - 3f * k, 16f * k, tmpC.set(HUD_TEXT).mul(1f, 1f, 1f, alpha), Align.left);
            x += kw + 7f * k + lw + gap;
        }
    }

    private static final float DEBUG_W = 700f, DEBUG_LINE = 15f;

    /** The debug panel's height: three readout lines and the tunables six to a line. */
    private float debugHeight(float k) {
        int fields = ClassReflection.getFields(Tunables.class).length;
        return (3 + (fields + 5) / 6) * DEBUG_LINE * k;
    }

    /** F3: the flight readout, mouse calibration and every tunable, for playtest notes and screenshots (top right). */
    private void drawDebugText(int w, int h, float k, float m) {
        float x = w - m - DEBUG_W * k, y = h - m, size = 13f * k, line = DEBUG_LINE * k;
        m = x;
        String flags = (board.onGround ? "  GROUND" : "") + (input.thrust ? "  THRUST" : "") + (input.tail < 0 ? "  A" : input.tail > 0 ? "  D" : "");
        String[] head = {
                String.format("speed %.0f m/s   climb %+.0f m/s   alt %.0f m   pitch %+.0f   roll %+.0f   slip %.0f   resets %d   fps %d%s",
                        board.speed, board.climbRate, board.altitude - FlightModel.GROUND_CLEARANCE, board.pitchDeg, board.rollDeg,
                        board.slipDeg, resets, Gdx.graphics.getFramesPerSecond(), flags),
                String.format("mouse since R: x %.0f  y %.0f  (to the board: x %.0f)    %s  [F8 switch]",
                        mouseTravel, mouseTravelY, mouseApplied, mouse.mode()),
                "F5 reload tunables.json    F3 hide this"};
        for (String l : head) { fonts.draw(batch, fonts.ui, l, m, y, size, HUD_TEXT, Align.left); y -= line; }
        // libGDX's reflection, not java.lang.reflect, so the browser build can list them too.
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Field f : ClassReflection.getFields(Tunables.class)) {
            try {
                Object v = f.get(tunables);
                sb.append(f.getName()).append(' ').append(v instanceof Float ? trim((Float) v) : v);
            } catch (ReflectionException ignored) { }
            if (++n % 6 == 0) { fonts.draw(batch, fonts.ui, sb, m, y, size * 0.92f, HUD_MUTED, Align.left); y -= line; sb.setLength(0); }
            else sb.append("   ");
        }
        if (sb.length() > 0) fonts.draw(batch, fonts.ui, sb, m, y, size * 0.92f, HUD_MUTED, Align.left);
    }

    /**
     * The main menu over the dimmed, paused world (at boot: beside the demo flight): title, one row per choice (a level adds one line
     * on what it is; nothing else explains itself), the selected row lit with an accent bar, the
     * keys that aren't obvious along the bottom.
     */
    private void drawMenu() {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        menu.layout(w, h);
        float k = menu.scale, pad = 28f * k, r = 14f * k;
        hudMatrix.setToOrtho2D(0, 0, w, h);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(hudMatrix);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        if (menu.title) {   // the demo plays on the right: dim behind the panel only, fading out across the screen
            Color clear = tmpC.set(MENU_DIM.r, MENU_DIM.g, MENU_DIM.b, 0f);
            float edge = menu.panelX + menu.panelW;
            shapes.setColor(MENU_DIM);
            shapes.rect(0, 0, edge, h);
            shapes.rect(edge, 0, w - edge, h, MENU_DIM, clear, clear, MENU_DIM);
        } else {
            shapes.setColor(MENU_DIM);
            shapes.rect(0, 0, w, h);
        }
        roundRect(menu.panelX, menu.panelY, menu.panelW, menu.panelH, r, MENU_PANEL);
        float y0 = menu.rowY(menu.selected);
        roundRect(menu.panelX + 8f * k, y0 + 3f * k, menu.panelW - 16f * k, menu.rowH - 6f * k, 9f * k, MENU_ROW);
        roundRect(menu.panelX + 8f * k, y0 + 14f * k, 4f * k, menu.rowH - 28f * k, 2f * k, MENU_ACCENT);
        for (int i = 0; i < menu.items.size; i++) {   // sliders: a track, filled up to the knob
            MainMenu.Item item = menu.items.get(i);
            if (!MainMenu.isSlider(item)) continue;
            float cy = menu.rowY(i) + menu.rowH / 2f, th = 4f * k, knob = menu.stepX(item, menu.step(item));
            boolean lit = i == menu.selected;
            roundRect(menu.trackX0, cy - th / 2f, menu.trackX1 - menu.trackX0, th, th / 2f, tmpC.set(MENU_MUTED).mul(0.45f, 0.45f, 0.45f, 1f));
            roundRect(menu.trackX0, cy - th / 2f, Math.max(th, knob - menu.trackX0), th, th / 2f, lit ? MENU_ACCENT : MENU_MUTED);
            if (item == MainMenu.Item.SENSITIVITY) {
                shapes.setColor(MENU_MUTED);   // a tick at 100%, the tuned feel
                shapes.rect(menu.stepX(item, 0) - k, cy - 9f * k, 2f * k, 18f * k);
            }
            shapes.setColor(lit ? MENU_ACCENT : MENU_TEXT);
            shapes.circle(knob, cy, 8f * k, 20);
        }
        shapes.end();

        batch.setProjectionMatrix(hudMatrix);
        batch.begin();
        fonts.begin(batch);
        fonts.outline(0f);   // on the panel, no outline needed
        float left = menu.panelX + pad, top = menu.panelY + menu.panelH;
        int doneCount = 0;
        for (boolean d : menu.done) if (d) doneCount++;
        fonts.draw(batch, fonts.display, menu.levelsPage ? "Campaign" : menu.ikPage ? "IK test" : "Relic Rider", left - 2f * k, top - 18f * k, 50f * k, MENU_TEXT, Align.left);
        // Every row's texts share one baseline (sizes differ, so each is drawn at baseline + its cap height); a level's
        // name and blurb are one block centred in the row. Levels hang their number left of a column the name and blurb
        // share, and right-align the status (best, new, locked) at the edge with the look left-aligned in a column before it.
        float nameS = 22f * k, smallS = 15f * k, valueS = 18f * k, lineStep = 23f * k, right = menu.panelX + menu.panelW - pad;
        float capName = fonts.capHeight(fonts.ui, nameS);
        float numW = 0f, statusW = 0f, lookW = 0f;
        for (int li = 0; li < Level.ALL.length; li++) {
            numW = Math.max(numW, fonts.width(fonts.ui, Integer.toString(Level.ALL[li].number), nameS));
            statusW = Math.max(statusW, fonts.width(fonts.ui, levelStatus(li), smallS));
            lookW = Math.max(lookW, fonts.width(fonts.ui, Level.ALL[li].look.label, smallS));
        }
        float nameX = left + numW + 12f * k, lookX = right - statusW - 18f * k - lookW;
        for (int i = 0; i < menu.items.size; i++) {
            MainMenu.Item item = menu.items.get(i);
            GameMode md = MainMenu.modeOf(item);
            int li = menu.levelAt(i);
            Level lv = li >= 0 ? Level.ALL[li] : null;
            boolean locked = lv != null && !menu.isUnlocked(li);
            boolean slider = MainMenu.isSlider(item), sel = i == menu.selected;
            int ci = menu.clipAt(i);
            String name = lv != null ? lv.name : md != null ? md.label
                    : ci >= 0 ? (menu.isSequence(ci) ? "All, with transitions" : Surfer.LABELS[ci])
                    : item == MainMenu.Item.ORBIT ? "360 view"
                    : item == MainMenu.Item.IK_FLY ? "Fly, close view"
                    : item == MainMenu.Item.IK_TEST ? "IK test" : item == MainMenu.Item.RESUME ? "Resume"
                    : item == MainMenu.Item.CAMPAIGN ? "Campaign" : item == MainMenu.Item.BACK ? "Back"
                    : item == MainMenu.Item.SENSITIVITY ? "Mouse sensitivity"
                    : item == MainMenu.Item.VOLUME ? "Volume"
                    : item == MainMenu.Item.MUSIC ? "Music" : item == MainMenu.Item.EFFECTS ? "Effects" : "Quit";
            String blurb = lv != null ? lv.blurb : null;   // only levels say what they are; settings speak for themselves
            float mid = menu.rowY(i) + menu.rowH / 2f;
            float base = blurb != null ? mid + (lineStep - capName) / 2f : mid - capName / 2f;   // the name's baseline
            Color nameC = locked ? MENU_MUTED : sel ? MENU_ACCENT : MENU_TEXT;
            if (lv != null) fonts.draw(batch, fonts.ui, Integer.toString(lv.number), left + numW, fonts.onBaseline(fonts.ui, base, nameS), nameS, nameC, Align.right);
            fonts.draw(batch, fonts.ui, name, lv != null ? nameX : left, fonts.onBaseline(fonts.ui, base, nameS), nameS, nameC, Align.left);
            if (blurb != null) fonts.draw(batch, fonts.ui, blurb, nameX, fonts.onBaseline(fonts.ui, base - lineStep, smallS), smallS, MENU_MUTED, Align.left);
            if (slider) fonts.draw(batch, fonts.ui, menu.sliderLabel(item), menu.trackX1 + 16f * k,
                    fonts.onBaseline(fonts.ui, base, valueS), valueS, sel ? MENU_ACCENT : MENU_TEXT, Align.left);
            float valueW = 0f;   // a choice's "<   value   >" at the right; a tag sits left of it
            if (MainMenu.isChoice(item) || MainMenu.carriesLook(item)) {
                String v = "<   " + menu.valueLabel(item) + "   >";
                fonts.draw(batch, fonts.ui, v, right, fonts.onBaseline(fonts.ui, base, valueS), valueS, sel ? MENU_ACCENT : MENU_TEXT, Align.right);
                valueW = fonts.width(fonts.ui, v, valueS) + 20f * k;
            }
            if (lv != null) {
                Color tagC = !locked && !menu.done[li] ? MENU_ACCENT : MENU_MUTED;
                fonts.draw(batch, fonts.ui, levelStatus(li), right, fonts.onBaseline(fonts.ui, base, smallS), smallS, tagC, Align.right);
                fonts.draw(batch, fonts.ui, lv.look.label, lookX, fonts.onBaseline(fonts.ui, base, smallS), smallS, tagC, Align.left);
                if (li == menu.playingLevel) fonts.draw(batch, fonts.ui, "flying now", lookX - 18f * k, fonts.onBaseline(fonts.ui, base, smallS), smallS, tagC, Align.right);
                continue;
            }
            String tag = md != null ? (md == menu.playing ? "flying now" : "")
                    : item == MainMenu.Item.CAMPAIGN ? (menu.playingLevel >= 0 ? "flying now     " : "") + doneCount + "/" + Level.ALL.length + " done"
                    : ci >= 0 ? (ci == ikClip ? "playing     " : "") + (surfer == null ? ""
                            : menu.isSequence(ci) ? (ci == ikClip ? Surfer.LABELS[ikPlay].toLowerCase(java.util.Locale.ROOT) : "loop")
                            : surfer.loops(ci) || ci == Surfer.FLIP ? String.format(java.util.Locale.ROOT, "%.1f s loop", surfer.duration(ci)) : "pose")
                    : "";
            if (!tag.isEmpty()) fonts.draw(batch, fonts.ui, tag, right - valueW, fonts.onBaseline(fonts.ui, base, smallS), smallS, MENU_MUTED, Align.right);
        }
        String keys = MainMenu.isSlider(menu.current()) ? "Left/Right to set"
                : MainMenu.isChoice(menu.current()) ? "Left/Right to change"
                : MainMenu.carriesLook(menu.current()) ? "Enter to fly     Left/Right: look"
                : menu.levelsPage ? "1-9 or Enter to fly     Esc back"
                : menu.ikPage ? "Up/Down to pick, Enter to replay     Esc back"
                : "Enter to fly";
        fonts.draw(batch, fonts.ui, keys + (inGame && !menu.levelsPage && !menu.ikPage ? "     Esc to resume" : ""), left, menu.panelY + menu.footerH / 2f + 9f * k, 15f * k, MENU_MUTED, Align.left);
        fonts.outline(0.55f);
        fonts.end(batch);
        batch.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    /** A level's status on the campaign page: its best time, "new" once unlocked, else "locked". */
    private String levelStatus(int li) {
        return !menu.isUnlocked(li) ? "locked" : menu.done[li] ? "best " + clock(levelBest[li]) : "new";
    }

    private static final StringBuilder clockText = new StringBuilder(12);

    /** m:ss.cc from whole centiseconds: no locale (a German system wrote 1:05,23), no 0:60.00, no format per frame. */
    static String clock(float s) {
        if (s < 0) return "\u2014";
        int cs = Math.round(s * 100f), sec = cs / 100 % 60, c = cs % 100;
        StringBuilder b = clockText;
        b.setLength(0);
        b.append(cs / 6000).append(':');
        if (sec < 10) b.append('0');
        b.append(sec).append('.');
        if (c < 10) b.append('0');
        return b.append(c).toString();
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
        if (zoomUnsaved > 0f) prefs.flush();
        if (wind != null) wind.dispose();
        if (music != null) music.dispose();
        modelBatch.dispose();
        sky.dispose();
        billboards.dispose();
        trails.dispose();
        vignette.dispose();
        white.dispose();
        for (Model m : models) m.dispose();
        for (Model m : worldModels) m.dispose();
        if (kitScenery != null) kitScenery.dispose();
        if (surferView != null) surferView.dispose();
        if (surferSkin != null) surferSkin.dispose();
        if (hairView != null) hairView.dispose();
        if (hairAtlas != null) hairAtlas.dispose();
        for (Model m : ringModels) m.dispose();
        checker.dispose();
        batch.dispose();
        if (shapes != null) shapes.dispose();
        fonts.dispose();
    }
}
