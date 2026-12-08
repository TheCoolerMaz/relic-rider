package relicrider;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

/**
 * The flight behind the boot menu (designer, 2026-12-07: "the main menu needs an autoplaying
 * background"). With a race track it glides the player's board round a smooth closed curve through
 * every gate centre at cruise speed, banked into its turns: kinematic, so it threads every 15 m
 * gate, which a pilot through the flight model did not (a pursuer's steering got ~40% through at
 * 300 m/s). Without a track a pursuer's pilot flies the board through the flight model, circling
 * its start. It writes nothing to the race: no clock, no best lap, no ghost. Plain maths, no Gdx.*.
 */
public final class DemoFlight {
    /** Samples per leg of the curve (a leg is ~500 m: one every ~10 m). */
    static final int PER_LEG = 48;
    /** Cruise as a share of maxThrust (320 m/s at the designer's 400), the speed a player holds. */
    static final float CRUISE = 0.8f;
    /**
     * Speed: cruise, slowed so no turn passes TURN_MAX deg/s (the track's 70 and 96 deg gates bend
     * the curve to ~70 m radius: 270 deg/s at cruise), braking at up to BRAKE and gaining at up to
     * GAIN m/s^2, as a player carving through them would.
     */
    static final float TURN_MAX = 75f, BRAKE = 120f, GAIN = 60f;
    /**
     * Bank: tan(bank) = v x turn rate / BANK_G, at most MAX_BANK deg, eased at BANK_RATE 1/s, rolling
     * at most ROLL_RATE deg/s. The follow camera rolls with the board, and at 75 deg the horizon
     * behind the menu stood nearly on end, so the demo banks no further than 40.
     */
    static final float BANK_G = 60f, MAX_BANK = 40f, BANK_RATE = 4f, ROLL_RATE = 90f, BANK_LOOK = 0.25f;
    /** Starts this far before the first gate on the curve (as the race's own spawn). */
    static final float LEAD_IN = 300f;

    public final FlightModel board;
    public final Pursuer pilot;
    /** The gate it is flying to (index into the track's gates). */
    public int next;
    /** Metres along the curve. */
    public float s;
    public float bank;

    private RaceTrack built;
    private Vector3[] pts = new Vector3[0];
    private float[] cum = new float[1], vs = new float[1];
    private float total, builtCruise = -1f;
    private int cursor;
    private final Vector3 prev = new Vector3(), t0 = new Vector3(), t1 = new Vector3(), upLevel = new Vector3(),
            rightLevel = new Vector3(), deck = new Vector3(), back = new Vector3(), tmp = new Vector3();
    private final Matrix4 m4 = new Matrix4();

    public DemoFlight(FlightModel board) {
        this.board = board;
        pilot = new Pursuer(5L, board);
    }

    /** Start again: on the track's curve LEAD_IN before its first gate, or (no track) from where the board is. */
    public void reset(Tunables t, RaceTrack track) {
        next = 0;
        bank = 0f;
        if (track == null) { pilot.takeOver(t); return; }
        if (track != built || speed(t) != builtCruise) build(track, speed(t));
        s = wrap(total - LEAD_IN);
        cursor = 0;
        board.crashed = false;
        place(t, 0f);
    }

    /** One step. Returns the gate flown through this step, or -1. */
    public int step(RaceTrack track, SkyWorld world, Tunables t, float dt) {
        if (track == null) {
            pilot.cruise(world, t, dt);
            pilot.fly(t, dt, 1f);
            return -1;
        }
        if (track != built || speed(t) != builtCruise) reset(t, track);
        prev.set(board.pos);
        s = wrap(s + speedAt(s) * dt);
        place(t, dt);
        if (!track.crosses(track.gates.get(next), prev, board.pos)) return -1;
        int passed = next;
        next = (next + 1) % track.gates.size;
        return passed;
    }

    /** Length of the closed curve, metres. */
    public float length() { return total; }

    static float speed(Tunables t) { return CRUISE * t.maxThrust; }

    /** The planned speed at distance d along the curve, m/s. */
    public float speedAt(float d) {
        d = wrap(d);
        int n = pts.length, k = 0, hi = n - 1;
        while (k < hi) { int mid = (k + hi + 1) >>> 1; if (cum[mid] <= d) k = mid; else hi = mid - 1; }
        float f = MathUtils.clamp((d - cum[k]) / Math.max(1e-6f, cum[k + 1] - cum[k]), 0f, 1f);
        return MathUtils.lerp(vs[k], vs[(k + 1) % n], f);
    }

    /** Point and unit tangent at distance d along the curve. */
    public void at(float d, Vector3 pos, Vector3 tangent) {
        d = wrap(d);
        int n = pts.length;
        if (cum[cursor] > d) cursor = 0;
        while (cursor < n - 1 && cum[cursor + 1] < d) cursor++;
        int k = cursor;
        float f = MathUtils.clamp((d - cum[k]) / Math.max(1e-6f, cum[k + 1] - cum[k]), 0f, 1f);
        pos.set(pts[k]).lerp(pts[(k + 1) % n], f);
        tangentAt(k, tmp);
        tangentAt((k + 1) % n, tangent);
        tangent.scl(f).mulAdd(tmp, 1f - f).nor();
    }

    /** Put the board on the curve at s, nose along it, banked into the turn ahead. */
    private void place(Tunables t, float dt) {
        float v = speedAt(s);
        at(s + v * BANK_LOOK, board.pos, t1);   // the tangent a moment ahead, for the turn rate
        at(s, board.pos, t0);
        board.planet.upAt(board.pos, board.localUp);
        Vector3 up = board.localUp;
        // Signed turn rate about local up, + = turning right (clockwise seen from above).
        tmp.set(t0).crs(t1);
        float turn = -MathUtils.atan2(tmp.dot(up), t0.dot(t1)) / BANK_LOOK;
        float want = MathUtils.clamp(MathUtils.atan2(v * turn, BANK_G) * MathUtils.radDeg, -MAX_BANK, MAX_BANK);
        bank = dt <= 0f ? want : bank + MathUtils.clamp((want - bank) * (1f - (float) Math.exp(-BANK_RATE * dt)), -ROLL_RATE * dt, ROLL_RATE * dt);
        upLevel.set(up).mulAdd(t0, -t0.dot(up)).nor();
        rightLevel.set(t0).crs(upLevel).nor();
        float c = MathUtils.cosDeg(bank), sn = MathUtils.sinDeg(bank);
        deck.set(upLevel).scl(c).mulAdd(rightLevel, sn);        // deck normal, rolled right by bank
        rightLevel.scl(c).mulAdd(upLevel, -sn);                 // right rail, rolled with it
        back.set(t0).scl(-1f);
        board.rot.setFromMatrix(true, Basis.set(m4, rightLevel, deck, back, Vector3.Zero));
        board.rot.nor();
        board.updateAxes();
        board.vel.set(t0).scl(v);
        board.speed = v;
        board.edge = 0f;
        board.turnShed = 0f;
        board.altitude = board.planet.altitude(board.pos);
        board.rollDeg = board.rollAngle() * MathUtils.radDeg;
        board.pitchDeg = board.pitchAngle() * MathUtils.radDeg;
    }

    /** Samples a closed centripetal Catmull-Rom curve through the gate centres, and plans the speed along it. */
    private void build(RaceTrack track, float cruise) {
        built = track;
        builtCruise = cruise;
        int g = track.gates.size, n = g * PER_LEG;
        pts = new Vector3[n];
        cum = new float[n + 1];
        for (int i = 0; i < g; i++) {
            Vector3 p0 = track.gates.get((i - 1 + g) % g).centre, p1 = track.gates.get(i).centre,
                    p2 = track.gates.get((i + 1) % g).centre, p3 = track.gates.get((i + 2) % g).centre;
            for (int j = 0; j < PER_LEG; j++) pts[i * PER_LEG + j] = centripetal(p0, p1, p2, p3, j / (float) PER_LEG, new Vector3());
        }
        for (int i = 0; i < n; i++) cum[i + 1] = cum[i] + pts[i].dst(pts[(i + 1) % n]);
        total = cum[n];
        vs = new float[n];
        float turnMax = TURN_MAX * MathUtils.degRad;
        for (int i = 0; i < n; i++) {   // the turn here: tangent change over the two samples either side
            tangentAt((i - 1 + n) % n, t0);
            tangentAt((i + 1) % n, t1);
            float bend = MathUtils.atan2(tmp.set(t0).crs(t1).len(), t0.dot(t1));
            float ds = cum[i + 1] - cum[i] + (i > 0 ? cum[i] - cum[i - 1] : cum[n] - cum[n - 1]);
            vs[i] = bend > 1e-6f ? Math.min(cruise, turnMax * ds / bend) : cruise;
        }
        for (int pass = 0; pass < 2; pass++) {   // twice round: the loop closes on itself
            for (int i = n - 1; i >= 0; i--) {   // brake in time for what comes
                int j = (i + 1) % n;
                vs[i] = Math.min(vs[i], (float) Math.sqrt(vs[j] * vs[j] + 2f * BRAKE * (cum[i + 1] - cum[i])));
            }
            for (int i = 0; i < n; i++) {        // and gain speed out of it no faster than GAIN
                int j = (i + 1) % n;
                vs[j] = Math.min(vs[j], (float) Math.sqrt(vs[i] * vs[i] + 2f * GAIN * (cum[i + 1] - cum[i])));
            }
        }
    }

    /** Unit tangent at sample k (central difference). */
    private void tangentAt(int k, Vector3 out) {
        int n = pts.length;
        out.set(pts[(k + 1) % n]).sub(pts[(k - 1 + n) % n]).nor();
    }

    private float wrap(float d) { return total <= 0f ? 0f : ((d % total) + total) % total; }

    /** Centripetal Catmull-Rom (alpha 0.5) between p1 and p2 at u in [0, 1): no loops or cusps at uneven spacing. */
    static Vector3 centripetal(Vector3 p0, Vector3 p1, Vector3 p2, Vector3 p3, float u, Vector3 out) {
        float k0 = 0f, k1 = k0 + (float) Math.sqrt(p0.dst(p1)), k2 = k1 + (float) Math.sqrt(p1.dst(p2)),
                k3 = k2 + (float) Math.sqrt(p2.dst(p3));
        float x = MathUtils.lerp(k1, k2, u);
        Vector3 a1 = mix(p0, p1, k0, k1, x, new Vector3()), a2 = mix(p1, p2, k1, k2, x, new Vector3()),
                a3 = mix(p2, p3, k2, k3, x, new Vector3());
        Vector3 b1 = mix(a1, a2, k0, k2, x, new Vector3()), b2 = mix(a2, a3, k1, k3, x, new Vector3());
        return mix(b1, b2, k1, k2, x, out);
    }

    /** The point at x on the line from a (at ka) to b (at kb). */
    private static Vector3 mix(Vector3 a, Vector3 b, float ka, float kb, float x, Vector3 out) {
        float w = (x - ka) / (kb - ka);
        return out.set(a).scl(1f - w).mulAdd(b, w);
    }
}
