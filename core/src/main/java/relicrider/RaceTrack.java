package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * A closed loop of gates around the spawn point, on the flat world or the globe. Gate 0 is the
 * start/finish line. Each gate faces along the track and stands upright on local up. Plain maths.
 */
public final class RaceTrack {
    public static final class Gate {
        public final Vector3 centre = new Vector3(), forward = new Vector3(), up = new Vector3();
        public float radius;
    }

    public final Array<Gate> gates = new Array<>();

    public RaceTrack(Planet planet, long seed, Tunables t) {
        RandomXS128 rng = new RandomXS128(seed);
        int n = Math.max(3, t.raceGates);
        float step = MathUtils.PI2 / n;
        for (int i = 0; i < n; i++) {
            Gate g = new Gate();
            g.radius = t.raceGateRadius;
            // Gate 0 sits on the loop at a fixed height; the rest wobble in, out, up and down.
            float az = i == 0 ? 0 : i * step + (rng.nextFloat() - 0.5f) * step * 0.5f;
            float d = i == 0 ? t.raceLoopRadius : t.raceLoopRadius + (rng.nextFloat() * 2 - 1) * t.raceWobble;
            float h = i == 0 ? (t.raceMinHeight + t.raceMaxHeight) / 2
                    : t.raceMinHeight + rng.nextFloat() * (t.raceMaxHeight - t.raceMinHeight);
            planet.pointAtPolar(d, az + MathUtils.PI / 2, h, g.centre);   // start abeam the spawn, loop clockwise
            planet.upAt(g.centre, g.up);
            gates.add(g);
        }
        if (planet.terrain != null) clearHills(planet, t.raceGateRadius + 10f);
        // Each gate faces from the previous gate toward the next, levelled onto its horizon.
        for (int i = 0; i < n; i++) {
            Gate g = gates.get(i), prev = gates.get((i + n - 1) % n), next = gates.get((i + 1) % n);
            g.forward.set(next.centre).sub(prev.centre);
            g.forward.mulAdd(g.up, -g.forward.dot(g.up)).nor();
        }
    }

    /**
     * Hills between gates: raise both ends of any leg whose straight line dips within `clear` of
     * the ground, until every leg clears it (a few passes, as raising one leg moves its neighbours).
     */
    private void clearHills(Planet planet, float clear) {
        for (int pass = 0; pass < 8; pass++) {
            boolean moved = false;
            for (int i = 0; i < gates.size; i++) {
                Gate a = gates.get(i), b = gates.get((i + 1) % gates.size);
                float lift = clear - lowestAlong(planet, a.centre, b.centre);
                if (lift <= 0f) continue;
                a.centre.mulAdd(a.up, lift + 1f);
                b.centre.mulAdd(b.up, lift + 1f);
                moved = true;
            }
            if (!moved) return;
        }
    }

    /** The least height above the ground along the straight line a-b, sampled every ~10 m. */
    static float lowestAlong(Planet planet, Vector3 a, Vector3 b) {
        int n = Math.max(2, (int) (a.dst(b) / 10f));
        float low = Float.MAX_VALUE;
        Vector3 p = new Vector3();
        for (int k = 0; k <= n; k++) low = Math.min(low, planet.altitude(p.set(a).lerp(b, (float) k / n)));
        return low;
    }

    /**
     * True if moving from a to b this step passed within the gate's radius of its centre, from any
     * direction: the gates are drawn as rings always facing the camera, so "through the circle
     * you see" is "close to its centre". The closest point of the whole step counts, so a fast
     * step (46 m at 2.8 km/s) cannot skip over a gate.
     */
    public boolean crosses(Gate g, Vector3 a, Vector3 b) { return crossesGate(g, a, b); }

    /** {@link #crosses} without a track (the endless run's gates). */
    public static boolean crossesGate(Gate g, Vector3 a, Vector3 b) {
        float hx = b.x - a.x, hy = b.y - a.y, hz = b.z - a.z, len2 = hx * hx + hy * hy + hz * hz;
        float cx = g.centre.x - a.x, cy = g.centre.y - a.y, cz = g.centre.z - a.z;
        float f = len2 > 1e-9f ? MathUtils.clamp((cx * hx + cy * hy + cz * hz) / len2, 0f, 1f) : 0f;
        float dx = cx - hx * f, dy = cy - hy * f, dz = cz - hz * f;
        return dx * dx + dy * dy + dz * dz <= g.radius * g.radius;
    }

    /** Length of the loop through the gate centres, metres. */
    public float length() {
        float sum = 0;
        for (int i = 0; i < gates.size; i++) sum += gates.get(i).centre.dst(gates.get((i + 1) % gates.size).centre);
        return sum;
    }
}
