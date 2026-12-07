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

    @Test public void pillarTransformDrawsThePillarAlongItsUp() {
        Planet planet = new Planet().set(5000);
        SkyWorld w = new SkyWorld(7L, planet);
        com.badlogic.gdx.math.Matrix4 m = new com.badlogic.gdx.math.Matrix4();
        for (int i = 0; i < 50; i++) {
            SkyWorld.Pillar p = w.pillars.get(i);
            p.transform(m);
            // The unit box's +Y edge direction, after the transform, must point along the pillar's up.
            Vector3 drawnUp = new Vector3(0, 1, 0).rot(m).nor();
            assertEquals("pillar " + i, 1f, drawnUp.dot(p.up), 1e-4f);
            // and its top centre must sit `height` above the base
            Vector3 top = new Vector3(0, 0.5f, 0).mul(m);
            assertEquals(0f, top.dst(new Vector3(p.base).mulAdd(p.up, p.height)), 0.01f);
        }
    }

    @Test public void globeRingsStandUpright() {
        Planet planet = new Planet().set(5000);
        SkyWorld w = new SkyWorld(7L, planet);
        Vector3 up = new Vector3();
        for (int i = 0; i < 50; i++) {
            com.badlogic.gdx.math.Matrix4 m = w.rings.get(i);
            Vector3 centre = m.getTranslation(new Vector3());
            planet.upAt(centre, up);
            // The ring mesh faces +Z; its face must be horizontal (perpendicular to local up),
            // and its local +Y must be local up, so the ring stands upright.
            assertEquals("ring " + i + " normal", 0f, new Vector3(0, 0, 1).rot(m).nor().dot(up), 1e-3f);
            assertEquals("ring " + i + " up", 1f, new Vector3(0, 1, 0).rot(m).nor().dot(up), 1e-3f);
        }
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
