package relicrider;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

/** Builds transforms from axes. Plain maths, no Gdx.* calls. */
public final class Basis {
    private Basis() { }

    /**
     * A transform whose local x, y, z axes map to the given world axes, placed at `pos`.
     * Use this, not Matrix4.set(xAxis, yAxis, zAxis, pos): in libGDX 1.14 that writes the axes
     * into rows (the inverse rotation), which drew every globe pillar, ring and shadow tilted.
     */
    public static Matrix4 set(Matrix4 out, Vector3 x, Vector3 y, Vector3 z, Vector3 pos) {
        float[] v = out.val;
        v[Matrix4.M00] = x.x; v[Matrix4.M10] = x.y; v[Matrix4.M20] = x.z; v[Matrix4.M30] = 0;
        v[Matrix4.M01] = y.x; v[Matrix4.M11] = y.y; v[Matrix4.M21] = y.z; v[Matrix4.M31] = 0;
        v[Matrix4.M02] = z.x; v[Matrix4.M12] = z.y; v[Matrix4.M22] = z.z; v[Matrix4.M32] = 0;
        v[Matrix4.M03] = pos.x; v[Matrix4.M13] = pos.y; v[Matrix4.M23] = pos.z; v[Matrix4.M33] = 1;
        return out;
    }
}
