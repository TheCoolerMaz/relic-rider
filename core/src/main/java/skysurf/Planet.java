package skysurf;

import com.badlogic.gdx.math.Vector3;

/**
 * Where "up" and "the ground" are. Radius 0 is the flat world (up = +Y, ground at y = 0).
 * Otherwise a sphere whose top touches the origin: centre (0, -radius, 0), so the flat world's
 * spawn point is the north pole. Plain maths, no Gdx.* calls.
 */
public final class Planet {
    public float radius;
    public final Vector3 centre = new Vector3();

    public Planet set(float radius) {
        this.radius = Math.max(0f, radius);
        centre.set(0, -this.radius, 0);
        return this;
    }

    public boolean isGlobe() { return radius > 0; }

    /** Unit local up at `p`. */
    public Vector3 upAt(Vector3 p, Vector3 out) {
        if (!isGlobe()) return out.set(0, 1, 0);
        out.set(p).sub(centre);
        float len = out.len();
        return len > 1e-6f ? out.scl(1f / len) : out.set(0, 1, 0);
    }

    /** Height above the ground at `p`. */
    public float altitude(Vector3 p) {
        if (!isGlobe()) return p.y;
        return p.dst(centre) - radius;
    }

    /**
     * A point `distance` metres along the ground from the spawn point (flat origin / north pole),
     * in compass direction `azimuth` (radians; 0 = -Z, the spawn heading, increasing toward +X),
     * `height` above the ground.
     */
    public Vector3 pointAtPolar(float distance, float azimuth, float height, Vector3 out) {
        float s = (float) Math.sin(azimuth), c = (float) Math.cos(azimuth);
        if (!isGlobe()) return out.set(distance * s, height, -distance * c);
        float theta = distance / radius, st = (float) Math.sin(theta);
        return pointAbove(out.set(st * s, (float) Math.cos(theta), -st * c), height, out);
    }

    /** The point `height` above the ground along unit direction `dir` from the centre. */
    public Vector3 pointAbove(Vector3 dir, float height, Vector3 out) {
        return out.set(dir).scl(radius + height).add(centre);
    }
}
