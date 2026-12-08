package relicrider;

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

    /**
     * The globe's air: a shell {@link #AIR_TOP} m deep whose density falls by e every
     * {@link #AIR_HEIGHT} m up. The sky's opacity and the world's fog both come from the metres of
     * sea-level air a view ray crosses ({@link #airMetres}), so the haze band sits on the true
     * horizon at every altitude, the sky thins to space as you climb, the ground below clears, and
     * from above the air the planet wears a glowing limb. The GLSL `air` in WorldShader matches.
     */
    public static final float AIR_HEIGHT = 1500f, AIR_TOP = 9000f;
    /** Sky opacity per scale height of air: 1 - e^-5, 99%, for the column straight up from the ground. */
    public static final float AIR_OPACITY = 5f;
    static final int AIR_SAMPLES = 10;

    /**
     * Metres of sea-level air along the ray from `o` toward unit `d`, up to `tEnd` or the ground,
     * on a globe (centre, radius); midpoint rule over {@link #AIR_SAMPLES} steps, as the shader does.
     */
    public static float airMetres(Vector3 o, Vector3 d, float tEnd, Vector3 centre, float radius) {
        float ox = o.x - centre.x, oy = o.y - centre.y, oz = o.z - centre.z;
        float r = (float) Math.sqrt(ox * ox + oy * oy + oz * oz);
        float b = ox * d.x + oy * d.y + oz * d.z;
        float top = radius + AIR_TOP;
        float hA = b * b - (r - top) * (r + top);
        if (hA <= 0f) return 0f;
        hA = (float) Math.sqrt(hA);
        float t0 = Math.max(0f, -b - hA), t1 = Math.max(0f, -b + hA);
        float hG = b * b - (r - radius) * (r + radius);
        if (hG > 0f && -b - (float) Math.sqrt(hG) > 0f) t1 = Math.min(t1, -b - (float) Math.sqrt(hG));
        t1 = Math.max(Math.min(t1, tEnd), t0);
        float dt = (t1 - t0) / AIR_SAMPLES, m = 0f;
        for (int i = 0; i < AIR_SAMPLES; i++) {
            float t = t0 + (i + 0.5f) * dt;
            float px = ox + d.x * t, py = oy + d.y * t, pz = oz + d.z * t;
            float h = (float) Math.sqrt(px * px + py * py + pz * pz) - radius;
            m += (float) Math.exp(-Math.max(h, 0f) / AIR_HEIGHT);
        }
        return m * dt;
    }

    /** How much of the sky is air rather than space along a ray crossing `metres` of air. */
    public static float skyOpacity(float metres) { return 1f - (float) Math.exp(-AIR_OPACITY * metres / AIR_HEIGHT); }

    /** The world's fog over `metres` of air, reaching ~97% at fogEnd (WorldShader.setFogEnd). */
    public static float fog(float metres, float fogEnd) { return 1f - (float) Math.exp(-3.5f * (metres / fogEnd) * (metres / fogEnd)); }

    static float smoothstep(float a, float b, float x) {
        float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
        return t * t * (3f - 2f * t);
    }
}
