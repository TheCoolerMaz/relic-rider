package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import org.junit.Before;
import org.junit.Test;

/**
 * Phase B (dogfight-brief.md): pursuers flown by a pilot through the player's own flight model.
 * The player here is kinematic (a fixed speed and turn rate), as in DogfightTest; the numbers are
 * the brief's predictions at the designer's 320 m/s cruise.
 */
public class PursuerTest {
    static final float DT = 1f / 60f, LIVE_CRUISE = 320f;
    Tunables t;
    SkyWorld world;
    Dogfight df;
    FlightModel b;
    float turnDegPerS;

    @Before public void setUp() {
        t = new Tunables();
        t.planetRadius = 0;
        t.dogfight = true;
        t.pursuit = true;
        t.maxThrust = 400;   // the designer's: cruise 320 m/s
        t.race = false;
    }

    /** An empty flat world (or one with the given pillars) and a pursuit dogfight. */
    Dogfight arena(SkyWorld.Pillar... pillars) {
        world = new SkyWorld(7L, new Planet().set(t.planetRadius));
        world.pillars.clear();
        for (SkyWorld.Pillar p : pillars) world.pillars.add(p);
        df = new Dogfight(world, t);
        return df;
    }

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

    /** Move the kinematic player one step (straight, or turning at turnDegPerS) and step the dogfight. */
    void step(boolean fire) {
        if (turnDegPerS != 0f) {
            float ang = -turnDegPerS * DT;
            b.vel.rotate(b.localUp, ang);
            b.rot.mulLeft(new Quaternion(b.localUp, ang));
            b.updateAxes();
        }
        b.pos.mulAdd(b.vel, DT);
        if (!Float.isNaN(holdAlt)) followGround();
        b.speed = b.vel.len();
        df.step(b, fire, t, DT);
        df.clearEvents();
    }

    /** Globe runs: the kinematic player holds this height above the hills (NaN: it flies straight). */
    float holdAlt = Float.NaN;

    /** Back onto holdAlt above the ground, heading carried over the curve (velocity and nose turned by the change of up). */
    void followGround() {
        Planet pl = world.planet;
        Vector3 was = new Vector3(b.localUp);
        pl.pointAbove(new Vector3(b.pos).sub(pl.centre).nor(), holdAlt, b.pos);
        pl.upAt(b.pos, b.localUp);
        Vector3 axis = new Vector3(was).crs(b.localUp);
        float s = axis.len();
        if (s < 1e-9f) return;
        float deg = MathUtils.atan2(s, was.dot(b.localUp)) * MathUtils.radDeg;
        axis.scl(1f / s);
        b.vel.rotate(axis, deg);
        b.rot.mulLeft(new Quaternion(axis, deg));
        b.updateAxes();
    }

    /** The game's own world: the 5 km globe with 380 m hills (most tests here fly the flat plane). */
    void onTheGlobe() {
        t.planetRadius = 5000f;
        t.terrainRelief = 380f;
    }

    /** The one pursuer of the first wave, put at p with nose along dir at speed. */
    Dogfight.Target pursuerAt(Vector3 p, Vector3 dir, float speed) {
        step(false);   // spawns wave 1
        Dogfight.Target g = only();
        g.body.spawn(t, p, dir, speed);
        g.pos.set(p);
        g.prevPos.set(p);
        return g;
    }

    Dogfight.Target only() {
        for (Dogfight.Target g : df.targets) if (g.kind == Dogfight.PURSUER && g.alive) return g;
        throw new AssertionError("no live pursuer");
    }

    /** Scenery rings boost pursuers in the menu's modes; a level neither draws them nor lets them boost anyone. */
    @Test public void sceneryRingsBoostPursuersOnlyOutsideLevels() {
        for (int pass = 0; pass < 2; pass++) {
            boolean inLevel = pass == 1;
            world = new SkyWorld(7L, new Planet().set(0f));
            world.pillars.clear();
            world.rings.clear();
            world.rings.add(new Matrix4().setToTranslation(0f, 300f, 0f));   // upright, facing Z
            df = new Dogfight(world, t, inLevel ? Level.ALL[6] : null);
            board(new Vector3(0f, 300f, 3000f), new Vector3(0f, 0f, -1f), 320f);
            Dogfight.Target g = pursuerAt(new Vector3(0f, 300f, 1f), new Vector3(0f, 0f, -1f), 275f);
            step(false);
            assertEquals(inLevel ? "in a level: no boost" : "menu mode: boosted", !inLevel, g.body.body.boostLeft > 0f);
        }
    }

    // ---- Speed and turn --------------------------------------------------------------------------

    /**
     * Designer (2026-12-07): pursuers 20% slower than the old 345 m/s. pursuerSpeedScale 0.83 gives
     * thrust 332 and a cruise of 160 x 332 / (160 + 33.2) = ~275 m/s against the player's 320, so a
     * straight run at full thrust from 400 m ahead opens the gap past its 600 m gun range in ~5-8 s.
     */
    @Test public void aStraightRunAtFullThrustOutpacesIt() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, 400), new Vector3(0, 0, -1), LIVE_CRUISE);
        float time = 0, outOfRange = -1f, speedAt12 = 0;
        while (time < 20f) {
            step(false);
            time += DT;
            if (outOfRange < 0 && g.pos.dst(b.pos) > t.pursuerFireRange) outOfRange = time;
            if (Math.abs(time - 12f) < DT / 2) speedAt12 = g.body.body.speed;
        }
        System.out.printf("straight run: pursuer at %.0f m/s after 12 s, out of its gun range after %.1f s, %.0f damage%n",
                speedAt12, outOfRange, t.playerHp - df.hp);
        assertEquals("cruise ~275", 275f, speedAt12, 10f);
        assertEquals("~5-8 s", 6.5f, outOfRange, 2.5f);
        assertFalse("the run survives", df.dead);
    }

    /**
     * Brief: it holds its path's turn under 60 deg/s (~220 m/s, a 210 m radius), so a player in a
     * steady 86 deg/s circle (183 m/s, 122 m) out-turns it: it has a firing solution under 20% of
     * the time and does little damage.
     */
    @Test public void aHardCircleOutTurnsIt() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), 183f);
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, 500), new Vector3(0, 0, -1), 300f);
        turnDegPerS = 86f;
        int steps = 0, onTarget = 0, n = 0;
        float maxTurn = 0, sumTurn = 0, hp0 = df.hp, window = 0;
        float[] last = new float[60];   // its turn rate over the last second
        boolean down = false;
        for (float time = 0; time < 12f; time += DT) {
            step(false);
            down |= df.dead;
            Pursuer p = g.body;
            window += p.turnRate - last[n % 60];
            last[n++ % 60] = p.turnRate;
            if (time < 2f) continue;   // settle into the fight
            steps++;
            if (p.leadOffDeg >= 0 && p.leadOffDeg <= t.pursuerFireCone && p.range <= t.pursuerFireRange) onTarget++;
            if (p.state != Pursuer.AVOID) maxTurn = Math.max(maxTurn, window / 60f);
            sumTurn += p.turnRate;
        }
        System.out.printf("86 deg/s circle: pursuer on a firing solution %.0f%% of 10 s, turn mean %.0f deg/s, highest 1 s mean %.0f, %.0f damage%n",
                100f * onTarget / steps, sumTurn / steps, maxTurn, hp0 - df.hp);
        assertTrue("on target under 20% of the time", onTarget < 0.2f * steps);
        assertTrue("its sustained turn stays near 60 deg/s, highest 1 s mean " + maxTurn, maxTurn < 66f);
        assertFalse("out-turned, it neither shoots nor rams the player down", down);
    }

    // ---- Its guns --------------------------------------------------------------------------------

    /**
     * Brief: 400 m behind a straight-flying player, 1 deg spread is 7 m wide against a 3 m hitbox:
     * ~18% of 8 rounds/s, ~9 damage/s, more as it closes. Death in ~8-11 s. Since it is slower than
     * the player's full thrust, this holds for a player a little slower than it (255 m/s: off the
     * throttle). Much slower and it overshoots: at 230 m/s it closed to its 150 m merge in 5.5 s,
     * having done 84 damage, and broke off.
     */
    @Test public void steadyFlightUnderItsGunsIsFatal() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), 255f);
        pursuerAt(new Vector3(0, 300, 400), new Vector3(0, 0, -1), 275f);
        float time = 0;
        while (!df.dead && time < 30f) { step(false); time += DT; }
        System.out.printf("straight flight with a pursuer 400 m behind: dead after %.1f s%n", time);
        assertTrue("dies", df.dead);
        assertEquals("~8-11 s", 9.5f, time, 4.5f);
    }

    /** With the nose on its lead, the player kills one in under 2 s (12 rounds/s, 12 HP, the assist). */
    @Test public void theNoseOnAPursuerKillsItQuickly() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, -400), new Vector3(0, 0, -1), LIVE_CRUISE);
        float time = 0, maxTurn = 0;
        int fired = 0;
        boolean broke = false;
        while (g.alive && time < 6f) {
            // Perfect tracking: the player's nose on where its rounds meet the pursuer.
            Vector3 dir = new Vector3();
            if (df.locked == g && df.haveLead) dir.set(df.lead).sub(b.pos).nor(); else dir.set(g.pos).sub(b.pos).nor();
            Vector3 vel = new Vector3(dir).scl(LIVE_CRUISE);
            Vector3 pos = new Vector3(b.pos);
            board(pos, dir, LIVE_CRUISE);
            b.vel.set(vel);
            b.pos.mulAdd(b.vel, DT);
            df.step(b, time > 0.3f, t, DT);
            for (Dogfight.Event e : df.events) if (e.type == Dogfight.EV_FIRE) fired++;
            df.clearEvents();
            broke |= g.body.state == Pursuer.BREAK;
            maxTurn = Math.max(maxTurn, g.body.turnRate);
            time += DT;
        }
        System.out.printf("nose on a pursuer 400 m ahead: dead %.2f s after opening fire (%d rounds fired), broke %s, its turn up to %.0f deg/s%n",
                time - 0.3f, fired, broke, maxTurn);
        assertFalse(g.alive);
        assertTrue("about 2 s of fire, got " + (time - 0.3f), time - 0.3f < 2.5f);
    }

    // ---- Perception and states -------------------------------------------------------------------

    @Test public void itSeesInItsConeUntilAwareThenAllRoundAndNotThroughPillars() {
        arena(DogfightTest.pillar(0, -200, 400));
        board(new Vector3(0, 300, 800), new Vector3(0, 0, -1), LIVE_CRUISE);   // behind it
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, 0), new Vector3(0, 0, -1), 300f);
        g.body.aware = false;
        g.body.state = Pursuer.PATROL;
        step(false);
        assertFalse("behind it, unaware: unseen", g.body.sees);
        g.body.aware = true;
        step(false);
        assertTrue("aware: seen all round", g.body.sees);
        // Put the player behind the pillar.
        board(new Vector3(0, 300, -420), new Vector3(0, 0, -1), 0f);
        g.body.body.resetTo(t, new Vector3(0, 300, 0), new Vector3(0, 0, -1), 0f);
        for (int i = 0; i < 25; i++) step(false);   // past the reaction delay
        assertFalse("pillar in the way", g.body.sees);
    }

    /** A pursuer back on patrol that spots the player again alerts the rest without throwing. */
    @Test public void regainingSightAlertsWithoutThrowing() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, -1200), new Vector3(0, 0, 1), 275f);
        g.body.aware = false;
        g.body.state = Pursuer.PATROL;
        step(false);   // sees the player ahead in its cone: alert() runs inside the pursuer loop
        assertTrue(g.body.aware);
    }

    @Test public void itReadsThePlayerLate() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        for (int i = 0; i < 60; i++) step(false);
        b.vel.set(LIVE_CRUISE, 0, 0);   // a sudden swerve
        Vector3 pos = new Vector3(), vel = new Vector3();
        int steps = 0;
        do { step(false); steps++; df.percept(t.pursuerReaction, pos, vel); } while (vel.x < 1f && steps < 120);
        assertEquals("the swerve reaches the pilot 0.35 s late", t.pursuerReaction, steps * DT, 1.5f * DT);
    }

    @Test public void sittingOnItsTailMakesItBreakAndAMissedPassMakesItExtend() {
        arena();
        board(new Vector3(0, 300, 300), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        int steps = 0;
        while (g.body.state != Pursuer.BREAK && steps < 120) { step(false); steps++; }
        assertEquals("breaks after a second on its tail", Pursuer.BREAK, g.body.state);
        assertEquals(Pursuer.TAIL_TIME, steps * DT, 0.1f);

        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        g = pursuerAt(new Vector3(0, 300, -1200), new Vector3(0, 0, 1), LIVE_CRUISE);   // nose to nose
        boolean extended = false;
        for (int i = 0; i < 300 && !extended; i++) {
            if (g.pos.dst(b.pos) < 250f) turnDegPerS = 86f;   // a late break: its ram misses
            step(false);
            assertFalse("rammed", df.dead);
            extended = g.body.state == Pursuer.EXTEND;
        }
        assertTrue("a head-on pass it missed makes it extend", extended);
    }

    // ---- Readable: a chaser on its tail gets the kill, and the fight stays low ---------------------

    /**
     * A player on its tail, flown as a human might: aims where it saw the pursuer 0.25 s ago (at
     * its lead once locked), turn rate building at 300 deg/s^2 up to the player's 86 deg/s, speed
     * falling with the turn as in the brief's table, firing with the nose within the 5 deg assist
     * and 800 m. Returns {seconds to the kill (40 = none), its highest altitude, breaks}.
     */
    float[] chaseFromItsTail(float headingDeg) {
        arena();
        Vector3 dir = new Vector3(0, 0, -1).rotate(new Vector3(0, 1, 0), headingDeg);
        board(new Vector3(0, 300, 0), dir, LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, 0).mulAdd(dir, 400f), dir, LIVE_CRUISE);
        Vector3[] seen = new Vector3[15];
        for (int i = 0; i < seen.length; i++) seen[i] = new Vector3(g.pos);
        Vector3 want = new Vector3(), axis = new Vector3();
        float speed = LIVE_CRUISE, rate = 0, top = 0, time = 0;
        int breaks = 0, last = -1;
        for (int n = 0; time < 40f && g.alive && !df.dead; n++, time += DT) {
            Vector3 old = seen[n % seen.length];
            want.set(df.locked == g && df.haveLead ? new Vector3(df.lead).add(old).sub(g.pos) : old).sub(b.pos).nor();
            old.set(g.pos);
            Vector3 v = new Vector3(b.vel).nor();
            float ang = (float) Math.atan2(axis.set(v).crs(want).len(), v.dot(want));
            rate += MathUtils.clamp(Math.min(86f, ang * MathUtils.radDeg / 0.25f) - rate, -300f * DT, 300f * DT);
            float turn = Math.min(ang, rate * MathUtils.degRad * DT);
            speed += (Math.min(LIVE_CRUISE, 160f / (0.5f + 0.25f * rate * MathUtils.degRad)) - speed) * (1f - (float) Math.exp(-DT / 1.5f));
            if (ang > 1e-5f) v.rotateRad(axis.nor(), turn);
            board(new Vector3(b.pos), v, speed);
            b.pos.mulAdd(b.vel, DT);
            df.step(b, ang * MathUtils.radDeg < 5f && g.pos.dst(b.pos) < 800f, t, DT);
            df.clearEvents();
            if (g.body.state != last && (last = g.body.state) == Pursuer.BREAK) breaks++;
            top = Math.max(top, g.body.body.altitude);
        }
        return new float[] {g.alive ? 40f : time, top, breaks};
    }

    /**
     * Before (2026-12-07): its break turned 90 deg from its own pitched nose, so each break kept
     * the climb it started with and the next ratcheted it up, and a player behind it was turned
     * toward by a loop: a chaser on its tail never killed it in 40 s and followed it to 3.6 km.
     * Now: level breaks into the attack after 1 s, at most one per 4 s, level reversals.
     */
    @Test public void aChaserOnItsTailGetsTheKillAndTheFightStaysLow() {
        for (float heading = 0; heading < 360f; heading += 90f) {
            float[] r = chaseFromItsTail(heading);
            System.out.printf("chased from its tail (heading %.0f): killed after %.1f s, %.0f breaks, highest %.0f m%n", heading, r[0], r[2], r[1]);
            assertTrue("killed within 12 s: " + r[0], r[0] < 12f);
            assertTrue("broke at least once", r[2] >= 1f);
            assertTrue("stayed under the ceiling's band (500 m): " + r[1], r[1] < 600f);
        }
    }

    @Test public void itsBreakIsALevelTurnTowardThePlayer() {
        for (int side = -1; side <= 1; side += 2) {
            arena();
            board(new Vector3(60f * side, 300, 300), new Vector3(0, 0, -1), LIVE_CRUISE);   // behind, off to one side
            Dogfight.Target g = pursuerAt(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
            int steps = 0;
            while (g.body.state != Pursuer.BREAK && steps++ < 200) step(false);
            assertEquals(Pursuer.BREAK, g.body.state);
            assertEquals("turns toward the player's side", side, g.body.breakSide);
            float alt0 = g.body.body.altitude, lo = alt0, hi = alt0;
            Vector3 v0 = new Vector3(g.body.body.vel).nor();
            while (g.body.state == Pursuer.BREAK) {
                step(false);
                lo = Math.min(lo, g.body.body.altitude);
                hi = Math.max(hi, g.body.body.altitude);
            }
            float turned = Math.signum(new Vector3(v0).crs(g.body.body.vel).y) * -1f;   // + = right
            System.out.printf("break to the %s: height %.0f..%.0f m from %.0f%n", side > 0 ? "right" : "left", lo, hi, alt0);
            assertEquals("turned toward the player", (float) side, turned, 0f);
            assertTrue("level: within 40 m, " + lo + ".." + hi, hi - alt0 < 40f && alt0 - lo < 40f);
        }
    }

    @Test public void itBreaksAtMostOncePerCooldown() {
        arena();
        board(new Vector3(0, 300, 300), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        float lastEnd = -1, time = 0;
        int last = -1;
        for (; time < 20f; time += DT) {
            // Teleport the player to 300 m behind it every step: always on its tail.
            Vector3 back = new Vector3(g.body.body.vel).nor();
            board(new Vector3(g.pos).mulAdd(back, -300f), back, LIVE_CRUISE);
            step(false);
            int s = g.body.state;
            if (s == Pursuer.BREAK && last != Pursuer.BREAK && lastEnd >= 0)
                assertTrue("next break " + (time - lastEnd) + " s after the last", time - lastEnd >= Pursuer.BREAK_COOLDOWN + Pursuer.TAIL_TIME - 0.1f);
            if (s != Pursuer.BREAK && last == Pursuer.BREAK) lastEnd = time;
            last = s;
        }
        assertTrue("broke more than once in 20 s", lastEnd > 0);
    }

    @Test public void aPlayerOvershootingFromBehindDoesNotMakeItExtend() {
        arena();
        board(new Vector3(0, 300, 200), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, 0), new Vector3(0, 0, -1), 200f);
        boolean extended = false;
        for (int i = 0; i < 50; i++) { step(false); extended |= g.body.state == Pursuer.EXTEND; }   // player passes it at 120 m/s closing
        assertFalse(extended);
    }

    // ---- Waves -----------------------------------------------------------------------------------

    @Test public void wavesOfOneTwoThreeThenCleared() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        for (int wave = 1; wave <= 3; wave++) {
            int guard = 0;
            while (df.pursuersAlive() == 0 && guard++ < 400) step(false);
            assertEquals(wave, df.wave);
            assertEquals("wave " + wave + " has " + wave, wave, df.pursuersAlive());
            for (Dogfight.Target g : df.targets) {
                if (g.kind != Dogfight.PURSUER) continue;
                assertEquals("spawned 2 km out", t.pursuerSpawnDistance, g.pos.dst(new Vector3(b.pos.x, g.pos.y, b.pos.z)), 60f);
                g.hp = 0; g.alive = false;   // as if shot
            }
            step(false);
        }
        assertTrue(df.cleared);
    }

    @Test public void dyingRestartsTheSameWave() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        step(false);
        for (Dogfight.Target g : df.targets) { g.alive = false; }
        for (int i = 0; i < 240 && df.wave < 2; i++) step(false);
        for (int i = 0; i < 240 && df.pursuersAlive() < 2; i++) step(false);
        assertEquals(2, df.wave);
        df.die(b.pos);
        for (int i = 0; i < 200 && !df.takeRespawn(); i++) step(false);
        step(false);
        assertEquals("same wave", 2, df.wave);
        assertEquals("fresh pursuers", 2, df.pursuersAlive());
        assertEquals(t.playerHp, df.hp, 1e-4f);
    }

    // ---- Hostility (round 5) --------------------------------------------------------------------

    /** The pilot reads the player's turn from the same 0.35 s-late percept, and carries them along it. */
    @Test public void itPerceivesThePlayersTurn() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        turnDegPerS = 50f;
        for (int i = 0; i < 90; i++) step(false);
        Vector3 pos = new Vector3(), vel = new Vector3(), turn = new Vector3();
        df.percept(t.pursuerReaction, pos, vel, turn);
        assertEquals("turn rate", 50f, turn.len() * MathUtils.radDeg, 0.5f);
        assertEquals("carried along the turn to where they are now", 0f, pos.dst(b.pos), 2f);
        assertEquals(0f, vel.dst(b.vel), 2f);
    }

    /**
     * Designer (2026-12-08): pursuers should turn into you. Its lead follows the player's turn and
     * its steering leads its own lag along it, so a gentle turn no longer spoils its aim: held 400 m
     * behind a 30 deg/s circle it is on a firing solution most of the time, and hits. Before: its
     * nose sat 7.5 deg behind the lead, a solution 0.4% of the time, no hits.
     */
    @Test public void aGentleTurnNoLongerSpoilsItsAim() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        turnDegPerS = 30f;
        Dogfight.Target g = pursuerAt(new Vector3(b.pos).mulAdd(b.fwd, -400f), new Vector3(b.fwd), 275f);
        int on = 0, n = 0;
        float minRoll = 999f, maxRoll = -999f, damage = 0f;
        for (int i = 0; i < 600; i++) {
            step(false);
            damage += t.playerHp - df.hp;
            df.hp = t.playerHp;
            if (i < 180) continue;   // settled into the turn
            n++;
            if (g.body.leadOffDeg >= 0f && g.body.leadOffDeg <= t.pursuerFireCone) on++;
            float roll = g.body.body.rollAngle() * MathUtils.radDeg;
            minRoll = Math.min(minRoll, roll);
            maxRoll = Math.max(maxRoll, roll);
        }
        System.out.printf("30 deg/s circle, 400 m ahead of it: on a firing solution %.0f%% of 7 s, roll %.0f..%.0f deg, %.0f damage%n",
                100f * on / n, minRoll, maxRoll, damage);
        assertTrue("on a solution most of the time", on > 0.5f * n);
        assertTrue("it hits", damage > 0f);
        assertTrue("holds its bank (rolled right round before the damping)", minRoll > 50f && maxRoll < 130f);
    }

    /** After a head-on pass it missed it extends only EXTEND_TIME (0.8 s, was 2) before turning back in. */
    @Test public void itTurnsBackSoonAfterAPass() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(40, 300, -1200), new Vector3(0, 0, 1), 275f);
        int extendSteps = 0;
        boolean extended = false;
        for (int i = 0; i < 600; i++) {
            if (g.pos.dst(b.pos) < 250f) turnDegPerS = 86f;   // a late break: its ram misses
            step(false);
            assertFalse("rammed", df.dead);
            if (g.body.state == Pursuer.EXTEND) { extended = true; extendSteps++; }
            else if (extended) break;
        }
        assertTrue(extended);
        assertEquals(Pursuer.EXTEND_TIME, extendSteps * DT, 2 * DT);
    }

    // ---- Ramming -------------------------------------------------------------------------------

    /**
     * One fight: the player flies straight at `speed` from the origin along -z (breaking into a
     * level turn at `breakDeg` deg/s once it is within `breakAt` m, 0 = never; then only that pass
     * counts), it starts `range` m off at `bearingDeg` from the player's nose (`dy` m above), nose
     * on them, at cruise. Only a ram ends it (gun damage is undone). Seconds to the ram, or -1.
     */
    float ramTime(float speed, float bearingDeg, float range, float dy, float breakAt, float breakDeg, float seconds) {
        setUp();
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), speed);
        Vector3 at = new Vector3(MathUtils.sinDeg(bearingDeg) * range, 300 + dy, -MathUtils.cosDeg(bearingDeg) * range);
        Dogfight.Target g = pursuerAt(at, new Vector3(b.pos).sub(at).nor(), 275f);
        turnDegPerS = 0f;
        boolean closed = false;
        for (float time = 0; time < seconds; time += DT) {
            if (breakAt > 0f && g.pos.dst(b.pos) < breakAt) turnDegPerS = breakDeg;
            step(false);
            if (df.dead) return time;
            if (!g.alive) return -1f;
            df.hp = t.playerHp;
            float r = g.pos.dst(b.pos);
            if (r < 100f) closed = true;
            else if (closed && breakAt > 0f && r > 200f) return -1f;   // the pass it broke out of is over
        }
        return -1f;
    }

    /**
     * Designer 2026-12-08: "if I'm stationary they still fly past me". A slow player (60 m/s, as
     * near stationary as the board flies) is rammed from wherever it starts, 1.5 km off. Before:
     * 0 of 12 (it sidestepped to pass 25 m off).
     */
    @Test public void aSlowPlayerIsRammedFromAnyBearing() {
        int hit = 0;
        for (float brg = 0f; brg < 360f; brg += 30f) if (ramTime(60f, brg, 1500f, 40f, 0f, 0f, 20f) >= 0) hit++;
        System.out.printf("slow 60 m/s player, it 1.5 km off at any bearing: %d of 12 rammed%n", hit);
        assertEquals(12, hit);
    }

    /**
     * A player at cruise flying on with it ahead (within 30 deg of the nose, 60 m above or below)
     * is rammed head-on, ~2.5-3 s in. Before: 0 of 14. The two it misses come from 60 m below 20
     * deg off and skim ~0.4 m over its back (its roll-then-pull steering still swinging ~6 m of
     * sideways error out in the last 0.6 s); the 4 m capsule the ram test was before counted them.
     * Further round it can't meet a player 45 m/s faster than it, and its guns fight that.
     */
    @Test public void aPlayerFlyingOnTowardItIsRammed() {
        int hit = 0;
        for (float brg = -30f; brg <= 30f; brg += 10f)
            for (float dy : new float[]{-60f, 60f}) if (ramTime(LIVE_CRUISE, brg, 1500f, dy, 0f, 0f, 20f) >= 0) hit++;
        System.out.printf("cruise, it within 30 deg of the nose: %d of 14 rammed%n", hit);
        assertTrue("rammed " + hit + " of 14", hit >= 12);
    }

    /**
     * Designer 2026-12-08: "even going 100 m/s the pursuers fail to ram". The player in the game's
     * own flight model, on the globe, held near `hold` m/s on the throttle and keeping their nose on
     * the pursuer as it was `lagSteps` steps ago (how a player lines up a shot), it starting 1.5 km
     * off at `bearingDeg`, 40 m above, nose on them. True if it rams them on that first pass.
     */
    boolean aimingPlayerRammed(float hold, float bearingDeg, int lagSteps) {
        setUp();
        onTheGlobe();
        arena();
        Vector3 start = world.planet.pointAbove(new Vector3(0, 1, 0), 400f, new Vector3());
        board(start, new Vector3(0, 0, -1), hold);
        Vector3 at = new Vector3(MathUtils.sinDeg(bearingDeg) * 1500f, start.y + 40f, start.z - MathUtils.cosDeg(bearingDeg) * 1500f);
        Dogfight.Target g = pursuerAt(at, new Vector3(b.pos).sub(at).nor(), 275f);
        BoardInput in = new BoardInput();
        Vector3[] seen = new Vector3[lagSteps + 1];
        for (int i = 0; i < seen.length; i++) seen[i] = new Vector3(g.pos);
        Vector3 d = new Vector3();
        float closest = Float.MAX_VALUE;
        for (int step = 0; step < 20 * 60; step++) {
            seen[step % seen.length].set(g.pos);   // the oldest slot is next: lagSteps old
            d.set(seen[(step + 1) % seen.length]).sub(b.pos).nor();
            float dx = d.dot(b.right), dy = d.dot(b.up), dz = d.dot(b.fwd);
            float off = (float) Math.atan2(Math.sqrt(dx * dx + dy * dy), dz);
            float roll = (float) Math.atan2(dx, dy) * MathUtils.clamp(off / (5f * MathUtils.degRad), 0f, 1f);
            in.clear();
            in.thrust = b.speed < hold;
            in.mouseDx = MathUtils.clamp(3f * roll * MathUtils.radDeg * DT / t.mouseRollSens, -6f, 6f);
            in.mouseDy = MathUtils.clamp(3f * (float) Math.atan2(dy, dz) * MathUtils.radDeg * DT / t.mousePitchSens, -6f, 6f);
            b.step(in, t, DT);
            assertFalse("the aiming player crashed", b.crashed);
            df.step(b, false, t, DT);
            df.clearEvents();
            if (df.dead) return true;
            if (!g.alive) return false;
            df.hp = t.playerHp;
            float r = g.pos.dst(b.pos);
            closest = Math.min(closest, r);
            if (closest < 100f && r > 400f) return false;   // the pass is over
        }
        return false;
    }

    /**
     * A 100 m/s player keeping their nose on it is rammed: it commits to the ram and then reads
     * them pursuerRamReaction (0.1 s) late. At pursuerReaction (0.35 s) it missed them 11 of 12 by
     * 5-9 m: in the last 0.3 s the player's aim turns them 30-40 deg/s, which it saw as ~5.
     * Lined up with a human's 0.2 s lag the aim still loses it only a pass or two.
     */
    @Test public void aSlowPlayerAimingAtItIsRammed() {
        int instant = 0, lagged = 0;
        for (float brg = 0f; brg < 360f; brg += 30f) {
            if (aimingPlayerRammed(100f, brg, 0)) instant++;
            if (aimingPlayerRammed(100f, brg, 12)) lagged++;
        }
        System.out.printf("100 m/s player aiming at it, rammed of 12: aim instant %d, aim 0.2 s late %d%n", instant, lagged);
        assertEquals(12, instant);
        assertTrue("aim 0.2 s late: " + lagged, lagged >= 10);
    }

    /**
     * Designer: "charging into one head on should definitely be a poor decision". A player who
     * turns into it (nose held on it, turning at up to 60 deg/s) is rammed in most fights. Before:
     * 1 in 69 merges (it sidestepped); with the steering's turn lead kept while ramming, 3 of 20.
     */
    @Test public void chargingOneHeadOnIsFatal() {
        int rams = 0;
        for (int seed = 0; seed < 20; seed++) {
            setUp();
            arena();
            MathUtils.random.setSeed(seed);
            board(new Vector3(0, 300, 0), new Vector3(MathUtils.random(-1f, 1f), 0, -1).nor(), LIVE_CRUISE);
            float ang = MathUtils.random(360f);
            Vector3 at = new Vector3(MathUtils.cosDeg(ang) * 1000, 300, MathUtils.sinDeg(ang) * 1000);
            Dogfight.Target g = pursuerAt(at, new Vector3(b.pos).sub(at).nor(), 275f);
            for (int i = 0; i < 60 * 30; i++) {
                Vector3 d = new Vector3(g.body.body.pos).sub(b.pos).nor();
                turnDegPerS = MathUtils.clamp(3f * MathUtils.atan2(d.dot(b.right), d.dot(b.fwd)) * MathUtils.radDeg, -60f, 60f);
                step(false);
                if (df.dead) { rams++; break; }
                if (!g.alive) break;
                df.hp = t.playerHp;   // only rams end it
            }
        }
        System.out.printf("charging it: rammed in %d of 20 fights of up to 30 s%n", rams);
        assertTrue("most charges end in a ram: " + rams, rams >= 15);
    }

    /**
     * What beats a ram: a late break, or a turn harder than its own. Committed, it reads the
     * player 0.1 s late (pursuerRamReaction) and turns at 60 deg/s. Head-on at 183 m/s (closing ~460 m/s), a 45 deg/s break from
     * 700 m is followed round; from 400 m (~0.9 s out) it slips the pass. An 86 deg/s break (out-
     * turning it) is never rammed, however early.
     */
    @Test public void aLateBreakOrAHarderTurnDodgesTheRam() {
        int none = 0, early = 0, late = 0, hard = 0;
        for (float off = -30f; off <= 30f; off += 15f) {
            float brg = off * 0.1f;
            if (ramTime(183f, brg, 2500f, off, 0f, 0f, 20f) >= 0) none++;
            if (ramTime(183f, brg, 2500f, off, 700f, 45f, 20f) >= 0) early++;
            if (ramTime(183f, brg, 2500f, off, 400f, 45f, 20f) >= 0) late++;
            if (ramTime(183f, brg, 2500f, off, 700f, 86f, 20f) >= 0) hard++;
        }
        System.out.printf("head-on at 183 m/s, rammed of 5: holding on %d; 45 deg/s break at 700 m %d, at 400 m %d; 86 deg/s at 700 m %d%n",
                none, early, late, hard);
        assertEquals("holding on", 5, none);
        assertTrue("an early break within its turn is followed", early >= 4);
        assertEquals("a late break slips it", 0, late);
        assertEquals("out-turning it", 0, hard);
    }

    /**
     * A pursuer that flies into the player kills them, and goes down itself. Head-on at cruise the
     * two close at ~595 m/s, 10 m a step, wider than the contact (the drawn hunter + board 1 m), so
     * the check is swept: here they start 8 m apart and are past each other after one step.
     */
    @Test public void aPursuerFlyingIntoThePlayerKillsThem() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(0, 300, -8), new Vector3(0, 0, 1), 275f);
        step(false);
        assertTrue("passed through each other", b.pos.z < g.body.body.pos.z);
        assertTrue("player down", df.dead);
        assertEquals(Dogfight.DOWN_RAM, df.downCause);
        assertFalse("pursuer down too", g.alive);
        assertEquals(1, df.pursuerCrashes);
        assertEquals("not a kill", 0, df.pursuerKills);
    }

    /** The same pass 9 m to the side misses (the drawn halo reaches 7.05 m from its axis, the board 1 m). */
    @Test public void aCloseMissIsNotARam() {
        arena();
        board(new Vector3(0, 300, 0), new Vector3(0, 0, -1), LIVE_CRUISE);
        Dogfight.Target g = pursuerAt(new Vector3(9, 300, -8), new Vector3(0, 0, 1), 275f);
        step(false);
        step(false);
        assertFalse(df.dead);
        assertTrue(g.alive);
    }

    /**
     * The ram test is the drawn hunter (Meshes.hunter): the hull's nose 9 m ahead and tail 5 m
     * behind, 5 m half-wide and 3 m half-tall at its waist, the 6.5 m halo, and no further (the
     * board 1 m round). The 4 m capsule before it missed a board grazing the hull's side or
     * through the halo, and hit one 4.5 m over its back.
     */
    @Test public void ramReachesTheDrawnBody() {
        Vector3 c = new Vector3(), fwd = new Vector3(0, 0, -1), up = new Vector3(0, 1, 0);
        float R = Dogfight.RAM_BOARD;
        Vector3 nose = new Vector3(0, 0, -Pursuer.NOSE - R + 0.05f), past = new Vector3(0, 0, -Pursuer.NOSE - R - 0.2f);
        assertTrue("nose", Dogfight.rams(nose, nose, c, c, fwd, up));
        assertFalse("past the nose", Dogfight.rams(past, past, c, c, fwd, up));
        assertTrue("tail", Dogfight.rams(new Vector3(0, 0, 5.5f), new Vector3(0, 0, 5.5f), c, c, fwd, up));
        assertFalse("past the tail", Dogfight.rams(new Vector3(0, 0, 6.2f), new Vector3(0, 0, 6.2f), c, c, fwd, up));
        Vector3 side = new Vector3(Pursuer.HULL_W + R - 0.05f, 0, -Pursuer.HULL_AHEAD);
        assertTrue("grazing the hull's side", Dogfight.rams(side, side, c, c, fwd, up));
        Vector3 halo = new Vector3(0, Pursuer.HALO_R + Pursuer.HALO_TUBE + R - 0.05f, 0);
        assertTrue("through the halo", Dogfight.rams(halo, halo, c, c, fwd, up));
        Vector3 over = new Vector3(0, Pursuer.HULL_H + R + 0.5f, -Pursuer.HULL_AHEAD);
        assertFalse("over its back, inside the halo", Dogfight.rams(over, over, c, c, fwd, up));
        Vector3 beside = new Vector3(Pursuer.HALO_R + Pursuer.HALO_TUBE + R + 0.2f, 0, 0);
        assertFalse("beside, past the halo", Dogfight.rams(beside, beside, c, c, fwd, up));
        // Swept: both move 10 m along x in the same step, side by side 3 m apart: no closing, a hit.
        assertTrue("flying alongside, overlapping", Dogfight.rams(new Vector3(0, 2, 0), new Vector3(10, 2, 0), c, new Vector3(10, 0, 0), fwd, up));
        // Crossing: the board sweeps through the hunter within one step, from outside the halo to outside it.
        assertTrue("crossing", Dogfight.rams(new Vector3(-9, 0, 2), new Vector3(9, 0, 2), c, c, fwd, up));
        // Head-on at 600 m/s closing: 10 m a step, from ahead of the nose to behind the tail.
        assertTrue("head-on in one step", Dogfight.rams(new Vector3(0, 1, -12), new Vector3(0, 1, 8), c, c, fwd, up));
    }

    // ---- Avoid -----------------------------------------------------------------------------------

    /**
     * Brief: chases low through pillars end in a crash under 10% of the time. The player (who can't
     * crash here) flies 40 m up through the game's own pillar field at cruise, weaving; the
     * pursuer starts 600 m behind at 150 m.
     */
    @Test public void chasesThroughPillarsRarelyEndInACrash() {
        int chases = 0, crashes = 0;
        for (int seed = 0; seed < 30; seed++) {
            world = new SkyWorld(7L, new Planet().set(0));
            df = new Dogfight(world, t);
            float az = seed * 12f;
            Vector3 dir = new Vector3(0, 0, -1).rotate(new Vector3(0, 1, 0), az);
            board(new Vector3(0, 40, 0), dir, LIVE_CRUISE);
            Dogfight.Target g = pursuerAt(new Vector3(b.pos).mulAdd(dir, -600f).add(0, 110, 0), dir, LIVE_CRUISE);
            chases++;
            for (float time = 0; time < 20f && g.alive; time += DT) {
                turnDegPerS = 40f * (float) Math.sin(time * 0.8f + seed);
                step(false);
                b.pos.y = 40f;
                b.vel.y = 0f;
            }
            turnDegPerS = 0;
            if (df.pursuerCrashes > 0) crashes++;
        }
        System.out.printf("low chases through pillars: %d of %d pursuers crashed%n", crashes, chases);
        assertTrue("under 10%: " + crashes + "/" + chases, crashes < 0.1f * chases);
    }

    // ---- On the game's globe -------------------------------------------------------------------

    /** As aGentleTurnNoLongerSpoilsItsAim, 300 m over the globe's hills near the spawn. */
    /** The same rams on the game's globe (hills, curved up): a slow player 400 m over the spawn, it 1.5 km off. */
    @Test public void onTheGlobeASlowPlayerIsRammed() {
        int hit = 0;
        for (float brg = 0f; brg < 360f; brg += 90f) {
            setUp();
            onTheGlobe();
            arena();
            holdAlt = 400f;
            board(world.planet.pointAtPolar(0f, 0f, holdAlt, new Vector3()), new Vector3(0, 0, -1), 60f);
            Vector3 off = new Vector3(b.fwd).rotate(b.localUp, brg);
            Vector3 dir = new Vector3(b.pos).mulAdd(off, 1500f).sub(world.planet.centre).nor();
            Vector3 at = world.planet.pointAbove(dir, holdAlt + 40f, new Vector3());
            Dogfight.Target g = pursuerAt(at, new Vector3(b.pos).sub(at).nor(), 275f);
            for (float time = 0; time < 20f; time += DT) {
                step(false);
                if (df.dead) { hit++; break; }
                if (!g.alive) break;
                df.hp = t.playerHp;
            }
        }
        holdAlt = Float.NaN;
        System.out.printf("globe, slow 60 m/s player, it 1.5 km off: %d of 4 rammed%n", hit);
        assertEquals(4, hit);
    }

    @Test public void onTheGlobeAGentleTurnIsStillUnderItsGuns() {
        onTheGlobe();
        arena();
        holdAlt = 300f;
        board(world.planet.pointAtPolar(0f, 0f, holdAlt, new Vector3()), new Vector3(0, 0, -1), LIVE_CRUISE);
        turnDegPerS = 30f;
        Vector3 behind = new Vector3(b.pos).mulAdd(b.fwd, -400f).sub(world.planet.centre).nor();
        Dogfight.Target g = pursuerAt(world.planet.pointAbove(behind, holdAlt, new Vector3()), new Vector3(b.fwd), 275f);
        int on = 0, n = 0;
        float damage = 0f;
        for (int i = 0; i < 600; i++) {
            step(false);
            damage += t.playerHp - df.hp;
            df.hp = t.playerHp;
            if (i < 180) continue;
            n++;
            if (g.body.leadOffDeg >= 0f && g.body.leadOffDeg <= t.pursuerFireCone) on++;
        }
        System.out.printf("globe, 30 deg/s circle, 400 m ahead of it: on a firing solution %.0f%% of 7 s, %.0f damage%n", 100f * on / n, damage);
        assertTrue("on a solution most of the time", on > 0.5f * n);
        assertTrue("it hits", damage > 0f);
    }

    /** As chasesThroughPillarsRarelyEndInACrash, through the globe's own pillars and over its hills. */
    @Test public void onTheGlobeChasesThroughPillarsRarelyEndInACrash() {
        int chases = 0, crashes = 0;
        for (int seed = 0; seed < 30; seed++) {
            setUp();
            onTheGlobe();
            world = new SkyWorld(7L, new Planet().set(t.planetRadius, t.terrainRelief));
            df = new Dogfight(world, t);
            holdAlt = 40f;
            float az = seed * 12f * MathUtils.degRad;
            Vector3 start = world.planet.pointAtPolar(0f, 0f, holdAlt, new Vector3());
            Vector3 dir = world.planet.pointAtPolar(50f, az, holdAlt, new Vector3()).sub(start).nor();
            board(start, dir, LIVE_CRUISE);
            Vector3 behind = world.planet.pointAtPolar(-600f, az, 150f, new Vector3());
            Dogfight.Target g = pursuerAt(behind, dir, LIVE_CRUISE);
            chases++;
            for (float time = 0; time < 20f && g.alive; time += DT) {
                turnDegPerS = 40f * (float) Math.sin(time * 0.8f + seed);
                step(false);
            }
            turnDegPerS = 0;
            if (df.pursuerCrashes > 0) crashes++;
        }
        System.out.printf("globe, low chases through pillars: %d of %d pursuers crashed%n", crashes, chases);
        assertTrue("under 10%: " + crashes + "/" + chases, crashes < 0.1f * chases);
    }
}
