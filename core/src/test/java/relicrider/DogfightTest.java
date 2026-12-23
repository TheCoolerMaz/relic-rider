package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import org.junit.Before;
import org.junit.Test;

/** Phase A of dogfight-brief.md: the gun, rounds, flak turrets and the wave. Predictions first. */
public class DogfightTest {
    static final float DT = 1f / 60f;
    /** Cruise at full thrust with the designer's maxThrust 400: 160 x 400 / (160 + 0.1 x 400). */
    static final float LIVE_CRUISE = 320f;

    Tunables t;
    SkyWorld world;
    Dogfight df;
    FlightModel b;
    float turnDegPerS;   // kinematic board: turn rate about local up, + = right

    @Before public void setUp() {
        t = new Tunables();
        t.planetRadius = 0;
        t.dogfight = true;
    }

    static SkyWorld.Pillar pillar(float x, float z, float height) {
        SkyWorld.Pillar p = new SkyWorld.Pillar();
        p.base.set(x, 0, z);
        p.up.set(0, 1, 0);
        p.ax.set(1, 0, 0);
        p.az.set(0, 0, 1);
        p.halfW = p.halfD = 5f;
        p.height = height;
        p.perch = true;
        return p;
    }

    /** A world with only the given pillars, and a dogfight with that many turrets and balloons. */
    Dogfight arena(int turrets, int balloons, SkyWorld.Pillar... pillars) {
        world = new SkyWorld(7L, new Planet().set(t.planetRadius));
        world.pillars.clear();
        for (SkyWorld.Pillar p : pillars) world.pillars.add(p);
        t.dogfightTurrets = turrets;
        t.dogfightBalloons = balloons;
        df = new Dogfight(world, t);
        return df;
    }

    /** A board at p, nose and travel along dir (any direction, climbs and dives included). */
    FlightModel board(Vector3 p, Vector3 dir, float speed) {
        b = new FlightModel();
        b.reset(t);
        b.pos.set(p);
        b.planet.upAt(p, b.localUp);
        Vector3 back = new Vector3(dir).nor().scl(-1f);
        Vector3 helper = Math.abs(back.y) > 0.95f ? new Vector3(1, 0, 0) : new Vector3(0, 1, 0);
        Vector3 right = new Vector3(helper).crs(back).nor(), up = new Vector3(back).crs(right).nor();
        b.rot.setFromMatrix(true, Basis.set(new Matrix4(), right, up, back, Vector3.Zero));
        b.updateAxes();
        b.vel.set(b.fwd).scl(speed);
        b.speed = speed;
        return b;
    }

    /** Fly the board kinematically (straight, or turning at turnDegPerS) and step the dogfight. */
    void fly(boolean fire, float seconds) {
        int steps = Math.round(seconds / DT);
        for (int i = 0; i < steps; i++) {
            if (turnDegPerS != 0f) {
                float ang = -turnDegPerS * DT;   // negative about up = toward the right
                b.vel.rotate(b.localUp, ang);
                b.rot.mulLeft(new com.badlogic.gdx.math.Quaternion(b.localUp, ang));
                b.updateAxes();
            }
            b.pos.mulAdd(b.vel, DT);
            b.speed = b.vel.len();
            df.step(b, fire, t, DT);
        }
    }

    Dogfight.Target first(int kind) {
        for (Dogfight.Target g : df.targets) if (g.kind == kind) return g;
        throw new AssertionError("no target of kind " + kind);
    }

    // ---- Gun ------------------------------------------------------------------------------------

    @Test public void theGunFiresAtItsRateAndAFreshPressFiresAtOnce() {
        Gun gun = new Gun();
        int shots = 0;
        for (int i = 0; i < 60; i++) shots += gun.update(true, t, DT);
        assertEquals("12 rounds/s", 12, shots);
        gun.reset();
        assertEquals("a tap fires", 1, gun.update(true, t, DT));
    }

    @Test public void holdingTheTriggerOverheatsTheGunForTheLockout() {
        Gun gun = new Gun();
        int shots = 0, steps = 0;
        while (!gun.overheated() && steps < 600) { shots += gun.update(true, t, DT); steps++; }
        assertEquals("overheats after gunHeatTime", t.gunHeatTime, steps * DT, 0.05f);
        assertEquals(48, shots, 1);
        int locked = 0;
        for (int i = 0; i < Math.round(t.gunLockout / DT) - 1; i++) locked += gun.update(true, t, DT);
        assertEquals("nothing while locked", 0, locked);
        for (int i = 0; i < 3; i++) locked += gun.update(true, t, DT);
        assertTrue("fires again after the lockout", locked > 0);
        assertEquals("heat cooled through the lockout", t.gunHeatTime - t.gunLockout * t.gunCoolRate, gun.heat, 0.1f);
    }

    @Test public void roundsAlternateRails() {
        arena(0, 1);
        board(new Vector3(0, 50, 0), new Vector3(0, 0, -1), 200f);
        t.gunSpread = 0;
        df.step(b, true, t, DT);
        for (int i = 0; i < 5; i++) df.step(b, true, t, DT);
        assertEquals(2, df.rounds.live.size);
        float x0 = df.rounds.live.get(0).origin.x, x1 = df.rounds.live.get(1).origin.x;
        assertTrue("one left, one right: " + x0 + " " + x1, x0 * x1 < 0);
    }

    // ---- Rounds ---------------------------------------------------------------------------------

    @Test public void aRoundFromASlidingBoardLandsOnThePipper() {
        arena(0, 1);
        t.gunSpread = 0;
        board(new Vector3(0, 60, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        b.rot.mulLeft(new com.badlogic.gdx.math.Quaternion(b.localUp, -12f));   // nose 12 deg right of the travel
        b.updateAxes();
        Dogfight.Target balloon = first(Dogfight.BALLOON);
        Dogfight.pipper(b, t, 400f, balloon.pos);
        float nose = new Vector3(b.pos).mulAdd(b.fwd, 400f).dst(balloon.pos);
        assertTrue("the pipper is off the nose when sliding (" + nose + " m at 400 m)", nose > 2 * t.targetHitRadius);
        fly(true, DT);
        fly(false, 1f);
        assertEquals("the one round hit", t.balloonHp - 1, balloon.hp, 1e-4f);
    }

    @Test public void aStraightBurstAllLandsOnThePipper() {
        arena(0, 1);
        board(new Vector3(0, 60, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target balloon = first(Dogfight.BALLOON);
        balloon.hp = 100;
        Dogfight.pipper(b, t, 500f, balloon.pos);
        fly(true, 0.5f);
        fly(false, 1.5f);
        assertEquals("6 rounds, 0.3 deg spread is 2.6 m at 500 m: all hit", 6f, 100f - balloon.hp, 1e-4f);
    }

    @Test public void theGunNeverOutrangesTheFlak() {
        assertEquals("brief: 818 m at the code's 209 m/s cruise", 818f, Dogfight.reach(t, 209f), 1f);
        for (float speed : new float[] {0, 209, LIVE_CRUISE, 1000, 2800})
            assertTrue("reach at " + speed, Dogfight.reach(t, speed) <= t.flakRange - 50f + 1e-3f);
        // Measured: a round fired at the designer's cruise expires 850 m out, not 918.
        arena(0, 0);
        t.gunSpread = 0;
        board(new Vector3(0, 400, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        Vector3 start = new Vector3(b.pos);
        df.step(b, true, t, DT);
        Rounds.Round r = df.rounds.live.first();
        Vector3 last = new Vector3();
        for (int i = 0; i < 120 && df.rounds.live.size > 0; i++) { last.set(r.pos); df.step(b, false, t, DT); }
        assertEquals(0, df.rounds.live.size);
        assertEquals(t.flakRange - 50f, last.dst(start), 20f);
    }

    @Test public void roundsStopAtPillars() {
        arena(0, 1, pillar(0, -250, 200));
        board(new Vector3(0, 60, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target balloon = first(Dogfight.BALLOON);
        balloon.pos.set(0, 60, -500);
        int stops = 0;
        for (int i = 0; i < 60; i++) {
            b.pos.mulAdd(b.vel, DT * 0);   // hold still: only the rounds move
            df.step(b, i < 12, t, DT);
            for (Dogfight.Event e : df.events) if (e.type == Dogfight.EV_STOP) stops++;
            df.clearEvents();
        }
        assertEquals("the pillar took every round", t.balloonHp, balloon.hp, 1e-4f);
        assertTrue("stops reported " + stops, stops >= 2);
    }

    // ---- Turret sight ---------------------------------------------------------------------------

    @Test public void aPillarBlocksATurretsSight() {
        arena(1, 0, pillar(0, 0, 60), pillar(300, 0, 200));
        Dogfight.Target turret = first(Dogfight.TURRET);
        assertEquals(62.5f, turret.pos.y, 0.01f);
        assertTrue(df.sees(turret, new Vector3(0, 80, -500), t));
        assertFalse("behind the tall pillar", df.sees(turret, new Vector3(600, 70, 0), t));
        assertFalse("out of range", df.sees(turret, new Vector3(0, 80, -950), t));
    }

    @Test public void theHorizonBlocksATurretsSightOnASmallGlobe() {
        t.planetRadius = 1000;   // from 31.5 m up the horizon is 0.24 rad round; a board 5 m up adds 0.1, 150 m up 0.52
        arena(0, 0);
        Planet planet = world.planet;
        Dogfight.Target g = new Dogfight.Target();
        planet.pointAtPolar(0, 0, 30, g.pos);
        planet.upAt(g.pos, g.up);
        Vector3 low = planet.pointAtPolar(600, 0, 5, new Vector3());     // 0.6 rad away: hidden
        Vector3 high = planet.pointAtPolar(600, 0, 150, new Vector3());  // 654 m in a straight line, in range
        assertFalse("below the horizon", df.sees(g, low, t));
        assertTrue("above it", df.sees(g, high, t));
    }

    // ---- Flak -----------------------------------------------------------------------------------

    /**
     * A turret on a 60 m pillar at the origin; the board passes `out` m out at 100 m. Returns the
     * damage taken from the first burst, with the board doing `after` (deg/s of turn) from the
     * moment the glow ends. `seed` restarts the wave that many times first, for another spread draw.
     */
    float firstBurst(float speed, float steadyTurn, float after, float out, int seed) {
        arena(1, 0, pillar(0, 0, 60));
        for (int i = 0; i < seed; i++) df.restart(t);
        board(new Vector3(-out, 100, 300), new Vector3(0, 0, -1), speed);
        Dogfight.Target turret = first(Dogfight.TURRET);
        turretTurn(steadyTurn);
        float start = df.hp;
        int guard = 0;
        while (turret.state != Dogfight.BURST && guard++ < 600) fly(false, DT);
        assertEquals("the turret saw the board and fired", Dogfight.BURST, turret.state);
        turnDegPerS = steadyTurn + after;
        fly(false, 3f);
        return start - df.hp;
    }

    float firstBurst(float speed, float steadyTurn, float after) { return firstBurst(speed, steadyTurn, after, 500f, 0); }

    /** Mean damage of one burst over SEEDS spread draws. */
    float meanBurst(float speed, float steadyTurn, float after, float out) {
        float sum = 0;
        for (int seed = 0; seed < SEEDS; seed++) sum += firstBurst(speed, steadyTurn, after, out, seed);
        return sum / SEEDS;
    }

    static final int SEEDS = 40;

    /** Settle the board into a steady turn so the turret's read of it is steady too. */
    void turretTurn(float degPerS) { turnDegPerS = degPerS; }

    /**
     * Round 2 (playtest: "too accurate, explodes too large"): 1.2 deg spread, 5 m blast. A shell
     * lands uniformly in a disc of radius r tan(1.2 deg), r the shell's range to the intercept, so it
     * hits with p = (5 / that)^2, capped at 1. A board crossing at 320 m/s is met at about
     * d * 550 / sqrt(550^2 - 320^2) = 1.23 d: from 520 m, ~640 m out, p = 0.14, ~0.7 of 5 shells,
     * ~6 damage a burst (was 32); from 260 m, ~320 m out, p = 0.56, ~22. Means of 40 draws:
     * 5.2 and 18.4 (2026-12-07).
     */
    @Test public void flakHitsSteadyFlightLessOftenFarOut() {
        float straight = meanBurst(LIVE_CRUISE, 0, 0, 500f), turning = meanBurst(LIVE_CRUISE, 20, 0, 500f);
        float slow = meanBurst(209, 0, 0, 500f), close = meanBurst(LIVE_CRUISE, 0, 0, 250f);
        System.out.printf("mean damage of one burst on steady flight: 500 m out straight %.1f (209 m/s: %.1f), "
                + "20 deg/s turn toward it %.1f; 250 m out %.1f%n", straight, slow, turning, close);
        assertTrue("500 m out: ~6, got " + straight, straight >= 3 && straight <= 10);
        assertTrue("209 m/s is met nearer: " + slow, slow >= 3 && slow <= 14);
        assertTrue("a steady turn is still hit: " + turning, turning >= 3 && turning <= 18);
        assertTrue("250 m out: ~22, got " + close, close >= 14 && close <= 30);
    }

    @Test public void aChangeOfManoeuvreAfterTheGlowDodgesTheBurst() {
        StringBuilder sb = new StringBuilder();
        for (float change : new float[] {1, 2, 5, 20}) {
            float dmg = firstBurst(LIVE_CRUISE, 0, change);
            sb.append(String.format("  %.0f deg/s: %.0f", change, dmg));
            if (change >= 5) assertEquals("a " + change + " deg/s change dodges", 0f, dmg, 1e-4f);
        }
        float unturn = firstBurst(LIVE_CRUISE, 20, -20);
        sb.append(String.format("  rolling out of a 20 deg/s turn: %.0f", unturn));
        System.out.println("damage after changing the turn rate as the glow ends:" + sb);
        assertEquals("rolling out of a turn dodges too", 0f, unturn, 1e-4f);
    }

    /**
     * The fuse (DT/2) cuts the shell's path to 4 m, and the pillar's face is halfway along it: it
     * bursts at DT/4, with the board 4.5 m away (blast 5 m). Timed over the whole step it would be
     * checked at DT/2, 5.5 m away, and miss.
     */
    @Test public void aShellStoppedByAPillarInItsLastStepBurstsWhenItGetsThere() {
        arena(0, 0, pillar(5, 0, 100));
        df = Dogfight.open(world, t);
        board(new Vector3(-7.5f, 50, 0), new Vector3(-1, 0, 0), 240f);   // where the step leaves it
        Rounds.Round shell = df.rounds.spawn(Rounds.FLAK, new Vector3(-2, 50, 0), new Vector3(480, 0, 0));
        shell.fuse = DT / 2;
        float start = df.hp;
        df.step(b, false, t, DT);
        assertEquals("one shell's damage", 8f, start - df.hp, 1e-4f);
        assertEquals("the shell is spent", 0, df.rounds.live.size);
    }

    @Test public void aSteadyStrafingPassKillsATurret() {
        arena(1, 0, pillar(0, 0, 60));
        Dogfight.Target turret = first(Dogfight.TURRET);
        // From 700 m out and 200 m above, diving straight at it at the designer's cruise.
        Vector3 start = new Vector3(0, turret.pos.y + 200f, 0).add(0, 0, (float) Math.sqrt(700 * 700 - 200 * 200));
        board(start, new Vector3(turret.pos).sub(start), LIVE_CRUISE);
        float window = 0;
        while (b.pos.dst(turret.pos) > 100f && turret.alive) {
            boolean fire = b.pos.dst(turret.pos) < 600f;
            if (fire) window += DT;
            fly(fire, DT);
        }
        System.out.printf("strafing pass at %.0f m/s: %.2f s firing window, turret %s, %.0f damage taken%n",
                LIVE_CRUISE, window, turret.alive ? "survived with " + turret.hp : "destroyed", 100 - df.hp);
        assertFalse("one steady pass with the nose on kills it", turret.alive);
    }

    // ---- Target lock and aim assist ------------------------------------------------------------

    /** Point the nose `deg` off the line to p, about the board's up axis (+ = right), keeping the velocity. */
    void noseOff(Vector3 p, float deg) {
        Vector3 dir = new Vector3(p).sub(b.pos).nor();
        Vector3 vel = new Vector3(b.vel);
        board(new Vector3(b.pos), dir, 0f);
        b.rot.mulLeft(new com.badlogic.gdx.math.Quaternion(b.localUp, -deg));
        b.updateAxes();
        b.vel.set(vel);
        b.speed = vel.len();
    }

    @Test public void theLockTakesTheTargetNearestTheNoseInsideReachAndHoldsIt() {
        arena(0, 3);
        Dogfight.Target near = df.targets.get(0), side = df.targets.get(1), far = df.targets.get(2);
        board(new Vector3(0, 60, 0), new Vector3(0, 0, -1), 0f);
        near.pos.set(new Vector3(0, 60, -400).rotate(new Vector3(0, 1, 0), -6f));            // 6 deg right
        side.pos.set(new Vector3(0, 60, -400).rotate(new Vector3(0, 1, 0), 9f));            // 9 deg left
        far.pos.set(0, 60, -870);                                                            // dead ahead, out of reach
        fly(false, DT);
        assertSame("nearest the nose within the 15 deg cone and in reach", near, df.locked);
        far.pos.set(0, 60, -500);   // now dead ahead and in reach: the lock doesn't jump
        fly(false, DT);
        assertSame("held, no switching", near, df.locked);
        noseOff(near.pos, 29f);
        fly(false, DT);
        assertSame("still held at 29 deg", near, df.locked);
        noseOff(near.pos, 31f);
        fly(false, DT);
        assertNotSame("dropped past 30 deg", near, df.locked);
    }

    @Test public void nothingLocksBeyondTheGunsReach() {
        arena(0, 1);
        board(new Vector3(0, 60, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        first(Dogfight.BALLOON).pos.set(0, 60, -Dogfight.reach(t, LIVE_CRUISE) - 30f);
        fly(false, DT);
        assertNull(df.locked);
    }

    /** Rounds hitting a 100 HP balloon 400 m ahead in 0.5 s of fire with the nose `off` degrees right of it. */
    int hitsWithNoseOff(float off, float assist) {
        t.gunAssistDeg = assist;
        arena(0, 1);
        board(new Vector3(0, 60, 0), new Vector3(0, 0, -1), 0f);
        Dogfight.Target g = first(Dogfight.BALLOON);
        g.pos.set(0, 60, -400);
        g.hp = 100;
        noseOff(g.pos, off);
        fly(true, 0.5f);
        fly(false, 1.5f);
        return Math.round(100 - g.hp);
    }

    @Test public void theAssistHitsWithinFiveDegreesAndOnlyLeansBeyond() {
        assertEquals("4 deg off: every round", 6, hitsWithNoseOff(4f, t.gunAssistDeg));
        assertEquals("the HUD's angle is the one the assist uses", 4f, df.lockedOffDeg(b, t), 0.05f);
        assertEquals("4 deg off without assist: none (the hitbox is 0.86 deg)", 0, hitsWithNoseOff(4f, 0f));
        assertEquals("8 deg off: the rounds lean 5 deg toward it and still miss", 0, hitsWithNoseOff(8f, 5f));
    }

    /**
     * A steady strafing pass with the nose wandering `wobble` deg round the turret (a circle once a
     * second), as a hand on a mouse would: predicted ~all rounds with the assist, few without.
     */
    float wobblyPass(float assist, float wobble, float[] rounds) {
        t.gunAssistDeg = assist;
        arena(1, 0, pillar(0, 0, 60));
        Dogfight.Target turret = first(Dogfight.TURRET);
        turret.hp = 1000;
        Vector3 start = new Vector3(0, turret.pos.y + 200f, (float) Math.sqrt(700 * 700 - 200 * 200));
        board(start, new Vector3(turret.pos).sub(start), LIVE_CRUISE);
        Vector3 vel = new Vector3(b.vel);
        float time = 0;
        int fired = 0;
        while (b.pos.dst(turret.pos) > 100f) {
            Vector3 los = new Vector3(turret.pos).sub(b.pos).nor();
            Vector3 side = new Vector3(los).crs(0, 1, 0).nor();
            Vector3 aim = new Vector3(los).rotate(side.rotate(los, time * 360f), wobble);
            board(new Vector3(b.pos), aim, 0f);
            b.vel.set(vel);
            b.speed = vel.len();
            boolean fire = b.pos.dst(turret.pos) < 600f;
            fly(fire, DT);
            time += DT;
            for (Dogfight.Event e : df.events) if (e.type == Dogfight.EV_FIRE) fired++;
            df.clearEvents();
        }
        fly(false, 1f);
        rounds[0] = fired;
        return 1000 - turret.hp;
    }

    @Test public void aWobblyPassKillsATurretWithTheAssistButNotWithout() {
        float[] n = new float[1];
        float assist = t.gunAssistDeg;
        float with = wobblyPass(assist, 4f, n);
        float firedWith = n[0];
        float without = wobblyPass(0f, 4f, n);
        System.out.printf("wobbly strafing pass at %.0f m/s, nose 4 deg off: %.0f/%.0f rounds hit with the %.0f deg assist, %.0f/%.0f without%n",
                LIVE_CRUISE, with, firedWith, assist, without, n[0]);
        assertTrue("with the assist a 12 HP turret dies in one pass: " + with, with >= t.turretHp);
        assertTrue("with the assist nearly every round lands: " + with + "/" + firedWith, with >= 0.9f * firedWith);
        assertTrue("without it, under half: " + without + "/" + n[0], without < 0.5f * n[0]);
    }

    // ---- Wave -----------------------------------------------------------------------------------

    @Test public void dyingPausesThenRestartsTheWholeWave() {
        arena(1, 1, pillar(0, 0, 60));
        board(new Vector3(0, 200, 2000), new Vector3(0, 0, -1), 0f);
        Dogfight.Target turret = first(Dogfight.TURRET), balloon = first(Dogfight.BALLOON);
        turret.alive = false;
        balloon.hp = 3;
        df.hp = 40;
        df.die(b.pos);
        assertTrue(df.dead);
        fly(false, 1.9f);
        assertFalse("still paused", df.takeRespawn());
        fly(false, 0.2f);
        assertTrue("respawn after 2 s", df.takeRespawn());
        assertFalse(df.dead);
        assertEquals(t.playerHp, df.hp, 0);
        assertTrue("turret back", turret.alive);
        assertEquals("balloon healed", t.balloonHp, balloon.hp, 0);
    }

    @Test public void restartGivesNoFreeHealWithoutRestoringTheEnemies() {
        arena(1, 0, pillar(0, 0, 60));
        Dogfight.Target turret = first(Dogfight.TURRET);
        turret.hp = 1;
        df.hp = 10;
        df.restart(t);
        assertEquals(t.playerHp, df.hp, 0);
        assertEquals("R heals the enemies too", t.turretHp, turret.hp, 0);
    }

    @Test public void killingEveryTurretClearsTheWaveAndKeepsTheBestTime() {
        arena(1, 0, pillar(0, 0, 60));
        board(new Vector3(0, 300, 3000), new Vector3(0, 0, -1), 0f);
        fly(false, 1f);
        first(Dogfight.TURRET).alive = false;
        fly(false, DT);
        assertTrue(df.cleared);
        assertEquals(1f + DT, df.best, 0.02f);
        float best = df.best;
        fly(false, 1f);
        assertEquals("the clock stops when cleared", best, df.lastTime, 1e-4f);
    }

    @Test public void theGameWorldGetsSixTurretsOnPillarTopsInTwoClusters() {
        t.planetRadius = 5000;
        world = new SkyWorld(7L, new Planet().set(t.planetRadius, t.terrainRelief));   // the game's seed and hills
        df = new Dogfight(world, t);
        assertEquals(6, df.turretCount());
        Vector3 up = new Vector3();
        float near = Float.MAX_VALUE, far = 0;
        for (Dogfight.Target g : df.targets) {
            if (g.kind != Dogfight.TURRET) continue;
            world.planet.upAt(g.pos, up);
            assertEquals("upright", 1f, g.up.dot(up), 1e-3f);
            boolean onTop = false;
            for (SkyWorld.Pillar p : world.pillars)
                if (p.base.dst(new Vector3(g.pos).mulAdd(g.up, -p.height - 2.5f)) < 0.5f) onTop = true;
            assertTrue("stands on a pillar top", onTop);
            float d = g.pos.dst(world.planet.pointAtPolar(0, 0, 0, new Vector3()));
            near = Math.min(near, d);
            far = Math.max(far, d);
        }
        assertTrue("within ~1-2 km of spawn: " + near + "-" + far, near > 800 && far < 2200);
        assertEquals(4, df.targets.size - df.turretCount());
    }
}
