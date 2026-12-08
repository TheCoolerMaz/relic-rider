package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

/** The view rolls with only camEdgeFollow of the carve's lean, so the board is seen tipping onto its rail. */
public class ChaseCameraTest {
    /** The view's roll, degrees (+ = right side down), for a board rolled `boardRollDeg` of which `edgeDeg` is the carve. */
    float viewRollDeg(float boardRollDeg, float edgeDeg) {
        Quaternion rot = new Quaternion(new Vector3(0, 0, -1), boardRollDeg);   // + about the nose = right rail down
        Vector3 fwd = new Vector3(0, 0, -1).mul(rot), up = new Vector3(0, 1, 0).mul(rot);
        ChaseCamera.unEdge(up, fwd, edgeDeg * MathUtils.degRad, new Tunables().camEdgeFollow);
        return (float) Math.toDegrees(Math.atan2(up.x, up.y));
    }

    @Test public void theViewRollsHalfTheCarvesLean() {
        assertEquals("a 45 deg carve rolls the view 22.5", 22.5f, viewRollDeg(45, 45), 0.1f);
    }

    @Test public void theMouseRollIsFollowedInFull() {
        assertEquals(30f, viewRollDeg(30, 0), 0.1f);
        assertEquals("mouse 30 + carve 45: view 52.5", 52.5f, viewRollDeg(75, 45), 0.1f);
    }

    /** Mouse wheel view distance: about 15% a click, 4.2 m to 28 m behind at camDistance 7. */
    @Test public void theWheelStepsTheViewDistanceWithinItsRange() {
        assertEquals("one click out", 1.15f, ChaseCamera.zoomed(1f, 1f), 1e-4f);
        assertEquals("out then back in returns", 1f, ChaseCamera.zoomed(ChaseCamera.zoomed(1f, 3f), -3f), 1e-4f);
        assertEquals("never closer than 0.6", 0.6f, ChaseCamera.zoomed(1f, -50f), 1e-6f);
        assertEquals("never further than 4", 4f, ChaseCamera.zoomed(1f, 50f), 1e-6f);
        assertEquals("a stored value out of range is clamped", 4f, ChaseCamera.zoomed(99f, 0f), 1e-6f);
    }

    /** A wheel click glides the view out over ~0.25 s, the same at 30 and 144 fps. */
    @Test public void theViewGlidesToTheNewDistance() {
        float at30 = 1f, at144 = 1f;
        for (int i = 0; i < 5; i++) at30 = ChaseCamera.glide(at30, 2f, 1 / 30f);       // 1/6 s
        for (int i = 0; i < 24; i++) at144 = ChaseCamera.glide(at144, 2f, 1 / 144f);
        assertTrue("not in one jump", ChaseCamera.glide(1f, 2f, 1 / 60f) < 1.25f);
        assertEquals("1/6 s in: the same at 30 and 144 fps", at30, at144, 1e-4f);
        float z = 1f;
        for (int i = 0; i < 15; i++) z = ChaseCamera.glide(z, 2f, 1 / 60f);
        assertEquals("there within 0.25 s", 2f, z, 0.05f);
    }
}
