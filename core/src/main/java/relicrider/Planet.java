package relicrider;

import com.badlogic.gdx.math.Vector3;

/**
 * Where "up" and "the ground" are. Radius 0 is the flat world (up = +Y, ground at y = 0).
 * Otherwise a sphere whose top touches the origin: centre (0, -radius, 0), so the flat world's
 * spawn point is the north pole, with {@link Terrain} relief on it when `relief` > 0.
 * Plain maths, no Gdx.* calls.
 *
 * Two heights: {@link #altitude} is above the ground under you (hills included: crashes, the
 * shadow, a pilot's hard deck), {@link #seaHeight} above the smooth sphere (the flight model's
 * curve following, the ceiling, the atmosphere). Up stays the sphere's up everywhere.
 */
public final class Planet {
    public float radius, relief;
    public final Vector3 centre = new Vector3();
    /** The relief, or null on the flat world and on a smooth globe (relief 0). */
    public Terrain terrain;

    private final Vector3 dir = new Vector3();

    public Planet set(float radius) { return set(radius, 0f); }

    public Planet set(float radius, float relief) {
        radius = Math.max(0f, radius);
        relief = radius > 0 ? Math.max(0f, relief) : 0f;
        if (radius == this.radius && relief == this.relief && (terrain != null) == (relief > 0)) return this;
        this.radius = radius;
        this.relief = relief;
        centre.set(0, -this.radius, 0);
        terrain = relief > 0 ? Terrain.of(radius, relief) : null;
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

    /** Height above the ground at `p` (the drawn terrain on a globe with relief). */
    public float altitude(Vector3 p) {
        if (!isGlobe()) return p.y;
        float d = p.dst(centre);
        if (terrain == null) return d - radius;
        return d - terrain.groundRadius(dirOf(p, d), null);
    }

    /** Height above sea level (the smooth sphere) at `p`; on the flat world, y. */
    public float seaHeight(Vector3 p) {
        return isGlobe() ? p.dst(centre) - radius : p.y;
    }

    /** Height of the ground above sea level toward unit `dir` from the centre (0 without relief). */
    public float groundHeight(Vector3 dir) {
        return terrain == null ? 0f : terrain.groundRadius(dir, null) - radius;
    }

    /**
     * Unit normal of the ground under `p` (the drawn triangle's face): local up on the flat world
     * and the smooth globe. Crashes and sliding use it, so a hillside stops you like the floor does.
     */
    public Vector3 groundNormal(Vector3 p, Vector3 out) {
        if (terrain == null) return upAt(p, out);
        terrain.groundRadius(dirOf(p, p.dst(centre)), out);
        return out;
    }

    private Vector3 dirOf(Vector3 p, float d) {
        return d > 1e-6f ? dir.set(p).sub(centre).scl(1f / d) : dir.set(0, 1, 0);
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

    /** The point `height` above the ground (hills included) along unit direction `dir` from the centre. */
    public Vector3 pointAbove(Vector3 dir, float height, Vector3 out) {
        float g = groundHeight(dir);
        return out.set(dir).scl(radius + g + height).add(centre);
    }

    /** The point `height` above sea level along unit direction `dir` from the centre. */
    public Vector3 pointAboveSea(Vector3 dir, float height, Vector3 out) {
        return out.set(dir).scl(radius + height).add(centre);
    }
}
