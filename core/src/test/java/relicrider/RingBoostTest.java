package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector3;
import org.junit.Before;
import org.junit.Test;

/**
 * Ring boost (Tunables.ringBoost): +50 m/s over 0.3 s, never past 1.2 x maxThrust. Predicted
 * 2026-12-07 at the designer's 320 m/s cruise (maxThrust 400) and shown before building: one ring
 * 320 -> 370, back to ~345 after 1 s and ~334 after 2 s with W held (above cruise thrust fades
 * and drag acts: the excess decays at ~0.5/s); a chain of rings stops at the 480 m/s cap.
 */
public class RingBoostTest {
    static final float DT = 1f / 60f;
    Tunables t;
    FlightModel m;
    BoardInput in;

    @Before public void setUp() {
        t = new Tunables();
        t.planetRadius = 0;
        t.ceiling = 0;
        t.maxThrust = 400;
        m = new FlightModel();
        m.resetTo(t, new Vector3(0, 1000, 0), new Vector3(0, 0, -1), 320f);
        in = new BoardInput();
        in.thrust = true;
    }

    void run(float seconds) { for (int i = 0, n = Math.round(seconds / DT); i < n; i++) m.step(in, t, DT); }

    @Test public void oneRingSurgesFiftyAndFadesBackToCruise() {
        run(1);
        float cruise = m.speed;
        assertEquals("designer's cruise", 320f, cruise, 3f);
        assertTrue(m.boostThrough(0, t));
        run(0.3f);
        assertEquals("one ring: +50 over 0.3 s", cruise + 50f, m.speed, 5f);
        run(1f);
        assertEquals("~345 a second after the peak", 345f, m.speed, 6f);
        run(1f);
        assertEquals("~334 two seconds after the peak", 334f, m.speed, 6f);
        run(8f);
        assertEquals("back at cruise", cruise, m.speed, 3f);
    }

    @Test public void aChainOfRingsStopsAtTheCap() {
        float top = 0;
        for (int i = 0; i < 12; i++) {   // the spawn run's rings are ~0.33 s apart at this speed
            m.boostThrough(i, t);
            for (int k = 0; k < 20; k++) { m.step(in, t, DT); top = Math.max(top, m.speed); }
        }
        assertTrue("reaches the cap, got " + top, top > 470f);
        assertTrue("never past 1.2 x maxThrust = 480, got " + top, top <= 480.5f);
    }

    @Test public void theSameRingBoostsOncePerPass() {
        assertTrue(m.boostThrough(3, t));
        run(0.5f);
        assertFalse("same ring within 1 s", m.boostThrough(3, t));
        assertTrue("another ring", m.boostThrough(4, t));
        run(1.1f);
        assertTrue("the first again after a second", m.boostThrough(3, t));
    }

    @Test public void zeroTurnsItOff() {
        t.ringBoost = 0;
        assertFalse(m.boostThrough(0, t));
    }

    @Test public void aResetDropsAnUnfinishedSurge() {
        m.boostThrough(0, t);
        m.step(in, t, DT);
        m.resetTo(t, new Vector3(0, 1000, 0), new Vector3(0, 0, -1), 100f);
        assertEquals(0f, m.boostLeft, 0f);
        assertTrue("the reset board can take the same ring", m.boostThrough(0, t));
    }

    @Test public void ringAlongFindsAStepThroughTheOpeningOnly() {
        SkyWorld w = new SkyWorld(7L, new Planet().set(0));
        Vector3 c = w.rings.get(0).getTranslation(new Vector3());   // the spawn run's rings face Z
        // A fast step (6 m at 360 m/s) through the plane, either way, anywhere in the opening.
        assertEquals(0, w.ringAlong(new Vector3(c).add(0, 0, 3), new Vector3(c).add(0, 0, -3)));
        assertEquals(0, w.ringAlong(new Vector3(c).add(0, 0, -3), new Vector3(c).add(0, 0, 3)));
        assertEquals(0, w.ringAlong(new Vector3(c).add(6, -6, 3), new Vector3(c).add(6, -6, -3)));
        assertEquals("slanting through", 0, w.ringAlong(new Vector3(c).add(-4, 2, 3), new Vector3(c).add(4, -2, -3)));
        // Edge-on through the middle crosses the bar, not the opening: the ring is fixed, not turned to the screen.
        assertNotEquals(0, w.ringAlong(new Vector3(c).add(20, 1, 0.5f), new Vector3(c).add(-20, 1, 0.5f)));
        // Outside the inner radius: through the torus or past it, no boost.
        float off = SkyWorld.RING_INNER + 0.5f;
        assertNotEquals(0, w.ringAlong(new Vector3(c).add(off, 0, 3), new Vector3(c).add(off, 0, -3)));
        // A step that ends short of the ring has not passed it yet.
        assertNotEquals(0, w.ringAlong(new Vector3(c).add(0, 0, 40), new Vector3(c).add(0, 0, 34)));
    }
}
