package relicrider;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

/** Behind-and-above follow camera with frame-rate independent smoothing. */
public final class ChaseCamera {
    public final PerspectiveCamera cam;
    private final Vector3 smoothPos = new Vector3(), smoothUp = new Vector3(0, 1, 0), smoothFwd = new Vector3(0, 0, -1);
    private final Vector3 fwd = new Vector3(), up = new Vector3(), look = new Vector3();
    private boolean snapped;
    /** Degrees added to the field of view this frame (the ring boost's kick); view only. */
    public float fovKick;
    /**
     * The player's view distance (mouse wheel), a multiple of camDistance and camHeight, so the view
     * keeps its angle onto the board. `zoom` is the target; the view glides to it at ZOOM_RATE.
     */
    public float zoom = 1f;
    private float zoomShown = 1f;
    /** 0.6 x 7 m = 4.2 m: closer, the near trail cut (Trails.NEAR_FROM) eats the contrails at the board. */
    static final float ZOOM_MIN = 0.6f, ZOOM_MAX = 4f, ZOOM_NOTCH = 1.15f, ZOOM_RATE = 12f;

    public ChaseCamera(float width, float height) {
        cam = new PerspectiveCamera(70f, width, height);
        cam.near = 0.5f;
        cam.far = 1600f;
    }

    public void snap() { snapped = false; }

    /** One frame of the view distance's glide toward the wheel's target (frame-rate independent). */
    static float glide(float shown, float target, float dt) {
        return shown + (target - shown) * (1f - (float) Math.exp(-ZOOM_RATE * dt));
    }

    /** The zoom after `notches` wheel clicks (+ = toward the player = further out), clamped to ZOOM_MIN..ZOOM_MAX. */
    static float zoomed(float zoom, float notches) {
        return MathUtils.clamp(zoom * (float) Math.pow(ZOOM_NOTCH, notches), ZOOM_MIN, ZOOM_MAX);
    }

    /** Rolls the board's `up` back about its nose `fwd` by the share of the carve's `edge` the view doesn't follow. */
    static Vector3 unEdge(Vector3 up, Vector3 fwd, float edge, float follow) {
        if (edge != 0f && follow != 1f) up.rotateRad(fwd, -edge * (1f - follow));
        return up;
    }

    /**
     * Call once per render frame, after the sim, with the interpolated board pose. `edge` radians:
     * the carve's lean (FlightModel.edge), of which the view rolls only camEdgeFollow, so the board
     * is seen tipping onto its rail against the horizon.
     */
    public void update(Vector3 boardPos, Quaternion boardRot, float edge, Vector3 vel, float speed, Vector3 localUp,
                       Planet planet, Tunables t, float dt) {
        fwd.set(0, 0, -1).mul(boardRot);
        up.set(0, 1, 0).mul(boardRot);
        unEdge(up, fwd, edge, t.camEdgeFollow);
        // Lean the view toward the direction of travel, so a sliding board shows its tail out.
        if (speed > 5f && t.camTravelBlend > 0) {
            float b = t.camTravelBlend;
            float fx = fwd.x * (1 - b) + vel.x / speed * b;
            float fy = fwd.y * (1 - b) + vel.y / speed * b;
            float fz = fwd.z * (1 - b) + vel.z / speed * b;
            float len = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
            if (len > 0.2f) fwd.set(fx / len, fy / len, fz / len);
        }
        // Follow the board's up, pulled toward world up only while the board is upright.
        // Continuous through a barrel roll: inverted, the camera simply rolls with the board.
        Vector3 upTarget = look.set(up).mulAdd(localUp, t.camLevelPull * Math.max(0f, up.dot(localUp))).nor();

        // Smooth the camera's angle around the board, not its world position: a lagged
        // position would trail further behind the faster you fly.
        if (!snapped) {
            smoothFwd.set(fwd);
            smoothUp.set(upTarget);
            zoomShown = zoom;
            snapped = true;
        } else {
            float k = 1f - (float) Math.exp(-t.camRate * dt);
            smoothFwd.lerp(fwd, k).nor();
            smoothUp.lerp(upTarget, k).nor();
            zoomShown = glide(zoomShown, zoom, dt);
        }
        // Behind and "above" in the camera's own frame, so with camLevelPull 0 the view is
        // locked to the board through rolls and loops, like the mod's camera.
        smoothPos.set(smoothFwd).scl(-t.camDistance * zoomShown).add(boardPos).mulAdd(smoothUp, t.camHeight * zoomShown);
        float camAlt = planet.altitude(smoothPos);
        if (camAlt < 0.8f) smoothPos.mulAdd(localUp, 0.8f - camAlt);   // never below the ground

        // Look along the (smoothed) nose, as the mod's camera looks along the look vector. Aiming
        // at a point ahead of the board instead tilted the view down and made the board look nose-up.
        cam.position.set(smoothPos);
        cam.direction.set(smoothFwd);
        cam.up.set(Math.abs(cam.direction.dot(smoothUp)) > 0.98f ? up : smoothUp);
        cam.normalizeUp();
        cam.fieldOfView = t.fovBase + Math.min(speed * t.fovSpeedGain, t.fovMaxExtra) + fovKick;
        cam.update();
    }

    public void resize(int w, int h) {
        cam.viewportWidth = w;
        cam.viewportHeight = h;
    }
}
