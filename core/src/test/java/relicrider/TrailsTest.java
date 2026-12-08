package relicrider;

import static org.junit.Assert.*;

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
}
