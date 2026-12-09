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

    static final float EXTEND_TIME = 0.8f, BREAK_TIME = 2f, TAIL_TIME = 1f, TAIL_CONE = 30f, TAIL_RANGE = 600f;
    /** s after a break before it can break again: the window to track it through its turn and shoot. */
    static final float BREAK_COOLDOWN = 4f;
    /**
     * Its drawn body (Meshes.hunter, levels-brief.md): the nose this far ahead of its centre, its
     * guns either side of the eye there (close in: rounds fly parallel to its aim, so a wider pair
     * would straddle the player's 3 m hitbox), and 4 m round for pillars.
     */
    public static final float NOSE = 9f, MUZZLE_SIDE = 0.45f, BODY = 4f;
    /**
     * The drawn hunter's shapes, shared by Meshes.hunter and the ram test (Dogfight.rams): the hull
     * a diamond HULL_AHEAD ahead of its centre, reaching NOSE ahead and TAIL behind, HULL_W
     * half-wide and HULL_H half-tall; the halo a ring HALO_R round its centre across its axis,
     * HALO_TUBE thick; the eye a diamond EYE round, EYE_AHEAD ahead and EYE_UP up.
     */
    public static final float HULL_AHEAD = 1f, TAIL = 5f, HULL_W = 5f, HULL_H = 3f, HALO_R = 6.5f, HALO_TUBE = 0.55f,
            EYE = 1.6f, EYE_AHEAD = 6.6f, EYE_UP = 0.6f;
    /**
     * It rams (designer 2026-12-08: "fly into you"; a ram downs both, Dogfight.rams): once its own
     * body can meet the player within RAM_TIME s (the player kept on their turn as it last read
     * it), it flies at that meeting point instead of its guns' lead. Head-on that is ~1.4 km out
     * at cruise; behind a player a little slower than it, only the last few tens of metres, so a
     * chase is still fought with its guns. It reads the player 0.35 s late and turns at 60 deg/s,
     * so what beats it is a late break (within ~0.9 s of the meeting) or a turn harder than its
     * own, never flying at it. A player out-turning it is not rammed at all: a steady circle is
     * predictable, and cutting across one rammed 4 of 8 players in the brief's 86 deg/s circle,
     * which is the out-turning the fight is built on.
     */
    static final float RAM_TIME = 3f, RAM_STEP = 0.05f;
    /**
     * Its nose is aimed past the meeting point by its path's error times this, so the path closes
     * on it (0: a 5 m miss head-on, as wide as the contact; 2 overshoots).
     */
    static final float RAM_GAIN = 1f;
    /**
     * Out-turning it means a turn over this x pursuerMaxTurn (72 deg/s). Its read of the player's
     * turn jitters over 0.2 s, and at exactly 1 a player charging it at its own 60 deg/s flickered
     * out of the ram (14 of 20 charges rammed, 18 at 1.2).
     */
    static final float OUTTURN = 1.2f;
    /** s: steer()'s lag (1 / its gain of 4 per second), led along the player's turn when engaging. */
    static final float STEER_LAG = 0.25f;
    /** s: steer()'s roll damping, on the rate the roll error changes (0.3-1 all measured steady). */
    static final float ROLL_DAMP = 0.5f;
    static final float MERGE_RANGE = 150f, LOOK_AHEAD = 1.5f, FLOOR = 40f, HARD_DECK = 100f, AVOID_TURN = 1.5f;

    public final FlightModel body = new FlightModel();
    public final BoardInput in = new BoardInput();
    public final Gun gun = new Gun();
    public final Vector3 post = new Vector3();
    /** Its path's turn, rad/s about an axis: the player's lead on it extrapolates this. */
    public final Vector3 omega = new Vector3();
    public int state = ENGAGE;
    public boolean aware = true, sees;
    /** Flying at where its body meets the player (RAM_TIME), not its guns' lead. */
    public boolean ramming;
    private boolean merging;   // the player ahead within MERGE_RANGE: passing it makes it extend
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
    private float prevRollErr;   // rad, for steer()'s damping
    private boolean haveRollErr;
    private final Vector3 prevVel = new Vector3();
    private boolean havePrev;
    private final RandomXS128 rng;
    private final Vector3 want = new Vector3(), lead = new Vector3(), a = new Vector3(), b = new Vector3(),
            c = new Vector3(), aimPt = new Vector3(), shotVel = new Vector3(),
            ramAxis = new Vector3(), ramVel = new Vector3(), ramPrev = new Vector3();

    public Pursuer(long seed) { rng = new RandomXS128(seed); }

    /** Put it at p, nose along dir, at speed, hunting (aware of the player). Its post is p. */
    public void spawn(Tunables t, Vector3 p, Vector3 dir, float speed) {
        body.resetTo(t, p, dir, speed);
        post.set(p);
        state = resume = ENGAGE;
        aware = true;
        ramming = merging = false;
        sees = false;
        stateTimer = tailTimer = unseen = breakCooldown = 0;
        havePrev = false;
        turnSmooth = 0;
        haveRollErr = false;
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
    public void fly(Tunables t, float dt) {
        float mt = t.maxThrust, bank = t.bankingStrength, yaw = t.mouseYawSens;
        t.maxThrust = mt * t.pursuerSpeedScale;
        t.bankingStrength = 0f;
        t.mouseYawSens = 0f;
        try { body.step(in, t, dt); } finally { t.maxThrust = mt; t.bankingStrength = bank; t.mouseYawSens = yaw; }
    }

    /**
     * One step of the pilot. pp, pv, pTurn: where it believes the player is, how fast they move and
     * the turn they were making (rad/s about an axis; read pursuerReaction ago and carried forward
     * to now along that turn). Writes `in`; returns true when it would fire (engaging, nose within
     * pursuerFireCone of its lead, in range, nothing in the way).
     */
    public boolean think(Vector3 pp, Vector3 pv, Vector3 pTurn, Dogfight df, SkyWorld world, Tunables t, float dt) {
        FlightModel m = body;
        this.dt = dt;
        measureTurn(dt);
        range = m.pos.dst(pp);
        ramming = false;

        // Sight: in range, in its cone until it is aware (then all round), nothing in the way.
        a.set(pp).sub(m.pos);
        float toPlayer = angle(m.fwd, a);
        sees = range < t.pursuerSight && (aware || toPlayer < t.pursuerCone * 0.5f * MathUtils.degRad)
                && df.clearLine(m.pos, pp);
        if (sees) { aware = true; unseen = 0; } else unseen += dt;

        // Lead: the direction its rounds must leave in to meet a player keeping their turn, so in a
        // turn its nose cuts inside it, toward where the player is going.
        // Solved for rounds as they are fired: from the nose after this step's move, with its
        // velocity after this step's turn (they inherit it), first moving next step. Solved from
        // its centre before the step, in a 30 deg/s turn it led ~0.5 deg (4 m) inside and hit nothing.
        Vector3 muzzle = c.set(m.pos).mulAdd(m.vel, dt).mulAdd(m.fwd, NOSE);
        shotVel.set(m.vel);
        float ow = omega.len();
        if (ow > 1e-5f) shotVel.rotateRad(b.set(omega).scl(1f / ow), ow * dt);
        boolean haveLead = false;
        float tof = range / t.gunMuzzleSpeed;
        for (int i = 0; i < 6; i++) {
            Dogfight.predict(pp, pv, pTurn, 0f, tof, aimPt);
            if (!(haveLead = Dogfight.hitDirection(aimPt, muzzle, shotVel, t.gunMuzzleSpeed, lead))) break;
            tof = muzzle.dst(aimPt) / Math.max(1f, b.set(shotVel).mulAdd(lead, t.gunMuzzleSpeed).len());
        }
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
                    if (aware) { enter(ENGAGE); return thinkEngage(pp, pv, pTurn, haveLead, t); }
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
                    return thinkEngage(pp, pv, pTurn, haveLead, t);
            }
        }
        steer(want, maxTurn, t);
        return false;
    }

    private float dt = 1f / 60f;

    private boolean thinkEngage(Vector3 pp, Vector3 pv, Vector3 pTurn, boolean haveLead, Tunables t) {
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
        } else if (merging && a.dot(m.fwd) < 0f) {
            // It went past a player it had ahead within MERGE_RANGE (a ram that missed): fly out
            // level and come back. A player overshooting it from behind is not its cue to run.
            enter(EXTEND);
            holdAlt = m.altitude;
        }
        merging = range < MERGE_RANGE && a.dot(m.fwd) > 0f || merging && range < 2f * MERGE_RANGE && state == ENGAGE;
        if (state != ENGAGE) {   // re-run the new state's steering on this step
            merging = false;
            if (state == BREAK) breakWant(); else extendWant(t);
            steer(want, t.pursuerMaxTurn, t);
            return false;
        }
        ramming = ram(pp, pv, pTurn, t);
        if (ramming) {
            // Its path, not its nose, must point at the meeting point: the nose rides above the
            // path (the glide's angle of attack), which on the nose alone passed ~9 m under.
            want.set(aimPt).sub(m.pos).nor();
            b.set(m.vel).nor();
            c.set(want).sub(b);   // how far its path is off the meeting point
            want.add(m.fwd).sub(b).mulAdd(c, RAM_GAIN).nor();
        } else if (haveLead) want.set(lead); else want.set(a).nor();
        // Its lead ahead: steer at it as it will be STEER_LAG s on along the player's turn. Steering
        // pulls at 4x the angle off (a 0.25 s lag), so following a turn at w on the angle alone left
        // the nose w/4 behind (7.5 deg at 30 deg/s, past its 3 deg fire cone); now the lag lands
        // the nose on the lead. (Feeding the turn rate into the pull instead left no angle for the
        // roll to follow and it rolled right round.)
        // Not when ramming: the meeting point already lies along the player's turn, and leading it
        // again let a player holding their nose on it slip past (rammed in 3 of 20 fights; 18 without).
        float w = pTurn.len();
        if (!ramming && want.dot(m.fwd) > 0f && w > 1e-4f) want.rotateRad(c.set(pTurn).scl(1f / w), w * STEER_LAG);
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

    /**
     * Where its body first meets the player within RAM_TIME s, flying straight at its own speed,
     * the player kept on their turn: left in aimPt, true when there is such a point. Marched in
     * RAM_STEP steps (the player's path as Dogfight.predict flies it) to the first step where the
     * player is within reach, then interpolated. A player it can't catch (ahead and faster, or
     * crossing too fast) or turning harder than it can (OUTTURN x pursuerMaxTurn) has none.
     */
    private boolean ram(Vector3 pp, Vector3 pv, Vector3 pTurn, Tunables t) {
        FlightModel m = body;
        float sp = Math.max(1f, m.speed), w = pTurn.len(), h = RAM_STEP;
        if (w > OUTTURN * t.pursuerMaxTurn * MathUtils.degRad) return false;
        if (w > 1e-5f) ramAxis.set(pTurn).scl(1f / w);
        aimPt.set(pp);
        ramVel.set(pv);
        float prevGap = range;   // the player's distance from it minus its reach, at time 0
        for (float tt = h; tt <= RAM_TIME + 1e-4f; tt += h) {
            ramPrev.set(aimPt);   // the player's point a step earlier
            aimPt.mulAdd(ramVel, h * 0.5f);
            if (w > 1e-5f) ramVel.rotateRad(ramAxis, w * h);
            aimPt.mulAdd(ramVel, h * 0.5f);
            float gap = m.pos.dst(aimPt) - sp * tt;
            if (gap <= 0f) {
                aimPt.lerp(ramPrev, -gap / (prevGap - gap));
                return true;
            }
            prevGap = gap;
        }
        return false;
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
        // Damped: the roll swings the nose sideways, which moves the roll's own target, an undamped
        // loop that wobbled the nose +-1.5 deg at ~1 Hz (a 10 m miss at 400 m against a 3 m player).
        float errRate = 0f;
        if (haveRollErr && dt > 0f) {
            float dErr = rollErr - prevRollErr;
            if (dErr > MathUtils.PI) dErr -= MathUtils.PI2; else if (dErr < -MathUtils.PI) dErr += MathUtils.PI2;
            errRate = MathUtils.clamp(dErr / dt, -rollMax, rollMax);
        }
        prevRollErr = rollErr;
        haveRollErr = true;
        float rollCmd = MathUtils.clamp(4f * rollErr + ROLL_DAMP * errRate, -rollMax, rollMax) * w;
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
