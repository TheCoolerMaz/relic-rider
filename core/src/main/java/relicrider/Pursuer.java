package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;

/**
 * A hostile board (dogfight-brief.md, phase B): the player's own FlightModel, flown by a pilot
 * that writes the same BoardInput a player does (thrust and mouse motion) and reads only a
 * percept of the player that is pursuerReaction seconds old, never the player's inputs.
 *
 * A small state machine picks where to point (engage, extend, break, avoid, return, patrol); a
 * steering controller turns that into mouse motion the way a fighter turns: roll until the target
 * lies above the deck, then pull, holding the path's turn under pursuerMaxTurn (see fly()). That limit and its
 * extra straight speed are what make it beatable: it can't run, but it can't out-turn you.
 * Plain maths, no Gdx.* calls.
 */
public final class Pursuer {
    public static final int PATROL = 0, ENGAGE = 1, EXTEND = 2, BREAK = 3, AVOID = 4, RETURN = 5;
    public static final String[] STATE_NAMES = {"patrol", "engage", "extend", "break", "avoid", "return"};

    static final float EXTEND_TIME = 2f, BREAK_TIME = 2f, TAIL_TIME = 1f, TAIL_CONE = 30f, TAIL_RANGE = 600f;
    /** s after a break before it can break again: the window to track it through its turn and shoot. */
    static final float BREAK_COOLDOWN = 4f;
    /**
     * Its drawn body (Meshes.hunter, levels-brief.md): the nose this far ahead of its centre, its
     * guns either side of the eye there (close in: rounds fly parallel to its aim, so a wider pair
     * would straddle the player's 3 m hitbox), and 4 m round for pillars.
     */
    public static final float NOSE = 9f, MUZZLE_SIDE = 0.45f, BODY = 4f;
    static final float MERGE_RANGE = 150f, LOOK_AHEAD = 1.5f, FLOOR = 40f, HARD_DECK = 100f, AVOID_TURN = 1.5f;

    public final FlightModel body;
    public final BoardInput in = new BoardInput();
    public final Gun gun = new Gun();
    public final Vector3 post = new Vector3();
    /** Its path's turn, rad/s about an axis: the player's lead on it extrapolates this. */
    public final Vector3 omega = new Vector3();
    public int state = ENGAGE;
    public boolean aware = true, sees;
    public float stateTimer, tailTimer, unseen, breakCooldown;
    public int breakSide = 1;
    private float holdAlt;   // the height a break or extend holds
    private int resume = ENGAGE;   // the state AVOID hands back to
    private float breakTime = BREAK_TIME;

    // Diagnostics, read by tests and the HUD.
    public float turnRate;     // deg/s its path turned last step
    public float leadOffDeg;   // degrees from its nose to the direction that hits the player; -1 when none
    public float range;        // m to where it believes the player is

    private float turnSmooth, pullCap = 1f;   // deg/s; rad/s
    private final Vector3 prevVel = new Vector3();
    private boolean havePrev;
    private final RandomXS128 rng;
    private final Vector3 want = new Vector3(), lead = new Vector3(), a = new Vector3(), b = new Vector3();

    public Pursuer(long seed) { this(seed, new FlightModel()); }

    /** A pilot for a board it doesn't own (the menu's demo flight flies the player's own). */
    public Pursuer(long seed, FlightModel body) {
        rng = new RandomXS128(seed);
        this.body = body;
    }

    /** Put it at p, nose along dir, at speed, hunting (aware of the player). Its post is p. */
    public void spawn(Tunables t, Vector3 p, Vector3 dir, float speed) {
        body.resetTo(t, p, dir, speed);
        takeOver(t);
    }

    /** Take the board as it is now: its post here, hunting, no memory of earlier turns. */
    public void takeOver(Tunables t) {
        post.set(body.pos);
        state = resume = ENGAGE;
        aware = true;
        sees = false;
        stateTimer = tailTimer = unseen = breakCooldown = 0;
        havePrev = false;
        turnSmooth = 0;
        pullCap = t.pursuerMaxTurn * MathUtils.degRad;
        gun.reset();
        omega.setZero();
        turnRate = 0;
        leadOffDeg = -1;
    }

    /**
     * Fly one step. Its thrust is pursuerSpeedScale x the player's. Banking and the mouse's yaw are
     * off for it: both turn the path on their own (banking's nose drop reaches 103 deg/s inverted),
     * which a pilot can't hold under pursuerMaxTurn; without them its turn is its pull, and the cap
     * holds. Speed, drag and turn drag are the player's. The Tunables are shared, so the changes
     * are made around the step and put back.
     */
    public void fly(Tunables t, float dt) { fly(t, dt, t.pursuerSpeedScale); }

    /** fly() at speedScale x the player's thrust (1 for the menu's demo flight). */
    public void fly(Tunables t, float dt, float speedScale) {
        float mt = t.maxThrust, bank = t.bankingStrength, yaw = t.mouseYawSens;
        t.maxThrust = mt * speedScale;
        t.bankingStrength = 0f;
        t.mouseYawSens = 0f;
        try { body.step(in, t, dt); } finally { t.maxThrust = mt; t.bankingStrength = bank; t.mouseYawSens = yaw; }
    }

    /**
     * One step of the pilot. pp, pv: where it believes the player is and how fast they move (read
     * pursuerReaction ago and carried forward to now). Writes `in`; returns true when it would fire
     * (engaging, nose within pursuerFireCone of its lead, in range, nothing in the way).
     */
    public boolean think(Vector3 pp, Vector3 pv, Dogfight df, SkyWorld world, Tunables t, float dt) {
        FlightModel m = body;
        this.dt = dt;
        measureTurn(dt);
        range = m.pos.dst(pp);

        // Sight: in range, in its cone until it is aware (then all round), nothing in the way.
        a.set(pp).sub(m.pos);
        float toPlayer = angle(m.fwd, a);
        sees = range < t.pursuerSight && (aware || toPlayer < t.pursuerCone * 0.5f * MathUtils.degRad)
                && df.clearLine(m.pos, pp);
        if (sees) { aware = true; unseen = 0; } else unseen += dt;

        // Lead: the direction its rounds must leave in to meet a player keeping their velocity.
        boolean haveLead = Dogfight.hitDirection(pp, m.pos, b.set(m.vel).sub(pv), t.gunMuzzleSpeed, lead);
        leadOffDeg = haveLead ? angle(m.fwd, lead) * MathUtils.radDeg : -1f;

        // On its tail: the player within TAIL_RANGE and TAIL_CONE of its six, seen.
        boolean onTail = sees && range < TAIL_RANGE && angle(b.set(m.fwd).scl(-1f), a) < TAIL_CONE * MathUtils.degRad;
        if (state != BREAK) breakCooldown = Math.max(0f, breakCooldown - dt);
        tailTimer = onTail && breakCooldown <= 0f ? tailTimer + dt : 0f;

        float maxTurn = t.pursuerMaxTurn;
        stateTimer += dt;
        if (danger(world, t)) {   // overrides everything; `want` is set; an emergency pull may exceed the fight limit
            if (state != AVOID) { resume = state; state = AVOID; stateTimer = 0; }
            maxTurn *= AVOID_TURN;
        } else {
            if (state == AVOID) { state = resume; stateTimer = 0; }
            switch (state) {
                case PATROL:
                    if (aware) { enter(ENGAGE); return thinkEngage(pp, pv, haveLead, t); }
                    orbit(t);
                    break;
                case EXTEND:
                    extendWant(t);
                    if (stateTimer >= EXTEND_TIME) enter(ENGAGE);
                    break;
                case BREAK:
                    breakWant();
                    if (stateTimer >= breakTime) { enter(ENGAGE); breakCooldown = BREAK_COOLDOWN; }
                    break;
                case RETURN:
                    want.set(post).sub(m.pos);
                    want.mulAdd(m.localUp, -want.dot(m.localUp)).nor();
                    float alt = m.altitude;
                    want.mulAdd(m.localUp, MathUtils.clamp((t.pursuerAltitude - alt) / 300f, -0.4f, 0.4f)).nor();
                    if (m.pos.dst(post) < 600f) { enter(PATROL); aware = false; }
                    break;
                default:   // ENGAGE
                    return thinkEngage(pp, pv, haveLead, t);
            }
        }
        steer(want, maxTurn, t);
        return false;
    }

    private float dt = 1f / 60f;

    /**
     * The menu's demo flight where the world has no track: thrust on, round the post at
     * pursuerAltitude, clear of the ground and pillars; no state machine, no gun.
     */
    public void cruise(SkyWorld world, Tunables t, float dt) {
        this.dt = dt;
        measureTurn(dt);
        float maxTurn = t.pursuerMaxTurn;
        state = danger(world, t) ? AVOID : PATROL;
        if (state == AVOID) maxTurn *= AVOID_TURN; else orbit(t);
        steer(want, maxTurn, t);
    }

    private boolean thinkEngage(Vector3 pp, Vector3 pv, boolean haveLead, Tunables t) {
        FlightModel m = body;
        if (unseen > t.pursuerForget || (unseen > 1f && m.pos.dst(post) > t.pursuerLeash)) {
            enter(RETURN);
            steer(want.set(post).sub(m.pos).nor(), t.pursuerMaxTurn, t);
            return false;
        }
        a.set(pp).sub(m.pos);
        if (tailTimer >= TAIL_TIME) {
            // A level break toward the side the player is on (into the attack), so it reads the
            // same every time; only its length jitters.
            enter(BREAK);
            breakSide = a.dot(m.right) >= 0f ? 1 : -1;
            breakTime = BREAK_TIME * (0.8f + 0.4f * rng.nextFloat());
            holdAlt = m.altitude;
            tailTimer = 0;
        } else if (range < MERGE_RANGE && a.dot(m.fwd) > 0f && a.dot(b.set(m.vel).sub(pv)) > 0f) {
            // About to pass through a player ahead of it (its overshoot or a head-on pass): fly out
            // level and come back. A player overshooting it from behind is not its cue to run.
            enter(EXTEND);
            holdAlt = m.altitude;
        }
        if (state != ENGAGE) {   // re-run the new state's steering on this step
            if (state == BREAK) breakWant(); else extendWant(t);
            steer(want, t.pursuerMaxTurn, t);
            return false;
        }
        if (haveLead) want.set(lead); else want.set(a).nor();
        // A target in its rear half is reached with a level turn toward its side (and toward its
        // height), not a loop: pulling toward a point near its six from whatever roll it had sent
        // it climbing vertically or flipping as the player crossed a few metres either way.
        if (want.dot(m.fwd) < 0f) {
            float side = want.dot(m.right) >= 0f ? -90f : 90f;   // right = negative
            horizontal(m.fwd).nor().rotate(m.localUp, side);
            hold(m.planet.altitude(pp));
        }
        // A hard deck: near the ground it won't point down, however low the player flies.
        float down = -want.dot(m.localUp);
        if (down > 0f && m.altitude < HARD_DECK)
            want.mulAdd(m.localUp, down * MathUtils.clamp((HARD_DECK - m.altitude) / (HARD_DECK - FLOOR), 0f, 1f)).nor();
        steer(want, t.pursuerMaxTurn, t);
        return sees && leadOffDeg >= 0f && leadOffDeg <= t.pursuerFireCone && range <= t.pursuerFireRange;
    }

    /** A level hard turn to breakSide at the height it broke at. */
    private void breakWant() {
        FlightModel m = body;
        horizontal(m.fwd).nor().rotate(m.localUp, -90f * breakSide);   // right = negative
        hold(holdAlt);
    }

    /** Straight out, level, drifting back toward its patrol height. */
    private void extendWant(Tunables t) {
        horizontal(body.vel).nor();
        hold(MathUtils.lerp(holdAlt, t.pursuerAltitude, MathUtils.clamp(stateTimer / EXTEND_TIME, 0f, 1f)));
    }

    /** Tilt the unit, level `want` toward height `alt`: up to ~17 deg, full at 150 m off. */
    private void hold(float alt) {
        want.mulAdd(body.localUp, MathUtils.clamp((alt - body.altitude) / 500f, -0.3f, 0.3f)).nor();
    }

    private void enter(int s) {
        state = s;
        stateTimer = 0;
    }

    /** Orbit the post at pursuerAltitude, 400 m out. */
    private void orbit(Tunables t) {
        FlightModel m = body;
        a.set(m.pos).sub(post);
        a.mulAdd(m.localUp, -a.dot(m.localUp));
        float r = a.len();
        if (r < 1f) a.set(m.right); else a.scl(1f / r);
        want.set(m.localUp).crs(a).nor();                        // tangent, anticlockwise seen from above
        want.mulAdd(a, MathUtils.clamp((400f - r) / 400f, -1f, 1f)); // back toward the circle
        want.nor().mulAdd(m.localUp, MathUtils.clamp((t.pursuerAltitude - m.altitude) / 300f, -0.4f, 0.4f)).nor();
    }

    /**
     * Ground or a pillar within LOOK_AHEAD seconds, or low and sinking: sets `want` to pull up,
     * or away round the pillar, and returns true.
     */
    private boolean danger(SkyWorld world, Tunables t) {
        FlightModel m = body;
        // Look further ahead the longer a pull-out takes: rolling upright first, then pulling the
        // nose up from below the horizon.
        float rollOff = Math.abs(m.rollAngle()) / (t.pursuerRollRate * MathUtils.degRad);
        float noseDown = Math.max(0f, -m.pitchAngle()) / (t.pursuerMaxTurn * AVOID_TURN * MathUtils.degRad);
        a.set(m.pos).mulAdd(m.vel, LOOK_AHEAD + rollOff + noseDown);
        boolean low = (m.altitude < FLOOR && m.climbRate < 0f) || m.planet.altitude(a) < 20f;
        a.set(m.pos).mulAdd(m.vel, LOOK_AHEAD);
        float hit = world.segmentHitsPillar(m.pos, a, 15f);
        if (hit >= 0f && world.lastHit != null) {
            SkyWorld.Pillar pl = world.lastHit;
            float top = pl.height;
            float h = b.set(m.pos).sub(pl.base).dot(pl.up);
            if (h > top - 5f) {   // at its top already: climb over
                horizontal(m.vel).nor().mulAdd(m.localUp, 1.2f).nor();
            } else {               // round it: away from its axis, across the path
                b.set(m.pos).sub(pl.base);
                b.mulAdd(pl.up, -b.dot(pl.up));
                horizontal(m.vel).nor();
                b.mulAdd(want, -b.dot(want));                        // the part across the path
                if (b.len2() < 1e-4f) b.set(m.right);
                want.mulAdd(b.nor(), 1.5f).mulAdd(m.localUp, 0.2f).nor();
            }
            return true;
        }
        if (low) {
            horizontal(m.vel).nor().mulAdd(m.localUp, 1.2f).nor();
            return true;
        }
        return false;
    }

    /** want = v with its local-up part removed (falls back to the nose's). */
    private Vector3 horizontal(Vector3 v) {
        FlightModel m = body;
        want.set(v).mulAdd(m.localUp, -v.dot(m.localUp));
        if (want.len2() < 1e-4f) want.set(m.fwd).mulAdd(m.localUp, -m.fwd.dot(m.localUp));
        if (want.len2() < 1e-6f) want.set(m.right).crs(m.localUp);
        return want;
    }

    /**
     * Turn the nose toward unit `dir` with mouse motion: roll so `dir` lies above the deck (or,
     * when it is just below the nose, below it, and push), and pull. The pull is capped so the
     * path's whole turn (pull, banking, the mouse's yaw) stays under maxTurn deg/s.
     */
    private void steer(Vector3 dir, float maxTurnDeg, Tunables t) {
        FlightModel m = body;
        float dx = dir.dot(m.right), dy = dir.dot(m.up), dz = dir.dot(m.fwd);
        float off = (float) Math.atan2(Math.sqrt(dx * dx + dy * dy), dz);
        boolean push = dy < 0f && off < 15f * MathUtils.degRad;
        float rollErr = push ? (float) Math.atan2(-dx, -dy) : (float) Math.atan2(dx, dy);   // + = roll right
        float w = MathUtils.clamp((off - 1f * MathUtils.degRad) / (5f * MathUtils.degRad), 0f, 1f);
        float rollMax = t.pursuerRollRate * MathUtils.degRad;
        float rollCmd = MathUtils.clamp(4f * rollErr, -rollMax, rollMax) * w;
        float pitchCmd = 4f * (float) Math.atan2(dy, dz);
        // The pull's cap follows the path's measured turn: it shrinks while banking and the
        // mouse's yaw already turn the path faster than maxTurn, and grows back when they don't.
        turnSmooth += (turnRate - turnSmooth) * (1f - (float) Math.exp(-8f * dt));
        pullCap += 4f * (maxTurnDeg - turnSmooth) * MathUtils.degRad * dt;
        pullCap = MathUtils.clamp(pullCap, 0f, maxTurnDeg * MathUtils.degRad);
        pitchCmd = MathUtils.clamp(pitchCmd, -pullCap, pullCap);
        float sign = t.invertPitch ? -1f : 1f;
        in.thrust = true;
        in.tail = 0;
        in.fire = false;
        in.mouseDx = rollCmd * MathUtils.radDeg * dt / t.mouseRollSens;
        in.mouseDy = sign * pitchCmd * MathUtils.radDeg * dt / t.mousePitchSens;
    }

    /** Its path's turn rate this step, and the smoothed turn axis for the player's lead. */
    private void measureTurn(float dt) {
        FlightModel m = body;
        if (havePrev && dt > 0f) {
            a.set(prevVel).crs(m.vel);
            float cross = a.len(), ang = (float) Math.atan2(cross, prevVel.dot(m.vel));
            turnRate = ang / dt * MathUtils.radDeg;
            if (cross > 1e-6f) a.scl(ang / cross / dt); else a.setZero();
            omega.lerp(a, 1f - (float) Math.exp(-10f * dt));
        }
        prevVel.set(m.vel);
        havePrev = true;
    }

    /** Angle between two vectors, radians (atan2 of |cross| and dot: accurate when small). */
    private static float angle(Vector3 u, Vector3 v) {
        float cx = u.y * v.z - u.z * v.y, cy = u.z * v.x - u.x * v.z, cz = u.x * v.y - u.y * v.x;
        return (float) Math.atan2(Math.sqrt(cx * cx + cy * cy + cz * cz), u.dot(v));
    }
}
