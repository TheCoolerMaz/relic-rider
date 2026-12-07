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
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.ScreenUtils;
import java.lang.reflect.Field;
import java.util.zip.Deflater;

/** Boots straight into flight. Greybox everything; the flight model is what is under test. */
public final class SkySurfGame extends ApplicationAdapter {
    private static final float STEP = 1f / 60f;
    private static final float TILE = 20f;   // metres per checker texture repeat
    private static final Color SKY = new Color(0.62f, 0.75f, 0.90f, 1f);

    private Tunables tunables = new Tunables();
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
    private final Array<Model> models = new Array<>();
    private final Array<ModelInstance> scenery = new Array<>();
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
        world = new SkyWorld(7L);
        board.reset(tunables);
        snapshot();

        modelBatch = new ModelBatch();
        env = new Environment();
        env.set(new ColorAttribute(ColorAttribute.AmbientLight, 0.55f, 0.58f, 0.65f, 1f));
        env.set(new ColorAttribute(ColorAttribute.Fog, SKY));
        env.add(new DirectionalLight().set(0.75f, 0.75f, 0.7f, -0.4f, -1f, -0.3f));
        chase = new ChaseCamera(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        buildModels();

        batch = new SpriteBatch();
        font = new BitmapFont();

        if (shotPath == null) {
            try { wind = new WindAudio(); } catch (Throwable e) { Gdx.app.error("SkySurf", "no audio: " + e); }
            if (script == null) Gdx.input.setCursorCatched(true);   // scripted runs leave the mouse alone
        }
        Gdx.input.setInputProcessor(new InputAdapter() {
            @Override public boolean keyDown(int key) {
                if (key == Input.Keys.ESCAPE) Gdx.input.setCursorCatched(false);
                return true;
            }
            @Override public boolean touchDown(int x, int y, int pointer, int button) {
                if (shotPath == null && script == null) Gdx.input.setCursorCatched(true);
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
            flash("tunables reloaded");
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
        // A grid, not one quad: DefaultShader fogs per vertex, so a 4-corner plane would be
        // fully fogged everywhere. UVs are in tiles so the texture lines up across cells.
        float g = 2000f, cell = 50f;
        mb.begin();
        MeshPartBuilder gp = mb.part("ground", GL20.GL_TRIANGLES, pn | Usage.TextureCoordinates,
                new Material(TextureAttribute.createDiffuse(checker), noCull));
        for (float x = -g; x < g; x += cell) {
            for (float z = -g; z < g; z += cell) {
                gp.setUVRange(x / TILE, (z + cell) / TILE, (x + cell) / TILE, z / TILE);
                gp.rect(x, 0, z + cell, x + cell, 0, z + cell, x + cell, 0, z, x, 0, z, 0, 1, 0);
            }
        }
        Model groundModel = mb.end();
        models.add(groundModel);
        ground = new ModelInstance(groundModel);

        // Pillars: one unit box, scaled per instance, slightly varied in colour.
        Model box = mb.createBox(1, 1, 1, new Material(ColorAttribute.createDiffuse(Color.WHITE)), pn);
        models.add(box);
        Vector3 c = new Vector3(), d = new Vector3();
        int i = 0;
        for (BoundingBox b : world.pillars) {
            ModelInstance inst = new ModelInstance(box);
            b.getCenter(c); b.getDimensions(d);
            inst.transform.setToTranslation(c).scale(d.x, d.y, d.z);
            float v = 0.55f + 0.15f * MathUtils.sin(i++ * 2.39f);
            inst.materials.get(0).set(ColorAttribute.createDiffuse(v, v * 0.95f, v * 1.05f, 1f));
            scenery.add(inst);
        }

        // Rings: flat annuli, visible from both sides.
        mb.begin();
        MeshPartBuilder rp = mb.part("ring", GL20.GL_TRIANGLES, pn,
                new Material(ColorAttribute.createDiffuse(1f, 0.55f, 0.15f, 1f), noCull));
        EllipseShapeBuilder.build(rp, SkyWorld.RING_OUTER * 2, SkyWorld.RING_OUTER * 2,
                SkyWorld.RING_INNER * 2, SkyWorld.RING_INNER * 2, 40, Vector3.Zero, Vector3.Z);
        Model ring = mb.end();
        models.add(ring);
        for (Matrix4 m : world.rings) {
            ModelInstance inst = new ModelInstance(ring);
            inst.transform.set(m);
            scenery.add(inst);
        }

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

        // Drop shadow: the cheapest altitude cue there is.
        mb.begin();
        MeshPartBuilder sp = mb.part("shadow", GL20.GL_TRIANGLES, pn, new Material(
                ColorAttribute.createDiffuse(Color.BLACK), new BlendingAttribute(0.4f),
                new DepthTestAttribute(GL20.GL_LEQUAL, false), noCull));
        EllipseShapeBuilder.build(sp, 1.26f, 2.64f, 24, Vector3.Zero, Vector3.Y);
        Model shadowModel = mb.end();
        models.add(shadowModel);
        shadow = new ModelInstance(shadowModel);
    }

    private void snapshot() { prevPos.set(board.pos); prevRot.set(board.rot); }

    private void gatherInput() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.F5)) reloadTunables();
        if (Gdx.input.isKeyJustPressed(Input.Keys.R)) resetBoard("reset");
        if (Gdx.input.isCursorCatched()) {
            pendingMouseX += Gdx.input.getDeltaX();
            pendingMouseY -= Gdx.input.getDeltaY();   // screen y grows downward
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
        board.reset(tunables);
        snapshot();
        chase.snap();
        resets++;
        flash(why);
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
            else if (world.hitsPillar(board.pos, 0.6f)) resetBoard("hit a pillar");
            accumulator -= STEP;
        }
        float alpha = shotPath != null ? 1f : accumulator / STEP;
        drawPos.set(prevPos).lerp(board.pos, alpha);
        drawRot.set(prevRot).slerp(board.rot, alpha);

        chase.update(drawPos, drawRot, board.speed, tunables, delta);
        if (wind != null) wind.setSpeed(board.speed);

        boardInst.transform.set(drawPos, drawRot).rotate(Vector3.Z, -board.lean * MathUtils.radDeg);   // lean into the slide
        shadow.transform.setToTranslation(drawPos.x, 0.05f, drawPos.z)
                .rotate(Vector3.Y, yawDeg(drawRot));
        ((BlendingAttribute) shadow.materials.get(0).get(BlendingAttribute.Type)).opacity =
                0.45f * MathUtils.clamp(1f - drawPos.y / 150f, 0f, 1f);
        ground.transform.setToTranslation(MathUtils.floor(drawPos.x / TILE) * TILE, 0,
                MathUtils.floor(drawPos.z / TILE) * TILE);

        ScreenUtils.clear(SKY, true);
        modelBatch.begin(chase.cam);
        modelBatch.render(ground, env);
        modelBatch.render(scenery, env);
        modelBatch.render(boardInst, env);
        modelBatch.render(shadow);
        modelBatch.end();
        drawHud(delta);

        if (shotPath != null && stepCount >= shotStep) {
            saveFrame(Gdx.files.absolute(shotPath));
            Gdx.app.log("SkySurf", "shot saved " + shotPath);
            Gdx.app.exit();
        }
    }

    private final Vector3 yawTmp = new Vector3();
    private float yawDeg(Quaternion q) {
        yawTmp.set(0, 0, -1).mul(q);
        return MathUtils.atan2(-yawTmp.x, -yawTmp.z) * MathUtils.radDeg;
    }

    private void drawHud(float delta) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        hudMatrix.setToOrtho2D(0, 0, w, h);
        batch.setProjectionMatrix(hudMatrix);
        batch.begin();
        font.setColor(Color.BLACK);
        String flags = (board.onGround ? "  GROUND" : "")
                + (input.thrust ? "  THRUST" : "") + (input.tail < 0 ? "  A" : input.tail > 0 ? "  D" : "");
        font.draw(batch, String.format("speed %.0f m/s   climb %+.0f m/s   alt %.0f m   pitch %+.0f   roll %+.0f   slide %+.0f   resets %d   fps %d%s",
                board.speed, board.climbRate, board.pos.y - FlightModel.GROUND_CLEARANCE, board.pitchDeg, board.rollDeg, board.slide,
                resets, Gdx.graphics.getFramesPerSecond(), flags), 10, h - 10);
        font.draw(batch, "W thrust   mouse roll/pitch   A/D slide (hold to carve)   R reset   F5 reload tunables.json   Esc free mouse"
                + (Gdx.input.isCursorCatched() || shotPath != null ? "" : "   (click to grab mouse)"), 10, h - 30);
        if (statusTime > 0) {
            statusTime -= delta;
            font.draw(batch, status, 10, h - 50);
        }
        // Every tunable, bottom-left, so a playtest screenshot records the numbers in use.
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Field f : Tunables.class.getFields()) {
            try {
                Object v = f.get(tunables);
                sb.append(f.getName()).append(' ').append(v instanceof Float ? trim((Float) v) : v);
            } catch (IllegalAccessException ignored) { }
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
        checker.dispose();
        batch.dispose();
        font.dispose();
    }
}
