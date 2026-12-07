package skysurf;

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

    private final Vector3 sample = new Vector3();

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
