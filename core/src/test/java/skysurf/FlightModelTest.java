package skysurf;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector3;
import org.junit.Before;
import org.junit.Test;

public class FlightModelTest {
    static final float DT = 1f / 60f;
    Tunables t;
    FlightModel m;
    BoardInput in;

    @Before public void setUp() {
        t = new Tunables();
        m = new FlightModel();
        m.reset(t);
        in = new BoardInput();
    }

    void run(float seconds) {
        int steps = Math.round(seconds / DT);
        for (int i = 0; i < steps; i++) {
            m.step(in, t, DT);
            in.mouseDx = 0; in.mouseDy = 0;   // mouse deltas are one-shot
            assertFalse("NaN at step " + i, Float.isNaN(m.pos.x + m.pos.y + m.pos.z + m.vel.len()));
        }
    }

    void noForces() { t.gravity = 0; t.thrust = 0; t.liftCoeff = 0; t.dragCoeff = 0; t.selfLevel = 0; m.vel.setZero(); }

    @Test public void mouseRightRollsRightRailDown() {
        noForces();
        in.mouseDx = 100;
        run(2);
        assertTrue("right rail should dip, right.y=" + m.right.y, m.right.y < -0.1f);
    }

    @Test public void mousePixelGivesSensDegreesWhateverTheDamping() {
        noForces();
        for (float damping : new float[] {1f, 4f, 10f}) {
            m.reset(t); m.vel.setZero();
            t.angularDamping = damping;
            in.mouseDy = 30f / t.mousePitchSens;   // pixels for 30 degrees of pitch
            run(15);
            float pitchDeg = (float) Math.toDegrees(Math.asin(m.fwd.y));
            assertEquals("damping " + damping, 30f, pitchDeg, 0.5f);
        }
    }

    @Test public void mouseUpRaisesNose() {
        noForces();
        in.mouseDy = 50;
        run(2);
        assertTrue(m.fwd.y > 0.05f);
        m.reset(t); m.vel.setZero();
        t.invertPitch = true;
        in.mouseDy = 50;
        run(2);
        assertTrue(m.fwd.y < -0.05f);
    }

    @Test public void dSwingsNoseRightAroundTheNose() {
        noForces();
        Vector3 noseBefore = new Vector3(m.fwd).scl(t.boardLength / 2).add(m.pos);
        in.tail = 1;
        run(0.5f);
        Vector3 noseAfter = new Vector3(m.fwd).scl(t.boardLength / 2).add(m.pos);
        Vector3 tail = new Vector3(m.fwd).scl(-t.boardLength / 2).add(m.pos);
        assertEquals(0f, noseAfter.dst(noseBefore), 1e-3f);
        assertTrue("tail should swing left (-x), x=" + tail.x, tail.x < -0.5f);
        assertTrue("nose should point right (+x), fwd=" + m.fwd, m.fwd.x > 0.5f);
    }

    @Test public void selfLevelReturnsRailsToTheHorizon() {
        t.gravity = 0; t.thrust = 0; t.liftCoeff = 0; t.dragCoeff = 0; m.vel.setZero();
        t.selfLevel = 4;
        in.mouseDx = 120f / t.mouseRollSens;   // 120 degrees of roll, past knife edge
        run(0.5f);
        assertTrue(Math.abs(m.right.y) > 0.3f);
        run(12);
        assertEquals(0f, m.right.y, 0.05f);
    }

    @Test public void deckLiftSlowsTheFallComparedWithFreeFall() {
        run(3);   // no thrust, flat board at spawn speed
        float freeFallDrop = 0.5f * t.gravity * 9f;
        float drop = t.spawnAltitude - m.pos.y;
        assertTrue("drop " + drop + " vs free fall " + freeFallDrop, drop < freeFallDrop * 0.8f);
    }

    @Test public void thrustSpeedLevelsOffBelowTerminal() {
        in.thrust = true;
        in.mouseDy = 30;   // a few degrees nose up
        run(30);
        float terminal = (float) Math.sqrt(t.thrust / t.dragCoeff);
        assertTrue("speed " + m.speed, m.speed < terminal * 1.1f && m.speed > 10f);
    }

    @Test public void rollingRightTurnsRight() {
        t.selfLevel = 0;
        in.thrust = true;
        in.mouseDx = 40f / t.mouseRollSens;   // 40 degrees bank right
        run(0.5f);
        in.mouseDy = 6f / t.mousePitchSens;   // then pull back 6 degrees, as a pilot would
        run(4);
        assertTrue("velocity should swing to +x, vel=" + m.vel, m.vel.x > 3f);
    }

    @Test public void stallPastStallAngle() {
        noForces();
        t.finStrength = 0;
        in.mouseDy = 30f / t.mousePitchSens;   // 30 degrees nose up while nothing moves
        run(2);
        m.vel.set(0, 0, -30);
        t.liftCoeff = 0.15f;
        m.step(in.clear(), t, DT);
        assertTrue("aoa " + m.aoaDeg, m.stalled);
    }

    @Test public void finTurnsTheNoseIntoTheDirectionOfTravel() {
        t.gravity = 0; t.thrust = 0; t.liftCoeff = 0; t.dragCoeff = 0; t.sideslipDrag = 0;
        m.vel.set(20, 0, -20);   // travelling 45 degrees right of the nose
        run(3);
        assertTrue("nose should point along +x/-z, fwd=" + m.fwd, m.fwd.x > 0.6f);
    }

    @Test public void holdingDGivesASteadyBleedingSlide() {
        in.thrust = false;
        t.gravity = 0; t.liftCoeff = 0; t.dragCoeff = 0;
        in.tail = 1;
        run(3);
        float slipDeg = (float) Math.toDegrees(Math.acos(Math.min(1f, m.fwd.dot(new Vector3(m.vel).nor()))));
        assertTrue("slip " + slipDeg, slipDeg > 5f && slipDeg < 60f);
        assertTrue("speed should bleed, " + m.speed, m.speed < t.spawnSpeed * 0.9f);
    }

    @Test public void oneMouseSwipeDoesABarrelRollAndEndsUpright() {
        in.thrust = true;
        float travelled = 0, last = m.rollAngle();
        float swipe = 360f / t.mouseRollSens;   // pixels for one full roll, over a quarter second
        int steps = Math.round(4f / DT);
        for (int i = 0; i < steps; i++) {
            if (i < 15) in.mouseDx = swipe / 15f;
            m.step(in, t, DT);
            in.mouseDx = 0;
            m.updateAxes();
            float a = m.rollAngle();
            float d = a - last;
            if (d > Math.PI) d -= 2 * Math.PI;
            if (d < -Math.PI) d += 2 * Math.PI;
            travelled += d;
            last = a;
        }
        assertTrue("rolled " + Math.toDegrees(travelled) + " degrees", Math.toDegrees(travelled) > 330);
        assertTrue("should end upright, up=" + m.up, m.up.y > 0.9f);
        assertFalse(m.crashed);
    }

    @Test public void cruiseIsFast() {
        in.thrust = true;
        run(20);
        assertTrue("cruise speed " + m.speed, m.speed > 65f);
    }

    @Test public void hardLandingCrashesSoftLandingSlides() {
        m.pos.set(0, 0.5f, 0); m.vel.set(0, -20, -10);
        run(0.1f);
        assertTrue(m.crashed);
        m.reset(t);
        m.pos.set(0, 0.5f, 0); m.vel.set(0, -3, -20);
        run(0.5f);
        assertFalse(m.crashed);
        assertEquals(FlightModel.GROUND_CLEARANCE, m.pos.y, 0.2f);
    }
}
