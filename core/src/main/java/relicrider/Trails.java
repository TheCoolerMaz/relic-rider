package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.glutils.ImmediateModeRenderer20;
import com.badlogic.gdx.math.Interpolation;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;

/**
 * Motion lines: the contrail, soft smoke puffs laid along the path behind the tail ({@link #puff}, drawn by
 * {@link Billboards#contrail}) that leave the board {@link #BOARD_OPACITY} opaque while the player banks or carves ({@link #turning}), spread and wander as they
 * age and hang for {@link #LIFE} s, so a bank around shows the path flown; puffy where a turn bleeds speed
 * (banks, pulls, A/D carves and skids: {@link FlightModel#turnShed}, see {@link #vapour}) or a rail carves
 * ({@link #railLine}); carve streaks, lines in the air that appear while a turn bleeds speed; and wind
 * streaks: short lines fixed in the air around the camera, each stretched along the board's motion, which
 * fade in from {@link #STREAK_FROM} m/s. The streaks show speed without the camera shaking or the FOV moving
 * any further: camera-facing strips, blended, depth-tested against the world, writing no depth.
 */
public final class Trails implements Disposable {
    /**
     * Contrail life, s: a full circle at the A/D carve's 45 deg/s takes 8 s, so the start of the circle
     * still shows when you come round to it (3.2 km of trail at the 320 m/s cruise); gone over the last FADE_OUT s.
     */
    static final float LIFE = 10f, FADE_OUT = 3f;
    /**
     * Smoke, not a line (designer, 2026-12-07): seen through, the contrail is BOARD_OPACITY opaque where it
     * leaves the board and stays so until it fades out. Puffs are laid every SPACING m of path, each stretched
     * OVERLAP spacings along it so they merge into one soft trail; the sparse ones drop out as the smoke spreads
     * (every 2nd from LOD_2 s, every 4th from LOD_4 s, over LOD_FADE s), about 1.4k puffs at cruise.
     */
    static final float BOARD_OPACITY = 0.33f, SPACING = 1f, OVERLAP = 2.5f, LOD_2 = 1.5f, LOD_4 = 4f, LOD_FADE = 0.4f;
    /** Every puff laid in LIFE s at up to 500 m/s (cruise 320, ring boosts on top) fits; the dropped ones are only skipped when drawn. */
    static final int MAX_PUFFS = (int) (LIFE * 500f / SPACING) + 64;
    /**
     * Puff width, m: DIA_0 at the board spreading by DIA_SPREAD by LIFE, x0.75 in straight flight to x1.25 in the
     * hardest turn; puffs wander off the line by WANDER of their width; never under MIN_ANGLE rad (~4 px at 720p).
     */
    static final float DIA_0 = 0.6f, DIA_SPREAD = 4f, WANDER = 0.3f, MIN_ANGLE = 0.004f;
    /** Gone NEAR_FROM m in front of the camera, full NEAR_FROM + NEAR_FADE m out: the tail sits ~6 m ahead of it at camDistance 7. */
    static final float NEAR_FROM = 2.5f, NEAR_FADE = 3f;
    /** The share of a puff's length its texture covers at full strength (Textures.puffProfile along its middle). */
    static final float COVER = 0.59f;
    /** Vapour: a base in straight flight (the path flown stays visible); the shed's share fills in from SHED_FROM to SHED_FULL m/s^2. */
    static final float VAPOUR_BASE = 0.4f, SHED_FROM = 4f, SHED_FULL = 80f;
    static final float STREAK_FROM = 110f, STREAK_FULL = 280f;
    private static final int STREAKS = 70, CARVE = 50;
    /**
     * Where the streaks are born, as a share of the way from the middle of the view (the rider) to
     * its edge (an ellipse fitted to the frame): from halfway out, so they frame the rider instead
     * of ringing the rider. Fixed in the air, they then sweep outward and are reborn once off screen.
     */
    static final float RING_IN = 0.5f, RING_OUT = 1f, CARVE_OUT = 0.9f, OFF_SCREEN = 1.05f;

    private final ImmediateModeRenderer20 imm = new ImmediateModeRenderer20((STREAKS + CARVE) * 6 + 64, false, true, 0);
    // The contrail leaves the middle of the squash tail, between the rails.
    private final Vector3 tail = new Vector3(0f, 0.03f, Meshes.TAIL_Z), lastTail = new Vector3();
    private boolean hasTail;
    private float carry;   // m of path since the last puff
    private float turnK;   // turning(), eased: the contrail fades in and out with the bank
    private int serial;    // puffs laid so far: which drop out as the smoke spreads
    // Puffs, a ring of MAX_PUFFS (oldest at head - count + 1): where, the path's direction, a sideways wander, ...
    private final float[] pp = new float[MAX_PUFFS * 3], pd = new float[MAX_PUFFS * 3], pw = new float[MAX_PUFFS * 3];
    private final float[] page = new float[MAX_PUFFS], pstr = new float[MAX_PUFFS], pair = new float[MAX_PUFFS], pseed = new float[MAX_PUFFS];
    private final int[] pidx = new int[MAX_PUFFS];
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
        count = 0; shed = 0; burst = 0; hasTail = false; carry = 0f; turnK = 0f;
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
     * Lay this frame's contrail puffs along the tail's path. `turnShed` m/s^2: the speed the board's turns are costing;
     * `edgeShare` -1..1: how far onto its left (-) or right (+) rail the carve has tipped it; `turning` 0..1 from
     * {@link #turning}: the contrail is only laid while the player banks or carves.
     */
    public void record(Vector3 pos, Quaternion rot, float speed, float turnShed, float edgeShare, float turning, float dt) {
        shed += (turnShed - shed) * (1f - (float) Math.exp(-12f * dt));
        turnK += (turning - turnK) * (1f - (float) Math.exp(-TURN_EASE * dt));
        for (int i = 0; i < count; i++) page[(head - i + MAX_PUFFS) % MAX_PUFFS] += dt;
        while (count > 0 && page[(head - count + 1 + MAX_PUFFS) % MAX_PUFFS] > LIFE) count--;
        burst = Math.max(0f, burst - dt / BURST);
        carveK = Math.max(bleed(speed, shed), 0.8f * burst);
        float v = vapour(speed, shed);
        float str = Math.max(railLine(speed, -edgeShare, v), railLine(speed, edgeShare, v));
        float air = MathUtils.clamp((speed - 40f) / 120f, 0f, 1f) * turnK;
        a.set(tail).mul(rot).add(pos);
        float len = hasTail ? a.dst(lastTail) : 0f;
        if (!hasTail || len > 60f) { lastTail.set(a); hasTail = true; carry = 0f; return; }   // a reset or a jump: start afresh
        b.set(a).sub(lastTail);
        if (len > 1e-4f) b.scl(1f / len);
        // Puffs at every SPACING m along the frame's path, aged by how long ago the tail passed each.
        for (float at = SPACING - carry; at <= len && air > 0.01f; at += SPACING) {
            float f = at / len;
            int h = head = (head + 1) % MAX_PUFFS;
            count = Math.min(MAX_PUFFS, count + 1);
            tmp.set(lastTail).lerp(a, f);
            pp[h * 3] = tmp.x; pp[h * 3 + 1] = tmp.y; pp[h * 3 + 2] = tmp.z;
            pd[h * 3] = b.x; pd[h * 3 + 1] = b.y; pd[h * 3 + 2] = b.z;
            // A random sideways wander, square to the path, up to 1 (scaled by the puff's width when drawn).
            side.set(rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f);
            side.mulAdd(b, -side.dot(b));
            if (side.len2() > 1e-8f) side.nor().scl(rng.nextFloat());
            pw[h * 3] = side.x; pw[h * 3 + 1] = side.y; pw[h * 3 + 2] = side.z;
            page[h] = (1f - f) * dt; pstr[h] = str; pair[h] = air; pseed[h] = rng.nextFloat(); pidx[h] = serial++;
        }
        carry = (carry + len) % SPACING;
        lastTail.set(a);
    }

    /**
     * Whether the player is turning, 0..1 (designer, 2026-12-07: contrails only while banking or on A/D): banked
     * past BANK_FROM deg, full by BANK_FULL (by the roll's sine, so flying inverted is not a bank), or A/D held or the
     * board on its rail (`edgeShare`), whichever is more. Eased over 1/TURN_EASE s, so the smoke fades in and out.
     */
    static float turning(float rollDeg, float edgeShare, float tail) {
        float s = Math.abs(MathUtils.sinDeg(rollDeg));
        float bank = Interpolation.smooth.apply(MathUtils.clamp((s - MathUtils.sinDeg(BANK_FROM)) / (MathUtils.sinDeg(BANK_FULL) - MathUtils.sinDeg(BANK_FROM)), 0f, 1f));
        return Math.max(bank, Math.max(Math.abs(tail), MathUtils.clamp(Math.abs(edgeShare) / 0.3f, 0f, 1f)));
    }

    static final float BANK_FROM = 8f, BANK_FULL = 20f, TURN_EASE = 10f;

    /** Puffs alive now; {@link #puff} reads them, newest first. */
    public int puffCount() { return count; }

    /**
     * Puff `i` (0 = newest) as seen from `cam`, or false when it is not drawn: `pos` its centre, `dir` the path's
     * direction there; out[0] its width, out[1] its length along the path, out[2] its alpha, out[3] a turn (deg).
     */
    public boolean puff(int i, PerspectiveCamera cam, Vector3 pos, Vector3 dir, float[] out) {
        int h = (head - i + MAX_PUFFS) % MAX_PUFFS;
        float age = page[h];
        float keep = lodKeep(pidx[h], age);
        if (keep <= 0f) return false;
        float dia = puffWidth(age, pstr[h]) * (0.85f + 0.3f * pseed[h]);
        pos.set(pp[h * 3], pp[h * 3 + 1], pp[h * 3 + 2]).mulAdd(tmp.set(pw[h * 3], pw[h * 3 + 1], pw[h * 3 + 2]), WANDER * dia);
        float ahead = tmp.set(pos).sub(cam.position).dot(cam.direction);
        if (ahead < NEAR_FROM) return false;
        float alpha = puffAlpha(pidx[h], age, dia) * pair[h] * nearFade(cam, pos) * (0.8f + 0.4f * pseed[h]);
        if (alpha <= 0.003f) return false;
        float dist = pos.dst(cam.position);
        dir.set(pd[h * 3], pd[h * 3 + 1], pd[h * 3 + 2]);
        out[0] = Math.max(dia, dist * MIN_ANGLE);
        out[1] = Math.max(out[0], puffLength(pidx[h], age));
        out[2] = Math.min(1f, alpha);
        out[3] = (pseed[h] > 0.5f ? 180f : 0f) + (pseed[h] * 997f) % 30f - 15f;
        return true;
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
        streaks(cam, vel, speed);
        carveStreaks(cam, vel, speed);
        imm.end();
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    private static float nearFade(Camera cam, Vector3 p) {
        return MathUtils.clamp((p.dst(cam.position) - NEAR_FROM) / NEAR_FADE, 0f, 1f);
    }

    /** Every how many puffs one is drawn at `age` s: 1, then 2 from LOD_2, 4 from LOD_4. */
    static int lodStep(float age) { return age < LOD_2 ? 1 : age < LOD_4 ? 2 : 4; }

    /** How far through the switch to the next step a puff `age` s old is: 0..1 over the LOD_FADE s after LOD_2 and LOD_4. */
    private static float lodBlend(float age) {
        float u = age < LOD_4 ? (age - LOD_2) / LOD_FADE : (age - LOD_4) / LOD_FADE;
        return Interpolation.smooth.apply(MathUtils.clamp(u, 0f, 1f));
    }

    /**
     * The spacing (m) puff number `idx` stands for at `age` s: the ones that stay widen theirs to the next
     * step's over LOD_FADE s, while the ones dropping out keep the old one and fade ({@link #lodKeep}).
     */
    static float gapOf(int idx, float age) {
        int m = lodStep(age);
        if (m == 1) return SPACING;
        return idx % m == 0 ? SPACING * MathUtils.lerp(m / 2f, m, lodBlend(age)) : SPACING * m / 2f;
    }

    /** 0..1: whether puff number `idx` is still drawn at `age` s (the sparse ones fade out over LOD_FADE). */
    static float lodKeep(int idx, float age) {
        int m = lodStep(age);
        if (idx % m == 0) return 1f;
        if (idx % (m / 2) == 0) return 1f - lodBlend(age);   // kept at the step before, going now
        return 0f;
    }

    /** A puff's width, m, `age` s old, laid at vapour `strength`. */
    static float puffWidth(float age, float strength) {
        return (DIA_0 + DIA_SPREAD * (float) Math.sqrt(MathUtils.clamp(age / LIFE, 0f, 1f))) * (0.75f + 0.5f * strength);
    }

    /** A puff's length along the path, m: OVERLAP of the spacing it stands for. */
    static float puffLength(int idx, float age) { return OVERLAP * gapOf(idx, age); }

    /** How opaque the smoke is, seen through, at `age` s: BOARD_OPACITY until it fades out over the last FADE_OUT s. */
    static float smokeOpacity(float age) {
        return BOARD_OPACITY * (1f - Interpolation.smooth.apply(MathUtils.clamp((age - (LIFE - FADE_OUT)) / FADE_OUT, 0f, 1f)));
    }

    /**
     * Alpha of puff `idx`, `age` s old and `dia` m wide, so that the puffs stacked along the path add up to
     * {@link #smokeOpacity}: n puffs of alpha a cover a point as 1 - (1 - a)^n, with n = COVER x length / spacing.
     */
    static float puffAlpha(int idx, float age, float dia) {
        float gap = gapOf(idx, age);
        float n = COVER * Math.max(OVERLAP * gap, dia) / gap;
        return (1f - (float) Math.pow(1f - smokeOpacity(age), 1f / Math.max(1f, n))) * lodKeep(idx, age);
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
