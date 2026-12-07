package skysurf;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

public class SkyWorldTest {
    @Test public void aFastStepCannotPassThroughAPillar() {
        SkyWorld w = new SkyWorld(7L, new Planet().set(0));
        SkyWorld.Pillar p = w.pillars.first();
        Vector3 mid = new Vector3(p.base).mulAdd(p.up, Math.min(10f, p.height / 2));
        // A 46 m step (2.8 km/s at 60 Hz) straight through the pillar's middle, both ends outside it.
        Vector3 from = new Vector3(mid).mulAdd(p.ax, -(p.halfW + 23f));
        Vector3 to = new Vector3(mid).mulAdd(p.ax, p.halfW + 23f);
        assertFalse(w.hitsPillar(from, 0.6f));
        assertFalse(w.hitsPillar(to, 0.6f));
        assertTrue(w.hitsPillarAlong(from, to, 0.6f));
    }

    @Test public void globePillarsStandAlongLocalUp() {
        Planet planet = new Planet().set(5000);
        SkyWorld w = new SkyWorld(7L, planet);
        assertTrue(w.pillars.size > 1000);
        Vector3 up = new Vector3();
        for (SkyWorld.Pillar p : w.pillars) {
            assertEquals(0f, planet.altitude(p.base), 0.01f);
            assertEquals(1f, planet.upAt(p.base, up).dot(p.up), 1e-4f);
        }
    }
}
