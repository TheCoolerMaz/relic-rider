package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

/**
 * The flight behind the boot menu (designer, 2026-12-07: "the main menu needs an autoplaying
 * background"). It flies the game's own world for minutes with nobody watching, so it must never
 * crash, must keep moving through the track, and must leave the race's records alone.
 *
 * Predicted on the game's track (seed 11, ~10 km, 20 gates 300 m+ apart): at 320 m/s a lap takes
 * ~32 s at full cruise; every gate is threaded through its centre; the curve never dips under ~20 m
 * above the hills (gates stand 30-105 m up and RaceTrack lifts legs clear of the hills by 25 m); turns
 * stay under TURN_MAX 75 deg/s by slowing into the 70 and 96 deg gates (measured: 89-320 m/s, mean
 * 282, a lap in ~36 s, lowest 26 m); the bank stays within 40 deg and rolls at most 90 deg/s.
 */
public class DemoFlightTest {
    static final float DT = 1f / 60f;

    Tunables designer() {
        Tunables t = new Tunables();
        t.maxThrust = 400f;   // the designer's: cruise 320 m/s
        t.race = true;
        t.dogfight = false;
        return t;
    }

    /** The world as RelicRiderGame.buildWorld makes it for the race. */
    @Test public void itThreadsEveryGateOfTheRaceTrackWithoutCrashing() {
        Tunables t = designer();
        Planet planet = new Planet().set(t.planetRadius, t.terrainRelief);
        SkyWorld world = new SkyWorld(7L, planet);
        RaceTrack track = new RaceTrack(planet, 11L, t);
        for (RaceTrack.Gate g : track.gates) world.clearAround(g.centre, g.radius + 20f);
        Race race = new Race(track);

        FlightModel board = new FlightModel();
        board.reset(t);
        DemoFlight demo = new DemoFlight(board);
        demo.reset(t, track);
        RaceTrack.Gate first = track.gates.first();
        assertEquals("starts LEAD_IN before the first gate", DemoFlight.LEAD_IN, board.pos.dst(first.centre), 15f);
        assertTrue("facing it", board.fwd.dot(first.forward) > 0.9f);

        Vector3 prev = new Vector3(), prevFwd = new Vector3(board.fwd);
        int through = 0, expect = 0;
        float minSpeed = Float.MAX_VALUE, meanSpeed = 0f, minAlt = Float.MAX_VALUE, maxBank = 0f, maxBankStep = 0f, maxTurn = 0f, prevBank = demo.bank;
        int steps = 0;
        for (int i = 0; i < 180 * 60 && through < 3 * track.gates.size; i++, steps++) {
            prev.set(board.pos);
            prevFwd.set(board.fwd);
            int g = demo.step(track, world, t, DT);
            if (g >= 0) {
                assertEquals("gates in order", expect, g);
                expect = (expect + 1) % track.gates.size;
                through++;
            }
            assertFalse("hit a pillar at " + i * DT + " s", world.hitsPillarAlong(prev, board.pos, 0.6f));
            float v = prev.dst(board.pos) / DT;
            assertTrue("never above cruise: " + v, v < 323f);
            minSpeed = Math.min(minSpeed, v);
            meanSpeed += v;
            minAlt = Math.min(minAlt, planet.altitude(board.pos));
            maxBank = Math.max(maxBank, Math.abs(demo.bank));
            maxBankStep = Math.max(maxBankStep, Math.abs(demo.bank - prevBank));
            prevBank = demo.bank;
            float tr = MathUtils.atan2(prevFwd.cpy().crs(board.fwd).len(), prevFwd.dot(board.fwd)) * MathUtils.radDeg / DT;
            maxTurn = Math.max(maxTurn, tr);
        }
        meanSpeed /= steps;
        System.out.printf("demo: lap %.0f m in %.1f s, speed %.0f-%.0f (mean %.0f) m/s, lowest %.0f m, bank up to %.0f deg (%.2f deg/step), turn up to %.0f deg/s%n",
                demo.length(), steps * DT / 3f, minSpeed, DemoFlight.speed(t), meanSpeed, minAlt, maxBank, maxBankStep, maxTurn);
        assertTrue("about the track's length", demo.length() > 8000f && demo.length() < 13000f);
        assertEquals("every gate, three laps inside 3 minutes", 3 * track.gates.size, through);
        assertTrue("mostly at cruise: " + meanSpeed, meanSpeed > 0.8f * DemoFlight.speed(t));
        assertTrue("clear of the hills: " + minAlt, minAlt > 15f);
        assertTrue("bank capped", maxBank <= DemoFlight.MAX_BANK + 1e-3f);
        assertTrue("bank eases: " + maxBankStep, maxBankStep <= DemoFlight.ROLL_RATE * DT + 1e-3f);
        assertTrue("turns a player could fly: " + maxTurn, maxTurn < DemoFlight.TURN_MAX + 10f);
        assertFalse("never starts the race clock", race.timing);
        assertEquals("records no ghost", 0, race.bestGhost.size);
    }

    /** No track (open sky, the dogfight modes from the file): a pursuer's pilot circles its start. */
    @Test public void withoutATrackItCirclesItsStart() {
        Tunables t = designer();
        t.race = false;
        Planet planet = new Planet().set(t.planetRadius, t.terrainRelief);
        SkyWorld world = new SkyWorld(7L, planet);
        FlightModel board = new FlightModel();
        board.reset(t);
        Vector3 home = new Vector3(board.pos), prev = new Vector3();
        DemoFlight demo = new DemoFlight(board);
        demo.reset(t, null);
        float far = 0f;
        for (int i = 0; i < 120 * 60; i++) {
            prev.set(board.pos);
            assertEquals(-1, demo.step(null, world, t, DT));
            assertFalse("crashed at " + i * DT + " s", board.crashed || world.hitsPillarAlong(prev, board.pos, 0.6f));
            if (i > 30 * 60) far = Math.max(far, board.pos.dst(home));
        }
        System.out.printf("demo without a track: furthest %.0f m from its start%n", far);
        assertTrue("stays near its start: " + far, far < 2000f);
    }
}
