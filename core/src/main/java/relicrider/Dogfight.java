package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * Dogfight mode, phase A (dogfight-brief.md): the player's gun, target balloons and flak turrets
 * on pillar tops, the player's health, the wave timer and restarts. Plain maths, no Gdx.* calls; the game
 * wires it in and draws what it reports in `events`.
 *
 * Turrets aim where the player will be if they keep doing what they are doing: the velocity,
 * turn rate and change of speed read when the glow ends, extrapolated over each shell's flight.
 * Steady flight, straight or turning, is hit; a change of manoeuvre after the glow escapes.
 *
 * Phase B (pursuit on): no balloons or turrets; waves of 1, 2, ... pursuitWaves pursuers, each a
 * Pursuer (the player's flight model and gun, flown by a pilot), spawned pursuerSpawnDistance
 * ahead of the player. Dying restarts the current wave.
 *
 * Levels (levels-brief.md, built with a Level): turret clusters where the level puts them, turrets
 * alongside pursuers, waves held until the level releases them (the heist), healing, and a cease
 * fire once the level is won.
 *
 * Open (the endless run, `Endless`): nothing placed and no waves; the run adds turrets beside its
 * gates and hunters ahead of the player as it goes, and takes them away once they are behind.
 * Pursuers hold their post on the player, dying revives in place (the run puts the board back),
 * and nothing is ever cleared.
 */
public final class Dogfight {
    public static final int BALLOON = 0, TURRET = 1, PURSUER = 2, CORE = 3;
    /** A balloon's hit sphere over its drawn size (targetHitRadius): the designer's long gem hangs 1.29
     *  of it below the centre (2026-12-08, they chose a bigger hit area over shrinking the balloon), so a
     *  balloon is hit within targetHitRadius x this; PropsTest holds the model inside it. */
    public static final float BALLOON_REACH = 1.31f;
    public static final int IDLE = 0, WARN = 1, BURST = 2, RELOAD = 3;

    public static final class Target {
        public int kind;
        public final Vector3 pos = new Vector3(), up = new Vector3();
        public final Vector3 prevPos = new Vector3();   // where it was a step ago (rounds are checked against its motion)
        public Pursuer body;                              // a pursuer's flight model and pilot; null for fixed targets
        public final Vector3 aim = new Vector3();   // turret: unit direction its barrel points
        public float hp, radius;
        public boolean alive;
        public float hitFlash;                      // seconds left of the white hit flash
        public int state;                           // turret: IDLE, WARN, BURST, RELOAD
        public float timer, shotTimer;
        public int shellsLeft;
        /** Free for whoever placed it: the endless run keeps the gate a turret guards here. */
        public int tag;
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
            EV_PLAYER_DOWN = 5, EV_STOP = 6, EV_FLAK_FIRE = 7, EV_CLEARED = 8, EV_ENEMY_FIRE = 9, EV_WAVE = 10, EV_SHIELD = 11;

    public final Array<Target> targets = new Array<>();
    public final Rounds rounds = new Rounds();
    public final Gun gun = new Gun();
    public final Array<Event> events = new Array<>(false, 32);
    private final Array<Event> eventPool = new Array<>(false, 32);

    public float hp, time, best = -1f, lastTime = -1f;
    public boolean dead, cleared;
    /** The level is won: turrets and pursuers hold their fire. Cleared by restart. */
    public boolean ceaseFire;
    /** The level this dogfight was laid out for, or null (the menu's modes). */
    public final Level level;
    /** Pursuit waves wait for releaseWaves() (the heist: they launch when the core is taken). */
    public boolean wavesHeld;
    /** The level's relic (shot down to win, levels-brief.md), or null. Not counted as a turret or balloon. */
    public Target core;
    /** While true the core's shield (radius LevelRun.SHIELD_RADIUS) stops rounds; the level sets it each step. */
    public boolean coreShield;
    private float deadTimer;
    private boolean respawn;
    private int restarts;

    // Pursuit waves.
    public int wave;                // 1-based; 0 when not in pursuit
    public float waveTimer;         // s until the pending wave spawns
    public boolean spawnPending;
    public int pursuerCrashes, pursuerKills;   // this wave set: shot down by the player vs flown into something
    public int turretKills;                    // turrets the player has shot down since the last restart
    /** No placed targets, no waves, never cleared: the endless run feeds it (see the class comment). */
    public final boolean open;

    // The player as the pursuers perceive them: position and velocity each step, so a pilot can
    // read them pursuerReaction late.
    private static final int HIST = 128;
    private final Vector3[] histPos = new Vector3[HIST], histVel = new Vector3[HIST];
    private int histHead = -1, histCount;
    private float lastDt = 1f / 60f;
    private final Vector3 boardPrev = new Vector3();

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

    public Dogfight(SkyWorld world, Tunables t) { this(world, t, null); }

    public Dogfight(SkyWorld world, Tunables t, Level level) { this(world, t, level, false); }

    /** An open dogfight (the endless run's): starts empty, see the class comment. */
    public static Dogfight open(SkyWorld world, Tunables t) { return new Dogfight(world, t, null, true); }

    private Dogfight(SkyWorld world, Tunables t, Level level, boolean open) {
        this.world = world;
        this.planet = world.planet;
        this.level = level;
        this.open = open;
        for (int i = 0; i < HIST; i++) { histPos[i] = new Vector3(); histVel[i] = new Vector3(); }
        placeTargets(t);
        restart(t);
    }

    // ---- Layout ---------------------------------------------------------------------------------

    /** Balloons down the spawn run; turrets on pillar tops in two clusters, so their fire overlaps. */
    private void placeTargets(Tunables t) {
        if (open || (t.pursuit && level == null)) return;   // phase B answers its own question first: pursuers only
        for (int i = 0; i < t.dogfightBalloons; i++) {
            Target g = new Target();
            g.kind = BALLOON;
            g.radius = t.targetHitRadius * BALLOON_REACH;   // drawn at targetHitRadius, its gem hanging below
            float az = (i % 2 == 0 ? 1 : -1) * 0.1f;
            planet.pointAtPolar(550f + i * 140f, az, 50f + (i % 3) * 20f, g.pos);
            planet.upAt(g.pos, g.up);
            world.clearAround(g.pos, g.radius + 15f);
            targets.add(g);
        }
        if (level != null) {
            for (float[] c : level.clusters) placeCluster((int) c[0], c[1], c[2] * MathUtils.degRad, t);
            if (level.core != null) {
                core = new Target();
                core.kind = CORE;
                core.radius = t.coreHitRadius;
                planet.pointAtPolar(level.core[0], level.core[1] * MathUtils.degRad, level.core[2], core.pos);
                planet.upAt(core.pos, core.up);
                targets.add(core);
            }
            return;
        }
        int n = Math.max(0, t.dogfightTurrets), first = (n + 1) / 2;
        placeCluster(first, 1300f, 0.6f, t);
        placeCluster(n - first, 1600f, -0.9f, t);
    }

    public int balloonsAlive() {
        int n = 0;
        for (int ti = 0; ti < targets.size; ti++) { Target g = targets.get(ti); if (g.kind == BALLOON && g.alive) n++; }
        return n;
    }

    public int balloonCount() {
        int n = 0;
        for (int ti = 0; ti < targets.size; ti++) { Target g = targets.get(ti); if (g.kind == BALLOON) n++; }
        return n;
    }

    /** Heal the board by `amount`, up to full; false if it was already full (or the board is down). */
    public boolean heal(float amount, Tunables t) {
        if (dead || hp >= t.playerHp) return false;
        hp = Math.min(t.playerHp, hp + amount);
        return true;
    }

    /** Captures only (-PlevelStage=home): every wave down at once, nothing more to spawn. */
    void clearNow() {
        wavesHeld = spawnPending = false;
        for (int ti = 0; ti < targets.size; ti++) { Target g = targets.get(ti); if (g.kind == PURSUER) g.alive = false; }
        cleared = true;
    }

    /** The held waves may launch: the first spawns next step. */
    public void releaseWaves() { wavesHeld = false; }

    /** True if dying restarts everything (a dogfight, the heist) rather than just the current wave. */
    private boolean restartsWhole(Tunables t) { return !t.pursuit || (level != null && level.relic == Level.Relic.HEIST); }

    private void placeCluster(int count, float distance, float azimuth, Tunables t) {
        Vector3 centre = planet.pointAtPolar(distance, azimuth, 0f, new Vector3());
        Array<SkyWorld.Pillar> taken = new Array<>();
        for (int k = 0; k < count; k++) {
            SkyWorld.Pillar bestP = null;
            float bestD = Float.MAX_VALUE;
            for (int pj = 0; pj < world.pillars.size; pj++) {
                SkyWorld.Pillar p = world.pillars.get(pj);
                if (!p.perch || p.height < 35f || p.height > 140f || taken.contains(p, true)) continue;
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
        for (int ti = 0; ti < targets.size; ti++) { Target g = targets.get(ti); if (g.kind == TURRET && g.alive) n++; }
        return n;
    }

    public int turretCount() {
        int n = 0;
        for (int ti = 0; ti < targets.size; ti++) { Target g = targets.get(ti); if (g.kind == TURRET) n++; }
        return n;
    }

    /** Open dogfights: a turret on pillar `p`'s top, armed, `tag` kept on it. */
    public Target addTurret(SkyWorld.Pillar p, int tag, Tunables t) {
        Target g = new Target();
        g.kind = TURRET;
        g.radius = t.targetHitRadius;
        g.up.set(p.up);
        g.pos.set(p.base).mulAdd(p.up, p.height + 2.5f);   // sits on the top, as placeCluster's
        g.prevPos.set(g.pos);
        g.aim.set(g.up);
        g.hp = t.turretHp;
        g.alive = true;
        g.timer = rng.nextFloat() * 0.5f;
        g.tag = tag;
        targets.add(g);
        return g;
    }

    /** Open dogfights: a hunter at `pos`, nose along `dir`, hunting the player from the start. */
    public Target addPursuer(Vector3 pos, Vector3 dir, long seed, Tunables t) {
        Pursuer p = new Pursuer(seed);
        p.spawn(t, pos, dir, 300f);
        Target g = new Target();
        g.kind = PURSUER;
        g.body = p;
        g.radius = t.pursuerHitRadius;
        g.hp = t.pursuerHp;
        g.alive = true;
        g.pos.set(p.body.pos);
        g.prevPos.set(g.pos);
        g.up.set(p.body.up);
        targets.add(g);
        return g;
    }

    /** Take target i away (the run has left it behind); the lock lets go of it. */
    public void removeTarget(int i) {
        if (locked == targets.get(i)) locked = null;
        targets.removeIndex(i);
    }

    // ---- Wave -----------------------------------------------------------------------------------

    /** Everything back: full health, every target, timer at zero. */
    public void restart(Tunables t) {
        rng = new RandomXS128(1000L + restarts++);
        hp = t.playerHp;
        time = 0;
        dead = cleared = ceaseFire = false;
        wavesHeld = level != null && level.relic == Level.Relic.HEIST;
        coreShield = level != null && (level.relic == Level.Relic.RELAYS || level.relic == Level.Relic.GUARDED);
        locked = null;
        rounds.clear();
        gun.reset();
        havePrev = false;
        playerOmega.setZero();
        playerAccel = 0;
        histCount = 0;
        pursuerCrashes = pursuerKills = turretKills = 0;
        if (open) { targets.clear(); wave = 0; spawnPending = false; }
        else if (t.pursuit) { wave = 1; startWave(); }
        for (int ti = 0; ti < targets.size; ti++) {
            Target g = targets.get(ti);
            g.alive = true;
            g.hp = g.kind == TURRET ? t.turretHp : g.kind == CORE ? t.coreHp : t.balloonHp;
            g.hitFlash = 0;
            g.state = IDLE;
            g.timer = rng.nextFloat() * 0.5f;   // so the turrets don't all glow on the same step
            g.shellsLeft = 0;
            g.aim.set(g.up);
        }
    }

    /** Drop the last wave's pursuers; the next step spawns this wave's round the player. */
    private void startWave() {
        for (int i = targets.size - 1; i >= 0; i--) if (targets.get(i).kind == PURSUER) targets.removeIndex(i);
        if (locked != null && locked.kind == PURSUER) locked = null;
        spawnPending = true;
        waveTimer = 0f;
    }

    /** Down after the win (a crash, a ram): full health again, the won level left as it is. */
    private void revive(Tunables t) {
        hp = t.playerHp;
        dead = false;
        locked = null;
        rounds.clear();
        gun.reset();
        havePrev = false;
        histCount = 0;
    }

    /** Shot down in pursuit: the same wave again, from full health, with fresh pursuers. The clock runs on. */
    private void restartWave(Tunables t) {
        hp = t.playerHp;
        dead = false;
        locked = null;
        rounds.clear();
        gun.reset();
        havePrev = false;
        histCount = 0;
        startWave();
    }

    public int pursuersAlive() {
        int n = 0;
        for (int ti = 0; ti < targets.size; ti++) { Target g = targets.get(ti); if (g.kind == PURSUER && g.alive) n++; }
        return n;
    }

    /**
     * This wave's pursuers, pursuerSpawnDistance ahead of the player and spread ±25 deg either
     * side of their heading per pursuer, at pursuerAltitude, nose on the player.
     */
    private void spawnWave(FlightModel board, Tunables t) {
        Vector3 up = planet.upAt(board.pos, new Vector3());
        Vector3 head = new Vector3(board.vel).mulAdd(up, -board.vel.dot(up));
        if (head.len2() < 1e-4f) head.set(board.fwd).mulAdd(up, -board.fwd.dot(up));
        head.nor();
        for (int i = 0; i < wave; i++) {
            Pursuer p = new Pursuer(5000L + restarts * 100L + wave * 10L + i);
            float az = (i - (wave - 1) / 2f) * 25f + (rng.nextFloat() - 0.5f) * 10f;
            Vector3 dir = new Vector3(head).rotate(up, az);
            Vector3 pos = new Vector3(board.pos).mulAdd(dir, t.pursuerSpawnDistance);
            Vector3 pu = planet.upAt(pos, new Vector3());
            float alt = t.pursuerAltitude;
            for (int k = 0; k < 10; k++) {   // not inside a pillar: go higher
                if (planet.isGlobe()) planet.pointAbove(pu, alt, pos); else pos.y = alt;
                if (!world.hitsPillar(pos, 25f)) break;
                alt += 40f;
            }
            p.spawn(t, pos, new Vector3(board.pos).sub(pos).nor(), 300f);
            p.post.set(board.pos);
            Target g = new Target();
            g.kind = PURSUER;
            g.body = p;
            g.radius = t.pursuerHitRadius;
            g.hp = t.pursuerHp;
            g.alive = true;
            g.pos.set(p.body.pos);
            g.prevPos.set(g.pos);
            g.up.set(p.body.up);
            targets.add(g);
        }
    }

    /** True once after a death's pause has ended and the wave restarted: put the board back at spawn. */
    public boolean takeRespawn() {
        boolean r = respawn;
        respawn = false;
        return r;
    }

    /** Why the player went down last: DOWN_SHOT, DOWN_CRASH (ground or pillar) or DOWN_RAM (a pursuer). */
    public static final int DOWN_SHOT = 0, DOWN_CRASH = 1, DOWN_RAM = 2;
    public int downCause;

    /** Shot down: a pause, then the wave restarts. */
    public void die(Vector3 where) { die(where, DOWN_SHOT); }

    /** Shot down, crashed or rammed: a pause, then the wave restarts. */
    public void die(Vector3 where, int cause) {
        if (dead) return;
        dead = true;
        downCause = cause;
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
            if (deadTimer <= 0f) {
                if (ceaseFire || open) revive(t);   // the level is won, or the endless run: nothing rebuilt or rearmed
                else if (restartsWhole(t)) restart(t); else restartWave(t);
                respawn = true;
                return;
            }
        } else if (!cleared) {
            time += dt;
        }
        for (int ti = 0; ti < targets.size; ti++) { Target g = targets.get(ti); g.prevPos.set(g.pos); }
        if (t.pursuit && !open && spawnPending && !dead && !wavesHeld) {
            waveTimer -= dt;
            if (waveTimer <= 0f) { spawnWave(board, t); spawnPending = false; }
        }
        if (t.pursuit || open) updatePursuers(board, t, dt);
        // Rounds already in the air move first; rounds fired now leave from where the board is
        // at the end of this step and first move next step (moving them now put flak one step
        // behind its aim, ~5 m at 320 m/s).
        moveRounds(board, t, dt);
        updateLock(board, t);
        int shots = dead ? 0 : gun.update(trigger, t, dt);   // the player may still shoot after a cease fire
        for (int i = 0; i < shots; i++) fireRound(board, t);
        for (int ti = 0; ti < targets.size; ti++) {
            Target g = targets.get(ti);
            g.hitFlash = Math.max(0f, g.hitFlash - dt);
            if (g.kind == TURRET && g.alive) updateTurret(g, board, t, dt);
        }
        if (t.pursuit && !open && !cleared && !dead && !spawnPending && !wavesHeld && pursuersAlive() == 0) {
            if (wave >= Math.max(1, t.pursuitWaves)) {
                cleared = true;
                lastTime = time;
                if (best < 0 || time < best) best = time;
                event(EV_CLEARED, board.pos, Vector3.Zero);
            } else {
                wave++;
                startWave();
                waveTimer = 3f;
                event(EV_WAVE, board.pos, Vector3.Zero);
            }
        }
        // Turrets (or, with none, balloons) all down clears a dogfight; pursuit clears on its waves.
        boolean fixedDown = turretCount() > 0 ? turretsAlive() == 0 : balloonCount() > 0 && balloonsAlive() == 0;
        if (!t.pursuit && !open && !cleared && !dead && fixedDown) {
            cleared = true;
            lastTime = time;
            if (best < 0 || time < best) best = time;
            event(EV_CLEARED, board.pos, Vector3.Zero);
        }
    }

    /** The player's turn rate and change of speed, from how the velocity changed this step. */
    private void perceive(FlightModel board, float dt) {
        if (histCount > 0) boardPrev.set(histPos[histHead]); else boardPrev.set(board.pos);
        histHead = (histHead + 1) % HIST;
        histPos[histHead].set(board.pos);
        histVel[histHead].set(board.vel);
        histCount = Math.min(HIST, histCount + 1);
        lastDt = dt;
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
        if (!aimDirection(locked, muzzle, board.vel, t, d)) return;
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

    private final Vector3 aimAt = new Vector3(), aimVel = new Vector3();

    /**
     * hitDirection for any target: a fixed one directly; a pursuer where it will be when the round
     * gets there, if it keeps its velocity and turn (the same lead the turrets take on the player).
     * The point aimed at is left in `lead`.
     */
    boolean aimDirection(Target g, Vector3 muzzle, Vector3 vel, Tunables t, Vector3 out) {
        float m = t.gunMuzzleSpeed;
        if (g.body == null) { lead.set(g.pos); return hitDirection(g.pos, muzzle, vel, m, out); }
        float tof = muzzle.dst(g.pos) / m;
        for (int i = 0; i < 8; i++) {
            predict(g.pos, g.body.body.vel, g.body.omega, 0f, tof, aimAt);
            if (!hitDirection(aimAt, muzzle, vel, m, out)) return false;
            tof = muzzle.dst(aimAt) / Math.max(1f, aimVel.set(vel).mulAdd(out, m).len());
        }
        lead.set(aimAt);
        return true;
    }

    /** Where the rounds meet the locked target (a moving target's lead), valid while haveLead. */
    public final Vector3 lead = new Vector3();
    public boolean haveLead;

    // ---- Target lock ----------------------------------------------------------------------------

    /**
     * Degrees between the nose and the direction that hits the locked target (the angle the assist
     * compares with gunAssistDeg), or -1 with no lock. The HUD turns the pipper green from this.
     */
    public float lockedOffDeg(FlightModel board, Tunables t) {
        if (locked == null || !aimDirection(locked, board.pos, board.vel, t, d)) return -1f;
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
        if (locked != null && (!locked.alive || dead || (locked == core && coreShield) || angleTo(locked, board, path) > t.lockKeep * MathUtils.degRad
                || locked.pos.dst(board.pos) > reach)) locked = null;
        if (locked == null && !dead) {
            float best = t.lockCone * MathUtils.degRad;
            for (int ti = 0; ti < targets.size; ti++) {
                Target g = targets.get(ti);
                if (!g.alive || g.pos.dst(board.pos) > reach || (g == core && coreShield)) continue;   // nothing to win on a shield
                float ang = angleTo(g, board, path);
                if (ang <= best) { best = ang; locked = g; }
            }
        }
        haveLead = locked != null && aimDirection(locked, board.pos, board.vel, t, d);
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

    // ---- Pursuers ------------------------------------------------------------------------------

    private final Vector3 seenPos = new Vector3(), seenVel = new Vector3(), seenTurn = new Vector3(),
            ramPos = new Vector3(), ramVel = new Vector3(), ramTurn = new Vector3(),
            before = new Vector3(), ramFrom = new Vector3();

    /** Steps over which the pursuers read the player's turn (0.2 s at 60 Hz): long enough to steady it. */
    static final int TURN_WINDOW = 12;

    /**
     * Where the pursuers believe the player is: position and velocity `delay` seconds ago,
     * carried forward to now in a straight line.
     */
    public void percept(float delay, Vector3 pos, Vector3 vel) {
        int k = Math.min(histCount - 1, Math.max(0, Math.round(delay / lastDt)));
        int i = ((histHead - k) % HIST + HIST) % HIST;
        vel.set(histVel[i]);
        pos.set(histPos[i]).mulAdd(vel, k * lastDt);
    }

    /**
     * The same, with the turn the player was making then (rad/s about an axis, read over the
     * TURN_WINDOW steps before it) left in `turn`, and position and velocity carried forward to
     * now along that turn rather than straight.
     */
    public void percept(float delay, Vector3 pos, Vector3 vel, Vector3 turn) {
        int k = Math.min(histCount - 1, Math.max(0, Math.round(delay / lastDt)));
        int i = ((histHead - k) % HIST + HIST) % HIST;
        int n = Math.min(TURN_WINDOW, histCount - 1 - k);
        turn.setZero();
        if (n > 0) {
            Vector3 v0 = histVel[((histHead - k - n) % HIST + HIST) % HIST], v1 = histVel[i];
            turn.set(v0).crs(v1);
            float cross = turn.len(), ang = (float) Math.atan2(cross, v0.dot(v1));
            if (cross > 1e-6f) turn.scl(ang / cross / (n * lastDt)); else turn.setZero();
        }
        float since = k * lastDt, w = turn.len();
        predict(histPos[i], histVel[i], turn, 0f, since, pos);
        vel.set(histVel[i]);
        if (w > 1e-6f) vel.rotateRad(e.set(turn).scl(1f / w), w * since);
    }

    private void updatePursuers(FlightModel board, Tunables t, float dt) {
        percept(t.pursuerReaction, seenPos, seenVel, seenTurn);
        percept(t.pursuerRamReaction, ramPos, ramVel, ramTurn);
        // Where the board swept from this step; a jump of over 50 m is a teleport (a respawn or a
        // test placing it), not flight, and sweeps nothing.
        ramFrom.set(boardPrev.dst2(board.pos) > 50f * 50f ? board.pos : boardPrev);
        for (int ti = 0; ti < targets.size; ti++) {
            Target g = targets.get(ti);
            if (g.kind != PURSUER || !g.alive) continue;
            Pursuer p = g.body;
            if (open) p.post.set(board.pos);   // the run moves on: a hunter that loses the player comes looking where they are
            boolean wasAware = p.aware;
            // Committed to a ram (last step), it reads the player pursuerRamReaction late, not
            // pursuerReaction: at 0.35 s a player merely keeping their nose on it turned 30-40 deg/s
            // in the last 0.3 s, unseen, and it passed 5-9 m off (1 ram in 12 at 100 m/s).
            boolean wantFire = (p.ramming ? p.think(ramPos, ramVel, ramTurn, this, world, t, dt)
                    : p.think(seenPos, seenVel, seenTurn, this, world, t, dt)) && !dead && !ceaseFire;
            before.set(p.body.pos);
            p.fly(t, dt);
            g.pos.set(p.body.pos);
            g.up.set(p.body.up);
            if (p.body.crashed || world.hitsPillarAlong(before, p.body.pos, Pursuer.BODY)) {   // flew into something (its drawn body)
                g.alive = false;
                pursuerCrashes++;
                event(EV_DOWN, g.pos, g.up);
                continue;
            }
            if (!dead && rams(ramFrom, board.pos, before, p.body.pos, p.body.fwd, p.body.up)) {   // flew into the player: both go down
                g.alive = false;
                pursuerCrashes++;
                event(EV_DOWN, g.pos, g.up);
                die(board.pos, DOWN_RAM);
                continue;
            }
            if (level == null && !open) {   // scenery rings boost pursuers by the player's rule; a level and the endless run neither draw them nor boost with them
                int ring = world.ringAlong(before, p.body.pos);
                if (ring >= 0) p.body.boostThrough(ring, t);
            }
            if (p.aware && !wasAware) alert(g, t);
            int shots = p.gun.update(wantFire, t.pursuerGunRate, t, dt);
            for (int i = 0; i < shots; i++) firePursuerRound(p, t);
        }
    }

    /**
     * The player's board touches a pursuer: its drawn hunter exactly (Meshes.hunter: the diamond
     * hull, the halo ring round its waist, the eye on its nose; sizes in Pursuer), the board and
     * rider a ball RAM_BOARD round. Swept over the step in the pursuer's frame (closing head-on at
     * ~600 m/s is 10 m a step) in samples RAM_SAMPLE apart, with its axes as they are at the end of
     * the step. Was a 4 m capsule: 1 m short of the hull's sides and without the 6.5 m halo, so a
     * board through the halo or grazing the hull flew on.
     */
    static boolean rams(Vector3 board0, Vector3 board1, Vector3 hunter0, Vector3 hunter1, Vector3 fwd, Vector3 up) {
        float r0x = board0.x - hunter0.x, r0y = board0.y - hunter0.y, r0z = board0.z - hunter0.z;
        float dx = board1.x - hunter1.x - r0x, dy = board1.y - hunter1.y - r0y, dz = board1.z - hunter1.z - r0z;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        int n = Math.max(1, MathUtils.ceil(len / RAM_SAMPLE));
        for (int i = 0; i <= n; i++) {
            float s = (float) i / n, x = r0x + dx * s, y = r0y + dy * s, z = r0z + dz * s;
            float along = x * fwd.x + y * fwd.y + z * fwd.z, high = x * up.x + y * up.y + z * up.z;
            float side = (float) Math.sqrt(Math.max(0f, x * x + y * y + z * z - along * along - high * high));
            if (hunterDist(side, high, along) <= RAM_BOARD) return true;
        }
        return false;
    }

    /** Metres from a point (side, up, ahead of a hunter's centre) to its drawn shapes; 0 inside. */
    static float hunterDist(float side, float high, float along) {
        float d = octahedronDist(side, high, along - Pursuer.HULL_AHEAD, Pursuer.HULL_W, Pursuer.HULL_H,
                Pursuer.NOSE - Pursuer.HULL_AHEAD, Pursuer.TAIL + Pursuer.HULL_AHEAD);
        float rho = (float) Math.sqrt(side * side + high * high) - Pursuer.HALO_R;
        d = Math.min(d, (float) Math.sqrt(rho * rho + along * along) - Pursuer.HALO_TUBE);
        float e = Pursuer.EYE;
        return Math.min(d, octahedronDist(side, high - Pursuer.EYE_UP, along - Pursuer.EYE_AHEAD, e, e, e, e));
    }

    /**
     * Distance from (x, y, z) to a diamond about the origin (half-width w, half-height h, `front`
     * along +z, `back` along -z), 0 inside: folded into one octant, the distance to that octant's
     * face triangle.
     */
    static float octahedronDist(float x, float y, float z, float w, float h, float front, float back) {
        x = Math.abs(x); y = Math.abs(y);
        float c = z >= 0f ? front : back;
        z = Math.abs(z);
        if (x / w + y / h + z / c <= 1f) return 0f;
        // Closest point on the triangle A (w,0,0), B (0,h,0), C (0,0,c) (Ericson, Real-Time Collision Detection 5.1.5).
        float abx = -w, aby = h, abz = 0f, acx = -w, acy = 0f, acz = c;
        float apx = x - w, apy = y, apz = z;
        float d1 = abx * apx + aby * apy + abz * apz, d2 = acx * apx + acy * apy + acz * apz;
        float qx, qy, qz;
        if (d1 <= 0f && d2 <= 0f) { qx = w; qy = 0f; qz = 0f; }
        else {
            float bpx = x, bpy = y - h, bpz = z;
            float d3 = abx * bpx + aby * bpy + abz * bpz, d4 = acx * bpx + acy * bpy + acz * bpz;
            float cpx = x, cpy = y, cpz = z - c;
            float d5 = abx * cpx + aby * cpy + abz * cpz, d6 = acx * cpx + acy * cpy + acz * cpz;
            float vc = d1 * d4 - d3 * d2, vb = d5 * d2 - d1 * d6, va = d3 * d6 - d5 * d4;
            if (d3 >= 0f && d4 <= d3) { qx = 0f; qy = h; qz = 0f; }
            else if (d6 >= 0f && d5 <= d6) { qx = 0f; qy = 0f; qz = c; }
            else if (vc <= 0f && d1 >= 0f && d3 <= 0f) { float v = d1 / (d1 - d3); qx = w + abx * v; qy = aby * v; qz = 0f; }
            else if (vb <= 0f && d2 >= 0f && d6 <= 0f) { float v = d2 / (d2 - d6); qx = w + acx * v; qy = 0f; qz = acz * v; }
            else if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) {
                float v = (d4 - d3) / ((d4 - d3) + (d5 - d6));
                qx = 0f; qy = h + (0f - h) * v; qz = c * v;
            } else {
                float den = 1f / (va + vb + vc), v = vb * den, ww = vc * den;
                qx = w + abx * v + acx * ww; qy = aby * v; qz = acz * ww;
            }
        }
        float ex = x - qx, ey = y - qy, ez = z - qz;
        return (float) Math.sqrt(ex * ex + ey * ey + ez * ez);
    }

    /** The board and rider, as a ball for ramming (2.4 m board, crouched rider). */
    static final float RAM_BOARD = 1f;
    /** Metres between the ram test's samples along the board's path relative to the hunter. */
    static final float RAM_SAMPLE = 0.5f;

    /**
     * One pursuer noticed the player: every pursuer within pursuerSight does too. Indexed: it runs
     * inside updatePursuers' own loop over targets, and a nested for-each over a libGDX Array
     * throws ("#iterator() cannot be used nested").
     */
    private void alert(Target from, Tunables t) {
        for (int i = 0; i < targets.size; i++) {
            Target g = targets.get(i);
            if (g.kind == PURSUER && g.alive && g.pos.dst2(from.pos) < t.pursuerSight * t.pursuerSight) g.body.aware = true;
        }
    }

    private void firePursuerRound(Pursuer p, Tunables t) {
        FlightModel m = p.body;
        Vector3 muzzle = a.set(m.pos).mulAdd(m.right, Pursuer.MUZZLE_SIDE * p.gun.side).mulAdd(m.fwd, Pursuer.NOSE);
        p.gun.side = -p.gun.side;
        Vector3 dir = b.set(m.fwd);
        spread(dir, t.pursuerGunSpread);
        Rounds.Round r = rounds.spawn(Rounds.ENEMY, muzzle, c.set(m.vel).mulAdd(dir, t.gunMuzzleSpeed));
        r.life = Math.min(t.gunRoundLife, maxReach(t) / Math.max(1f, r.vel.len()));
        r.origin.set(m.pos);
        event(EV_ENEMY_FIRE, muzzle, dir);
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
            if (planet.terrain != null) {   // hills and ridges in the way, sampled every 25 m
                int n = (int) Math.ceil(Math.sqrt(len2) / 25f);
                for (int i = 1; i < n; i++) if (planet.altitude(e.set(from).mulAdd(d, (float) i / n)) < 0f) return false;
            }
        }
        return world.segmentHitsPillar(from, to, 0f) < 0f;
    }

    private void updateTurret(Target g, FlightModel board, Tunables t, float dt) {
        boolean sees = !dead && !ceaseFire && sees(g, board.pos, t);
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
            if (r.kind == Rounds.PLAYER) gone = movePlayerRound(r, t, dt);
            else if (r.kind == Rounds.ENEMY) gone = moveEnemyRound(r, board, t, dt);
            else gone = moveShell(r, board, t, dt, dt - stepT);
            if (gone) rounds.release(i);
        }
    }

    /** Returns true when the round is spent (hit, stopped or expired). */
    private boolean movePlayerRound(Rounds.Round r, Tunables t, float dt) {
        r.life -= dt;
        // The first thing along this step's path wins: a target, a pillar or the ground.
        Target hitT = null;
        float hitF = 2f;
        d.set(r.pos).sub(r.prev);
        for (int ti = 0; ti < targets.size; ti++) {
            Target g = targets.get(ti);
            if (!g.alive) continue;
            float f = closest(r, g.prevPos, g.pos), rad = g == core && coreShield ? LevelRun.SHIELD_RADIUS : g.radius;
            if (f >= 0f && f < hitF && closestDist2 <= rad * rad) { hitF = f; hitT = g; }
        }
        float pf = world.segmentHitsPillar(r.prev, r.pos, 0f);
        if (pf >= 0f && pf < hitF) {
            event(EV_STOP, e.set(r.prev).mulAdd(d, pf), Vector3.Zero);
            return true;
        }
        if (hitT != null && hitT == core && coreShield) {   // the shield takes it: sparks, no damage
            event(EV_SHIELD, e.set(r.prev).mulAdd(d, hitF), d);
            return true;
        }
        if (hitT != null) {
            hitT.hp -= 1f;
            hitT.hitFlash = 0.08f;
            event(EV_HIT, e.set(r.prev).mulAdd(d, hitF), d);
            if (hitT.body != null && !hitT.body.aware) { hitT.body.aware = true; alert(hitT, t); }
            if (hitT.hp <= 0f) {
                hitT.alive = false;
                if (hitT.kind == PURSUER) pursuerKills++;
                else if (hitT.kind == TURRET) turretKills++;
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

    private float closestDist2;

    /**
     * Where along this step's path the round came closest to a body that moved from p0 to p1 in
     * the same step (checked in the body's frame), as a fraction 0..1; the squared distance then
     * is left in closestDist2.
     */
    private float closest(Rounds.Round r, Vector3 p0, Vector3 p1) {
        float q0x = r.prev.x - p0.x, q0y = r.prev.y - p0.y, q0z = r.prev.z - p0.z;
        float dx = (r.pos.x - p1.x) - q0x, dy = (r.pos.y - p1.y) - q0y, dz = (r.pos.z - p1.z) - q0z;
        float len2 = dx * dx + dy * dy + dz * dz;
        float f = len2 > 1e-9f ? MathUtils.clamp(-(q0x * dx + q0y * dy + q0z * dz) / len2, 0f, 1f) : 0f;
        float x = q0x + dx * f, y = q0y + dy * f, z = q0z + dz * f;
        closestDist2 = x * x + y * y + z * z;
        return f;
    }

    /** A pursuer's round: hits the player within playerHitRadius, stops at pillars and the ground. */
    private boolean moveEnemyRound(Rounds.Round r, FlightModel board, Tunables t, float dt) {
        r.life -= dt;
        d.set(r.pos).sub(r.prev);
        float f = dead ? 2f : closest(r, boardPrev, board.pos);
        boolean hits = !dead && !ceaseFire && closestDist2 <= t.playerHitRadius * t.playerHitRadius;   // won: rounds in flight are spent
        float pf = world.segmentHitsPillar(r.prev, r.pos, 0f);
        if (pf >= 0f && (!hits || pf < f)) {
            event(EV_STOP, e.set(r.prev).mulAdd(d, pf), Vector3.Zero);
            return true;
        }
        if (hits) {
            hp -= t.pursuerDamage;
            event(EV_PLAYER_HIT, board.pos, e.set(r.origin).sub(board.pos).nor());
            if (hp <= 0f) die(board.pos);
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
        // pf is a fraction of the path flown, which took dt - early (the fuse may cut the step short).
        if (pf >= 0f) { burst(r, e.set(r.prev).lerp(r.pos, pf), board, t, dt - (dt - early) * pf); return true; }
        if (planet.altitude(r.pos) < 0f) { burst(r, r.pos, board, t, early); return true; }
        if (r.fuse <= 0f) { burst(r, r.pos, board, t, early); return true; }
        return false;
    }

    private final Vector3 boardThen = new Vector3();

    /** A shell bursts `early` seconds before the end of the step: the board is checked where it was then. */
    private void burst(Rounds.Round r, Vector3 at, FlightModel board, Tunables t, float early) {
        event(EV_BURST, at, Vector3.Zero);
        boardThen.set(board.pos).mulAdd(board.vel, -early);
        if (dead || ceaseFire || at.dst2(boardThen) > t.flakBlastRadius * t.flakBlastRadius) return;
        hp -= t.flakDamage;
        event(EV_PLAYER_HIT, board.pos, d.set(r.origin).sub(board.pos).nor());
        if (hp <= 0f) die(board.pos);
    }
}
