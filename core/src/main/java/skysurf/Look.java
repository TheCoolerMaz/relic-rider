package skysurf;

import com.badlogic.gdx.math.Vector3;

/**
 * The art direction in numbers: where the sun is, and how much day it is where. The sun stands
 * still in the world (each theme's sunAtPole); on the globe its far side is night.
 * Plain maths, no Gdx.* calls. The colours themselves are per visual type, in {@link Theme}.
 */
public final class Look {
    private Look() { }

    /** Day's sun from the north pole / the flat world: high behind-right of the spawn heading. */
    public static final Vector3 SUN_AT_POLE = Theme.DAY.sunAtPole;

    /**
     * How much day it is where local up is `up` (0 night, 1 day), from the sun's height there:
     * full day from ~6 degrees up, night from ~7 degrees below. The GLSL `daylight` matches.
     */
    public static float daylight(Vector3 sunDir, Vector3 up) { return daylight(sunDir.dot(up)); }

    public static float daylight(float sunHeight) { return smoothstep(-0.12f, 0.10f, sunHeight); }

    static float smoothstep(float a, float b, float x) {
        float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
        return t * t * (3f - 2f * t);
    }
}
