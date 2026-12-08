package relicrider;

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

    /** A needle between the old 2 m samples: the swept test is exact, so a step can't slip past it. */
    @Test public void aStepCannotSlipPastANeedleBetweenSamples() {
        SkyWorld w = new SkyWorld(7L, new Planet().set(0));
        w.pillars.clear();
        SkyWorld.Pillar p = new SkyWorld.Pillar();
        p.base.set(1f, 0f, 0f);   // spans x 0.7..1.3: samples every 2 m from x -20 land on 0 and 2
        p.up.set(0, 1, 0);
        p.ax.set(1, 0, 0);
        p.az.set(0, 0, 1);
        p.halfW = p.halfD = 0.3f;
        p.height = 50f;
        w.pillars.add(p);
        assertTrue(w.hitsPillarAlong(new Vector3(-20f, 10f, 0f), new Vector3(20f, 10f, 0f), 0f));
        assertFalse("beside it", w.hitsPillarAlong(new Vector3(-20f, 10f, 2f), new Vector3(20f, 10f, 2f), 0f));
        assertFalse("over it", w.hitsPillarAlong(new Vector3(-20f, 51f, 0f), new Vector3(20f, 51f, 0f), 0f));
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

    /** The game's globe: hills, ridges and every kind of rock. */
    static SkyWorld gameGlobe() {
        Tunables t = new Tunables();
        return new SkyWorld(7L, new Planet().set(t.planetRadius, t.terrainRelief));
    }

    @Test public void globePillarsStandAlongLocalUpWithNoEdgeFloating() {
        SkyWorld w = gameGlobe();
        Planet planet = w.planet;
        assertTrue(w.pillars.size > 2000);
        Vector3 up = new Vector3(), c = new Vector3();
        for (SkyWorld.Pillar p : w.pillars) {
            if (p.kind != SkyWorld.LEANING) assertEquals(1f, planet.upAt(p.base, up).dot(p.up), 1e-3f);
            boolean footed = p.kind != SkyWorld.LINTEL && p.kind != SkyWorld.TIER && p.kind != SkyWorld.MESA && p.kind != SkyWorld.LEANING;
            if (!footed) continue;
            assertTrue("kind " + p.kind + " base in the ground", planet.altitude(p.base) < 0.01f);
            for (int a = -1; a <= 1; a += 2) for (int b = -1; b <= 1; b += 2) {
                c.set(p.base).mulAdd(p.ax, a * p.halfW).mulAdd(p.az, b * p.halfD);
                assertTrue("kind " + p.kind + " corner floats " + planet.altitude(c), planet.altitude(c) < 0.05f);
            }
            assertTrue("stands out of the ground", planet.altitude(c.set(p.base).mulAdd(p.up, p.height)) > 10f);
        }
    }

    @Test public void everyKindAppearsOnTheGlobeInRoughlyItsShare() {
        SkyWorld w = gameGlobe();
        int[] n = new int[10];
        java.util.Set<Integer> groups = new java.util.HashSet<>();
        float tallest = 0f;
        for (SkyWorld.Pillar p : w.pillars) {
            if (groups.add(p.group)) n[p.kind]++;
            tallest = Math.max(tallest, p.height);
        }
        System.out.println("structures by kind (spire, needle, stump, leaning, grove, arch, -, tier, mesa, monolith): "
                + java.util.Arrays.toString(n) + ", " + w.pillars.size + " boxes, tallest " + tallest + " m");
        assertTrue(n[SkyWorld.SPIRE] > 1000);
        for (int k : new int[]{SkyWorld.NEEDLE, SkyWorld.STUMP, SkyWorld.LEANING, SkyWorld.GROVE, SkyWorld.ARCH,
                SkyWorld.TIER, SkyWorld.MESA, SkyWorld.MONOLITH})
            assertTrue("kind " + k + ": " + n[k], n[k] >= 8);
        assertTrue("monoliths over 300 m", tallest >= 300f);
    }

    @Test public void archesCanBeFlownThrough() {
        SkyWorld w = gameGlobe();
        int arches = 0;
        for (int i = 0; i < w.pillars.size; i++) {
            SkyWorld.Pillar l = w.pillars.get(i);
            if (l.kind != SkyWorld.LINTEL) continue;
            arches++;
            // Under the lintel's middle, 6 m below it, straight through along the arch's depth axis.
            Vector3 mid = new Vector3(l.base).mulAdd(l.up, -6f);
            Vector3 a = new Vector3(mid).mulAdd(l.az, -60f), b = new Vector3(mid).mulAdd(l.az, 60f);
            float hit = w.segmentHitsPillar(a, b, 0.6f);
            assertTrue("arch " + arches + " blocked by kind " + (w.lastHit == null ? -1 : w.lastHit.kind), hit < 0f);
            assertTrue("clear of the ground under the lintel", w.planet.altitude(mid) > 20f);
        }
        assertTrue(arches >= 8);
    }

    @Test public void theSpawnRunAndItsSkyStayOpen() {
        SkyWorld w = gameGlobe();
        Planet planet = w.planet;
        Vector3 a = planet.pointAtPolar(0, 0, 80, new Vector3()), b = planet.pointAtPolar(1300, 0, 80, new Vector3());
        // The hero arch spans the run ~1150 m out; the line down the run at 80 m passes under or through it.
        assertTrue("spawn run clear at 80 m", w.segmentHitsPillar(a, b, 1f) < 0f || w.lastHit.kind == SkyWorld.ARCH
                || w.lastHit.kind == SkyWorld.LINTEL);
        assertTrue("spawn run clear to 600 m", w.segmentHitsPillar(a, planet.pointAtPolar(600, 0, 80, new Vector3()), 1f) < 0f);
        assertEquals("flat at the pole", 0f, planet.groundHeight(new Vector3(0, 1, 0)), 1e-3f);
    }

    @Test public void clearingRemovesWholeStructures() {
        SkyWorld w = gameGlobe();
        SkyWorld.Pillar lintel = null;
        for (SkyWorld.Pillar p : w.pillars) if (p.kind == SkyWorld.LINTEL) { lintel = p; break; }
        assertNotNull(lintel);
        int group = lintel.group;
        SkyWorld.Pillar leg = null;
        for (SkyWorld.Pillar p : w.pillars) if (p.group == group && p.kind == SkyWorld.ARCH) leg = p;
        w.clearAround(leg.base, 1f);   // touching one leg
        for (SkyWorld.Pillar p : w.pillars) assertNotEquals("no floating lintel left", group, p.group);
    }

    @Test public void aMonolithsTopIsSolidFarFromItsBase() {
        SkyWorld w = gameGlobe();
        for (SkyWorld.Pillar p : w.pillars) {
            if (p.kind != SkyWorld.MONOLITH) continue;
            Vector3 nearTop = new Vector3(p.base).mulAdd(p.up, p.height - 2f);
            assertTrue("600 m+ from nothing: the quick reject must measure from the middle", w.hitsPillar(nearTop, 0.6f));
            return;
        }
        fail("no monolith");
    }
}
