package skysurf;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

/** The sun and the view-only feedback: numbers the look depends on. */
public class LookTest {
    @Test public void theSunStandsAtTheSameHeightEverywhereOnTheGlobe() {
        Planet planet = new Planet().set(5000);
        float atPole = Look.SUN_AT_POLE.dot(new Vector3(0, 1, 0));
        Vector3 up = new Vector3(), sun = new Vector3(), p = new Vector3();
        for (int i = 0; i < 200; i++) {
            float d = i * 75f, az = i * 0.7f;   // out to 15 km: past the equator, near the south pole
            planet.upAt(planet.pointAtPolar(d, az, 80f, p), up);
            Look.sunDir(up, sun);
            assertEquals("unit length at " + d + " m", 1f, sun.len(), 1e-4f);
            assertEquals("sun height at " + d + " m", atPole, sun.dot(up), 1e-3f);
        }
        // The antipode itself has no shortest arc; the sun must still be above the horizon there.
        Look.sunDir(new Vector3(0, -1, 0), sun);
        assertEquals(atPole, sun.dot(new Vector3(0, -1, 0)), 1e-4f);
    }

    @Test public void theSunMovesSmoothlyAsTheBoardFlies() {
        Planet planet = new Planet().set(5000);
        Vector3 up = new Vector3(), a = new Vector3(), b = new Vector3(), p = new Vector3();
        // 300 m/s for a frame is 5 m: the sun may not jump more than a hair between frames.
        for (float d = 0; d < 14000; d += 5f) {
            Look.sunDir(planet.upAt(planet.pointAtPolar(d, 1.1f, 80f, p), up), a);
            Look.sunDir(planet.upAt(planet.pointAtPolar(d + 5f, 1.1f, 80f, p), up), b);
            assertTrue("jump at " + d + " m", a.dot(b) > 0.9999f);
        }
    }

    @Test public void flatWorldSunIsFixed() {
        Vector3 sun = Look.sunDir(new Vector3(0, 1, 0), new Vector3());
        assertEquals(0f, sun.dst(Look.SUN_AT_POLE), 1e-6f);
    }

    @Test public void traumaShakeIsGoneWithinOneOverDecay() {
        Feel f = new Feel();
        f.add(1f);
        assertTrue(f.shake() > 0.99f);
        for (int i = 0; i < Math.ceil(60 / Feel.DECAY); i++) f.update(1f / 60f);
        assertEquals(0f, f.shake(), 0f);
        assertEquals(0f, f.yawDeg(), 0f);
    }

    @Test public void motionZeroMeansNoShake() {
        Feel f = new Feel();
        f.motion = 0f;
        f.add(1f);
        for (int i = 0; i < 30; i++) {
            f.update(1f / 60f);
            assertEquals(0f, f.yawDeg(), 0f);
            assertEquals(0f, f.pitchDeg(), 0f);
        }
    }

    @Test public void shakeStaysWithinItsAngleAndIsSmooth() {
        Feel f = new Feel();
        float last = 0f;
        for (int i = 0; i < 600; i++) {
            if (i % 60 == 0) f.add(1f);
            f.update(1f / 240f);
            float y = f.yawDeg();
            assertTrue(Math.abs(y) <= Feel.MAX_ANGLE + 1e-4f);
            // A new hit may jolt the view; between hits the shake moves smoothly.
            if (i % 60 != 0) assertTrue("no jumps at 240 fps", Math.abs(y - last) < 0.5f);
            last = y;
        }
    }

    @Test public void traumaIsCappedSoABurstReadsAsOneHit() {
        Feel f = new Feel();
        for (int i = 0; i < 10; i++) f.add(0.55f);
        assertEquals(1f, f.trauma(), 0f);
    }

    @Test public void cloudsStayAboveTheRaceAndThePursuers() {
        for (float radius : new float[]{0f, 5000f}) {
            Planet planet = new Planet().set(radius);
            Clouds c = new Clouds(23L, planet);
            assertTrue(c.clusters.size > 50);
            Tunables t = new Tunables();
            float floor = Math.max(t.raceMaxHeight + t.raceGateRadius, t.pursuerAltitude);
            for (Clouds.Cluster cl : c.clusters) for (Clouds.Puff p : cl.puffs)
                assertTrue("puff bottom over " + floor + " m", planet.altitude(p.pos) - p.radius > floor);
        }
    }

    @Test public void particlesAgeOutAndAreCapped() {
        Particles ps = new Particles();
        Planet flat = new Planet().set(0);
        for (int i = 0; i < 200; i++) ps.explosion(new Vector3(0, 100, 0), Vector3.Zero, 1f);
        assertTrue(ps.live.size <= Particles.MAX);
        for (int i = 0; i < 60 * 5; i++) ps.update(1f / 60f, flat);
        assertEquals("all gone after 5 s", 0, ps.live.size);
    }

    private static double lum(com.badlogic.gdx.graphics.Color c) {
        double[] v = {c.r, c.g, c.b};
        for (int i = 0; i < 3; i++) v[i] = v[i] <= 0.04045 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    private static double contrast(com.badlogic.gdx.graphics.Color a, com.badlogic.gdx.graphics.Color b) {
        double x = lum(a), y = lum(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /** ui-design's floor: menu text and muted text 4.5:1 on the panel, the accent 3:1 (large text, bars). */
    @Test public void everyThemesMenuTextReadsOnItsPanel() {
        for (Theme t : Theme.ALL) {
            assertTrue(t.label + " text", contrast(t.menuText, t.menuPanel) >= 4.5);
            assertTrue(t.label + " muted", contrast(t.menuMuted, t.menuPanel) >= 4.5);
            assertTrue(t.label + " accent", contrast(t.hudAccent, t.menuPanel) >= 3.0);
            assertTrue(t.label + " accent on the selected row", contrast(t.hudAccent, t.menuRow) >= 3.0);
        }
    }

    /** Every theme's sun stands above the horizon all round the globe (a sun below it would light the ground from beneath). */
    @Test public void everyThemesSunIsUpEverywhere() {
        Planet planet = new Planet().set(5000f);
        Vector3 p = new Vector3(), up = new Vector3(), sun = new Vector3();
        for (Theme t : Theme.ALL) {
            assertEquals(1f, t.sunAtPole.len(), 1e-5f);
            for (float d = 0f; d < 15000f; d += 700f)
                for (float az = 0f; az < 6.28f; az += 0.785f) {
                    Look.sunDir(t.sunAtPole, planet.upAt(planet.pointAtPolar(d, az, 80f, p), up), sun);
                    assertTrue(t.label, sun.dot(up) > 0.1f);
                }
        }
    }

    @Test public void themesAreFoundByNameAndDayIsTheDefault() {
        assertSame(Theme.EMBER, Theme.named("ember"));
        assertSame(Theme.DAY, Theme.named("nonsense"));
        for (int i = 0; i < Theme.ALL.length; i++) assertEquals(i, Theme.ALL[i].index());
    }
}
