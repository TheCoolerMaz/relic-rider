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

    /** Lines leave the board 33% opaque and hang on long enough to see the path after banking all the way round (designer, 2026-12-07). */
    @Test public void contrailsShowThePathFlownAfterAFullCircle() {
        float v = Trails.railLine(320f, 1f, Trails.vapour(320f, 19f));   // the carving rail on a held A/D carve at cruise
        float peak = Math.max(Trails.BOARD_OPACITY, Trails.PEAK * v);
        assertEquals("a third opaque off the board", 0.33f, Trails.pathAlpha(v, 0f), 1e-5f);
        assertEquals("full ~100 m back", peak, Trails.pathAlpha(v, Trails.FADE_IN), 1e-5f);
        assertEquals("half a circle back (4 s at 45 deg/s): still full", peak, Trails.pathAlpha(v, 4f), 1e-5f);
        assertTrue("a full circle back (8 s): still clear", Trails.pathAlpha(v, 8f) > 0.5f * peak);
        assertEquals("gone by LIFE", 0f, Trails.pathAlpha(v, Trails.LIFE), 1e-6f);
        assertEquals("a faint turn never thins below a third", 0.33f, Trails.pathAlpha(0.1f, 2f), 1e-5f);
    }

    /** Lines only while banking or on A/D (designer, 2026-12-07). */
    @Test public void contrailsOnlyWhileBankingOrCarving() {
        assertEquals("level flight", 0f, Trails.turning(0f, 0f, 0f), 1e-6f);
        assertEquals("a wobble", 0f, Trails.turning(5f, 0f, 0f), 1e-6f);
        assertEquals("inverted, not banked", 0f, Trails.turning(180f, 0f, 0f), 1e-4f);
        assertEquals("banked 30 deg left", 1f, Trails.turning(-30f, 0f, 0f), 1e-6f);
        assertEquals("knife edge", 1f, Trails.turning(90f, 0f, 0f), 1e-6f);
        assertEquals("D held, level", 1f, Trails.turning(0f, 0f, 1f), 1e-6f);
        assertEquals("on the rail", 1f, Trails.turning(0f, -0.5f, 0f), 1e-6f);
    }

    @Test public void contrailsStayVisibleFarOff() {
        float pixel = 2f * (float) Math.tan(Math.toRadians(41)) / 720f;   // rad per pixel at 720p, 82 deg FOV
        float far = 320f * 4f;   // half a circle back at cruise, at most this far
        assertTrue("at least ~1.5 px wide at 1.3 km", 2f * Trails.pathWidth(4f, far) / far / pixel > 1.5f);
        assertEquals("thin at the board", Trails.WIDTH_0, Trails.pathWidth(0f, 7f), 0.02f);
        assertTrue("spreads as it ages", Trails.pathWidth(8f, 50f) > 1f);
        assertTrue("one sample per STEP covers LIFE", Trails.SAMPLES * Trails.STEP > Trails.LIFE);
    }
}
