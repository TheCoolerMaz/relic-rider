package relicrider;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

/**
 * The flight behind the boot menu (designer, 2026-12-08: "lets just have it be a guy flying stably
 * in like the upper atmosphere"; the first version threaded the race gates banked up to 40 deg and
 * was "way too intense on the banking"). The player's board cruises level, never banked, ALTITUDE
 * above the sea (the hills reach terrainRelief, 380 m). On the globe it flies a circle round the
 * sun's axis, so the sun stands at the same height the whole way (the light never moves toward
 * night), 40-60 deg up: under the Day sun 5.3 km round, a lap in 105 s, the heading turning ~2.4
 * deg/s, too slow to see. On the flat world, a wide circle round
 * the spawn. Kinematic, writes nothing to any race. Plain maths, no Gdx.*.
 */
public final class DemoFlight {
    /** Height above the sea, m: high in the air (Look.AIR_HEIGHT 1.5 km), the planet's curve in view. */
    static final float ALTITUDE = 2500f;
    /** Cruise as a share of maxThrust (320 m/s at the designer's 400). */
    static final float CRUISE = 0.8f;
    /**
     * The circle lies MIN_ARC to MAX_ARC deg from the point under the sun: never so near it that it
     * shrinks to a spin, never so far that the low-sun looks (Ember's sun stands 9 deg up at the
     * spawn) show a ground in dusk; the sun stands at least 40 deg up under the rider.
     */
    static final float MIN_ARC = 30f, MAX_ARC = 50f;
    /** The flat world's circle, m. */
    static final float FLAT_RADIUS = 8000f;
    /**
     * The menu's view looks down so the planet's edge sits LIMB_BELOW deg below the middle of the
     * screen (2.5 km up the horizon lies 48 deg below level, out of a level view): the camera swings
     * up over the rider by at most ORBIT deg (more shows the deck from above) and tilts the rest.
     */
    static final float LIMB_BELOW = 18f, ORBIT = 24f;

    public final FlightModel board;
    /** Radians round the circle. */
    public float angle;

    private float radius;
    private final Vector3 base = new Vector3(), u = new Vector3(), w = new Vector3(), up = new Vector3(),
            nose = new Vector3(), right = new Vector3(), back = new Vector3(), tmp = new Vector3();
    private final Matrix4 m4 = new Matrix4();

    public DemoFlight(FlightModel board) { this.board = board; }

    /** Start on the circle round `sun` (the look's fixed sun direction, unit), at its point nearest the spawn. */
    public void reset(Tunables t, Vector3 sun) {
        board.reset(t);
        Planet p = board.planet;
        Vector3 spawnUp = p.upAt(board.pos, new Vector3());
        angle = 0f;
        if (p.isGlobe()) {
            Vector3 a = new Vector3(sun).nor();
            float arc = MathUtils.atan2(tmp.set(a).crs(spawnUp).len(), a.dot(spawnUp));
            u.set(spawnUp).mulAdd(a, -a.dot(spawnUp));
            if (u.len2() < 1e-8f) u.set(1f, 0f, 0f).mulAdd(a, -a.x);   // sun overhead: any direction off it
            u.nor();
            arc = MathUtils.clamp(arc, MIN_ARC * MathUtils.degRad, MAX_ARC * MathUtils.degRad);
            float rs = p.radius + ALTITUDE;
            radius = rs * (float) Math.sin(arc);
            base.set(a).scl(rs * (float) Math.cos(arc)).add(p.centre);
            w.set(a).crs(u).nor();
        } else {
            u.set(1f, 0f, 0f);
            w.set(spawnUp).crs(u).nor();
            radius = FLAT_RADIUS;
            base.set(spawnUp).scl(ALTITUDE).mulAdd(u, -radius);
        }
        place(t);
    }

    public void step(Tunables t, float dt) {
        angle += speed(t) * dt / radius;
        if (angle > MathUtils.PI2) angle -= MathUtils.PI2;
        place(t);
    }

    static float speed(Tunables t) { return CRUISE * t.maxThrust; }

    /** How far the menu's view looks down at `pos`, deg: the horizon's dip there, less LIMB_BELOW. 0 on the flat world. */
    public static float viewPitch(Planet planet, Vector3 pos) {
        if (!planet.isGlobe()) return 0f;
        float rs = pos.dst(planet.centre), r = planet.radius;
        float dip = MathUtils.atan2((float) Math.sqrt(Math.max(0f, rs * rs - r * r)), r) * MathUtils.radDeg;
        return Math.max(0f, dip - LIMB_BELOW);
    }

    /** The circle's radius, m (its turn is speed / radius at most). */
    public float radius() { return radius; }

    /** The board at `angle`: nose along the circle, deck up, level. */
    private void place(Tunables t) {
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);   // not MathUtils: its table is coarser than a step
        board.pos.set(base).mulAdd(u, radius * c).mulAdd(w, radius * s);
        board.planet.upAt(board.pos, up);
        board.localUp.set(up);
        nose.set(w).scl(c).mulAdd(u, -s);
        nose.mulAdd(up, -nose.dot(up)).nor();
        right.set(nose).crs(up).nor();
        back.set(nose).scl(-1f);
        board.rot.setFromMatrix(true, Basis.set(m4, right, up, back, Vector3.Zero));
        board.rot.nor();
        board.updateAxes();
        float v = speed(t);
        board.vel.set(nose).scl(v);
        board.speed = v;
        board.edge = 0f;
        board.turnShed = 0f;
        board.crashed = false;
        board.altitude = board.planet.altitude(board.pos);
        board.rollDeg = 0f;
        board.pitchDeg = 0f;
    }
}
