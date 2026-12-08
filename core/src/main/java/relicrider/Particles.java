package relicrider;

import com.badlogic.gdx.math.Interpolation;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * View-only particles (explosions, smoke, sparks, debris, dust, muzzle flashes): plain maths, no
 * Gdx.* calls, its own RNG, so effects never change what the simulation does. "Up" comes from
 * the planet, so smoke rises and debris falls correctly anywhere on the globe.
 */
public final class Particles {
    public static final int DOT = 0, PUFF = 1, CHUNK = 2;   // which texture
    /** Hard cap: a long fight can't grow the list without bound. */
    public static final int MAX = 1500;

    public static final class P {
        public final Vector3 pos = new Vector3(), vel = new Vector3();
        public float r, g, b, alpha, size0, size1, age, life, drag, rise, gravity, angle, spin;
        public int tex;
        public boolean additive;

        /** Opacity now: a quick fade in, then out. */
        public float alphaNow() {
            float t = age / life;
            return alpha * Math.min(1f, t * 12f) * (1f - Interpolation.pow2In.apply(t));
        }

        public float sizeNow() { return size0 + (size1 - size0) * Interpolation.pow3Out.apply(Math.min(1f, age / life * 2f)); }
    }

    public final Array<P> live = new Array<>(false, 256);
    private final Array<P> free = new Array<>(false, 256);
    private final RandomXS128 rng = new RandomXS128(99);
    private final Vector3 up = new Vector3(), dir = new Vector3();

    public void clear() { free.addAll(live); live.clear(); }

    /** Age, move and drop finished particles. */
    public void update(float dt, Planet planet) {
        for (int i = live.size - 1; i >= 0; i--) {
            P p = live.get(i);
            p.age += dt;
            if (p.age >= p.life) { free.add(live.removeIndex(i)); continue; }
            planet.upAt(p.pos, up);
            p.vel.scl((float) Math.exp(-p.drag * dt)).mulAdd(up, (p.rise - p.gravity) * dt);
            p.pos.mulAdd(p.vel, dt);
            p.angle += p.spin * dt;
        }
    }

    public P add(Vector3 pos, int tex, boolean additive, float r, float g, float b, float alpha,
                 float size0, float size1, float life) {
        P p;
        if (live.size >= MAX) p = live.removeIndex(nearestDeath());   // the one closest to its end makes room
        else p = free.size > 0 ? free.pop() : new P();
        p.pos.set(pos);
        p.vel.setZero();
        p.r = r; p.g = g; p.b = b; p.alpha = alpha;
        p.size0 = size0; p.size1 = size1; p.life = life; p.age = 0f;
        p.drag = 0f; p.rise = 0f; p.gravity = 0f; p.spin = 0f;
        p.angle = rng.nextFloat() * 360f;
        p.tex = tex; p.additive = additive;
        live.add(p);
        return p;
    }

    /** Index of the particle furthest through its life (live is unordered: index 0 isn't the oldest). */
    private int nearestDeath() {
        int best = 0;
        float most = -1f;
        for (int i = 0; i < live.size; i++) {
            P q = live.get(i);
            float f = q.age / q.life;
            if (f > most) { most = f; best = i; }
        }
        return best;
    }

    private Vector3 randomDir() {
        float z = rng.nextFloat() * 2 - 1, a = rng.nextFloat() * 6.2831855f, s = (float) Math.sqrt(1 - z * z);
        return dir.set(s * (float) Math.cos(a), s * (float) Math.sin(a), z);
    }

    private float rnd(float lo, float hi) { return lo + (hi - lo) * rng.nextFloat(); }

    /** A target or board blown up: flash, fireball, sparks, debris and a smoke column. `scale` 1 = a turret. */
    public void explosion(Vector3 at, Vector3 carry, float scale) {
        add(at, DOT, true, 1f, 0.9f, 0.7f, 1f, 6f * scale, 14f * scale, 0.18f);
        for (int i = 0; i < 10; i++) {
            P p = add(at, DOT, true, 1f, rnd(0.45f, 0.7f), 0.15f, 0.9f, rnd(3f, 5f) * scale, rnd(7f, 11f) * scale, rnd(0.45f, 0.8f));
            p.vel.set(randomDir()).scl(rnd(4f, 14f) * scale).add(carry);
            p.drag = 3f; p.rise = 6f;
        }
        for (int i = 0; i < 12; i++) {
            float grey = rnd(0.16f, 0.3f);
            P p = add(at, PUFF, false, grey, grey, grey * 1.05f, 0.8f, rnd(3f, 5f) * scale, rnd(10f, 16f) * scale, rnd(2f, 3.2f));
            p.vel.set(randomDir()).scl(rnd(2f, 8f) * scale).add(carry);
            p.drag = 1.5f; p.rise = 2.5f; p.spin = rnd(-20f, 20f);
        }
        for (int i = 0; i < 18; i++) {
            P p = add(at, DOT, true, 1f, 0.85f, 0.45f, 1f, 0.6f, 0.3f, rnd(0.3f, 0.7f));
            p.vel.set(randomDir()).scl(rnd(25f, 60f)).add(carry);
            p.drag = 2f; p.gravity = 14f;
        }
        for (int i = 0; i < 12; i++) {
            P p = add(at, CHUNK, false, 0.12f, 0.1f, 0.1f, 1f, rnd(0.5f, 1.1f) * scale, rnd(0.5f, 1.1f) * scale, rnd(1.2f, 2f));
            p.vel.set(randomDir()).scl(rnd(10f, 30f)).add(carry);
            p.drag = 0.4f; p.gravity = 14f; p.spin = rnd(-600f, 600f);
        }
    }

    /** A balloon popped: shreds of its skin flutter down, a puff and a flash. */
    public void pop(Vector3 at, float radius, float r, float g, float b) {
        add(at, DOT, true, 1f, 0.95f, 0.85f, 0.8f, radius, radius * 2.2f, 0.15f);
        add(at, PUFF, false, 0.95f, 0.95f, 0.95f, 0.5f, radius, radius * 2.5f, 0.9f);
        for (int i = 0; i < 16; i++) {
            P p = add(dir.set(at), CHUNK, false, r, g, b, 1f, rnd(0.6f, 1.4f), rnd(0.6f, 1.4f), rnd(1.8f, 3f));
            p.pos.mulAdd(randomDir(), radius * 0.8f);
            p.vel.set(dir).scl(rnd(6f, 16f));
            p.drag = 2.5f; p.gravity = 5f; p.spin = rnd(-400f, 400f);
        }
    }

    /** A flak shell bursting: a hot flash and a black smoke ball the size of its blast. */
    public void flak(Vector3 at, float blast) {
        add(at, DOT, true, 1f, 0.7f, 0.3f, 1f, 1.5f, 5f, 0.14f);
        for (int i = 0; i < 6; i++) {
            P p = add(at, PUFF, false, 0.1f, 0.1f, 0.11f, 0.85f, blast * 0.4f, blast * rnd(0.8f, 1.1f), rnd(1.3f, 2f));
            p.pos.mulAdd(randomDir(), blast * 0.3f);
            p.vel.set(dir).scl(rnd(1f, 3f));
            p.drag = 1f; p.rise = 1f; p.spin = rnd(-30f, 30f);
        }
    }

    /** Rounds striking something: a spark spray. */
    public void sparks(Vector3 at) {
        add(at, DOT, true, 1f, 1f, 0.8f, 1f, 1.2f, 2.5f, 0.1f);
        for (int i = 0; i < 6; i++) {
            P p = add(at, DOT, true, 1f, 0.85f, 0.4f, 1f, 0.35f, 0.15f, rnd(0.15f, 0.35f));
            p.vel.set(randomDir()).scl(rnd(15f, 40f));
            p.drag = 3f; p.gravity = 10f;
        }
    }

    /** A gun firing: a short flash at the muzzle, travelling with the shooter. */
    public void muzzle(Vector3 at, Vector3 carry, float r, float g, float b, float size) {
        P p = add(at, DOT, true, r, g, b, 1f, size, size * 1.6f, 0.06f);
        p.vel.set(carry);
    }

    /**
     * Flown through a ring or gate: its outline in light, launched ahead of the board (a little
     * faster than `carry`, its velocity) and widening as it goes, so the chase camera, which is
     * passing the ring itself just then, sees the shape fly off in front; sparks fly off a
     * polygon's corners and stream past. Ring space: `ax`, `ay` span the
     * ring's plane, `centre` is its middle, `apothem` the bar's centre line, `turnDeg` its turn.
     */
    public void ringBurst(Vector3 centre, Vector3 ax, Vector3 ay, Vector3 carry, RingShape shape, float apothem,
                          float turnDeg, float r, float g, float b) {
        int dots = 48, n = shape.circle() ? dots : shape.sides;
        Vector3 local = new Vector3(), from = new Vector3(), to = new Vector3();
        for (int i = 0; i < dots; i++) {
            // Evenly along the outline: side k, fraction f of the way from corner k to k + 1.
            float u = (float) i / dots * n;
            int k = (int) u;
            float f = u - k;
            shape.point(k, n, apothem, turnDeg, 0f, 0f, from);
            shape.point(k + 1, n, apothem, turnDeg, 0f, 0f, to);
            local.set(from).lerp(to, f);
            P p = add(dir.set(centre).mulAdd(ax, local.x).mulAdd(ay, local.y), DOT, true, r, g, b, 0.95f,
                    1f, 0.6f, 0.7f);
            // Outward in proportion to the radius, so the outline keeps its shape as it grows.
            p.vel.set(ax).scl(local.x * 0.8f).mulAdd(ay, local.y * 0.8f).mulAdd(carry, 1.25f);
        }
        if (!shape.circle()) for (int k = 0; k < shape.sides; k++) {
            shape.point(k, n, apothem, turnDeg, 0f, 0f, local);
            for (int i = 0; i < 4; i++) {
                P p = add(dir.set(centre).mulAdd(ax, local.x).mulAdd(ay, local.y), DOT, true, 1f, 0.5f + 0.5f * g, 0.4f + 0.6f * b, 1f,
                        0.7f, 0.2f, rnd(0.35f, 0.6f));
                p.vel.set(ax).scl(local.x).mulAdd(ay, local.y).nor().scl(rnd(18f, 34f)).add(randomDir().scl(8f)).mulAdd(carry, 0.85f);
                p.drag = 1.5f;
            }
        }
    }

    /** Ground dust colour (the theme sets it). */
    public float[] dust = Theme.DAY.dust;

    /** Dust kicked up where something hit the ground. */
    public void dust(Vector3 at, float size) {
        for (int i = 0; i < 4; i++) {
            P p = add(at, PUFF, false, dust[0], dust[1], dust[2], 0.7f, size * 0.5f, size * rnd(1f, 1.6f), rnd(0.5f, 0.9f));
            p.vel.set(randomDir()).scl(rnd(1f, 4f));
            p.drag = 2f; p.rise = 2f;
        }
    }

    /** The player's board breaking up: debris in its colours carried along its path, plus a burst. */
    public void crash(Vector3 at, Vector3 vel, boolean ground) {
        dir.set(vel).scl(0.25f);
        Vector3 carry = new Vector3(dir);
        add(at, DOT, true, 1f, 0.95f, 0.85f, 1f, 3f, 8f, 0.15f);
        for (int i = 0; i < 14; i++) {
            boolean deck = i % 3 != 0;
            P p = add(at, CHUNK, false, deck ? 0.95f : 0.95f, deck ? 0.94f : 0.33f, deck ? 0.9f : 0.2f, 1f,
                    rnd(0.2f, 0.45f), rnd(0.2f, 0.45f), rnd(1.4f, 2.2f));
            p.vel.set(randomDir()).scl(rnd(6f, 18f)).add(carry);
            p.drag = 0.8f; p.gravity = 14f; p.spin = rnd(-700f, 700f);
        }
        for (int i = 0; i < 8; i++) {
            float c = ground ? 0.6f : 0.75f;
            P p = add(at, PUFF, false, c, c * 0.95f, c * 0.85f, 0.75f, rnd(1.5f, 3f), rnd(5f, 9f), rnd(1f, 1.8f));
            p.vel.set(randomDir()).scl(rnd(2f, 7f)).add(carry);
            p.drag = 2f; p.rise = 1.5f; p.spin = rnd(-40f, 40f);
        }
    }
}
