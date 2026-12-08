package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.glutils.ImmediateModeRenderer20;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;

/**
 * Motion lines: contrails, vapour ribbons off two points {@link #CONTRAIL_OUT} m out either side of the
 * tail (wingtip vortices of a board with no wings), faint in straight flight and stronger
 * while a turn bleeds speed (banks, pulls, A/D carves and skids: {@link FlightModel#turnShed}, see
 * {@link #bleed}), and the carving rail drawing its line while A/D holds the board on edge ({@link #railLine}); carve streaks, lines in the air
 * that appear while a turn bleeds speed; and wind streaks: short lines fixed in the air around the camera, each stretched
 * along the board's motion, which fade in from {@link #STREAK_FROM} m/s. They show speed without
 * the camera shaking or the FOV moving any further. Camera-facing strips, blended, depth-tested
 * against the world, writing no depth.
 */
public final class Trails implements Disposable {
    static final int SAMPLES = 128;   // one per frame: LIFE s of trail up to ~150 fps
    static final float LIFE = 0.85f;
    /** Vapour: a faint base in straight flight; the shed's share fills in from SHED_FROM to SHED_FULL m/s^2. */
    static final float VAPOUR_BASE = 0.15f, SHED_FROM = 4f, SHED_FULL = 80f;
    static final float STREAK_FROM = 110f, STREAK_FULL = 280f;
    private static final int STREAKS = 70, CARVE = 50;
    /**
     * Where the streaks are born, as a share of the way from the middle of the view (the rider) to
     * its edge (an ellipse fitted to the frame): from halfway out, so they frame the rider instead
     * of ringing the rider. Fixed in the air, they then sweep outward and are reborn once off screen.
     */
    static final float RING_IN = 0.5f, RING_OUT = 1f, CARVE_OUT = 0.9f, OFF_SCREEN = 1.05f;

    private final ImmediateModeRenderer20 imm = new ImmediateModeRenderer20(4 * (2 * SAMPLES * 3) + (STREAKS + CARVE) * 6 + 64, false, true, 0);
    /**
     * Contrail sources, m out either side of the tail in the board's frame (designer, 2026-12-07: from halfway
     * between the rider and the screen's side edge, not a tight ring round the rider). At cruise the
     * chase camera sees the tail {@link #TAIL_DEPTH} m ahead with an 82 deg FOV (16:9: tan of half the
     * width 1.55), so the edge is 9 m out there and 4.5 m is halfway; at a standstill (70 deg) it is 0.6
     * of the way. From the old rail tips (0.17 m) the ribbons ran straight back into the camera and barely
     * showed; out here they sweep from mid-screen past the sides of the view, and roll with the board.
     */
    static final float CONTRAIL_OUT = 4.5f;
    /** Camera to tail along the view at the default camDistance 7: the tail is 1.2 m behind the board's middle. */
    static final float TAIL_DEPTH = 7f - Meshes.TAIL_Z;
    private final Vector3[] tips = {new Vector3(-CONTRAIL_OUT, 0.03f, Meshes.TAIL_Z), new Vector3(CONTRAIL_OUT, 0.03f, Meshes.TAIL_Z)};
    private final float[][] px = new float[2][SAMPLES * 3];
    private final float[] age = new float[SAMPLES];
    private final float[][] strength = new float[2][SAMPLES];   // per rail: the carving rail draws its line
    private int head, count;
    private float shed;   // turnShed, smoothed: one step's value is noisy
    private float carveK; // bleed(speed, shed) as last recorded, or the boost burst
    private float burst;  // 1 at a ring boost, gone in BURST s
    static final float BURST = 0.5f;

    /** A ring boost: a rush of carve streaks for BURST s, whatever the turn. */
    public void burst() { burst = 1f; }
    private final Vector3[] streak = new Vector3[STREAKS], carve = new Vector3[CARVE];
    private final RandomXS128 rng = new RandomXS128(17);
    private final Vector3 a = new Vector3(), b = new Vector3(), side = new Vector3(), view = new Vector3(), tmp = new Vector3();
    private final Vector3 right = new Vector3();
    private float tanH, tanV;

    public Trails() {
        for (int i = 0; i < STREAKS; i++) streak[i] = new Vector3(Float.NaN, 0, 0);
        for (int i = 0; i < CARVE; i++) carve[i] = new Vector3(Float.NaN, 0, 0);
    }

    public void clear() {
        count = 0; shed = 0; burst = 0;
        for (Vector3 s : streak) s.x = Float.NaN;
        for (Vector3 s : carve) s.x = Float.NaN;
    }

    /**
     * How hard a turn is bleeding speed, 0..1, at `speed` m/s while turns cost `shed` m/s^2: the
     * carve streaks' strength. Measured at the 320 m/s cruise (FlightModel, turnDrag 0.25):
     * straight 0 -> 0; held A/D carve 19 -> ~0.45 (skid alone 24 -> ~0.5); 20 deg bank 28 -> ~0.55; 45 deg bank 68 -> ~0.9;
     * knife edge 122 and hard pulls -> 1. Needs airflow: none below 40 m/s, full from 160.
     */
    static float bleed(float speed, float shed) {
        float air = MathUtils.clamp((speed - 40f) / 120f, 0f, 1f);
        return air * (float) Math.sqrt(MathUtils.clamp((shed - SHED_FROM) / (SHED_FULL - SHED_FROM), 0f, 1f));
    }

    /** Rail vapour strength 0..1: a faint base in straight flight at speed, the rest from {@link #bleed}. */
    static float vapour(float speed, float shed) {
        float air = MathUtils.clamp((speed - 40f) / 120f, 0f, 1f);
        return air * VAPOUR_BASE + (1f - VAPOUR_BASE) * bleed(speed, shed);
    }

    /** The carving rail's line, 0..1 at full edge: a clean carve sheds little speed, so the line comes from the edge. */
    static final float RAIL_LINE = 0.75f;

    /** Vapour strength of a rail that is `edgeShare` (0..1) of the way onto full edge, at `speed`, over `base`. */
    static float railLine(float speed, float edgeShare, float base) {
        float air = MathUtils.clamp((speed - 40f) / 120f, 0f, 1f);
        return Math.max(base, air * RAIL_LINE * MathUtils.clamp(edgeShare, 0f, 1f));
    }

    /**
     * Record this frame's rail tips. `turnShed` m/s^2: the speed the board's turns are costing;
     * `edgeShare` -1..1: how far onto its left (-) or right (+) rail the carve has tipped it.
     */
    public void record(Vector3 pos, Quaternion rot, float speed, float turnShed, float edgeShare, float dt) {
        shed += (turnShed - shed) * (1f - (float) Math.exp(-12f * dt));
        for (int i = 0; i < count; i++) age[(head - i + SAMPLES) % SAMPLES] += dt;
        while (count > 0 && age[(head - count + 1 + SAMPLES) % SAMPLES] > LIFE) count--;
        head = (head + 1) % SAMPLES;
        count = Math.min(SAMPLES, count + 1);
        age[head] = 0f;
        float v = vapour(speed, shed);
        strength[0][head] = railLine(speed, -edgeShare, v);   // tips[0] is the left rail
        strength[1][head] = railLine(speed, edgeShare, v);
        burst = Math.max(0f, burst - dt / BURST);
        carveK = Math.max(bleed(speed, shed), 0.8f * burst);
        for (int k = 0; k < 2; k++) {
            a.set(tips[k]).mul(rot).add(pos);
            px[k][head * 3] = a.x; px[k][head * 3 + 1] = a.y; px[k][head * 3 + 2] = a.z;
        }
    }

    /** Trail and streak colours, and whether they add light (glowing) or blend (vapour). */
    public float[] trailColor = Theme.DAY.trail, streakColor = Theme.DAY.streak;
    public boolean additive;

    public void render(PerspectiveCamera cam, Vector3 vel, float speed) {
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthMask(false);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, additive ? GL20.GL_ONE : GL20.GL_ONE_MINUS_SRC_ALPHA);
        imm.begin(cam.combined, GL20.GL_TRIANGLES);
        for (int k = 0; k < 2; k++) {
            for (int i = 0; i < count - 1; i++) {
                int s0 = (head - i + SAMPLES) % SAMPLES, s1 = (head - i - 1 + SAMPLES) % SAMPLES;
                a.set(px[k][s0 * 3], px[k][s0 * 3 + 1], px[k][s0 * 3 + 2]);
                b.set(px[k][s1 * 3], px[k][s1 * 3 + 1], px[k][s1 * 3 + 2]);
                // The trail runs back past the camera's sides, from mid-screen out past the edges;
                // it fades out before it gets close, so a roll swinging it at the lens never smears.
                float a0 = alpha(k, s0) * nearFade(cam, a), a1 = alpha(k, s1) * nearFade(cam, b);
                if (a0 <= 0.003f && a1 <= 0.003f) continue;
                strip(cam, a, b, width(s0), width(s1), a0, a1, trailColor[0], trailColor[1], trailColor[2]);
            }
        }
        streaks(cam, vel, speed);
        carveStreaks(cam, vel, speed);
        imm.end();
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    private static float nearFade(Camera cam, Vector3 p) {
        // Contrail points pass >= ~4.5 m from the camera (CONTRAIL_OUT); only a roll swinging one in closer fades.
        return MathUtils.clamp((p.dst(cam.position) - 2.5f) / 2.5f, 0f, 1f);
    }

    private float alpha(int k, int s) {
        float t = 1f - age[s] / LIFE;
        return 0.5f * strength[k][s] * t * t;
    }

    private float width(int s) {
        return 0.05f + 0.12f * age[s] / LIFE;
    }

    private void streaks(PerspectiveCamera cam, Vector3 vel, float speed) {
        float k = MathUtils.clamp((speed - STREAK_FROM) / (STREAK_FULL - STREAK_FROM), 0f, 1f);
        if (k <= 0f || speed < 1f) { for (Vector3 s : streak) s.x = Float.NaN; return; }
        float len = speed * 0.03f;
        frame(cam);
        for (Vector3 s : streak) {
            float ahead = Float.isNaN(s.x) ? -1f : tmp.set(s).sub(cam.position).dot(cam.direction);
            if (ahead < 1f || s.dst2(cam.position) > 110f * 110f || screenRadius(cam, s) > OFF_SCREEN) {
                // Passed, lost or off screen: a new one ahead, in the outer half of the view.
                float d = Float.isNaN(s.x) ? 8f + rng.nextFloat() * 90f : 60f + rng.nextFloat() * 40f;
                place(s, cam, d, MathUtils.lerp(RING_IN, RING_OUT, rng.nextFloat()));
                ahead = d;
            }
            float edge = MathUtils.clamp((100f - ahead) / 30f, 0f, 1f);   // fade in from the far end
            float al = 0.15f * k * edge * MathUtils.clamp((ahead - 4f) / 14f, 0f, 1f);
            b.set(vel).scl(-len / speed).add(s);
            strip(cam, s, b, 0.05f, 0.02f, al, 0f, streakColor[0], streakColor[1], streakColor[2]);
        }
    }

    /** The view's frame this frame: right = direction x up, and the tangents of the half field of view. */
    private void frame(PerspectiveCamera cam) {
        right.set(cam.direction).crs(cam.up).nor();
        tanV = (float) Math.tan(Math.toRadians(cam.fieldOfView) * 0.5);
        tanH = tanV * cam.viewportWidth / cam.viewportHeight;
    }

    /**
     * The point `d` m ahead of the eye at `r` of the way from the middle of the view to its edge
     * (0 = the middle, 1 = the edge of a frame whose half field of view has tangents tanH, tanV) at angle `ang`.
     */
    static Vector3 place(Vector3 out, Vector3 eye, Vector3 dir, Vector3 up, Vector3 right, float tanH, float tanV, float d, float r, float ang) {
        return out.set(eye).mulAdd(dir, d)
                .mulAdd(right, MathUtils.cos(ang) * r * d * tanH).mulAdd(up, MathUtils.sin(ang) * r * d * tanV);
    }

    /** How far out in the view `p` lies, as {@link #place} counts it: past 1 it is off screen. */
    static float screenRadius(Vector3 eye, Vector3 dir, Vector3 up, Vector3 right, float tanH, float tanV, Vector3 p) {
        float px = p.x - eye.x, py = p.y - eye.y, pz = p.z - eye.z;
        float ahead = px * dir.x + py * dir.y + pz * dir.z;
        if (ahead <= 1e-3f) return Float.POSITIVE_INFINITY;
        float x = (px * right.x + py * right.y + pz * right.z) / (ahead * tanH);
        float y = (px * up.x + py * up.y + pz * up.z) / (ahead * tanV);
        return (float) Math.sqrt(x * x + y * y);
    }

    private float screenRadius(PerspectiveCamera cam, Vector3 p) {
        return screenRadius(cam.position, cam.direction, cam.up, right, tanH, tanV, p);
    }

    private void place(Vector3 out, PerspectiveCamera cam, float d, float r) {
        place(out, cam.position, cam.direction, cam.up, right, tanH, tanV, d, r, rng.nextFloat() * MathUtils.PI2);
    }

    /**
     * Lines in the air from halfway out to the edge of the view ({@link #RING_IN}),
     * longer and brighter than the wind streaks, spawned only while a turn bleeds speed; fixed in
     * the air, so a carve sweeps them across the view. At 250 m/s each lives ~0.2 s.
     */
    private void carveStreaks(PerspectiveCamera cam, Vector3 vel, float speed) {
        boolean spawn = carveK > 0.02f && speed > 1f;
        if (speed < 1f) { for (Vector3 s : carve) s.x = Float.NaN; return; }
        float len = speed * 0.045f;
        frame(cam);
        for (Vector3 s : carve) {
            float ahead = Float.isNaN(s.x) ? -1f : tmp.set(s).sub(cam.position).dot(cam.direction);
            if (ahead < 1f || s.dst2(cam.position) > 70f * 70f || screenRadius(cam, s) > OFF_SCREEN) {
                if (!spawn) { s.x = Float.NaN; continue; }
                float d = Float.isNaN(s.x) ? 10f + rng.nextFloat() * 50f : 40f + rng.nextFloat() * 25f;
                place(s, cam, d, MathUtils.lerp(RING_IN, CARVE_OUT, rng.nextFloat()));
                ahead = d;
            }
            float edge = MathUtils.clamp((65f - ahead) / 20f, 0f, 1f);
            float al = 0.45f * carveK * edge * MathUtils.clamp((ahead - 3f) / 8f, 0f, 1f);
            if (al <= 0.003f) continue;
            b.set(vel).scl(-len / speed).add(s);
            strip(cam, s, b, 0.07f, 0.02f, al, 0f, streakColor[0], streakColor[1], streakColor[2]);
        }
    }

    /** A camera-facing strip from p to q, widths and alphas at each end. */
    private void strip(Camera cam, Vector3 p, Vector3 q, float w0, float w1, float a0, float a1, float r, float g, float bl) {
        view.set(p).sub(cam.position);
        side.set(q).sub(p).crs(view);
        if (side.len2() < 1e-10f) return;
        side.nor();
        float x0 = p.x + side.x * w0, y0 = p.y + side.y * w0, z0 = p.z + side.z * w0;
        float x1 = p.x - side.x * w0, y1 = p.y - side.y * w0, z1 = p.z - side.z * w0;
        float x2 = q.x - side.x * w1, y2 = q.y - side.y * w1, z2 = q.z - side.z * w1;
        float x3 = q.x + side.x * w1, y3 = q.y + side.y * w1, z3 = q.z + side.z * w1;
        vert(x0, y0, z0, r, g, bl, a0); vert(x1, y1, z1, r, g, bl, a0); vert(x2, y2, z2, r, g, bl, a1);
        vert(x2, y2, z2, r, g, bl, a1); vert(x3, y3, z3, r, g, bl, a1); vert(x0, y0, z0, r, g, bl, a0);
    }

    private void vert(float x, float y, float z, float r, float g, float b, float al) {
        imm.color(r, g, b, al);
        imm.vertex(x, y, z);
    }

    @Override public void dispose() { imm.dispose(); }
}
