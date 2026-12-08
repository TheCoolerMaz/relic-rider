package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

/** Vapour and carve streak strength from the speed a turn costs (FlightModel.turnShed, measured at the 320 m/s cruise). */
public class TrailsTest {
    @Test public void straightFlightMakesNoCarveStreaks() {
        assertEquals(0f, Trails.bleed(320f, 0f), 1e-6f);
        assertEquals(Trails.VAPOUR_BASE, Trails.vapour(320f, 0f), 1e-6f);
    }

    @Test public void aDriftOrShallowBankShowsClearly() {
        float slide = Trails.bleed(320f, 24f), bank20 = Trails.bleed(320f, 28f);
        assertTrue("held A/D slide ~0.5, got " + slide, slide > 0.4f && slide < 0.6f);
        assertTrue("20 deg bank ~0.55, got " + bank20, bank20 > 0.45f && bank20 < 0.65f);
    }

    @Test public void hardTurnsAreNearlyFull() {
        assertTrue(Trails.bleed(320f, 68f) > 0.85f);
        assertEquals(1f, Trails.bleed(320f, 122f), 1e-6f);
        assertEquals(1f, Trails.vapour(320f, 122f), 1e-6f);
    }

    @Test public void theCarvingRailDrawsItsLine() {
        float base = Trails.vapour(320f, 19f);
        assertEquals("full edge at cruise", Trails.RAIL_LINE, Trails.railLine(320f, 1f, base), 1e-6f);
        assertEquals("the other rail keeps the turn's vapour", base, Trails.railLine(320f, -1f, base), 1e-6f);
        assertEquals("no line from a slow board", 0f, Trails.railLine(30f, 1f, 0f), 1e-6f);
    }

    @Test public void noAirflowNoStreaks() {
        assertEquals(0f, Trails.bleed(40f, 122f), 1e-6f);
        assertTrue(Trails.bleed(100f, 122f) < Trails.bleed(200f, 122f));
    }

    /** Streaks frame the rider from halfway out to the edge of the view, not a tight ring round the rider (designer, 2026-12-07). */
    @Test public void streaksAreBornInTheOuterHalfOfTheView() {
        Vector3 eye = new Vector3(10f, 200f, -30f), dir = new Vector3(0.3f, -0.2f, -1f).nor();
        Vector3 up = new Vector3(0f, 1f, 0f).mulAdd(dir, -dir.y).nor(), right = new Vector3(dir).crs(up).nor();
        float tanV = (float) Math.tan(Math.toRadians(41)), tanH = tanV * 16f / 9f;
        Vector3 p = new Vector3();
        for (float ang = 0f; ang < 6.3f; ang += 0.7f) {
            for (float r : new float[] {Trails.RING_IN, Trails.RING_OUT}) {
                Trails.place(p, eye, dir, up, right, tanH, tanV, 80f, r, ang);
                assertEquals("radius as placed", r, Trails.screenRadius(eye, dir, up, right, tanH, tanV, p), 1e-3f);
            }
        }
        // Straight out to the side at RING_IN: half the tangent to the frame's side edge.
        Trails.place(p, eye, dir, up, right, tanH, tanV, 80f, Trails.RING_IN, 0f);
        Vector3 rel = p.sub(eye);
        assertEquals("halfway to the side edge", 0.5f * tanH, rel.dot(right) / rel.dot(dir), 1e-4f);
        assertEquals(0f, rel.dot(up), 1e-3f);
        assertEquals("behind the eye is never on screen", Float.POSITIVE_INFINITY,
                Trails.screenRadius(eye, dir, up, right, tanH, tanV, new Vector3(eye).mulAdd(dir, -5f)), 0f);
    }

    /**
     * How opaque the contrail reads along its middle, `age` s old: the puffs laid every SPACING m along a straight
     * path, each with the puff texture's profile (lumps averaged), stacked as alpha blending stacks them.
     */
    private static float seenThrough(float age, float strength) {
        float sum = 0f;
        int samples = 0;
        for (float x = 40f; x < 60f; x += 0.05f) {   // well inside a 100 m run of puffs
            float clear = 1f;
            for (int k = 0; k <= 100; k++) {
                float dia = Trails.puffWidth(age, strength);
                float len = Math.max(dia, Trails.puffLength(k, age));
                float r = Math.abs(x - k * Trails.SPACING) / (len / 2f);
                if (r >= 1f) continue;
                clear *= 1f - Trails.puffAlpha(k, age, dia) * Textures.puffProfile(r, 0.5f);
            }
            sum += 1f - clear;
            samples++;
        }
        return sum / samples;
    }

    /** Smoke, not a line, 33% opaque off the board (designer, 2026-12-07). */
    @Test public void contrailIsAThirdOpaqueOffTheBoard() {
        float straight = Trails.vapour(320f, 0f), carve = Trails.railLine(320f, 1f, Trails.vapour(320f, 19f));
        assertEquals("straight flight", 0.33f, seenThrough(0f, straight), 0.015f);
        assertEquals("on a carve", 0.33f, seenThrough(0f, carve), 0.015f);
    }

    /** The sparse puffs drop out as the smoke spreads without it thinning or thickening. */
    @Test public void contrailHoldsItsOpacityAsPuffsDropOut() {
        for (float age : new float[] {0.5f, 1.5f, 1.6f, 1.7f, 1.9f, 3f, 4f, 4.1f, 4.2f, 4.4f, 6f}) {
            float seen = seenThrough(age, 0.5f);
            assertEquals("at " + age + " s", Trails.smokeOpacity(age), seen, 0.03f);
        }
    }

    /** It hangs on long enough to see the path after banking all the way round. */
    @Test public void contrailShowsThePathAfterAFullCircle() {
        assertTrue("a full A/D circle back (8 s): still there", Trails.smokeOpacity(8f) > 0.6f * Trails.BOARD_OPACITY);
        assertEquals("gone by LIFE", 0f, Trails.smokeOpacity(Trails.LIFE), 1e-6f);
        assertTrue("every puff of LIFE s at 500 m/s is kept", Trails.MAX_PUFFS * Trails.SPACING >= Trails.LIFE * 500f);
        assertTrue("spreads as it ages", Trails.puffWidth(8f, 0.5f) > 3f * Trails.puffWidth(0f, 0.5f));
        float pixel = 2f * (float) Math.tan(Math.toRadians(41)) / 720f;   // rad per pixel at 720p, 82 deg FOV
        assertTrue("at least 3 px wide however far", Trails.MIN_ANGLE / pixel >= 1.5f);
    }

    /** Contrails only while banking or on A/D (designer, 2026-12-07). */
    @Test public void contrailOnlyWhileBankingOrCarving() {
        assertEquals("level flight", 0f, Trails.turning(0f, 0f, 0f), 1e-6f);
        assertEquals("a wobble", 0f, Trails.turning(5f, 0f, 0f), 1e-6f);
        assertEquals("inverted, not banked", 0f, Trails.turning(180f, 0f, 0f), 1e-4f);
        assertEquals("banked 30 deg left", 1f, Trails.turning(-30f, 0f, 0f), 1e-6f);
        assertEquals("knife edge", 1f, Trails.turning(90f, 0f, 0f), 1e-6f);
        assertEquals("D held, level", 1f, Trails.turning(0f, 0f, 1f), 1e-6f);
        assertEquals("on the rail", 1f, Trails.turning(0f, -0.5f, 0f), 1e-6f);
    }
}
