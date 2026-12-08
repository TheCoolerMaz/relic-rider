package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

/**
 * The flight behind the boot menu (designer, 2026-12-08: "a guy flying stably in like the upper
 * atmosphere", after the gate-threading demo banked up to 40 deg and was "way too intense").
 *
 * Predicted at the designer's cruise (0.8 x 400 = 320 m/s), 2.5 km above the sea: never banked or
 * pitched; on the globe a circle round the look's sun, 30-50 deg of arc from the point under it, so
 * the sun's height never changes and stands 40-60 deg up (Day: 44 deg, a circle of 5.3 km radius on
 * a sphere of 7.5 km, a lap in 105 s; the nose turns 3.4 deg/s, half of it following the globe's
 * curve); always more than 1 km over the hills (relief 380 m; measured ~2.2 km clear).
 */
public class DemoFlightTest {
    static final float DT = 1f / 60f;

    Tunables designer() {
        Tunables t = new Tunables();
        t.maxThrust = 400f;
        return t;
    }

    @Test public void itCruisesLevelHighUpUnderAFixedSunInEveryLook() {
        for (Theme look : Theme.ALL) {
            Tunables t = designer();
            FlightModel board = new FlightModel();
            DemoFlight demo = new DemoFlight(board);
            demo.reset(t, look.sunAtPole);
            Planet planet = board.planet;
            Vector3 start = new Vector3(board.pos), prevFwd = new Vector3(board.fwd), prev = new Vector3(board.pos);
            float sun0 = look.sunAtPole.dot(board.localUp);
            float maxRoll = 0f, maxPitch = 0f, maxTurn = 0f, maxSunDrift = 0f, minClear = Float.MAX_VALUE, back = Float.MAX_VALUE;
            int lap = MathUtils.ceil(MathUtils.PI2 * demo.radius() / DemoFlight.speed(t) / DT);
            for (int i = 0; i < lap; i++) {
                prev.set(board.pos);
                prevFwd.set(board.fwd);
                demo.step(t, DT);
                assertEquals(look.label + ": speed", DemoFlight.speed(t), prev.dst(board.pos) / DT, 0.5f);
                assertEquals(look.label + ": height above the sea", DemoFlight.ALTITUDE, planet.seaHeight(board.pos), 1f);
                minClear = Math.min(minClear, planet.altitude(board.pos));
                maxRoll = Math.max(maxRoll, Math.abs(board.rollAngle() * MathUtils.radDeg));
                maxPitch = Math.max(maxPitch, Math.abs(board.pitchAngle() * MathUtils.radDeg));
                maxTurn = Math.max(maxTurn, MathUtils.atan2(prevFwd.cpy().crs(board.fwd).len(), prevFwd.dot(board.fwd)) * MathUtils.radDeg / DT);
                maxSunDrift = Math.max(maxSunDrift, Math.abs(look.sunAtPole.dot(board.localUp) - sun0));
                assertTrue(look.label + ": nose along the path", board.fwd.dot(board.vel.cpy().nor()) > 0.9999f);
                if (i > lap / 2) back = Math.min(back, board.pos.dst(start));
            }
            System.out.printf("demo %s: circle %.0f m, lap %.0f s, turn %.2f deg/s, clear of the ground by %.0f m, sun drift %.4f%n",
                    look.label, demo.radius(), lap * DT, maxTurn, minClear, maxSunDrift);
            assertTrue(look.label + ": level", maxRoll < 0.1f && maxPitch < 0.1f);
            assertTrue(look.label + ": a turn too slow to see: " + maxTurn, maxTurn < 4f);
            assertTrue(look.label + ": over every peak by 1 km: " + minClear, minClear > 1000f);
            assertTrue(look.label + ": the sun stays where it was: " + maxSunDrift, maxSunDrift < 1e-3f);
            assertTrue(look.label + ": the sun high, not dusk: " + sun0, sun0 > MathUtils.sinDeg(40f) - 1e-3f);
            assertTrue(look.label + ": in daylight", Look.daylight(look.sunAtPole, board.localUp) > 0.95f);
            assertTrue(look.label + ": the circle closes", back < 10f);
        }
    }

    /** The menu's view looks down past the rider so the planet's edge crosses the screen LIMB_BELOW under its middle. */
    @Test public void theMenuViewPutsThePlanetsEdgeBelowTheRider() {
        Tunables t = designer();
        FlightModel board = new FlightModel();
        DemoFlight demo = new DemoFlight(board);
        demo.reset(t, Theme.DAY.sunAtPole);
        float dip = 90f - MathUtils.atan2(board.planet.radius, (float) Math.sqrt(Math.pow(board.planet.radius + DemoFlight.ALTITUDE, 2)
                - Math.pow(board.planet.radius, 2))) * MathUtils.radDeg;
        assertEquals("2.5 km up the horizon dips 48 deg", 48.2f, dip, 0.3f);
        assertEquals(dip - DemoFlight.LIMB_BELOW, DemoFlight.viewPitch(board.planet, board.pos), 0.05f);
    }

    @Test public void onTheFlatWorldItCirclesTheSpawnLevel() {
        Tunables t = designer();
        t.planetRadius = 0f;
        FlightModel board = new FlightModel();
        DemoFlight demo = new DemoFlight(board);
        demo.reset(t, Theme.DAY.sunAtPole);
        assertEquals("the menu's view looks level here", 0f, DemoFlight.viewPitch(board.planet, board.pos), 0f);
        for (int i = 0; i < 120 * 60; i++) {
            demo.step(t, DT);
            assertEquals(DemoFlight.ALTITUDE, board.pos.y, 1e-2f);
            assertEquals(0f, board.rollAngle(), 1e-3f);
            assertTrue(Math.hypot(board.pos.x, board.pos.z) <= 2f * DemoFlight.FLAT_RADIUS + 1f);
        }
    }
}
