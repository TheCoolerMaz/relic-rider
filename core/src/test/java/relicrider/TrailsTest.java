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

    /** Contrails start halfway between the rider and the screen's side edge at cruise, not round the rider (designer, 2026-12-07). */
    @Test public void contrailsStartHalfwayToTheSideEdge() {
        float tanH = (float) Math.tan(Math.toRadians(82) / 2) * 16f / 9f;   // cruise FOV, 16:9
        float share = Trails.CONTRAIL_OUT / (Trails.TAIL_DEPTH * tanH);
        assertTrue("at cruise ~halfway out, got " + share, share > 0.45f && share < 0.55f);
        float rest = Trails.CONTRAIL_OUT / (Trails.TAIL_DEPTH * (float) Math.tan(Math.toRadians(70) / 2) * 16f / 9f);
        assertTrue("still on screen at a standstill's 70 deg, got " + rest, rest < 0.7f);
    }
}
