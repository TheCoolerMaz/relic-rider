package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

public class RingShapeTest {
    static final float GATE_BAR = 1.5f;

    @Test public void eachLookHasItsShapeAndDayKeepsItsRoundRing() {
        assertEquals(0, Theme.DAY.ringSides);
        assertEquals("Day's ring is still the plain torus", 0, Theme.DAY.ringTube);
        assertEquals(0f, Theme.DAY.ringTick + Theme.DAY.ringPulse + Theme.DAY.ringFlicker, 0f);
        assertEquals("Ember: basalt hexagons", 6, Theme.EMBER.ringSides);
        assertEquals("Relic: square stone frames", 4, Theme.RELIC.ringSides);
        assertEquals("Bronze: hex nuts", 6, Theme.BRONZE.ringSides);
        assertEquals("Eclipse: circles", 0, Theme.ECLIPSE.ringSides);
    }

    /** Every vertex of a look's gate mesh, at any clockwork turn, lies within the race's pass radius. */
    @Test public void everyGateIsDrawnInsideItsPassRadius() {
        float radius = new Tunables().raceGateRadius;
        Vector3 pos = new Vector3(), nor = new Vector3();
        for (Theme t : Theme.ALL) {
            RingShape s = t.ringShape();
            float open = s.openingWithin(radius, GATE_BAR), centre = open + GATE_BAR / 2f, max = 0f, minIn = Float.MAX_VALUE;
            for (int k = 0; k < s.outlineSteps(48); k++) for (int i = 0; i < s.barFaces(8); i++) for (int q = 0; q < 4; q++) {
                s.barVertex(k, i, q, 48, 8, centre, GATE_BAR / 2f, pos, nor);
                max = Math.max(max, (float) Math.hypot(pos.x, pos.y));   // turning about Z keeps this
            }
            // The opening: the nearest the bar comes to the centre, along each side's normal.
            if (!s.circle()) for (int k = 0; k < s.sides; k++) for (int j = 0; j <= 4; j++) {
                s.point(k, 48, centre, 0f, -GATE_BAR / 2f, 0f, pos);
                Vector3 b = s.point(k + 1, 48, centre, 0f, -GATE_BAR / 2f, 0f, new Vector3());
                pos.lerp(b, j / 4f);
                minIn = Math.min(minIn, pos.x * (float) Math.cos(s.sideAngle(k, 0f)) + pos.y * (float) Math.sin(s.sideAngle(k, 0f)));
            }
            System.out.printf("%s gate: reaches %.2f m of %.1f, opening apothem %.2f m%n", t.label, max, radius, open);
            assertTrue(t.label + " reaches " + max, max <= radius + 1e-3f);
            assertTrue(t.label + " fills its circle", max > radius - 0.05f);
            if (!s.circle()) assertEquals(t.label + " opening", open, minIn, 1e-3f);
        }
        assertEquals("Day's gate keeps the old inner edge r - 1.5", radius - 1.5f, Theme.DAY.ringShape().openingWithin(radius, GATE_BAR), 1e-4f);
    }

    /** Front faces wind counter-clockwise round their outward normal, or culling would hide them. */
    @Test public void barFacesWindTowardTheirNormals() {
        Vector3[] p = {new Vector3(), new Vector3(), new Vector3(), new Vector3()};
        Vector3 nor = new Vector3(), e1 = new Vector3(), e2 = new Vector3();
        for (Theme t : Theme.ALL) {
            RingShape s = t.ringShape();
            for (int k = 0; k < s.outlineSteps(40); k++) for (int i = 0; i < s.barFaces(10); i++) {
                for (int q = 3; q >= 0; q--) s.barVertex(k, i, q, 40, 10, 10.5f, 1.5f, p[q], nor);   // ends on q 0's normal
                e1.set(p[1]).sub(p[0]);
                e2.set(p[3]).sub(p[0]);
                assertTrue(t.label + " quad " + k + "/" + i, e1.crs(e2).dot(nor) > 0f);
            }
        }
    }

    /** A scenery ring's boost counts inside RING_INNER of its centre: every look's opening fits that circle. */
    @Test public void everySceneryOpeningIsInsideTheBoostCircle() {
        float in = SkyWorld.RING_INNER, bar = SkyWorld.RING_OUTER - SkyWorld.RING_INNER;
        Vector3 p = new Vector3();
        for (Theme t : Theme.ALL) {
            RingShape s = t.ringShape();
            float centre = s.openingWithin(in, 0f) + bar / 2f, max = 0f;
            for (int j = 0; j < s.outlineSteps(40); j++) max = Math.max(max, s.point(j, 40, centre, 0f, -bar / 2f, 0f, p).len());
            System.out.printf("%s ring: opening corners at %.2f m, apothem %.2f m, reach %.2f m%n", t.label, max,
                    s.openingWithin(in, 0f), s.reach(s.openingWithin(in, 0f), bar));
            assertEquals(t.label, in, max, 1e-3f);
        }
        assertEquals("Day's ring is the old 9-12 m torus", 10.5f, Theme.DAY.ringShape().openingWithin(in, 0f) + bar / 2f, 1e-5f);
    }

    @Test public void clockworkHoldsThenStepsOneSideAndLandsExactly() {
        RingShape hex = Theme.BRONZE.ringShape();
        float tick = 1.5f;
        assertEquals(0f, hex.tickTurn(0f, tick), 1e-4f);
        assertEquals("still for three quarters", 0f, hex.tickTurn(tick * 0.74f, tick), 1e-4f);
        assertEquals("landed on the next side", 60f, hex.tickTurn(tick, tick), 1e-3f);
        float peak = 0f;
        for (float f = 0.75f; f < 1f; f += 0.01f) peak = Math.max(peak, hex.tickTurn(tick * f, tick));
        assertTrue("overshoots as it lands, " + peak, peak > 60f && peak < 70f);
        assertEquals("wraps after a full turn", 0f, hex.tickTurn(tick * 6f, tick) % 360f, 1e-2f);
        assertEquals("off without a tick", 0f, hex.tickTurn(3.3f, 0f), 0f);
        assertEquals("a circle never ticks", 0f, Theme.DAY.ringShape().tickTurn(3.3f, tick), 0f);
    }
}
