package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

/** The particle cap makes room by dropping old particles, never the burst being added. */
public class ParticlesTest {
    @Test public void aBurstAtTheCapKeepsItsParticles() {
        Particles fx = new Particles();
        Planet flat = new Planet();
        Vector3 at = new Vector3();
        for (int i = 0; i < Particles.MAX; i++) fx.add(at, Particles.DOT, false, 1f, 1f, 1f, 1f, 1f, 1f, 10f);
        fx.update(1f, flat);   // the busy screen's particles are a second old
        int burst = 53;
        for (int i = 0; i < burst; i++) fx.add(at, Particles.PUFF, true, 1f, 0f, 0f, 1f, 1f, 1f, 2f);
        assertEquals(Particles.MAX, fx.live.size);
        int kept = 0;
        for (Particles.P p : fx.live) if (p.tex == Particles.PUFF) kept++;
        assertEquals("every particle of the new burst survives the cap", burst, kept);
    }

    @Test public void theParticleNearestItsEndGoesFirst() {
        Particles fx = new Particles();
        Vector3 at = new Vector3();
        for (int i = 0; i < Particles.MAX; i++) fx.add(at, Particles.DOT, false, 1f, 1f, 1f, 1f, 1f, 1f, 10f);
        Particles.P old = fx.live.get(Particles.MAX / 2);
        old.age = 9f;
        old.r = 0.5f;   // marked
        fx.add(at, Particles.PUFF, false, 1f, 1f, 1f, 1f, 1f, 1f, 1f);
        for (Particles.P p : fx.live) assertFalse("the 90% spent particle was dropped", p.r == 0.5f && p.tex == Particles.DOT);
    }
}
