package skysurf;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * Greybox scenery: pillars to dodge and rings for depth and speed reference (no scoring), on the
 * flat plane or spread over the globe, each standing along local up. Plain maths, no Gdx.* calls.
 */
public final class SkyWorld {
    public static final float RING_OUTER = 12f, RING_INNER = 9f;

    /** A box standing on the ground: base point, its own axes (up = local up), half sizes, height. */
    public static final class Pillar {
        public final Vector3 base = new Vector3(), up = new Vector3(), ax = new Vector3(), az = new Vector3();
        public float halfW, halfD, height;

        /** Unit-box transform: centred halfway up, scaled to size. */
        public Matrix4 transform(Matrix4 out) {
            Vector3 centre = new Vector3(base).mulAdd(up, height / 2);
            return Basis.set(out, ax, up, az, centre).scale(halfW * 2, height, halfD * 2);
        }
    }

    public final Array<Pillar> pillars = new Array<>();
    public final Array<Matrix4> rings = new Array<>();
    public final Planet planet;

    private final RandomXS128 rng;
    private final Vector3 tmpDir = new Vector3(), tmpA = new Vector3(), tmpB = new Vector3();

    public SkyWorld(long seed, Planet planet) {
        this.planet = planet;
        rng = new RandomXS128(seed);
        if (planet.isGlobe()) buildGlobe(); else buildFlat();
    }

    private void buildFlat() {
        while (pillars.size < 220) {
            float x = (rng.nextFloat() * 2 - 1) * 1800, z = (rng.nextFloat() * 2 - 1) * 1800;
            if (inSpawnRun(x, z)) continue;
            addPillar(tmpDir.set(0, 1, 0), tmpA.set(x, 0, z), 0f);
        }
        addSpawnRunRings();
        while (rings.size < 50) {
            float x = (rng.nextFloat() * 2 - 1) * 1500, z = (rng.nextFloat() * 2 - 1) * 1500;
            addRing(tmpDir.set(0, 1, 0), tmpA.set(x, 20 + rng.nextFloat() * 120, z));
        }
    }

    private void buildGlobe() {
        // Spread over the whole sphere, at about half the flat world's density.
        float area = 4f * (float) Math.PI * planet.radius * planet.radius;
        int count = Math.min(4000, Math.round(area / 1e6f * 9f));
        while (pillars.size < count) {
            randomDir(tmpDir);
            Vector3 p = planet.pointAbove(tmpDir, 0, tmpA);
            if (tmpDir.y > 0.9f && inSpawnRun(p.x, p.z)) continue;   // near the north pole spawn
            addPillar(tmpDir, p, rng.nextFloat() * 360f);
        }
        addSpawnRunRings();
        int ringCount = Math.max(50, count / 8);
        while (rings.size < ringCount) {
            randomDir(tmpDir);
            addRing(tmpDir, planet.pointAbove(tmpDir, 20 + rng.nextFloat() * 120, tmpA));
        }
    }

    private static boolean inSpawnRun(float x, float z) {
        return Math.abs(x) < 60 && z > -500 && z < 60;
    }

    /** A loose line of rings down the spawn run (from the origin / north pole along -Z). */
    private void addSpawnRunRings() {
        for (int i = 0; i < 6; i++) {
            float x = (rng.nextFloat() - 0.5f) * 30, h = 45 + rng.nextFloat() * 20, z = -120 - i * 110;
            if (planet.isGlobe()) {
                tmpDir.set(x, planet.radius, z).nor();
                Matrix4 m = ringFrame(tmpDir, planet.pointAbove(tmpDir, h, tmpA), 0f);
                rings.add(m);
            } else {
                rings.add(new Matrix4().setToTranslation(x, h, z));
            }
        }
    }

    private void addPillar(Vector3 up, Vector3 base, float yawDeg) {
        Pillar p = new Pillar();
        p.up.set(up);
        p.base.set(base);
        tangentFrame(up, yawDeg, p.ax, p.az);
        p.halfW = (8 + rng.nextFloat() * 25) / 2;
        p.halfD = (8 + rng.nextFloat() * 25) / 2;
        p.height = 30 + rng.nextFloat() * rng.nextFloat() * 260;
        pillars.add(p);
    }

    private void addRing(Vector3 up, Vector3 centre) {
        rings.add(ringFrame(up, centre, rng.nextFloat() * 360f));
    }

    /** Ring standing upright (its plane contains local up), facing a horizontal direction. */
    private Matrix4 ringFrame(Vector3 up, Vector3 centre, float yawDeg) {
        Vector3 ax = new Vector3(), az = new Vector3();
        tangentFrame(up, yawDeg, ax, az);
        return Basis.set(new Matrix4(), ax, up, az, centre);
    }

    /** Two horizontal axes for local up, rotated by yaw: ax x up = az completes a right-handed frame. */
    private void tangentFrame(Vector3 up, float yawDeg, Vector3 ax, Vector3 az) {
        // Start from world -Z projected onto the horizon (or X near the poles of that axis).
        tmpB.set(0, 0, 1);
        if (Math.abs(up.dot(tmpB)) > 0.95f) tmpB.set(1, 0, 0);
        az.set(tmpB).mulAdd(up, -tmpB.dot(up)).nor();
        az.rotate(up, yawDeg);
        ax.set(up).crs(az).nor();
    }

    private void randomDir(Vector3 out) {
        float z = rng.nextFloat() * 2 - 1, a = rng.nextFloat() * 2 * (float) Math.PI;
        float r = (float) Math.sqrt(1 - z * z);
        out.set(r * (float) Math.cos(a), z, r * (float) Math.sin(a));
    }

    private final Vector3 sample = new Vector3(), ringC = new Vector3(), seg = new Vector3();

    /**
     * Index of a ring flown through moving from a to b this step, or -1: the step's closest point
     * passes within RING_INNER of its centre. Rings are drawn turned parallel to the screen, so
     * "through the circle you see" is "close to its centre" from any direction (as race gates).
     */
    public int ringAlong(Vector3 a, Vector3 b) {
        seg.set(b).sub(a);
        float len2 = seg.len2(), reach = (float) Math.sqrt(len2) + RING_INNER;
        for (int i = 0; i < rings.size; i++) {
            rings.get(i).getTranslation(ringC);
            if (ringC.dst2(a) > reach * reach) continue;
            float f = len2 > 1e-9f ? MathUtils.clamp(sample.set(ringC).sub(a).dot(seg) / len2, 0f, 1f) : 0f;
            if (sample.set(seg).scl(f).add(a).dst2(ringC) <= RING_INNER * RING_INNER) return i;
        }
        return -1;
    }

    /** Remove pillars standing within `r` of point `c` (measured across the ground). */
    public void clearAround(Vector3 c, float r) {
        for (int i = pillars.size - 1; i >= 0; i--) {
            Pillar p = pillars.get(i);
            sample.set(c).sub(p.base);
            sample.mulAdd(p.up, -sample.dot(p.up));
            if (sample.len() < r + Math.max(p.halfW, p.halfD) * 1.42f) pillars.removeIndex(i);
        }
    }

    /**
     * True if the board touched a pillar anywhere on its way from `from` to `to` this step.
     * Sampled every 2 m, so a fast board (46 m per step at 2.8 km/s) cannot pass through one.
     */
    public boolean hitsPillarAlong(Vector3 from, Vector3 to, float margin) {
        int steps = Math.max(1, (int) Math.ceil(from.dst(to) / 2f));
        for (int i = 1; i <= steps; i++) {
            if (hitsPillar(sample.set(from).lerp(to, (float) i / steps), margin)) return true;
        }
        return false;
    }

    /**
     * Where the straight segment a-b first enters a pillar (padded by margin), as a fraction 0..1
     * along it, or -1 if it clears them all. Exact (slabs in each pillar's own frame), so a round
     * moving 15 m a step or a 900 m sight line cannot slip through.
     */
    public float segmentHitsPillar(Vector3 a, Vector3 b, float margin) {
        lastHit = null;
        float mx = (a.x + b.x) / 2, my = (a.y + b.y) / 2, mz = (a.z + b.z) / 2, half = a.dst(b) / 2;
        float best = -1f;
        for (Pillar pl : pillars) {
            float h2 = pl.height / 2;
            float cx = pl.base.x + pl.up.x * h2 - mx, cy = pl.base.y + pl.up.y * h2 - my, cz = pl.base.z + pl.up.z * h2 - mz;
            float reach = h2 + pl.halfW + pl.halfD + margin + half;
            if (cx * cx + cy * cy + cz * cz > reach * reach) continue;
            float t0 = 0f, t1 = 1f;
            // Each axis of the pillar's frame is a slab; the segment is inside where all three overlap.
            for (int axis = 0; axis < 3 && t0 <= t1; axis++) {
                Vector3 d = axis == 0 ? pl.ax : axis == 1 ? pl.up : pl.az;
                float lo = axis == 0 ? -pl.halfW - margin : axis == 1 ? -margin : -pl.halfD - margin;
                float hi = axis == 0 ? pl.halfW + margin : axis == 1 ? pl.height + margin : pl.halfD + margin;
                float s0 = (a.x - pl.base.x) * d.x + (a.y - pl.base.y) * d.y + (a.z - pl.base.z) * d.z;
                float s1 = (b.x - pl.base.x) * d.x + (b.y - pl.base.y) * d.y + (b.z - pl.base.z) * d.z;
                float ds = s1 - s0;
                if (Math.abs(ds) < 1e-9f) {
                    if (s0 < lo || s0 > hi) t1 = -1f;
                    continue;
                }
                float ta = (lo - s0) / ds, tb = (hi - s0) / ds;
                if (ta > tb) { float tmp = ta; ta = tb; tb = tmp; }
                t0 = Math.max(t0, ta);
                t1 = Math.min(t1, tb);
            }
            if (t0 <= t1 && (best < 0 || t0 < best)) { best = t0; lastHit = pl; }
        }
        return best;
    }

    /** The pillar the last segmentHitsPillar call hit first, or null. */
    public Pillar lastHit;

    /** True if a point (the board's centre, padded by margin) is inside a pillar. */
    public boolean hitsPillar(Vector3 p, float margin) {
        for (Pillar pl : pillars) {
            float dx = p.x - pl.base.x, dy = p.y - pl.base.y, dz = p.z - pl.base.z;
            if (dx * dx + dy * dy + dz * dz > 600f * 600f) continue;   // far away: skip quickly
            float h = dx * pl.up.x + dy * pl.up.y + dz * pl.up.z;
            if (h < -margin || h > pl.height + margin) continue;
            float a = dx * pl.ax.x + dy * pl.ax.y + dz * pl.ax.z;
            float b = dx * pl.az.x + dy * pl.az.y + dz * pl.az.z;
            if (Math.abs(a) < pl.halfW + margin && Math.abs(b) < pl.halfD + margin) return true;
        }
        return false;
    }
}
