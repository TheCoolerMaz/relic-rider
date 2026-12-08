package skysurf;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ImmediateModeRenderer20;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;

/**
 * Motion lines: vapour ribbons off both rails of the tail (stronger the faster and harder the
 * board turns), and wind streaks: short lines fixed in the air around the camera, each stretched
 * along the board's motion, which fade in from {@link #STREAK_FROM} m/s. They show speed without
 * the camera shaking or the FOV moving any further. Camera-facing strips, blended, depth-tested
 * against the world, writing no depth.
 */
public final class Trails implements Disposable {
    static final int SAMPLES = 64;
    static final float LIFE = 0.85f;
    static final float STREAK_FROM = 110f, STREAK_FULL = 280f;
    private static final int STREAKS = 70;

    private final ImmediateModeRenderer20 imm = new ImmediateModeRenderer20(4 * (2 * SAMPLES * 3) + STREAKS * 6 + 64, false, true, 0);
    // Rail tips in the board's frame: the corners of the squash tail.
    private final Vector3[] tips = {new Vector3(-0.17f, 0.03f, Meshes.TAIL_Z), new Vector3(0.17f, 0.03f, Meshes.TAIL_Z)};
    private final float[][] px = new float[2][SAMPLES * 3];
    private final float[] age = new float[SAMPLES], strength = new float[SAMPLES];
    private int head, count;
    private final Vector3[] streak = new Vector3[STREAKS];
    private final RandomXS128 rng = new RandomXS128(17);
    private final Vector3 a = new Vector3(), b = new Vector3(), side = new Vector3(), view = new Vector3(), tmp = new Vector3();

    public Trails() { for (int i = 0; i < STREAKS; i++) streak[i] = new Vector3(Float.NaN, 0, 0); }

    public void clear() { count = 0; for (Vector3 s : streak) s.x = Float.NaN; }

    /** Record this frame's rail tips. `turn` 0..1: how hard the path is bending. */
    public void record(Vector3 pos, Quaternion rot, float speed, float turn, float dt) {
        for (int i = 0; i < count; i++) age[(head - i + SAMPLES) % SAMPLES] += dt;
        while (count > 0 && age[(head - count + 1 + SAMPLES) % SAMPLES] > LIFE) count--;
        head = (head + 1) % SAMPLES;
        count = Math.min(SAMPLES, count + 1);
        age[head] = 0f;
        float fast = MathUtils.clamp((speed - 60f) / 160f, 0f, 1f);
        strength[head] = fast * (0.3f + 0.7f * MathUtils.clamp(turn, 0f, 1f));
        for (int k = 0; k < 2; k++) {
            a.set(tips[k]).mul(rot).add(pos);
            px[k][head * 3] = a.x; px[k][head * 3 + 1] = a.y; px[k][head * 3 + 2] = a.z;
        }
    }

    /** Trail and streak colours, and whether they add light (glowing) or blend (vapour). */
    public float[] trailColor = Theme.DAY.trail, streakColor = Theme.DAY.streak;
    public boolean additive;

    public void render(Camera cam, Vector3 vel, float speed) {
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
                // The trail runs back along the path the camera follows: it fades out before it
                // reaches the camera, so it shows where the path bends away, as on a carve.
                float a0 = alpha(s0) * nearFade(cam, a), a1 = alpha(s1) * nearFade(cam, b);
                if (a0 <= 0.003f && a1 <= 0.003f) continue;
                strip(cam, a, b, 0.05f + 0.12f * age[s0] / LIFE, 0.05f + 0.12f * age[s1] / LIFE, a0, a1, trailColor[0], trailColor[1], trailColor[2]);
            }
        }
        streaks(cam, vel, speed);
        imm.end();
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    private static float nearFade(Camera cam, Vector3 p) {
        return MathUtils.clamp((p.dst(cam.position) - 5f) / 6f, 0f, 1f);
    }

    private float alpha(int s) {
        float t = 1f - age[s] / LIFE;
        return 0.5f * strength[s] * t * t;
    }

    private void streaks(Camera cam, Vector3 vel, float speed) {
        float k = MathUtils.clamp((speed - STREAK_FROM) / (STREAK_FULL - STREAK_FROM), 0f, 1f);
        if (k <= 0f || speed < 1f) { for (Vector3 s : streak) s.x = Float.NaN; return; }
        float len = speed * 0.03f;
        side.set(cam.direction).crs(cam.up).nor();
        for (Vector3 s : streak) {
            float ahead = Float.isNaN(s.x) ? -1f : tmp.set(s).sub(cam.position).dot(cam.direction);
            if (ahead < 1f || s.dst2(cam.position) > 110f * 110f) {   // passed or lost: a new one ahead
                float d = Float.isNaN(s.x) ? 8f + rng.nextFloat() * 90f : 60f + rng.nextFloat() * 40f;
                // In a ring round the line of sight, never across the middle of the view.
                float ang = rng.nextFloat() * MathUtils.PI2, rad = 9f + rng.nextFloat() * 20f;
                s.set(cam.position).mulAdd(cam.direction, d)
                        .mulAdd(side, MathUtils.cos(ang) * rad * 1.5f).mulAdd(cam.up, MathUtils.sin(ang) * rad);
                ahead = d;
            }
            float edge = MathUtils.clamp((100f - ahead) / 30f, 0f, 1f);   // fade in from the far end
            float al = 0.15f * k * edge * MathUtils.clamp((ahead - 4f) / 14f, 0f, 1f);
            b.set(vel).scl(-len / speed).add(s);
            strip(cam, s, b, 0.05f, 0.02f, al, 0f, streakColor[0], streakColor[1], streakColor[2]);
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
