package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

/**
 * One pigtail as a rope of joints, simulated in board space (pure, tested in HairTest). The root rides the head; the
 * other joints are free, each pulled back toward where the head carries its rest spot (strongly near the tie, loosely
 * at the tip), kept at their segment lengths (each from the joint above: a swing runs down the rope), and pushed out
 * of collision spheres. What moves them: gravity as it differs from the rest pose's (level flight leaves the rest shape
 * alone, a flip or a bank pulls), the board's own acceleration felt backwards, and the airflow: a drag toward the air's
 * velocity growing with airspeed squared, so they hang when slow and stream back at cruise, plus a flutter at the tips.
 */
public final class HairChain {
    /** Fixed substep, s. */
    public static final float STEP = 1f / 120f;
    /** The hair's own thickness, kept off the colliders. */
    public static final float RADIUS = 0.025f;
    /** Each joint's pull back to its rest spot, 1/s^2 (x Tunables.hairShape); the root is pinned. */
    static final float[] SHAPE = {0f, 180f, 90f, 45f, 24f};

    final Vector3[] rest;
    final float[] len;
    /** The joints now, in board space, and their velocities. */
    public final Vector3[] x, v;
    private final Vector3[] target, prev;
    private float time, carry;
    private boolean live;

    public HairChain(Vector3[] restJoints) {
        int n = restJoints.length;
        rest = new Vector3[n]; x = new Vector3[n]; v = new Vector3[n]; target = new Vector3[n]; prev = new Vector3[n];
        len = new float[n];
        for (int i = 0; i < n; i++) {
            rest[i] = new Vector3(restJoints[i]);
            x[i] = new Vector3(rest[i]); v[i] = new Vector3(); target[i] = new Vector3(); prev[i] = new Vector3();
            if (i > 0) len[i] = rest[i].dst(rest[i - 1]);
        }
    }

    /** Where the head carries each rest joint (head: rest space -> board space, the head bone's skin matrix). */
    private void targets(Matrix4 head) {
        for (int i = 0; i < rest.length; i++) target[i].set(rest[i]).mul(head);
    }

    /** Put the rope on its rest shape where the head is, still. */
    public void reset(Matrix4 head) {
        targets(head);
        for (int i = 0; i < rest.length; i++) { x[i].set(target[i]); v[i].setZero(); }
        live = true;
    }

    private final Vector3 a = new Vector3(), rel = new Vector3(), seg = new Vector3(), side = new Vector3(), d = new Vector3();

    /**
     * Advance by dt. gravity: gravity in board space minus the rest pose's (0, -9.81, 0); accel: the board's own
     * acceleration in board space; air: the air's velocity past the board, in board space (minus its velocity).
     * Spheres: centres (board space) xyz and radius, n of them, in s.
     */
    public void step(float dt, Matrix4 head, Vector3 gravity, Vector3 accel, Vector3 air, float[] s, int ns, Tunables t) {
        if (!live) reset(head);
        carry += Math.min(dt, 0.1f);
        while (carry >= STEP) {
            carry -= STEP;
            sub(head, gravity, accel, air, s, ns, t);
        }
    }

    private void sub(Matrix4 head, Vector3 gravity, Vector3 accel, Vector3 air, float[] s, int ns, Tunables t) {
        float h = STEP;
        time += h;
        targets(head);
        int n = rest.length;
        float speed = air.len();
        float flutterHz = 2f + speed / 60f;
        for (int i = 1; i < n; i++) {
            rel.set(air).sub(v[i]);
            a.set(gravity).sub(accel)
                    .mulAdd(rel, t.hairDrag * rel.len())
                    .mulAdd(d.set(target[i]).sub(x[i]), SHAPE[Math.min(i, SHAPE.length - 1)] * t.hairShape)
                    .mulAdd(v[i], -t.hairDamping);
            if (speed > 1f && i > 1) {   // the flutter: across the airflow and the rope, stronger toward the tip
                seg.set(x[i]).sub(x[i - 1]);
                side.set(air).crs(seg);
                float sl = side.len();
                if (sl > 1e-6f) {
                    float wave = MathUtils.sin(MathUtils.PI2 * flutterHz * time + i * 1.7f)
                            + 0.5f * MathUtils.sin(MathUtils.PI2 * flutterHz * 1.63f * time + i * 0.9f);
                    a.mulAdd(side, t.hairFlutter * t.hairDrag * speed * speed * wave * i / (n - 1f) / sl);
                }
            }
            v[i].mulAdd(a, h);
        }
        // move, then hold the root on the head, the lengths from the root down, and the hair out of the spheres
        for (int i = 0; i < n; i++) { prev[i].set(x[i]); if (i > 0) x[i].mulAdd(v[i], h); }
        x[0].set(target[0]);
        for (int iter = 0; iter < 2; iter++) {
            for (int i = 1; i < n; i++) {
                d.set(x[i]).sub(x[i - 1]);
                float l = d.len();
                if (l > 1e-6f) x[i].set(x[i - 1]).mulAdd(d, len[i] / l);
            }
            for (int i = 1; i < n; i++) {
                for (int k = 0; k < ns; k++) {
                    float cx = s[k * 4], cy = s[k * 4 + 1], cz = s[k * 4 + 2], r = s[k * 4 + 3] + RADIUS;
                    d.set(x[i]).sub(cx, cy, cz);
                    float l2 = d.len2();
                    if (l2 < r * r && l2 > 1e-10f) x[i].set(cx, cy, cz).mulAdd(d, r / (float) Math.sqrt(l2));
                }
            }
        }
        for (int i = 1; i < n; i++) v[i].set(x[i]).sub(prev[i]).scl(1f / h);
        v[0].set(x[0]).sub(prev[0]).scl(1f / h);
    }
}
