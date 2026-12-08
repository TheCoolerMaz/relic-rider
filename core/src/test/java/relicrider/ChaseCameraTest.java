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
}
