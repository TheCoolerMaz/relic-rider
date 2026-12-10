package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g3d.Environment;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;

/**
 * The surfer on the board (assets/models/surfer.skin, art/surfer/export_surfer.py) and her hair: loaded, posed each
 * frame (in flight from the bank and climb, on the IK test page its clips) and drawn; plus the IK test's two views
 * (its page's close framing and the close view in flight). Without the file nothing loads and the code-built rider stays.
 */
final class SurferRig implements Disposable {
    /** Null when the file didn't load. */
    Surfer surfer;
    private SurferView view;
    /** Her baked skin texture (models/surfer_skin.png), or null. */
    private Texture skin, hairAtlas;
    /** Her hair (models/surfer.hair, art/surfer/export_hair.py): the pigtails on chains in the airflow. Null without the file. */
    private Hair hair;
    private HairView hairView;
    private final Vector3 hairGravity = new Vector3(), hairAir = new Vector3();
    /** Clock of the surfer's clips; the pitch she leans into (-1..1, + nose up); her lean. */
    private float time, pitch, lean;
    /**
     * The IK test: the row playing (a clip, or Surfer.CLIPS.length for all of them in turn), the clip on screen
     * and its clock, the clip it fades from (-1: none) and where that one stopped, the fade's clock, the idle
     * layer's clock, the step of the run through all clips, and the 360 view's angle.
     */
    int ikClip = -1;
    private int ikPlay = Surfer.STANCE, ikFrom = -1, ikStep;
    private float ikTime, ikFromTime, ikFade, ikIdle;
    /** Captures (-Pmenu=ik<n>@<s>): the page's clip starts this far in. */
    float ikShotTime;
    float ikOrbit;
    /**
     * The IK test's close view in flight (designer, 2026-12-09: fly with mouse and keys, change the angle): the
     * camera held on the rider in the board's frame, turned round her by the arrow keys (yaw, rise in degrees),
     * the wheel scaling its distance. Esc goes back to the IK test page.
     */
    boolean ikFly;
    float ikFlyYaw, ikFlyRise = 12f, ikFlyDist = 1f;
    /** Cross-fade between clips (s); a flip on its own row waits this long in the stance before it goes again. */
    private static final float IK_FADE = 0.35f, IK_FLIP_GAP = 0.6f;
    /** The run through all clips: clip, seconds held (the flip: its length). */
    private static final int[] IK_SEQ = {Surfer.STANCE, Surfer.RIGHT, Surfer.STANCE, Surfer.LEFT, Surfer.STANCE, Surfer.UP,
            Surfer.DOWN, Surfer.STANCE, Surfer.FLIP, Surfer.STANCE};
    private static final float[] IK_HOLD = {2f, 1.6f, 1.2f, 1.6f, 1.2f, 1.6f, 1.6f, 1.2f, -1f, 1.5f};
    private final Vector3 lastVel = new Vector3(), boardAccel = new Vector3(), noseV = new Vector3();
    private final Quaternion invRot = new Quaternion();

    boolean loaded() { return surfer != null; }

    /** The surfer's file, if there is one, in the look's colours (her baked skin, if it loaded, wears its own). */
    void load(Theme theme) {
        FileHandle f = Gdx.files.internal("models/surfer.skin");
        try {
            if (!f.exists()) throw new IllegalStateException("no " + f.path());
            surfer = new Surfer(f.readBytes());
            // her baked skin (art/surfer/bake_skin.py): drawn in its own colours; without it, the theme's
            FileHandle t = Gdx.files.internal("models/surfer_skin.png");
            if (surfer.uv != null && t.exists()) {
                skin = new Texture(t, true);
                skin.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
            }
            view = new SurferView(surfer, skin);
            view.paint(theme.suit, theme.skin);
            loadHair();
        } catch (RuntimeException e) {
            Gdx.app.log("RelicRider", "surfer not loaded, the old rider stays: " + e.getMessage());
            surfer = null;
            view = null;
        }
    }

    private void loadHair() {
        FileHandle f = Gdx.files.internal("models/surfer.hair"), t = Gdx.files.internal("models/surfer_hair.png");
        if (!f.exists() || !t.exists()) return;
        try {
            hair = new Hair(f.readBytes());
            hairAtlas = new Texture(t, true);
            hairAtlas.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
            hairView = new HairView(hair, surfer, hairAtlas);
        } catch (RuntimeException e) {
            Gdx.app.log("RelicRider", "hair not loaded: " + e.getMessage());
            hair = null;
            hairView = null;
        }
    }

    /** The look's suit and skin (her baked skin keeps its own). */
    void paint(Theme t) { if (view != null) view.paint(t.suit, t.skin); }

    /**
     * Pose the surfer: the IK test's clip while its page is open (`ikPage`, even over a paused flight), else in flight
     * the stance leaning into the turn and the pitch (the nose's climb), feet on the deck by IK, the soft parts on
     * springs driven by the board's acceleration. `drawRot` is the drawn pose, `up` the local up there.
     */
    void update(float delta, MainMenu menu, boolean ikPage, boolean paused, FlightModel board, BoardInput input,
                Quaternion drawRot, Vector3 up, Tunables tunables) {
        if (surfer == null) return;
        if (ikPage) {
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
            if (paused) return;
            time += delta;
            noseV.set(0, 0, -1).mul(drawRot);
            float rise = MathUtils.clamp(noseV.dot(up), -1f, 1f);
            float elev = MathUtils.atan2(rise, (float) Math.sqrt(1f - rise * rise)) * MathUtils.radDeg;
            // held banks and climbs hold their poses (Surfer.flightLean / flightPitch), eased in over ~0.17 s
            float ease = 1f - (float) Math.exp(-6f * delta);
            lean += (Surfer.flightLean(board.rollDeg, input.tail) - lean) * ease;
            pitch += (Surfer.flightPitch(elev) - pitch) * ease;
            surfer.poseFlight(time, lean, pitch);
            // the board's acceleration, in its own frame
            if (delta > 0f) boardAccel.set(board.vel).sub(lastVel).scl(1f / delta).mul(invRot.set(drawRot).conjugate());
            lastVel.set(board.vel);
            surfer.jiggle(delta, boardAccel);
            if (hair != null) {
                // in board space: gravity as it differs from the rest pose's, and the air streaming past (minus the board's velocity)
                invRot.set(drawRot).conjugate();
                hairGravity.set(up).scl(-9.81f).mul(invRot).add(0f, 9.81f, 0f);
                hairAir.set(board.vel).scl(-1f).mul(invRot);
                hair.update(surfer, delta, hairGravity, boardAccel, hairAir, tunables);
            }
        }
        view.upload();
        if (hairView != null) hairView.upload();
    }

    /** Onto the board's transform; the IK test's flip carries the board (the board bone's move from rest). */
    void place(Matrix4 boardTransform) {
        if (view == null) return;
        view.inst.transform.set(boardTransform);
        if (hairView != null) hairView.inst.transform.set(boardTransform);
        if (ikClip >= 0) boardTransform.mul(surfer.skin[0]);
    }

    /** Her and her hair (inside modelBatch.begin/end). */
    void render(ModelBatch modelBatch, Environment env) {
        if (view != null) modelBatch.render(view.inst, env);
        if (hairView != null) modelBatch.render(hairView.inst, env);
    }

    /** True while the IK test's page is playing a clip (it has a pick to play again). */
    boolean canReplay() { return surfer != null && ikClip >= 0; }

    /** Enter on the IK test's clip row: the pick again, faded in from where it is. */
    void replay(MainMenu menu) {
        ikStep = 0;
        ikSwitch(menu.isSequence(ikClip) ? IK_SEQ[0] : ikClip);
    }

    /** The IK test page's tag for clip row `ci`: playing, its length, or the clip the run through all is on. */
    String clipTag(int ci, boolean sequence) {
        return (ci == ikClip ? "playing     " : "") + (surfer == null ? ""
                : sequence ? (ci == ikClip ? Surfer.LABELS[ikPlay].toLowerCase(java.util.Locale.ROOT) : "loop")
                : surfer.loops(ci) || ci == Surfer.FLIP ? String.format(java.util.Locale.ROOT, "%.1f s loop", surfer.duration(ci)) : "pose");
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

    /** The close view's arrow keys: left/right turn it round her, up/down raise and lower it. */
    void steerClose(float delta) {
        float turn = 90f * delta, rise = 60f * delta;
        if (Gdx.input.isKeyPressed(Input.Keys.LEFT)) ikFlyYaw -= turn;
        if (Gdx.input.isKeyPressed(Input.Keys.RIGHT)) ikFlyYaw += turn;
        if (Gdx.input.isKeyPressed(Input.Keys.UP)) ikFlyRise = Math.min(80f, ikFlyRise + rise);
        if (Gdx.input.isKeyPressed(Input.Keys.DOWN)) ikFlyRise = Math.max(-40f, ikFlyRise - rise);
    }

    /**
     * The close view in flight: from the side she faces and a little ahead (the IK test's angle) turned by
     * ikFlyYaw about the deck's normal and raised by ikFlyRise, in the board's frame, so she stays put in
     * the middle of the screen while the world turns round her.
     */
    void frameClose(PerspectiveCamera cam, Matrix4 bt, Quaternion drawRot) {
        float yaw = MathUtils.atan2(-2.0f, 3.4f) * MathUtils.radDeg + ikFlyYaw, r = 4.0f * ikFlyDist;
        float cr = MathUtils.cosDeg(ikFlyRise);
        Vector3 at = new Vector3(0f, 0.75f, -0.2f);
        Vector3 eye = new Vector3(cr * MathUtils.cosDeg(yaw), MathUtils.sinDeg(ikFlyRise), cr * MathUtils.sinDeg(yaw)).scl(r).add(at).mul(bt);
        at.mul(bt);
        Vector3 boardUp = new Vector3(0f, 1f, 0f).mul(invRot.set(drawRot)).nor();   // model-space +Y, the deck's normal
        cam.position.set(eye);
        cam.direction.set(at).sub(eye).nor();
        cam.up.set(boardUp).mulAdd(cam.direction, -boardUp.dot(cam.direction)).nor();
        cam.update();
    }

    /**
     * The IK test's view: close on the rider from the side she faces and a little ahead, the board level in
     * the frame, the rider in the middle of the space right of the panel.
     */
    void framePage(PerspectiveCamera cam, Matrix4 bt, Quaternion drawRot, MainMenu menu) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        if (w <= 0 || h <= 0) return;
        // the 360 view: round the rider about the deck's normal, a turn every 12 s
        Vector3 eye = new Vector3(3.4f, 1.5f, -2.2f).sub(0f, 0.75f, -0.2f).rotate(ikOrbit, 0f, 1f, 0f).add(0f, 0.75f, -0.2f).mul(bt);
        Vector3 at = new Vector3(0f, 0.75f, -0.2f).mul(bt);
        Vector3 boardUp = new Vector3(0f, 1f, 0f).mul(invRot.set(drawRot)).nor();   // model-space +Y, the deck's normal
        cam.position.set(eye);
        cam.direction.set(at).sub(eye).nor();
        cam.up.set(boardUp).mulAdd(cam.direction, -boardUp.dot(cam.direction)).nor();
        menu.layout(w, h);
        float x = (menu.panelX + menu.panelW + w) / 2f;
        float ndc = MathUtils.clamp(2f * x / w - 1f, 0f, 0.8f);
        float halfV = cam.fieldOfView * 0.5f * MathUtils.degRad;
        float tanHalfH = (float) Math.tan(halfV) * w / (float) h;
        cam.direction.rotate(cam.up, MathUtils.atan2(ndc * tanHalfH, 1f) * MathUtils.radDeg).nor();
        cam.update();
    }

    @Override public void dispose() {
        if (view != null) view.dispose();
        if (skin != null) skin.dispose();
        if (hairView != null) hairView.dispose();
        if (hairAtlas != null) hairAtlas.dispose();
    }
}
