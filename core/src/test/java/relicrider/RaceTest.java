package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

public class RaceTest {
    Tunables t = new Tunables();
    Planet planet = new Planet().set(5000);

    /** A step straight through gate g's centre along its forward. */
    Vector3[] through(RaceTrack.Gate g) {
        return new Vector3[] {new Vector3(g.centre).mulAdd(g.forward, -2), new Vector3(g.centre).mulAdd(g.forward, 2)};
    }

    @Test public void trackIsAClosedLoopOfUprightGatesAtTheSetHeights() {
        RaceTrack track = new RaceTrack(planet, 11L, t);   // the game's seed
        assertEquals(t.raceGates, track.gates.size);
        Vector3 up = new Vector3();
        for (RaceTrack.Gate g : track.gates) {
            float h = planet.altitude(g.centre);
            assertTrue("height " + h, h >= t.raceMinHeight - 0.1f && h <= t.raceMaxHeight + 0.1f);
            assertEquals("gate faces along the horizon", 0f, g.forward.dot(planet.upAt(g.centre, up)), 1e-3f);
        }
        float len = track.length(), min = Float.MAX_VALUE, max = 0;
        for (int i = 0; i < track.gates.size; i++) {
            float d = track.gates.get(i).centre.dst(track.gates.get((i + 1) % track.gates.size).centre);
            min = Math.min(min, d); max = Math.max(max, d);
        }
        System.out.printf("track length %.0f m, lap at 170 m/s average %.0f s, gate spacing %.0f-%.0f m%n", len, len / 170f, min, max);
        assertTrue("no two gates closer than ~1.5 s at 200 m/s, min " + min, min > 300f);
        assertTrue("predicted ~10 km, got " + len, len > 8000f && len < 12500f);
    }

    @Test public void crossingCountsWithinTheRingFromAnyDirection() {
        RaceTrack track = new RaceTrack(planet, 1L, t);
        RaceTrack.Gate g = track.gates.get(3);
        Vector3[] s = through(g);
        assertTrue(track.crosses(g, s[0], s[1]));
        assertTrue("backwards counts too (the ring faces the camera)", track.crosses(g, s[1], s[0]));
        Vector3 side = new Vector3(g.forward).crs(g.up).nor();
        assertTrue("across the track, through the centre",
                track.crosses(g, new Vector3(g.centre).mulAdd(side, -5), new Vector3(g.centre).mulAdd(side, 5)));
        Vector3 off = new Vector3(side).scl(g.radius + 1);
        assertFalse("outside the ring", track.crosses(g, new Vector3(s[0]).add(off), new Vector3(s[1]).add(off)));
        assertFalse("stopping short", track.crosses(g, new Vector3(g.centre).mulAdd(g.forward, -60),
                new Vector3(g.centre).mulAdd(g.forward, -20)));
        // a fast 46 m step through the gate still counts
        assertTrue(track.crosses(g, new Vector3(g.centre).mulAdd(g.forward, -23), new Vector3(g.centre).mulAdd(g.forward, 23)));
    }

    @Test public void aLapIsTimedFromGateZeroAroundAndBack() {
        RaceTrack track = new RaceTrack(planet, 1L, t);
        Race race = new Race(track);
        Quaternion q = new Quaternion();
        float time = 10f;
        Vector3[] s = through(track.gates.get(0));
        assertEquals("go!", race.update(s[0], s[1], q, time));
        for (int i = 1; i < track.gates.size; i++) {
            time += 3f;
            s = through(track.gates.get(i));
            assertNull(race.update(s[0], s[1], q, time));
            assertEquals(i, race.lastPassed);
        }
        time += 3f;
        s = through(track.gates.get(0));
        String msg = race.update(s[0], s[1], q, time);
        assertTrue(msg, msg.startsWith("lap 60.00"));
        assertEquals(60f, race.bestLap, 1e-3f);
        assertEquals(1, race.laps);
        assertEquals(1, race.next);
    }

    @Test public void skippingAGateDoesNotCount() {
        RaceTrack track = new RaceTrack(planet, 1L, t);
        Race race = new Race(track);
        Quaternion q = new Quaternion();
        Vector3[] s = through(track.gates.get(0));
        race.update(s[0], s[1], q, 0);
        s = through(track.gates.get(2));                 // skip gate 1
        race.update(s[0], s[1], q, 1);
        assertEquals("still waiting for gate 1", 1, race.next);
    }

    @Test public void theBestLapBecomesAGhost() {
        RaceTrack track = new RaceTrack(planet, 1L, t);
        Race race = new Race(track);
        Quaternion q = new Quaternion();
        Vector3[] s = through(track.gates.get(0));
        race.update(s[0], s[1], q, 0);
        for (int i = 1; i < track.gates.size; i++) { s = through(track.gates.get(i)); race.update(s[0], s[1], q, i); }
        s = through(track.gates.get(0));
        race.update(s[0], s[1], q, 30);
        Vector3 p = new Vector3();
        assertTrue(race.ghostPose(0, p, new Quaternion()));
        assertEquals(0f, p.dst(through(track.gates.get(1))[1]), 1e-3f);   // first recorded step after the start
        assertFalse(race.ghostPose(10000, p, new Quaternion()));
    }

    @Test public void resetToFacesTheGateLevel() {
        RaceTrack track = new RaceTrack(planet, 1L, t);
        RaceTrack.Gate g = track.gates.get(0);
        FlightModel m = new FlightModel();
        m.resetTo(t, new Vector3(g.centre).mulAdd(g.forward, -300), g.forward, 80);
        assertTrue("heading toward the gate", m.fwd.dot(g.forward) > 0.99f);
        assertEquals("level at the spawn point, not the gate", 0f, (float) Math.toDegrees(m.pitchAngle()), 0.05f);
        assertEquals(0f, (float) Math.toDegrees(m.rollAngle()), 0.05f);
        assertEquals(80f, m.vel.len(), 1e-3f);
    }

    /** Lap clocks: m:ss.cc whatever the system locale, rounded to the centisecond without a 60th second. */
    @Test public void theClockReadsTheSameEverywhere() {
        java.util.Locale was = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY);
            assertEquals("1:05.23", RelicRiderGame.clock(65.23f));
            assertEquals("0:00.00", RelicRiderGame.clock(0f));
            assertEquals("1:00.00", RelicRiderGame.clock(59.996f));
            assertEquals("12:09.05", RelicRiderGame.clock(729.05f));
            assertEquals("\u2014", RelicRiderGame.clock(-1f));
        } finally {
            java.util.Locale.setDefault(was);
        }
    }
}
