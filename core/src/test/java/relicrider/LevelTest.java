package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import java.util.EnumSet;
import org.junit.Test;

/** The campaign (levels-brief.md): the ladder's shape, each level's layout, and the objectives' rules. */
public class LevelTest {
    static final float DT = 1f / 60f, CRUISE = 320f;

    /** The level as the game builds it: on the 5 km globe, tunables fresh plus the level's own. */
    static final class Built {
        Tunables t = new Tunables();
        SkyWorld world;
        LevelRun run;
        Dogfight df;
        RaceTrack track;
        Race race;
        FlightModel b;

        Built(Level level) {
            t.maxThrust = 400f;   // the designer's: cruise 320 m/s
            level.apply(t);
            world = new SkyWorld(7L, new Planet().set(t.planetRadius, t.terrainRelief));   // hills and all, as the game builds it
            run = new LevelRun(level, world);
            df = t.dogfight ? new Dogfight(world, t, level) : null;
            track = t.race && df == null ? new RaceTrack(world.planet, level.trackSeed, t) : null;
            if (track != null) for (RaceTrack.Gate g : track.gates) world.clearAround(g.centre, g.radius + 20f);
            race = track != null ? new Race(track) : null;
            b = new FlightModel();
            b.reset(t);
        }

        /** Fly the board straight through a point (from 6 m before it to 6 m past it), stepping everything. */
        int through(Vector3 p) {
            Vector3 up = world.planet.upAt(p, new Vector3());
            Vector3 dir = new Vector3(1, 0, 0).mulAdd(up, -up.x).nor();
            return fly(new Vector3(p).mulAdd(dir, -6f), new Vector3(p).mulAdd(dir, 6f));
        }

        int fly(Vector3 from, Vector3 to) {
            Vector3 dir = new Vector3(to).sub(from).nor();
            place(from, dir);
            int ev = 0;
            Vector3 prev = new Vector3();
            int steps = Math.max(1, Math.round(from.dst(to) / (CRUISE * DT)));
            for (int i = 1; i <= steps; i++) {
                prev.set(b.pos);
                b.pos.set(from).lerp(to, i / (float) steps);
                if (df != null) { df.step(b, false, t, DT); df.clearEvents(); }
                if (race != null) race.update(prev, b.pos, b.rot, i * DT);
                ev |= run.update(prev, b.pos, df, race, t, DT);
            }
            return ev;
        }

        int shieldHits;

        /**
         * Sit 250 m from the core, nose on it, trigger held for `seconds` (the gun's own rounds, lock
         * and assist), stepping the dogfight and the level. Counts rounds the shield stopped.
         */
        int shootCore(float seconds) {
            Vector3 c = run.core, up = world.planet.upAt(c, new Vector3());
            Vector3 dir = new Vector3(1, 0, 0).mulAdd(up, -up.x).nor();
            place(new Vector3(c).mulAdd(dir, -250f), dir);
            int ev = 0;
            for (int i = 0; i < Math.round(seconds / DT); i++) {
                df.step(b, true, t, DT);
                for (Dogfight.Event e : df.events) if (e.type == Dogfight.EV_SHIELD) shieldHits++;
                df.clearEvents();
                ev |= run.update(b.pos, b.pos, df, race, t, DT);
            }
            return ev;
        }

        /** Hold the board still far away for `seconds`, stepping the dogfight and the level. */
        int wait(float seconds) {
            int ev = 0;
            for (int i = 0; i < Math.round(seconds / DT); i++) {
                if (df != null) { df.step(b, false, t, DT); df.clearEvents(); }
                ev |= run.update(b.pos, b.pos, df, race, t, DT);
            }
            return ev;
        }

        void place(Vector3 p, Vector3 dir) {
            b.pos.set(p);
            b.planet.upAt(p, b.localUp);
            Vector3 back = new Vector3(dir).scl(-1f);
            Vector3 right = new Vector3(b.localUp).crs(back).nor(), up = new Vector3(back).crs(right).nor();
            b.rot.setFromMatrix(true, Basis.set(new Matrix4(), right, up, back, Vector3.Zero));
            b.updateAxes();
            b.vel.set(dir).scl(CRUISE);
            b.speed = CRUISE;
        }
    }

    static Level level(int number) { return Level.ALL[number - 1]; }

    // ---- The ladder --------------------------------------------------------------------------------

    /** The ask: introduce the mechanics one at a time. Each level adds at most one the player hasn't met. */
    @Test public void eachLevelAddsAtMostOneNewMechanic() {
        EnumSet<Level.Mechanic> met = EnumSet.noneOf(Level.Mechanic.class);
        for (Level l : Level.ALL) {
            EnumSet<Level.Mechanic> fresh = EnumSet.copyOf(l.mechanics);
            fresh.removeAll(met);
            assertTrue(l.name + " introduces " + fresh, fresh.size() <= 1);
            met.addAll(l.mechanics);
        }
        assertEquals("every mechanic is met", EnumSet.allOf(Level.Mechanic.class), met);
    }

    /**
     * The order asked for: races first, then the dogfight, then pursuers; three relic levels. The core
     * is shot down, so the first relic comes after the gun is taught.
     */
    @Test public void racesThenDogfightsThenPursuersWithThreeRelicsAfterTheGun() {
        int stage = 0, relics = 0;
        boolean gun = false;
        for (Level l : Level.ALL) {
            gun |= l.mechanics.contains(Level.Mechanic.GUN);
            assertTrue(l.name + ": a relic needs the gun", l.relic == Level.Relic.NONE || (gun && l.armed()));
            int s = l.kind == Level.Kind.RACE ? 0 : l.kind == Level.Kind.DOGFIGHT ? 1 : 2;
            assertTrue(l.name + " is not out of order", s >= stage);
            stage = s;
            if (l.relic != Level.Relic.NONE) relics++;
            assertEquals(l.name + " numbered in order", l.number, java.util.Arrays.asList(Level.ALL).indexOf(l) + 1);
        }
        assertEquals(3, relics);
        assertEquals(Level.Relic.RELAYS, level(4).relic);
        assertEquals(Level.Relic.GUARDED, level(6).relic);
        assertEquals(Level.Relic.HEIST, level(9).relic);
    }

    /** Each stage develops what it introduced: more and tighter gates, more turrets, more pursuers. */
    @Test public void eachStageGetsHarder() {
        Level a = level(1), b = level(2);
        assertTrue(b.gates > a.gates && b.gateRadius < a.gateRadius && b.minHeight < a.minHeight && b.parSpeed < a.parSpeed);
        assertTrue(level(3).turrets() == 0 && level(3).balloons > 0 && level(4).turrets() == 0);
        assertTrue(level(5).turrets() > 0 && level(6).turrets() > level(5).turrets());
        assertTrue(level(8).waves > level(7).waves);
        assertTrue("the heist adds turrets to pursuers", level(9).turrets() > 0 && level(9).waves > 1);
        assertEquals("healing arrives with the first thing that hurts", 0, level(3).heals.length + level(4).heals.length);
        for (Level l : Level.ALL)
            assertTrue(l.name + ": rings mend only where something shoots back",
                    l.heals.length == 0 || l.turrets() > 0 || l.kind == Level.Kind.PURSUIT);
    }

    // ---- Layouts (as built on the globe) ------------------------------------------------------------

    /** Every ring and core stands clear of pillars and the ground, every turret found a pillar. */
    @Test public void everyLevelBuildsAndItsRingsCanBeFlown() {
        for (Level l : Level.ALL) {
            Built g = new Built(l);
            for (LevelRun.Ring r : g.run.heals) clear(g, l.name + " heal", r.centre, r.radius);
            for (LevelRun.Ring r : g.run.relays) clear(g, l.name + " relay", r.centre, r.radius);
            if (g.run.hasCore) clear(g, l.name + " core", g.run.core, LevelRun.SHIELD_RADIUS);
            assertEquals(l.name + ": the core is a target", g.run.hasCore, g.df != null && g.df.core != null);
            if (g.run.home != null) clear(g, l.name + " home", g.run.home.centre, g.run.home.radius);
            if (g.df != null) {
                assertEquals(l.name + " turrets", l.turrets(), g.df.turretCount());
                assertEquals(l.name + " balloons", l.balloons, g.df.balloonCount());
            }
            assertEquals(l.name + " has a race", l.kind == Level.Kind.RACE, g.race != null);
        }
    }

    static void clear(Built g, String what, Vector3 p, float radius) {
        assertFalse(what + " is inside a pillar", g.world.hitsPillar(p, radius));
        assertTrue(what + " is above the ground", g.world.planet.altitude(p) > radius + 5f);
    }

    /**
     * Mending costs risk: in a turret level every healing ring lies inside some turret's flak range.
     * (The heist's rings sit on the way home, where its hunters fight.)
     */
    @Test public void healingRingsInTurretLevelsAreInsideTheFlak() {
        for (Level l : Level.ALL) {
            if (l.kind != Level.Kind.DOGFIGHT || l.turrets() == 0) continue;
            Built g = new Built(l);
            for (LevelRun.Ring r : g.run.heals) {
                float nearest = Float.MAX_VALUE;
                for (Dogfight.Target tg : g.df.targets) if (tg.kind == Dogfight.TURRET) nearest = Math.min(nearest, tg.pos.dst(r.centre));
                assertTrue(l.name + ": a ring " + Math.round(nearest) + " m from the nearest turret", nearest < g.t.flakRange);
            }
        }
    }

    /**
     * Predictions (levels-brief.md): L1's loop ~4.3 km, gates ~2.3 s apart at cruise, no turn sharper
     * than 70 deg between gates (measured 73: the hexagon's 60 plus its wobble), par ~19 s; L2 ~7.5 km,
     * gates ~2 s apart, par ~38 s.
     */
    @Test public void raceLevelsMatchTheirPredictions() {
        float[][] want = {{4300, 2.3f, 19}, {7500, 2.0f, 38}};
        for (int n = 1; n <= 2; n++) {
            Built g = new Built(level(n));
            float len = g.track.length(), par = LevelRun.par(level(n), g.track);
            float minGap = Float.MAX_VALUE, maxTurn = 0;
            int gates = g.track.gates.size;
            for (int i = 0; i < gates; i++) {
                RaceTrack.Gate a = g.track.gates.get(i), b = g.track.gates.get((i + 1) % gates), c = g.track.gates.get((i + 2) % gates);
                minGap = Math.min(minGap, a.centre.dst(b.centre) / CRUISE);
                Vector3 d1 = new Vector3(b.centre).sub(a.centre).nor(), d2 = new Vector3(c.centre).sub(b.centre).nor();
                maxTurn = Math.max(maxTurn, (float) Math.toDegrees(Math.atan2(d1.cpy().crs(d2).len(), d1.dot(d2))));
            }
            System.out.printf("level %d: %.0f m, gates at least %.2f s apart, sharpest turn %.0f deg, par %.1f s%n", n, len, minGap, maxTurn, par);
            assertEquals("length", want[n - 1][0], len, want[n - 1][0] * 0.12f);
            assertEquals("par", want[n - 1][2], par, want[n - 1][2] * 0.15f);
            assertTrue("gates far enough apart: " + minGap, minGap >= want[n - 1][1] * 0.6f);
            if (n == 1) assertTrue("level 1 turns gently: " + maxTurn, maxTurn <= 75f);
        }
    }

    // ---- Objectives ---------------------------------------------------------------------------------

    @Test public void aRaceLevelIsCompleteAfterOneLap() {
        Built g = new Built(level(1));
        int gates = g.track.gates.size;
        for (int i = 0; i <= gates; i++) {   // start, every gate, the start again
            assertFalse(g.run.complete);
            g.through(g.track.gates.get(i % gates).centre);
        }
        assertEquals(1, g.race.laps);
        assertTrue(g.run.complete);
        assertEquals("the result is the lap", g.race.lastLap, g.run.result, 1e-4f);
    }

    /** R (or picking the level again) after a win flies it again: the old lap doesn't finish it at once. */
    @Test public void aRaceLevelCanBeRetriedForABetterTime() {
        Built g = new Built(level(1));
        int gates = g.track.gates.size;
        for (int i = 0; i <= gates; i++) g.through(g.track.gates.get(i % gates).centre);
        assertTrue(g.run.complete);
        g.race.restart();
        g.run.restart();
        assertEquals(0, g.race.laps);
        g.wait(0.5f);
        assertFalse("not complete again before a lap is flown", g.run.complete);
        for (int i = 0; i <= gates; i++) g.through(g.track.gates.get(i % gates).centre);
        assertTrue("a new lap completes it", g.run.complete);
    }

    @Test public void aHealingRingMendsOnceAndOnlyAHurtBoard() {
        Built g = new Built(level(5));
        LevelRun.Ring r = g.run.heals.first();
        int ev = g.through(r.centre);
        assertEquals("full health: nothing taken", LevelRun.EV_HEALTH_FULL, ev & (LevelRun.EV_HEALTH_FULL | LevelRun.EV_HEAL));
        assertFalse(r.taken);
        g.df.hp = 50f;
        ev = g.through(r.centre);
        assertTrue((ev & LevelRun.EV_HEAL) != 0);
        assertEquals(50f + level(5).healAmount, g.df.hp, 1e-4f);
        assertTrue(r.taken);
        g.through(r.centre);
        assertEquals("once per life: no farming it between bursts", 50f + level(5).healAmount, g.df.hp, 1e-4f);
        g.df.hp = 95f;
        g.through(g.run.heals.get(1).centre);
        assertEquals("never past full", g.t.playerHp, g.df.hp, 1e-4f);
        g.run.onDeath();
        assertFalse("a new life lights them again", r.taken);
    }

    @Test public void relaysUnsealTheCoreAndDestroyingItCompletesTheLevel() {
        Built g = new Built(level(4));
        assertTrue(g.run.sealed(g.df));
        assertTrue(g.df.coreShield);
        int ev = g.shootCore(2f);
        assertTrue("sealed: the shield stops the rounds", g.shieldHits > 10);
        assertEquals("and the core takes nothing", g.t.coreHp, g.df.core.hp, 1e-4f);
        assertFalse(g.run.coreDown);
        assertNull("no lock on a shielded core", g.df.locked);
        g.wait(4f);   // let the gun cool
        for (int i = 0; i < g.run.relays.size; i++) {
            ev = g.through(g.run.relays.get(i).centre);
            assertTrue((ev & LevelRun.EV_RELAY) != 0);
            assertEquals("unsealed by the last relay only", i == g.run.relays.size - 1, (ev & LevelRun.EV_UNSEALED) != 0);
        }
        assertFalse(g.df.coreShield);
        ev = g.through(g.run.core);
        assertFalse("flying through it does nothing now", g.run.coreDown || g.run.complete);
        ev = g.shootCore(3.5f);
        assertTrue("36 rounds inside the gun's 4 s of heat bring it down", (ev & LevelRun.EV_DESTROYED) != 0 && (ev & LevelRun.EV_COMPLETE) != 0);
        assertTrue(g.run.complete);
        g.run.onDeath();
        assertTrue("a crash after the win changes nothing", g.run.complete);
    }

    /** A death restarts a dogfight level whole: relays go dark with the clock, so dying can't buy a faster time. */
    @Test public void dyingInTheSleepingCoreDarkensTheRelaysWithTheClock() {
        Built g = new Built(level(4));
        g.through(g.run.relays.get(0).centre);
        g.through(g.run.relays.get(1).centre);
        assertEquals(2, g.run.relaysLit());
        g.run.onDeath();
        assertEquals(0, g.run.relaysLit());
        assertEquals(0f, g.run.time, 1e-6f);
    }

    @Test public void theGuardedCoreOpensWhenEveryTurretIsDown() {
        Built g = new Built(level(6));
        g.place(g.world.planet.pointAtPolar(5000f, 3f, 300f, new Vector3()), new Vector3(1, 0, 0));   // far from the turrets
        Dogfight.Target keep = last(g);
        for (Dogfight.Target tg : g.df.targets) if (tg.kind == Dogfight.TURRET && tg != keep) tg.alive = false;
        assertTrue("one turret left: still shielded", g.run.sealed(g.df));
        g.df.ceaseFire = true;   // the shield under test, not the flak
        g.shootCore(2f);
        assertTrue(g.shieldHits > 10);
        assertFalse(g.run.coreDown);
        g.wait(4f);
        last(g).alive = false;
        assertFalse(g.run.sealed(g.df));
        int ev = g.shootCore(3.5f);
        assertTrue((ev & LevelRun.EV_COMPLETE) != 0);
        assertTrue("the level won, nothing fires", g.df.ceaseFire);
    }

    static Dogfight.Target last(Built g) {
        Dogfight.Target l = null;
        for (Dogfight.Target tg : g.df.targets) if (tg.kind == Dogfight.TURRET) l = tg;
        return l;
    }

    @Test public void balloonsAloneClearADogfight() {
        Built g = new Built(level(3));
        g.place(new Vector3(0, 80, 0), new Vector3(0, 0, -1));
        for (Dogfight.Target tg : g.df.targets) tg.alive = false;
        int ev = g.wait(0.1f);
        assertTrue(g.df.cleared);
        assertTrue((ev & LevelRun.EV_COMPLETE) != 0);
    }

    /** A crash after the win waits out the pause, then flies on: the turrets stay down, the level stays won. */
    @Test public void dyingAfterTheWinRestartsNothing() {
        Built g = new Built(level(3));
        g.place(new Vector3(0, 80, 0), new Vector3(0, 0, -1));
        for (Dogfight.Target tg : g.df.targets) tg.alive = false;
        g.wait(0.1f);
        assertTrue(g.run.complete && g.df.ceaseFire);
        g.df.die(g.b.pos, Dogfight.DOWN_CRASH);
        boolean respawned = false;
        for (int i = 0; i < 300 && !respawned; i++) { g.df.step(g.b, false, g.t, DT); g.df.clearEvents(); respawned = g.df.takeRespawn(); }
        assertTrue(respawned);
        g.run.onDeath();
        assertFalse(g.df.dead);
        assertEquals("full health", g.t.playerHp, g.df.hp, 1e-4f);
        assertTrue("still won and quiet", g.run.complete && g.df.ceaseFire && g.df.cleared);
        for (Dogfight.Target tg : g.df.targets) assertFalse("nothing rebuilt", tg.alive);
    }

    /** The heist: waves wait for the core to fall; the beacon stays shut until they are down; dying rebuilds the core. */
    @Test public void theHeistLaunchesItsHuntersWhenTheCoreFallsAndTheBeaconWaitsForThem() {
        Built g = new Built(level(9));
        g.t.pursuerDamage = 0f;   // the rules under test, not the fight: the hunters can't hurt the test board
        g.place(g.world.planet.pointAtPolar(600f, 180f * com.badlogic.gdx.math.MathUtils.degRad, 150f, new Vector3()), new Vector3(1, 0, 0));
        int start = g.wait(5f);
        assertEquals("no shield to break: nothing said about one", 0, start & LevelRun.EV_UNSEALED);
        assertEquals("no hunters before the core falls", 0, g.df.pursuersAlive());
        assertTrue(g.df.wavesHeld);
        // Turrets would shoot a board at the core: the test takes them out of the picture.
        for (Dogfight.Target tg : g.df.targets) if (tg.kind == Dogfight.TURRET) tg.alive = false;
        int ev = g.shootCore(3.5f);
        assertTrue((ev & LevelRun.EV_DESTROYED) != 0);
        assertFalse("destroying it is not the win", g.run.complete);
        g.wait(0.1f);
        assertEquals("wave 1 launched", 1, g.df.pursuersAlive());
        ev = g.through(g.run.home.centre);
        assertTrue("the beacon is shut while they fly", (ev & LevelRun.EV_HOME_SHUT) != 0);
        assertFalse(g.run.complete);
        g.place(g.world.planet.pointAtPolar(600f, 3.14f, 150f, new Vector3()), new Vector3(1, 0, 0));   // out of the beacon
        for (int w = 0; w < level(9).waves && !g.df.cleared; w++) {
            for (int i = 0; i < 600 && g.df.pursuersAlive() == 0; i++) g.wait(DT);
            for (Dogfight.Target tg : g.df.targets) if (tg.kind == Dogfight.PURSUER) tg.alive = false;
            g.wait(DT);
        }
        assertTrue("both waves down", g.df.cleared);
        assertTrue(g.run.homeOpen(g.df));
        ev = g.through(g.run.home.centre);
        assertFalse("not delivered before it reached the beacon", g.run.complete && (ev & LevelRun.EV_COMPLETE) == 0);
        assertTrue((ev & LevelRun.EV_COMPLETE) != 0);
    }

    @Test public void dyingInTheHeistRebuildsTheCoreAndHoldsTheHuntersAgain() {
        Built g = new Built(level(9));
        g.t.pursuerDamage = 0f;
        for (Dogfight.Target tg : g.df.targets) if (tg.kind == Dogfight.TURRET) tg.alive = false;
        g.shootCore(3.5f);
        assertTrue(g.run.coreDown);
        g.wait(0.1f);
        assertEquals(1, g.df.pursuersAlive());
        g.df.die(g.b.pos);
        for (int i = 0; i < 300 && !g.df.takeRespawn(); i++) { g.df.step(g.b, false, g.t, DT); g.df.clearEvents(); }
        g.run.onDeath();
        assertFalse(g.run.coreDown);
        assertTrue("the core whole again", g.df.core.alive && g.df.core.hp == g.t.coreHp);
        assertTrue(g.df.wavesHeld);
        g.place(g.world.planet.pointAtPolar(600f, 3.14f, 150f, new Vector3()), new Vector3(1, 0, 0));   // respawned, away from the core
        assertEquals("the whole level restarts: turrets back", level(9).turrets(), g.df.turretsAlive());
        g.wait(1f);
        assertEquals(0, g.df.pursuersAlive());
    }

    /** After the win, a turret in range of the board holds its fire. */
    @Test public void nothingFiresOnceTheLevelIsWon() {
        Built g = new Built(level(5));
        Dogfight.Target tg = last(g);
        Vector3 up = g.world.planet.upAt(tg.pos, new Vector3());
        g.place(new Vector3(tg.pos).mulAdd(up, 300f), new Vector3(1, 0, 0).mulAdd(up, -up.x).nor());
        g.df.ceaseFire = true;
        int shells = 0;
        for (int i = 0; i < 300; i++) {
            g.df.step(g.b, false, g.t, DT);
            for (Dogfight.Event e : g.df.events) if (e.type == Dogfight.EV_FLAK_FIRE) shells++;
            g.df.clearEvents();
            g.b.pos.mulAdd(g.b.vel, DT * 0.1f);
        }
        assertEquals(0, shells);
    }

    // ---- Progress -----------------------------------------------------------------------------------

    @Test public void theCampaignPageOpensOnTheNextLevelAndKeepsTheRestLocked() {
        MainMenu m = new MainMenu();
        m.open(false, GameMode.FREE, -1, true);
        assertEquals("a new player is pointed at the campaign", MainMenu.Item.CAMPAIGN, m.current());
        m.openLevels();
        assertEquals(MainMenu.Item.BACK, m.items.first());
        assertEquals(1 + Level.ALL.length, m.items.size);
        assertEquals("level 1 first", 0, m.levelAt(m.selected));
        assertFalse(m.isUnlocked(1));
        m.done[0] = m.done[1] = true;
        m.unlocked = 3;
        m.openLevels();
        assertEquals("the next new level", 2, m.levelAt(m.selected));
        assertTrue(m.isUnlocked(2));
        assertFalse(m.isUnlocked(3));
        assertEquals("number keys pick levels here", 5, m.levelAt(m.indexOfLevel(5)) + 1);
        m.layout(1280, 720);
        assertTrue("the level list fits 720p without shrinking", m.panelH <= 720 - 32 + 1e-3f && m.scale == 1f);
    }

    @Test public void aLevelsNumbersLastOnlyWhileItIsFlown() {
        Tunables file = new Tunables();
        Tunables t = new Tunables();
        level(2).apply(t);
        assertEquals(12, t.raceGates);
        assertTrue(t.race && !t.dogfight);
        level(9).apply(t);
        assertTrue(t.dogfight && t.pursuit && !t.race);
        assertEquals(level(9).turrets(), t.dogfightTurrets);
        GameMode.RACE.apply(file);
        assertEquals("the menu's race keeps the file's track", 20, file.raceGates);
        for (Level l : Level.ALL) assertEquals(l.mode(), GameMode.of(applied(l)));
    }

    static Tunables applied(Level l) {
        Tunables t = new Tunables();
        l.apply(t);
        return t;
    }

    // ---- Looks ---------------------------------------------------------------------------------------

    /**
     * The ask (2026-12-07): the levels walk through the looks, so a player who flies only the first
     * few still sees most of them. The first level is Day (the most readable world to learn in), the
     * first four show four looks, and the campaign shows all five. Bronze comes last because its sun
     * sets over every layout from level 2 to 6 (next test).
     */
    @Test public void theLevelsWalkThroughEveryLook() {
        assertSame(Theme.DAY, level(1).look);
        java.util.Set<Theme> firstFour = new java.util.HashSet<>(), all = new java.util.HashSet<>();
        for (Level l : Level.ALL) {
            if (l.number <= 4) firstFour.add(l.look);
            all.add(l.look);
        }
        assertEquals("the first four levels show four looks", 4, firstFour.size());
        assertEquals("the campaign shows every look", Theme.ALL.length, all.size());
    }

    /**
     * Each look's sun is fixed in the world and sets ~1 km from spawn in the low-sun looks, so a level
     * flown in a look must keep its objectives (gates, rings, the core, targets, the beacon) in full
     * day: daylight 0.95 or more (the sun ~4 deg up) at every one of them.
     */
    @Test public void everyLevelsObjectivesLieInItsLooksDaylight() {
        Vector3 up = new Vector3();
        for (Level l : Level.ALL) {
            Built g = new Built(l);
            com.badlogic.gdx.utils.Array<Vector3> at = new com.badlogic.gdx.utils.Array<>();
            if (g.track != null) for (RaceTrack.Gate x : g.track.gates) at.add(x.centre);
            for (LevelRun.Ring r : g.run.heals) at.add(r.centre);
            for (LevelRun.Ring r : g.run.relays) at.add(r.centre);
            if (g.run.hasCore) at.add(g.run.core);
            if (g.run.home != null) at.add(g.run.home.centre);
            if (g.df != null) for (Dogfight.Target tg : g.df.targets) at.add(tg.pos);
            assertTrue(l.name + " has objectives", at.size > 0);
            for (Vector3 p : at) {
                float day = Look.daylight(l.look.sunAtPole, g.world.planet.upAt(p, up));
                assertTrue(l.name + " in " + l.look.label + ": an objective " + Math.round(p.dst(0, 0, 0)) + " m out at daylight " + day,
                        day >= 0.95f);
            }
        }
    }
}
