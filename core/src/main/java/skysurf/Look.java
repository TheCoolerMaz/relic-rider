package skysurf;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

/**
 * The art direction in numbers: where the sun is and the colours the shaders and overlays share.
 * Plain maths, no Gdx.* calls. The GLSL palette in {@link WorldShader} mirrors the colours here.
 */
public final class Look {
    private Look() { }

    /** Toward the sun as seen from the north pole / the flat world: high behind-right of the spawn heading. */
    public static final Vector3 SUN_AT_POLE = new Vector3(0.55f, 0.7f, 0.45f).nor();

    /** Sky colours (linear 0..1), also the fog colour at the horizon. */
    public static final float[] HORIZON = {0.72f, 0.84f, 0.95f}, ZENITH = {0.22f, 0.45f, 0.84f};

    // The globe's north pole, where the flat world's up and the globe's spawn up agree. Not a
    // model axis: kept as a literal so it reads as a place, not as Vector3.Y.
    private static final Vector3 POLE = new Vector3(0f, 1f, 0f);
    private static final Vector3 axis = new Vector3();
    private static final Quaternion turn = new Quaternion();

    /**
     * The sun direction over local up `up`: the pole's sun carried along the shortest arc from the
     * pole to `up`, so the sun stands at the same height above every horizon on the globe and
     * only its compass bearing drifts as the board travels. The arc is undefined only at the
     * south pole itself, where any 180 degree turn will do.
     */
    public static Vector3 sunDir(Vector3 up, Vector3 out) {
        axis.set(POLE).crs(up);
        float s = axis.len(), c = POLE.dot(up);
        if (s < 1e-6f) {
            if (c > 0f) return out.set(SUN_AT_POLE);
            axis.set(1f, 0f, 0f);
            s = 0f;
        } else axis.scl(1f / s);
        turn.setFromAxisRad(axis, (float) Math.atan2(s, c));
        return out.set(SUN_AT_POLE).mul(turn).nor();
    }
}
