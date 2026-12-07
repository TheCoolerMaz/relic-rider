package skysurf;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * Dogfight mode, phase A (dogfight-brief.md): the player's gun, target balloons and flak turrets
 * on pillar tops, hull points, the wave timer and restarts. Plain maths, no Gdx.* calls; the game
 * wires it in and draws what it reports in `events`.
 *
 * Turrets aim where the player will be if they keep doing what they are doing: the velocity,
 * turn rate and change of speed read when the glow ends, extrapolated over each shell's flight.
 * Steady flight, straight or turning, is hit; a change of manoeuvre after the glow escapes.
 */
public final class Dogfight {
    public static final int BALLOON = 0, TURRET = 1;
    public static final int IDLE = 0, WARN = 1, BURST = 2, RELOAD = 3;

    public static final class Target {
        public int kind;
        public final Vector3 pos = new Vector3(), up = new Vector3();
        public final Vector3 aim = new Vector3();   // turret: unit direction its barrel points
        public float hp, radius;
        public boolean alive;
        public float hitFlash;                      // seconds left of the white hit flash
        public int state;                           // turret: IDLE, WARN, BURST, RELOAD
        public float timer, shotTimer;
        public int shellsLeft;
        // The read of the player taken when the glow ends; the whole burst is aimed from it, so a
        // change of manoeuvre after the glow dodges every shell (dogfight-brief.md).
        final Vector3 readPos = new Vector3(), readVel = new Vector3(), readOmega = new Vector3();
        float readAccel, sinceRead;
    }

    /** Something the view should show or play. Pooled: valid until the game calls clearEvents(). */
    public static final class Event {
        public int type;
        public final Vector3 pos = new Vector3(), dir = new Vector3();
    }
    public static final int EV_FIRE = 0, EV_HIT = 1, EV_DOWN = 2, EV_BURST = 3, EV_PLAYER_HIT = 4,
            EV_PLAYER_DOWN = 5, EV_STOP = 6, EV_FLAK_FIRE = 7, EV_CLEARED = 8;

    public final Array<Target> targets = new Array<>();
    public final Rounds rounds = new Rounds();
    public final Gun gun = new Gun();
    public final Array<Event> events = new Array<>(false, 32);
    private final Array<Event> eventPool = new Array<>(false, 32);

    public float hp, time, best = -1f, lastTime = -1f;
    public boolean dead, cleared;
    private float deadTimer;
    private boolean respawn;
    private int restarts;

    // What the turrets perceive of the player: velocity, turn rate (rad/s about an axis) and
    // change of speed, smoothed over a few steps.
    public final Vector3 playerOmega = new Vector3();
    public float playerAccel;
    private final Vector3 prevVel = new Vector3();
    private boolean havePrev;

    private final SkyWorld world;
    private final Planet planet;
    private RandomXS128 rng = new RandomXS128(1);
    private final Vector3 a = new Vector3(), b = new Vector3(), c = new Vector3(), d = new Vector3(), e = new Vector3();

    public Dogfight(SkyWorld world, Tunables t) {
        this.world = world;
        this.planet = world.planet;
        placeTargets(t);
        restart(t);
    }

    // ---- Layout ---------------------------------------------------------------------------------

    /** Balloons down the spawn run; turrets on pillar tops in two clusters, so their fire overlaps. */
    private void placeTargets(Tunables t) {
        for (int i = 0; i < t.dogfightBalloons; i++) {
            Target g = new Target();
            g.kind = BALLOON;
            g.radius = t.targetHitRadius;
            float az = (i % 2 == 0 ? 1 : -1) * 0.1f;
            planet.pointAtPolar(550f + i * 140f, az, 50f + (i % 3) * 20f, g.pos);
            planet.upAt(g.pos, g.up);
            world.clearAround(g.pos, g.radius + 15f);
            targets.add(g);
        }
        int n = Math.max(0, t.dogfightTurrets), first = (n + 1) / 2;
        placeCluster(first, 1300f, 0.6f, t);
        placeCluster(n - first, 1600f, -0.9f, t);
    }

    private void placeCluster(int count, float distance, float azimuth, Tunables t) {
        Vector3 centre = planet.pointAtPolar(distance, azimuth, 0f, new Vector3());
        Array<SkyWorld.Pillar> taken = new Array<>();
        for (int k = 0; k < count; k++) {
            SkyWorld.Pillar bestP = null;
            float bestD = Float.MAX_VALUE;
            for (SkyWorld.Pillar p : world.pillars) {
                if (p.height < 35f || p.height > 140f || taken.contains(p, true)) continue;
                float dd = p.base.dst2(centre);
                if (dd < bestD) { bestD = dd; bestP = p; }
            }
            if (bestP == null) return;
            taken.add(bestP);
            Target g = new Target();
            g.kind = TURRET;
            g.radius = t.targetHitRadius;
            g.up.set(bestP.up);
            g.pos.set(bestP.base).mulAdd(bestP.up, bestP.height + 2.5f);   // sits on the top
            targets.add(g);
        }
    }

    public int turretsAlive() {
        int n = 0;
        for (Target g : targets) if (g.kind == TURRET && g.alive) n++;
        return n;
    }

    public int turretCount() {
        int n = 0;
        for (Target g : targets) if (g.kind == TURRET) n++;
        return n;
    }

    // ---- Wave -----------------------------------------------------------------------------------

    /** Everything back: full hull, every target, timer at zero. */
    public void restart(Tunables t) {
        rng = new RandomXS128(1000L + restarts++);
        hp = t.playerHp;
        time = 0;
        dead = cleared = false;
        locked = null;
        rounds.clear();
        gun.reset();
        havePrev = false;
        playerOmega.setZero();
        playerAccel = 0;
        for (Target g : targets) {
            g.alive = true;
            g.hp = g.kind == TURRET ? t.turretHp : t.balloonHp;
            g.hitFlash = 0;
            g.state = IDLE;
            g.timer = rng.nextFloat() * 0.5f;   // so the turrets don't all glow on the same step
            g.shellsLeft = 0;
            g.aim.set(g.up);
        }
    }

    /** True once after a death's pause has ended and the wave restarted: put the board back at spawn. */
    public boolean takeRespawn() {
        boolean r = respawn;
        respawn = false;
        return r;
    }

    /** Shot down, or crashed: a pause, then the wave restarts. */
    public void die(Vector3 where) {
        if (dead) return;
        dead = true;
        deadTimer = 2f;
        hp = 0;
        event(EV_PLAYER_DOWN, where, Vector3.Zero);
    }

    public void clearEvents() {
        eventPool.addAll(events);
        events.clear();
    }

    private Event event(int type, Vector3 pos, Vector3 dir) {
        Event ev = eventPool.size > 0 ? eventPool.pop() : new Event();
        ev.type = type;
        ev.pos.set(pos);
        ev.dir.set(dir);
        events.add(ev);
        return ev;
    }

    // ---- Step -----------------------------------------------------------------------------------

    /** One fixed step, after the board has moved. */
    public void step(FlightModel board, boolean trigger, Tunables t, float dt) {
        perceive(board, dt);
        if (dead) {
            deadTimer -= dt;
            if (deadTimer <= 0f) { restart(t); respawn = true; return; }
        } else if (!cleared) {
            time += dt;
        }
        // Rounds already in the air move first; rounds fired now leave from where the board is
        // at the end of this step and first move next step (moving them now put flak one step
        // behind its aim, ~5 m at 320 m/s).
        moveRounds(board, t, dt);
        updateLock(board, t);
        int shots = dead ? 0 : gun.update(trigger, t, dt);
        for (int i = 0; i < shots; i++) fireRound(board, t);
        for (Target g : targets) {
            g.hitFlash = Math.max(0f, g.hitFlash - dt);
            if (g.kind == TURRET && g.alive) updateTurret(g, board, t, dt);
        }
        if (!cleared && !dead && turretCount() > 0 && turretsAlive() == 0) {
            cleared = true;
            lastTime = time;
            if (best < 0 || time < best) best = time;
            event(EV_CLEARED, board.pos, Vector3.Zero);
        }
    }

    /** The player's turn rate and change of speed, from how the velocity changed this step. */
    private void perceive(FlightModel board, float dt) {
        if (havePrev && dt > 0) {
            a.set(prevVel).crs(board.vel);
            float cross = a.len(), dot = prevVel.dot(board.vel);
            float angle = (float) Math.atan2(cross, dot);
            if (cross > 1e-6f) a.scl(angle / cross / dt); else a.setZero();
            float k = 1f - (float) Math.exp(-10f * dt);
            playerOmega.lerp(a, k);
            playerAccel += ((board.vel.len() - prevVel.len()) / dt - playerAccel) * k;
        }
        prevVel.set(board.vel);
        havePrev = true;
    }

    /**
     * Where a body at p with velocity v, turning at omega and speeding up at accel along its path,
     * will be after time t. Integrated in small steps (the turn bends the path into an arc).
     */
    public static Vector3 predict(Vector3 p, Vector3 v, Vector3 omega, float accel, float t, Vector3 out) {
        int n = 24;
        float h = t / n, w = omega.len();
        Vector3 vel = PREDICT_VEL.set(v), axis = PREDICT_AXIS.set(omega).scl(w > 1e-6f ? 1f / w : 0f);
        out.set(p);
        for (int i = 0; i < n; i++) {
            float sp = vel.len();
            out.mulAdd(vel, h * 0.5f);
            if (w > 1e-6f) vel.rotateRad(axis, w * h);
            if (sp > 1e-3f) vel.scl(Math.max(0f, sp + accel * h) / sp);
            out.mulAdd(vel, h * 0.5f);
        }
        return out;
    }

    private static final Vector3 PREDICT_VEL = new Vector3(), PREDICT_AXIS = new Vector3();   // one game thread

    private void fireRound(FlightModel board, Tunables t) {
        Vector3 muzzle = a.set(board.pos).mulAdd(board.right, 0.45f * gun.side).mulAdd(board.fwd, 1.2f);
        gun.side = -gun.side;
        Vector3 dir = b.set(board.fwd);
        assist(board, muzzle, dir, t);
        spread(dir, t.gunSpread);
        Rounds.Round r = rounds.spawn(Rounds.PLAYER, muzzle, c.set(board.vel).mulAdd(dir, t.gunMuzzleSpeed));
        r.life = Math.min(t.gunRoundLife, maxReach(t) / Math.max(1f, r.vel.len()));
        event(EV_FIRE, muzzle, dir);
    }

    /**
     * Aim help on the locked target. With the nose within gunAssistDeg of the direction that hits
     * it, the round leaves in that direction (added to the board's own velocity it flies straight
     * at the target); further off, the round is bent gunAssistDeg toward it, so the tracers lean
     * at the target but still miss.
     */
    private void assist(FlightModel board, Vector3 muzzle, Vector3 dir, Tunables t) {
        if (t.gunAssistDeg <= 0f || locked == null) return;
        if (!hitDirection(locked.pos, muzzle, board.vel, t.gunMuzzleSpeed, d)) return;
        e.set(dir).crs(d);
        float cross = e.len(), off = (float) Math.atan2(cross, dir.dot(d)), max = t.gunAssistDeg * MathUtils.degRad;
        if (off <= max) dir.set(d);
        else if (cross > 1e-6f) dir.rotateRad(e.scl(1f / cross), max).nor();
    }

    /**
     * The unit direction a round must leave the muzzle in so that, added to the board's velocity
     * `vel`, it flies straight at `target`. False if the muzzle speed can't make it.
     */
    static boolean hitDirection(Vector3 target, Vector3 muzzle, Vector3 vel, float m, Vector3 out) {
        out.set(target).sub(muzzle);
        if (out.len2() < 1e-6f) return false;
        out.nor();
        float uv = out.dot(vel), disc = uv * uv - vel.len2() + m * m;
        if (disc < 0) return false;
        float s = uv + (float) Math.sqrt(disc);   // closing speed along u: (s u - vel) has length m
        out.scl(s).sub(vel).scl(1f / m);
        return true;
    }

    // ---- Target lock ----------------------------------------------------------------------------

    /**
     * Degrees between the nose and the direction that hits the locked target (the angle the assist
     * compares with gunAssistDeg), or -1 with no lock. The HUD turns the pipper green from this.
     */
    public float lockedOffDeg(FlightModel board, Tunables t) {
        if (locked == null || !hitDirection(locked.pos, board.pos, board.vel, t.gunMuzzleSpeed, d)) return -1f;
        return (float) Math.atan2(e.set(board.fwd).crs(d).len(), board.fwd.dot(d)) * MathUtils.radDeg;
    }

    /** The target the gun is locked on, or null. */
    public Target locked;

    /**
     * Lock the live target nearest the rounds' path within lockCone and inside the gun's reach;
     * hold it until it dies, leaves lockKeep or goes out of reach. No switching while held, so the
     * lock doesn't flicker between targets.
     */
    void updateLock(FlightModel board, Tunables t) {
        Vector3 path = pipper(board, t, 1f, a).sub(board.pos);   // unit direction the rounds fly
        float reach = reach(t, board.speed);
        if (locked != null && (!locked.alive || dead || angleTo(locked, board, path) > t.lockKeep * MathUtils.degRad
                || locked.pos.dst(board.pos) > reach)) locked = null;
        if (locked != null || dead) return;
        float best = t.lockCone * MathUtils.degRad;
        for (Target g : targets) {
            if (!g.alive || g.pos.dst(board.pos) > reach) continue;
            float ang = angleTo(g, board, path);
            if (ang <= best) { best = ang; locked = g; }
        }
    }

    private float angleTo(Target g, FlightModel board, Vector3 path) {
        b.set(g.pos).sub(board.pos);
        return (float) Math.atan2(c.set(path).crs(b).len(), path.dot(b));
    }

    /** Tip a unit direction by a random angle up to `deg`, uniform over the cone's disc. */
    private void spread(Vector3 dir, float deg) {
        if (deg <= 0f) return;
        e.set(Math.abs(dir.y) < 0.9f ? 0f : 1f, Math.abs(dir.y) < 0.9f ? 1f : 0f, 0f).crs(dir).nor();
        e.rotateRad(dir, rng.nextFloat() * MathUtils.PI2);
        float ang = deg * MathUtils.degRad * (float) Math.sqrt(rng.nextFloat());
        dir.rotateRad(e, ang).nor();
    }

    /** How far a round flies before it expires, fired straight ahead at `speed`. */
    public static float reach(Tunables t, float speed) {
        return Math.min((t.gunMuzzleSpeed + speed) * t.gunRoundLife, maxReach(t));
    }

    /**
     * Rounds never fly further than 50 m short of the flak's range, at any speed, so a turret
     * can't be shot from where it can't shoot back (at the designer's 320 m/s cruise the plain
     * 0.9 s life would reach 918 m against flak's 900).
     */
    public static float maxReach(Tunables t) { return Math.max(50f, t.flakRange - 50f); }

    /**
     * The HUD pipper: where the rounds fired now will be when `range` metres from the board. A
     * round keeps the board's velocity, so a slipping board's rounds drift toward the travel.
     */
    public static Vector3 pipper(FlightModel b, Tunables t, float range, Vector3 out) {
        out.set(b.vel).mulAdd(b.fwd, t.gunMuzzleSpeed).nor();
        return out.scl(range).add(b.pos);
    }

    // ---- Turrets --------------------------------------------------------------------------------

    /** In range, and nothing (a pillar or the curve of the planet) between the turret and the board. */
    public boolean sees(Target g, Vector3 p, Tunables t) {
        if (g.pos.dst2(p) > t.flakRange * t.flakRange) return false;
        return clearLine(c.set(g.pos).mulAdd(g.up, 1.5f), p);
    }

    /** True if the straight line a-b misses every pillar and stays above the ground. */
    public boolean clearLine(Vector3 from, Vector3 to) {
        if (planet.isGlobe()) {
            d.set(to).sub(from);
            float len2 = d.len2();
            float f = len2 > 1e-9f ? MathUtils.clamp(e.set(planet.centre).sub(from).dot(d) / len2, 0f, 1f) : 0f;
            if (e.set(from).mulAdd(d, f).dst(planet.centre) < planet.radius) return false;
        }
        return world.segmentHitsPillar(from, to, 0f) < 0f;
    }

    private void updateTurret(Target g, FlightModel board, Tunables t, float dt) {
        boolean sees = !dead && sees(g, board.pos, t);
        if (sees && g.state != BURST) {   // track the board; during a burst the barrel holds its read
            leadPoint(board.pos, board.vel, playerOmega, playerAccel, 0f, g, t, d);
            g.aim.set(d).sub(g.pos).nor();
        }
        switch (g.state) {
            case IDLE:
                g.timer -= dt;
                if (sees && g.timer <= 0f) { g.state = WARN; g.timer = t.flakWarn; }
                break;
            case WARN:
                g.timer -= dt;
                if (!sees) { g.state = IDLE; g.timer = 0f; }
                else if (g.timer <= 0f) {
                    g.state = BURST;
                    g.shellsLeft = Math.max(1, t.flakShells);
                    g.shotTimer = 0f;
                    g.readPos.set(board.pos);
                    g.readVel.set(board.vel);
                    g.readOmega.set(playerOmega);
                    g.readAccel = playerAccel;
                    g.sinceRead = 0f;
                }
                break;
            case BURST:
                g.sinceRead += dt;
                g.shotTimer -= dt;
                while (g.shotTimer <= 0f && g.shellsLeft > 0) {
                    if (sees) fireShell(g, t);
                    g.shellsLeft--;
                    g.shotTimer += t.flakBurst / Math.max(1, t.flakShells);
                }
                if (g.shellsLeft == 0) { g.state = RELOAD; g.timer = t.flakReload; }
                break;
            default:   // RELOAD
                g.timer -= dt;
                if (g.timer <= 0f) { g.state = IDLE; g.timer = 0f; }
                break;
        }
    }

    /**
     * Where a shell fired now meets a board that was at p with velocity v, turn omega and change
     * of speed accel `since` seconds ago, if it has kept that manoeuvre. Returns the flight time.
     */
    public float leadPoint(Vector3 p, Vector3 v, Vector3 omega, float accel, float since, Target g, Tunables t, Vector3 out) {
        float maxT = t.flakRange / Math.max(1f, t.flakShellSpeed) * 1.3f;
        float tof = Math.min(maxT, g.pos.dst(predict(p, v, omega, accel, since, out)) / Math.max(1f, t.flakShellSpeed));
        // Fixed-point iteration: converges as (board speed / shell speed)^n, slowly when the
        // board is nearly as fast as the shells, so allow plenty and stop once it settles.
        for (int i = 0; i < 40; i++) {
            predict(p, v, omega, accel, since + tof, out);
            float next = Math.min(maxT, g.pos.dst(out) / Math.max(1f, t.flakShellSpeed));
            boolean settled = Math.abs(next - tof) < 1e-3f;
            tof = next;
            if (settled) break;
        }
        predict(p, v, omega, accel, since + tof, out);
        return tof;
    }

    private final Vector3 shellAim = new Vector3();

    private void fireShell(Target g, Tunables t) {
        float tof = leadPoint(g.readPos, g.readVel, g.readOmega, g.readAccel, g.sinceRead, g, t, shellAim);
        g.aim.set(shellAim).sub(g.pos).nor();
        if (shellAim.dst2(g.pos) > t.flakRange * t.flakRange) return;   // no intercept in range: hold fire
        Vector3 muzzle = a.set(g.pos).mulAdd(g.up, 1.5f);
        Vector3 dir = b.set(shellAim).sub(muzzle).nor();
        spread(dir, t.flakSpread);
        Rounds.Round r = rounds.spawn(Rounds.FLAK, muzzle, c.set(dir).scl(t.flakShellSpeed));
        r.fuse = tof;
        r.origin.set(g.pos);
        event(EV_FLAK_FIRE, muzzle, dir);
    }

    // ---- Projectiles ----------------------------------------------------------------------------

    private void moveRounds(FlightModel board, Tunables t, float dt) {
        for (int i = rounds.live.size - 1; i >= 0; i--) {
            Rounds.Round r = rounds.live.get(i);
            r.prev.set(r.pos);
            float stepT = dt;
            if (r.kind == Rounds.FLAK && r.fuse < dt) stepT = Math.max(0f, r.fuse);   // burst exactly at the fuse
            r.pos.mulAdd(r.vel, stepT);
            boolean gone;
            if (r.kind == Rounds.PLAYER) gone = movePlayerRound(r, dt);
            else gone = moveShell(r, board, t, dt, dt - stepT);
            if (gone) rounds.release(i);
        }
    }

    /** Returns true when the round is spent (hit, stopped or expired). */
    private boolean movePlayerRound(Rounds.Round r, float dt) {
        r.life -= dt;
        // The first thing along this step's path wins: a target, a pillar or the ground.
        Target hitT = null;
        float hitF = 2f;
        d.set(r.pos).sub(r.prev);
        float len2 = d.len2();
        for (Target g : targets) {
            if (!g.alive) continue;
            float f = len2 > 1e-9f ? MathUtils.clamp(e.set(g.pos).sub(r.prev).dot(d) / len2, 0f, 1f) : 0f;
            if (e.set(r.prev).mulAdd(d, f).dst2(g.pos) <= g.radius * g.radius && f < hitF) { hitF = f; hitT = g; }
        }
        float pf = world.segmentHitsPillar(r.prev, r.pos, 0f);
        if (pf >= 0f && pf < hitF) {
            event(EV_STOP, e.set(r.prev).mulAdd(d, pf), Vector3.Zero);
            return true;
        }
        if (hitT != null) {
            hitT.hp -= 1f;
            hitT.hitFlash = 0.08f;
            event(EV_HIT, e.set(r.prev).mulAdd(d, hitF), d);
            if (hitT.hp <= 0f) {
                hitT.alive = false;
                event(EV_DOWN, hitT.pos, hitT.up);
            }
            return true;
        }
        if (planet.altitude(r.pos) < 0f) {
            event(EV_STOP, r.pos, Vector3.Zero);
            return true;
        }
        return r.life <= 0f;
    }

    /** `early`: how long before the end of this step the fuse ran out. */
    private boolean moveShell(Rounds.Round r, FlightModel board, Tunables t, float dt, float early) {
        r.fuse -= dt;
        float pf = world.segmentHitsPillar(r.prev, r.pos, 0f);
        if (pf >= 0f) { burst(r, e.set(r.prev).lerp(r.pos, pf), board, t, dt * (1f - pf)); return true; }
        if (planet.altitude(r.pos) < 0f) { burst(r, r.pos, board, t, early); return true; }
        if (r.fuse <= 0f) { burst(r, r.pos, board, t, early); return true; }
        return false;
    }

    private final Vector3 boardThen = new Vector3();

    /** A shell bursts `early` seconds before the end of the step: the board is checked where it was then. */
    private void burst(Rounds.Round r, Vector3 at, FlightModel board, Tunables t, float early) {
        event(EV_BURST, at, Vector3.Zero);
        boardThen.set(board.pos).mulAdd(board.vel, -early);
        if (dead || at.dst2(boardThen) > t.flakBlastRadius * t.flakBlastRadius) return;
        hp -= t.flakDamage;
        event(EV_PLAYER_HIT, board.pos, d.set(r.origin).sub(board.pos).nor());
        if (hp <= 0f) die(board.pos);
    }
}
