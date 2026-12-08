package relicrider;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * Greybox scenery on the flat plane or spread over the globe: rock to dodge and rings for depth
 * and speed reference (no scoring). Every solid is an oriented box, drawn exactly at its hitbox,
 * so collisions, sight lines and pursuer avoidance work the same for all of them; the kinds differ
 * in size and in how boxes combine:
 * <ul>
 * <li>singles: spires (the original 8-33 m columns), needles (5-10 m wide, 140-340 m tall),
 *     stumps (30-60 m wide, 12-42 m tall) and leaning spires (tilted 8-20 deg);</li>
 * <li>landmarks: groves (8-18 thin spires 20 m+ apart, a slalom), arches (two legs and a lintel
 *     30-70 m apart to fly through), stepped towers (3-5 tiers), mesas (60-220 m flat tops, some
 *     with a spire on top) and monoliths (300-500 m slabs seen from km away).</li>
 * </ul>
 * Each stands along the local up of its site; on hills a footing sinks to the lowest ground under
 * it, and grows by the slope, so no edge floats. Plain maths, no Gdx.* calls.
 */
public final class SkyWorld {
    public static final float RING_OUTER = 12f, RING_INNER = 9f;

    public static final int SPIRE = 0, NEEDLE = 1, STUMP = 2, LEANING = 3, GROVE = 4, ARCH = 5, LINTEL = 6,
            TIER = 7, MESA = 8, MONOLITH = 9;

    /** A box: base point (bottom face centre), its own axes, half sizes, height along `up`. */
    public static final class Pillar {
        public final Vector3 base = new Vector3(), up = new Vector3(), ax = new Vector3(), az = new Vector3();
        public float halfW, halfD, height;
        /** What it is part of (SPIRE ... MONOLITH; an arch's lintel is LINTEL). */
        public int kind;
        /** The structure it belongs to: boxes of one arch, grove or tower share it. */
        public int group;
        /** Its top is open, level and standing on the ground (a turret could sit there). */
        public boolean perch;

        /** Unit-box transform: centred halfway up, scaled to size. */
        public Matrix4 transform(Matrix4 out) {
            Vector3 centre = new Vector3(base).mulAdd(up, height / 2);
            return Basis.set(out, ax, up, az, centre).scale(halfW * 2, height, halfD * 2);
        }
    }

    public final Array<Pillar> pillars = new Array<>();
    public final Array<Matrix4> rings = new Array<>();
    public final Planet planet;

    /** Landmark footprints (ground point x, y, z, radius), kept apart and clear of single spires. */
    private final Array<float[]> footprints = new Array<>();
    private final RandomXS128 rng;
    private int groups;
    private final Vector3 tmpDir = new Vector3(), tmpA = new Vector3(), tmpB = new Vector3();
    // A site being built: its ground point and frame.
    private final Vector3 sg = new Vector3(), su = new Vector3(), sx = new Vector3(), sz = new Vector3();

    public SkyWorld(long seed, Planet planet) {
        this.planet = planet;
        rng = new RandomXS128(seed);
        // The ground the world spreads over, and how many of each kind per square km.
        float km2 = planet.isGlobe() ? 4f * (float) Math.PI * planet.radius * planet.radius / 1e6f : 3.6f * 3.6f;
        float scale = planet.isGlobe() ? 1f : 1.9f;   // the flat world was always twice as dense
        float area = km2 * scale;

        heroes();
        place(MONOLITH, count(area, 0.035f));
        place(MESA, count(area, 0.10f));
        place(TIER, count(area, 0.08f));
        place(ARCH, count(area, 0.12f));
        place(GROVE, count(area, 0.08f));
        int spires = Math.min(4000, count(area, 7.2f));
        for (int i = 0, tries = 0; i < spires && tries < spires * 20; tries++) {
            float r = rng.nextFloat();
            int kind = r < 0.64f ? SPIRE : r < 0.80f ? NEEDLE : r < 0.94f ? STUMP : LEANING;
            if (randomSite(singleRadius(kind), false)) { single(kind); i++; }
        }
        addSpawnRunRings();
        int ringCount = planet.isGlobe() ? Math.max(50, pillars.size / 8) : 50;
        while (rings.size < ringCount) {
            if (planet.isGlobe()) {
                randomDir(tmpDir);
                addRing(tmpDir, planet.pointAbove(tmpDir, 20 + rng.nextFloat() * 120, tmpA));
            } else {
                float x = (rng.nextFloat() * 2 - 1) * 1500, z = (rng.nextFloat() * 2 - 1) * 1500;
                addRing(tmpDir.set(0, 1, 0), tmpA.set(x, 20 + rng.nextFloat() * 120, z));
            }
        }
    }

    private static int count(float area, float perKm2) { return Math.round(area * perKm2); }

    // ---- Sites ---------------------------------------------------------------------------------

    /**
     * Pick a random site whose footprint (radius r) clears the spawn run and, for a landmark, every
     * other landmark by 80 m; a single only has to stay out of landmark footprints. Sets sg/su/sx/sz.
     */
    private boolean randomSite(float r, boolean landmark) {
        if (planet.isGlobe()) {
            randomDir(tmpDir);
            planet.pointAbove(tmpDir, 0, sg);
            su.set(tmpDir);
        } else {
            sg.set((rng.nextFloat() * 2 - 1) * 1800, 0, (rng.nextFloat() * 2 - 1) * 1800);
            su.set(0, 1, 0);
        }
        if (nearSpawnRun(sg, r + (landmark ? 60f : 0f))) return false;
        if (landmark && sg.len2() < 400f * 400f) return false;   // the spawn's own sky stays open
        for (float[] f : footprints) {
            float gap = landmark ? f[3] + r + 80f : f[3] + r + 12f;
            float dx = sg.x - f[0], dy = sg.y - f[1], dz = sg.z - f[2];
            if (dx * dx + dy * dy + dz * dz < gap * gap) return false;
        }
        tangentFrame(su, rng.nextFloat() * 360f, sx, sz);
        return true;
    }

    /** A site `distance` along the ground from the spawn, bearing `azimuth`, facing yaw (deg) from the meridian. */
    private void fixedSite(float distance, float azimuth, float yawDeg) {
        planet.pointAtPolar(distance, azimuth, 0f, sg);
        planet.upAt(sg, su);
        tangentFrame(su, yawDeg, sx, sz);
    }

    /** Near the spawn run (from the origin / north pole along -Z), padded by r. */
    private boolean nearSpawnRun(Vector3 p, float r) {
        if (planet.isGlobe() && p.y < -0.2f * planet.radius) return false;   // the other side of the globe
        return Math.abs(p.x) < 60 + r && p.z > -500 - r && p.z < 60 + r;
    }

    private void footprint(float r) { footprints.add(new float[]{sg.x, sg.y, sg.z, r}); }

    /** Height of the ground at offset (dx, dz) in the site's frame, above the site's ground point along su. */
    private float groundRel(float dx, float dz) {
        if (!planet.isGlobe()) return 0f;
        tmpB.set(sg).mulAdd(sx, dx).mulAdd(sz, dz).sub(planet.centre).nor();
        planet.pointAbove(tmpB, 0f, tmpB);
        return tmpB.sub(sg).dot(su);
    }

    /** Lowest (min true) or highest ground under a footprint centred at (dx, dz), 3 x 3 samples. */
    private float groundUnder(float dx, float dz, float hw, float hd, boolean min) {
        float best = min ? Float.MAX_VALUE : -Float.MAX_VALUE;
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            float g = groundRel(dx + a * hw, dz + b * hd);
            best = min ? Math.min(best, g) : Math.max(best, g);
        }
        return best;
    }

    // ---- Boxes ---------------------------------------------------------------------------------

    /** A box in the current site's frame, offset (dx, dz), its bottom `bottom` above the site's ground. */
    private Pillar box(int kind, float dx, float dz, float hw, float hd, float bottom, float height) {
        Pillar p = new Pillar();
        p.kind = kind;
        p.group = groups;
        p.up.set(su);
        p.ax.set(sx);
        p.az.set(sz);
        p.base.set(sg).mulAdd(sx, dx).mulAdd(sz, dz).mulAdd(su, bottom);
        p.halfW = hw;
        p.halfD = hd;
        p.height = height;
        pillars.add(p);
        return p;
    }

    /**
     * A box standing on the ground at (dx, dz): its foot at the lowest ground under it (sunk into
     * a slope), grown by the slope so it stands `height` over the highest ground it touches.
     */
    private Pillar footed(int kind, float dx, float dz, float hw, float hd, float height) {
        float lo = groundUnder(dx, dz, hw, hd, true), hi = groundUnder(dx, dz, hw, hd, false);
        // Sunk 1 m, more on a slope and far from the site's middle (its up leans off the local up there).
        float sink = hi - lo > 0.01f ? 1f + 0.2f * (hi - lo) + 0.01f * (Math.abs(dx) + Math.abs(dz)) : 0f;
        return box(kind, dx, dz, hw, hd, lo - sink, height + (hi - lo) + sink);
    }

    private static float singleRadius(int kind) {
        return kind == STUMP ? 43f : kind == LEANING ? 30f : 24f;
    }

    private void single(int kind) {
        float r = rng.nextFloat(), r2 = rng.nextFloat(), r3 = rng.nextFloat();
        switch (kind) {
            case NEEDLE: footed(NEEDLE, 0, 0, 2.5f + r * 2.5f, 2.5f + r2 * 2.5f, 140f + r3 * 200f).perch = true; break;
            case STUMP: footed(STUMP, 0, 0, 14f + r * 16f, 14f + r2 * 16f, 12f + r3 * 30f).perch = true; break;
            case LEANING: leaning(5f + r * 7f, 5f + r2 * 7f, 70f + r3 * 150f, 8f + rng.nextFloat() * 12f); break;
            default: footed(SPIRE, 0, 0, (8 + r * 25) / 2, (8 + r2 * 25) / 2, 30 + r3 * rng.nextFloat() * 260).perch = true;
        }
        groups++;
    }

    /** A spire tipped over by `tiltDeg` about the site's z axis, its low edge sunk into the ground. */
    private void leaning(float hw, float hd, float height, float tiltDeg) {
        float t = tiltDeg * com.badlogic.gdx.math.MathUtils.degRad;
        float lo = groundUnder(0, 0, hw, hd, true);
        float rise = hw * (float) Math.sin(t);
        Pillar p = box(LEANING, 0, 0, hw, hd, lo - rise - 2f, height + rise + 2f);
        p.up.rotateRad(sz, t);
        p.ax.rotateRad(sz, t);
    }

    // ---- Landmarks -----------------------------------------------------------------------------

    /** Two landmarks seen from the spawn: an arch over the run ahead, and a monolith on the horizon. */
    private void heroes() {
        fixedSite(1150f, 0f, 0f);
        arch(45f, 9f, 9f, 55f, 12f);
        fixedSite(2500f, 0.32f, 25f);
        monolith(30f, 12f, 420f);
    }

    private void place(int kind, int n) {
        for (int i = 0, tries = 0; i < n && tries < n * 40; tries++) {
            float r = rng.nextFloat(), r2 = rng.nextFloat(), r3 = rng.nextFloat(), r4 = rng.nextFloat();
            switch (kind) {
                case MONOLITH: {
                    float hw = 14f + r * 12f, hd = 6f + r2 * 6f;
                    if (!randomSite(hw + 10f, true)) continue;
                    monolith(hw, hd, 300f + r3 * 200f);
                    break;
                }
                case MESA: {
                    float hw = 30f + r * 80f, hd = 25f + r2 * 60f;
                    if (!randomSite((float) Math.sqrt(hw * hw + hd * hd), true)) continue;
                    mesa(hw, hd, 35f + r3 * 75f, r4);
                    break;
                }
                case TIER: {
                    float half = 24f + r * 24f;
                    if (!randomSite(half * 1.42f, true)) continue;
                    tower(half, 3 + (int) (r2 * 3f), r3);
                    break;
                }
                case ARCH: {
                    float gap = 30f + r * 40f, leg = 6f + r2 * 6f;
                    if (!randomSite(gap / 2 + 2 * leg + 5f, true)) continue;
                    arch(gap, leg, 6f + r3 * 8f, 35f + r4 * 80f, 8f + rng.nextFloat() * 8f);
                    break;
                }
                default: {
                    float radius = 70f + r * 80f;
                    if (!randomSite(radius + 6f, true)) continue;
                    grove(radius, 8 + (int) (r2 * 11f));
                }
            }
            i++;
        }
    }

    private void monolith(float hw, float hd, float height) {
        footed(MONOLITH, 0, 0, hw, hd, height);
        footprint(hw + 10f);
        groups++;
    }

    /** A flat-topped butte; `r` < 0.35 puts a spire on its top. */
    private void mesa(float hw, float hd, float height, float r) {
        Pillar m = footed(MESA, 0, 0, hw, hd, height);
        m.perch = true;
        if (r < 0.35f) {
            float top = bottomOf(m) + m.height, sh = 4f + r * 18f;
            box(MESA, (r - 0.17f) * hw, (0.17f - r) * hd, sh, sh, top - 0.5f, 40f + r * 200f);
            m.perch = false;
        }
        footprint((float) Math.sqrt(hw * hw + hd * hd));
        groups++;
    }

    /** A stepped tower: `tiers` boxes, each ~0.7 the width of the one below; r > 0.6 tops it with an obelisk. */
    private void tower(float half, int tiers, float r) {
        Pillar below = footed(TIER, 0, 0, half, half, 14f + r * 16f);
        float top = bottomOf(below) + below.height;
        float h = half;
        for (int k = 1; k < tiers; k++) {
            h *= 0.68f + 0.1f * rng.nextFloat();
            float th = 14f + rng.nextFloat() * 16f;
            below = box(TIER, 0, 0, h, h, top - 0.5f, th + 0.5f);
            top += th;
        }
        if (r > 0.6f) box(TIER, 0, 0, h * 0.3f, h * 0.3f, top - 0.5f, 40f + r * 60f);
        else below.perch = true;
        footprint(half * 1.42f);
        groups++;
    }

    /** A box's bottom above the current site's ground point, along su. */
    private float bottomOf(Pillar p) { return tmpA.set(p.base).sub(sg).dot(su); }

    /**
     * Two legs `gap` apart (clear span) and a lintel across them, its underside `clearance` above
     * the highest ground under the span: fly through along the site's z.
     */
    private void arch(float gap, float legHalf, float depthHalf, float clearance, float thick) {
        float span = gap / 2 + 2 * legHalf;
        float bottom = groundUnder(0, 0, span, depthHalf, false) + clearance;
        float lintelTop = bottom + thick;
        for (int s = -1; s <= 1; s += 2) {
            float dx = s * (gap / 2 + legHalf);
            float lo = groundUnder(dx, 0, legHalf, depthHalf, true) - 1f;
            box(ARCH, dx, 0, legHalf, depthHalf, lo, lintelTop - lo);
        }
        box(LINTEL, 0, 0, span, depthHalf, bottom, thick);
        footprint(span + 5f);
        groups++;
    }

    /** A cluster of thin spires at least 20 m apart within `radius`: a slalom. */
    private void grove(float radius, int n) {
        Array<float[]> at = new Array<>();
        for (int tries = 0; at.size < n && tries < n * 30; tries++) {
            float a = rng.nextFloat() * 2 * (float) Math.PI, d = radius * (float) Math.sqrt(rng.nextFloat());
            float dx = d * (float) Math.cos(a), dz = d * (float) Math.sin(a);
            boolean ok = true;
            for (float[] o : at) if ((o[0] - dx) * (o[0] - dx) + (o[1] - dz) * (o[1] - dz) < 20f * 20f) { ok = false; break; }
            if (!ok) continue;
            at.add(new float[]{dx, dz});
            float hw = 2f + rng.nextFloat() * 3f, centre = 1f - d / radius;   // taller toward the middle
            footed(GROVE, dx, dz, hw, hw, 40f + (60f + rng.nextFloat() * 70f) * (0.4f + 0.6f * centre));
        }
        footprint(radius + 6f);
        groups++;
    }

    // ---- Rings ---------------------------------------------------------------------------------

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

    // ---- Queries -------------------------------------------------------------------------------

    private final Vector3 sample = new Vector3(), ringC = new Vector3();

    /**
     * Index of a ring flown through moving from a to b this step, or -1: the step crosses the
     * ring's plane within RING_INNER of its centre. Scenery rings stand fixed (upright, facing
     * their local Z; only race gates turn to the screen), so flying past one edge-on, through its
     * bar, is not through it. Every look draws its opening inside this circle ({@link RingShape}),
     * so wherever you fly through what you see, it counts.
     */
    public int ringAlong(Vector3 a, Vector3 b) {
        float reach = a.dst(b) + RING_OUTER * 2f;
        for (int i = 0; i < rings.size; i++) {
            rings.get(i).getTranslation(ringC);
            if (ringC.dst2(a) > reach * reach) continue;
            if (throughRing(rings.get(i), a, b, RING_INNER)) return i;
        }
        return -1;
    }

    /** True if the segment a-b crosses ring frame m's plane (local Z = 0) within `radius` of its centre. */
    public static boolean throughRing(Matrix4 m, Vector3 a, Vector3 b, float radius) {
        float[] v = m.val;
        float cx = v[Matrix4.M03], cy = v[Matrix4.M13], cz = v[Matrix4.M23];
        float za = (a.x - cx) * v[Matrix4.M02] + (a.y - cy) * v[Matrix4.M12] + (a.z - cz) * v[Matrix4.M22];
        float zb = (b.x - cx) * v[Matrix4.M02] + (b.y - cy) * v[Matrix4.M12] + (b.z - cz) * v[Matrix4.M22];
        if ((za > 0f) == (zb > 0f) || za == zb) return false;
        float f = za / (za - zb);
        float px = a.x + (b.x - a.x) * f - cx, py = a.y + (b.y - a.y) * f - cy, pz = a.z + (b.z - a.z) * f - cz;
        float x = px * v[Matrix4.M00] + py * v[Matrix4.M10] + pz * v[Matrix4.M20];
        float y = px * v[Matrix4.M01] + py * v[Matrix4.M11] + pz * v[Matrix4.M21];
        return x * x + y * y <= radius * radius;
    }

    /** Remove every structure with a box standing within `r` of point `c` (across the ground), whole. */
    public void clearAround(Vector3 c, float r) {
        com.badlogic.gdx.utils.IntSet doomed = new com.badlogic.gdx.utils.IntSet();
        for (int i = 0; i < pillars.size; i++) {   // indexed: callers may already be iterating pillars
            Pillar p = pillars.get(i);
            sample.set(c).sub(p.base);
            sample.mulAdd(p.up, -sample.dot(p.up));
            if (sample.len() < r + Math.max(p.halfW, p.halfD) * 1.42f) doomed.add(p.group);
        }
        if (doomed.size == 0) return;
        for (int i = pillars.size - 1; i >= 0; i--) if (doomed.contains(pillars.get(i).group)) pillars.removeIndex(i);
    }

    /**
     * True if the board touched a pillar anywhere on its way from `from` to `to` this step: the exact
     * swept test in one pass over the pillars (it sampled every 2 m before, a scan per sample, and a
     * sample gap could clip a corner). Leaves lastHit alone.
     */
    public boolean hitsPillarAlong(Vector3 from, Vector3 to, float margin) {
        return firstHit(from, to, margin) >= 0f;
    }

    /**
     * Where the straight segment a-b first enters a pillar (padded by margin), as a fraction 0..1
     * along it, or -1 if it clears them all. Exact (slabs in each pillar's own frame), so a round
     * moving 15 m a step or a 900 m sight line cannot slip through.
     */
    public float segmentHitsPillar(Vector3 a, Vector3 b, float margin) {
        float f = firstHit(a, b, margin);
        lastHit = hitPillar;
        return f;
    }

    private Pillar hitPillar;

    private float firstHit(Vector3 a, Vector3 b, float margin) {
        hitPillar = null;
        float mx = (a.x + b.x) / 2, my = (a.y + b.y) / 2, mz = (a.z + b.z) / 2, half = a.dst(b) / 2;
        float best = -1f;
        for (int i = 0; i < pillars.size; i++) {   // indexed: callers may already be iterating pillars
            Pillar pl = pillars.get(i);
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
            if (t0 <= t1 && (best < 0 || t0 < best)) { best = t0; hitPillar = pl; }
        }
        return best;
    }

    /** The pillar the last segmentHitsPillar call hit first, or null. */
    public Pillar lastHit;

    /** True if a point (the board's centre, padded by margin) is inside a pillar. */
    public boolean hitsPillar(Vector3 p, float margin) {
        for (int i = 0; i < pillars.size; i++) {   // indexed: callers may already be iterating pillars
            Pillar pl = pillars.get(i);
            float dx = p.x - pl.base.x, dy = p.y - pl.base.y, dz = p.z - pl.base.z;
            // Far away: skip quickly. Measured from the box's middle, so a 500 m monolith's top counts.
            float h2 = pl.height / 2, reach = h2 + pl.halfW + pl.halfD + margin;
            float cx = dx - pl.up.x * h2, cy = dy - pl.up.y * h2, cz = dz - pl.up.z * h2;
            if (cx * cx + cy * cy + cz * cz > reach * reach) continue;
            float h = dx * pl.up.x + dy * pl.up.y + dz * pl.up.z;
            if (h < -margin || h > pl.height + margin) continue;
            float a = dx * pl.ax.x + dy * pl.ax.y + dz * pl.ax.z;
            float b = dx * pl.az.x + dy * pl.az.y + dz * pl.az.z;
            if (Math.abs(a) < pl.halfW + margin && Math.abs(b) < pl.halfD + margin) return true;
        }
        return false;
    }
}
