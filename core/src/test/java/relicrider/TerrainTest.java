package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

/** The globe's relief: the drawn mesh and the collision agree, its shape, and flying into it. */
public class TerrainTest {
    final Tunables t = new Tunables();
    final Planet planet = new Planet().set(t.planetRadius, t.terrainRelief);
    final Terrain terrain = planet.terrain;

    static Vector3 randomDir(RandomXS128 r, Vector3 out) {
        float z = r.nextFloat() * 2 - 1, a = r.nextFloat() * 2 * (float) Math.PI, s = (float) Math.sqrt(1 - z * z);
        return out.set(s * (float) Math.cos(a), z, s * (float) Math.sin(a));
    }

    @Test public void theGroundIsTheDrawnMeshExactly() {
        Vector3 p = new Vector3(), n = new Vector3(), d = new Vector3();
        for (int f = 0; f < 6; f++) for (int j = 0; j <= Terrain.N; j += 7) for (int i = 0; i <= Terrain.N; i += 5) {
            terrain.node(f, i, j, p, n);
            assertEquals("node " + f + "," + i + "," + j, p.len(), terrain.groundRadius(d.set(p).nor(), null), 0.01f);
        }
        // Between nodes the ground is a plane through three of them: no steps along a 3 km line.
        Vector3 a = new Vector3(1, 0.3f, 0.2f).nor(), b = new Vector3(0.8f, 0.5f, -0.3f).nor();
        float last = Float.NaN;
        for (int k = 0; k <= 3000; k++) {
            float g = terrain.groundRadius(d.set(a).lerp(b, k / 3000f).nor(), null);
            if (!Float.isNaN(last)) assertEquals("step at " + k, last, g, 1.2f);   // 1 m apart, under 50 deg
            last = g;
        }
    }

    @Test public void heightsAreMeasuredFromTheHills() {
        RandomXS128 r = new RandomXS128(3);
        Vector3 d = new Vector3(), p = new Vector3();
        for (int k = 0; k < 500; k++) {
            randomDir(r, d);
            assertEquals(40f, planet.altitude(planet.pointAbove(d, 40f, p)), 0.02f);
            assertEquals(40f, planet.seaHeight(planet.pointAboveSea(d, 40f, p)), 0.02f);
        }
    }

    @Test public void lakesLieAtSeaLevelAndTheSpawnBasinIsFlat() {
        RandomXS128 r = new RandomXS128(5);
        Vector3 d = new Vector3();
        int lakes = 0;
        for (int k = 0; k < 20000; k++) {
            randomDir(r, d);
            float wx = d.x * planet.radius, wy = d.y * planet.radius - planet.radius, wz = d.z * planet.radius;
            if (Terrain.fbm(wx * 0.0015f + 91f, wy * 0.0015f + 91f, wz * 0.0015f + 91f) < Terrain.LAKE) {
                lakes++;
                assertEquals(0f, terrain.height(d.x, d.y, d.z), 0f);
            }
        }
        assertTrue("some lakes: " + lakes, lakes > 100);
        for (int k = 0; k < 200; k++) {   // within 250 m of the pole
            float a = k * 0.1f, s = 240f / planet.radius * (k % 10) / 10f;
            d.set((float) Math.sin(s) * (float) Math.cos(a), (float) Math.cos(s), (float) Math.sin(s) * (float) Math.sin(a));
            assertEquals("only the facets' sag (0.3 m across a 110 m cell diagonal)", 0f, planet.groundHeight(d), 0.35f);
        }
    }

    @Test public void reliefHasMountainsCliffsAndPlains() {
        Vector3 p = new Vector3(), n = new Vector3(), up = new Vector3();
        float max = 0;
        Vector3 peak = new Vector3();
        int nodes = 0, steep = 0, flat = 0, high = 0;
        for (int f = 0; f < 6; f++) for (int j = 0; j <= Terrain.N; j++) for (int i = 0; i <= Terrain.N; i++) {
            terrain.node(f, i, j, p, n);
            float h = p.len() - planet.radius;
            up.set(p).nor();
            float slope = (float) Math.toDegrees(Math.atan2(new Vector3(up).crs(n).len(), up.dot(n)));
            nodes++;
            if (h > max) { max = h; peak.set(up); }
            if (slope > 25f) steep++;
            if (slope < 8f) flat++;   // a level board at 100 m/s slides up these (asin(15/100) = 8.6 deg)
            if (h > 150f) high++;
        }
        System.out.printf("highest peak %.0f m from the spawn, bearing %.0f deg%n",
                planet.radius * Math.atan2(Math.sqrt(peak.x * peak.x + peak.z * peak.z), peak.y), Math.toDegrees(Math.atan2(peak.x, -peak.z)));
        System.out.printf("terrain: max %.0f m, slopes over 25 deg %.1f%%, under 8 deg %.0f%%, over 150 m %.1f%%%n",
                max, 100f * steep / nodes, 100f * flat / nodes, 100f * high / nodes);
        assertTrue("peaks near the relief, got " + max, max > 0.7f * t.terrainRelief && max <= t.terrainRelief);
        assertTrue("some cliffs", steep > nodes / 400);
        assertTrue("mostly ground a board can skim", flat > nodes / 2);
        assertTrue("ranges, not everywhere", high > nodes / 200 && high < nodes / 5);
    }

    @Test public void raceLegsClearTheHills() {
        RaceTrack track = new RaceTrack(planet, 11L, t);   // the game's seed
        float worst = Float.MAX_VALUE, highest = 0;
        for (int i = 0; i < track.gates.size; i++) {
            RaceTrack.Gate a = track.gates.get(i), b = track.gates.get((i + 1) % track.gates.size);
            worst = Math.min(worst, RaceTrack.lowestAlong(planet, a.centre, b.centre));
            highest = Math.max(highest, planet.altitude(a.centre));
            assertTrue("gate " + i + " at least its min height", planet.altitude(a.centre) >= t.raceMinHeight - 0.1f);
        }
        System.out.printf("race over hills: lowest leg %.0f m above ground, highest gate %.0f m%n", worst, highest);
        assertTrue("every leg clears the ground by the gate radius + 10 m: " + worst, worst >= t.raceGateRadius + 9.9f);
    }

    /** A point whose ground slopes between lo and hi degrees, and its uphill direction. */
    Vector3 findSlope(float lo, float hi, Vector3 uphill) {
        RandomXS128 r = new RandomXS128(9);
        Vector3 d = new Vector3(), n = new Vector3(), g = new Vector3();
        for (int k = 0; k < 200000; k++) {
            randomDir(r, d);
            planet.pointAbove(d, 0f, g);
            planet.groundNormal(g, n);
            float s = (float) Math.toDegrees(Math.atan2(new Vector3(d).crs(n).len(), d.dot(n)));
            // Away from triangle edges: the same normal 8 m up- and downhill.
            uphill.set(n).mulAdd(d, -n.dot(d)).nor().scl(-1f);
            if (s < lo || s > hi) continue;
            Vector3 n2 = planet.groundNormal(new Vector3(g).mulAdd(uphill, 8f), new Vector3());
            Vector3 n3 = planet.groundNormal(new Vector3(g).mulAdd(uphill, -12f), new Vector3());
            if (n2.dot(n) > 0.9999f && n3.dot(n) > 0.9999f) return g;
        }
        fail("no " + lo + "-" + hi + " deg slope found");
        return null;
    }

    /** Level at 100 m/s straight up the slope, starting 0.5 m above the ground 8 m downhill, for 0.3 s. */
    FlightModel flyUp(Vector3 ground, Vector3 uphill) {
        FlightModel m = new FlightModel();
        m.reset(t);
        Vector3 up = planet.upAt(ground, new Vector3());
        Vector3 start = new Vector3(ground).mulAdd(uphill, -8f);
        start.mulAdd(up, 0.5f - planet.altitude(start));
        Vector3 level = new Vector3(uphill).mulAdd(up, -uphill.dot(up)).nor();
        m.resetTo(t, start, level, 100f);
        BoardInput in = new BoardInput();
        for (int i = 0; i < 18 && !m.crashed; i++) m.step(in, t, 1f / 60f);
        return m;
    }

    @Test public void aHillsideStopsYouLikeTheFloorAndAGentleRiseLiftsYou() {
        // Predicted: level at 100 m/s, a slope steeper than asin(15/100) = 8.6 deg crashes.
        Vector3 uphill = new Vector3();
        Vector3 steep = findSlope(14f, 30f, uphill);
        assertTrue("into a 14-30 deg hillside at 100 m/s: crash", flyUp(steep, uphill).crashed);
        Vector3 gentle = findSlope(2f, 6f, uphill);
        FlightModel m = flyUp(gentle, uphill);
        assertFalse("a 2-6 deg rise at 100 m/s slides you up it", m.crashed);
        assertTrue("climbing with the ground, " + m.climbRate, m.climbRate > 1f);
    }

    @Test public void buildsQuickly() {
        long t0 = System.nanoTime();
        new Planet().set(4321f, 200f);
        float ms = (System.nanoTime() - t0) / 1e6f;
        System.out.printf("terrain built in %.0f ms%n", ms);
        assertTrue("under a second on the desktop: " + ms, ms < 1000f);
    }
}
