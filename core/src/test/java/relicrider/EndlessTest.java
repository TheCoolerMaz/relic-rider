package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

/** The endless run (race-brief.md, "Endless run"): the generated track, the combo, and the enemies it calls in. */
public class EndlessTest {
    static final float DT = 1f / 120f;
    Tunables t = new Tunables();

    /** The game's world: the 5 km globe with its hills and scenery (SkyWorld seed 7). */
    SkyWorld gameWorld() { return new SkyWorld(7L, new Planet().set(5000f, 380f)); }

    /** A board just before the gate, flying through its centre along its forward. */
    static FlightModel at(Endless run, RaceTrack.Gate g, float before, Vector3 sideOff, Tunables t) {
        FlightModel b = new FlightModel();
        b.resetTo(t, new Vector3(g.centre).mulAdd(g.forward, -before).add(sideOff), g.forward, 300f);
        return b;
    }

    @Test public void theTrackStaysClearAndKeepsGoingRoundTheGlobe() {
        SkyWorld world = gameWorld();
        Planet planet = world.planet;
        int gates = 0, forced = 0;
        float maxTurn = 0f, minLeg = Float.MAX_VALUE, maxLeg = 0f, lowest = Float.MAX_VALUE, highest = 0f, farthest = 0f;
        int turnsOver = 0;
        Vector3 up = new Vector3(), pole = planet.pointAtPolar(0f, 0f, 0f, new Vector3());
        for (long seed = 1; seed <= 12; seed++) {
            Endless run = new Endless(world, seed, t);
            float far = 0f;
            Vector3 prevFwd = null;
            for (int i = 0; i < 150; i++) {
                RaceTrack.Gate g = run.gate(run.next);
                if (i > 0) {
                    RaceTrack.Gate p = run.gate(run.next - 1);
                    float leg = p.centre.dst(g.centre);
                    minLeg = Math.min(minLeg, leg);
                    maxLeg = Math.max(maxLeg, leg);
                    float clearance = RaceTrack.lowestAlong(planet, p.centre, g.centre);
                    assertTrue("leg " + i + " (seed " + seed + ") dips to " + clearance + " m over the hills", clearance >= t.raceGateRadius + 9f);
                    assertTrue("leg " + i + " (seed " + seed + ") runs through a pillar",
                            world.segmentHitsPillar(p.centre, g.centre, 0f) < 0f || run.forced > 0);
                }
                float h = planet.altitude(g.centre);
                lowest = Math.min(lowest, h);
                highest = Math.max(highest, h);
                assertEquals("gate faces along the horizon", 0f, g.forward.dot(planet.upAt(g.centre, up)), 1e-3f);
                if (prevFwd != null) {
                    float turn = (float) Math.atan2(new Vector3(prevFwd).crs(g.forward).len(), prevFwd.dot(g.forward)) * MathUtils.radDeg;
                    maxTurn = Math.max(maxTurn, turn);
                    if (turn > t.endlessTurn + 20f) turnsOver++;
                }
                prevFwd = new Vector3(g.forward);
                if (run.forced == 0) assertFalse("gate " + i + " (seed " + seed + ") inside a pillar's clearance",
                        world.hitsPillar(g.centre, t.raceGateRadius + Endless.GATE_CLEAR - 0.5f));
                far = Math.max(far, planet.radius * (float) Math.acos(MathUtils.clamp(planet.upAt(g.centre, up).dot(planet.upAt(pole, new Vector3())), -1f, 1f)));
                run.pass(t);
                gates++;
            }
            forced += run.forced;
            farthest = Math.max(farthest, far);
            assertTrue("seed " + seed + ": the track wanders off round the globe, not in circles near spawn (got " + far + " m)", far > 8000f);
        }
        System.out.printf("endless: %d gates, legs %.0f-%.0f m, heights %.0f-%.0f m, max turn %.0f deg (%d over %.0f), %d forced, farthest %.0f m%n",
                gates, minLeg, maxLeg, lowest, highest, maxTurn, turnsOver, t.endlessTurn + 20f, forced, farthest);
        assertTrue("legs " + minLeg + "-" + maxLeg, minLeg > 0.6f * t.endlessLegMin && maxLeg < t.endlessLegMax + 260f);
        assertTrue("gates at least raceMinHeight up, got " + lowest, lowest >= t.raceMinHeight - 0.5f);
        assertTrue("almost every turn within endlessTurn + 20 (" + turnsOver + " of " + gates + ")", turnsOver < gates / 20);
        assertTrue("almost every gate found clear ground (" + forced + " forced of " + gates + ")", forced < gates / 100);
    }

    @Test public void theFlatWorldTrackStaysAmongTheScenery() {
        SkyWorld world = new SkyWorld(7L, new Planet().set(0f));
        Endless run = new Endless(world, 3L, t);
        float far = 0f;
        for (int i = 0; i < 300; i++) {
            RaceTrack.Gate g = run.gate(run.next);
            far = Math.max(far, (float) Math.hypot(g.centre.x, g.centre.z));
            run.pass(t);
        }
        assertTrue("within ~2.5 km of the middle (scenery spreads 1.8 km out), got " + far, far < 2600f);
    }

    @Test public void gatesScoreTimesTheComboAndAMissResetsIt() {
        Endless run = new Endless(gameWorld(), 5L, t);
        RaceTrack.Gate g = run.gate(0);
        FlightModel b = at(run, g, 3f, Vector3.Zero, t);
        Vector3 from = new Vector3(b.pos);
        b.pos.mulAdd(g.forward, 6f);
        assertEquals(Endless.PASS, run.step(from, b, false, t, DT));
        assertEquals(1, run.next);
        assertEquals(1f, run.score, 1e-4f);

        run.combo = 3f;
        g = run.gate(1);
        b = at(run, g, 3f, Vector3.Zero, t);
        from.set(b.pos);
        b.pos.mulAdd(g.forward, 6f);
        assertEquals(Endless.PASS, run.step(from, b, false, t, DT));
        assertEquals(4f, run.score, 1e-4f);
        assertEquals("a gate keeps the combo", 3f, run.combo, 1e-4f);

        g = run.gate(2);   // past its plane, 60 m to the side
        Vector3 side = new Vector3(g.forward).crs(g.up).nor().scl(60f);
        b = at(run, g, 3f, side, t);
        from.set(b.pos);
        b.pos.mulAdd(g.forward, 6f);
        assertEquals(Endless.MISS, run.step(from, b, false, t, DT));
        assertEquals(1f, run.combo, 1e-4f);
        assertEquals(3, run.next);
        assertEquals(4f, run.score, 1e-4f);

        run.combo = 2f;   // straight through the gate after next: the next is missed, this one counts at x1
        g = run.gate(4);
        b = at(run, g, 3f, Vector3.Zero, t);
        from.set(b.pos);
        b.pos.mulAdd(g.forward, 6f);
        assertEquals(Endless.MISS, run.step(from, b, false, t, DT));
        assertEquals(5, run.next);
        assertEquals(5f, run.score, 1e-4f);
        assertEquals("gates 0, 1 and 4 flown", 3, run.passed);
        assertEquals(2, run.missed);
    }

    @Test public void killsRaiseTheComboToItsCapAndGoingDownResetsIt() {
        Endless run = new Endless(gameWorld(), 5L, t);
        FlightModel b = at(run, run.gate(0), 200f, Vector3.Zero, t);
        Vector3 from = new Vector3(b.pos);
        run.fight.turretKills += 1;
        run.step(from, b, false, t, DT);
        assertEquals(1f + t.endlessTurretCombo, run.combo, 1e-4f);
        run.fight.pursuerKills += 2;
        run.step(from, b, false, t, DT);
        assertEquals(1f + t.endlessTurretCombo + 2 * t.endlessHunterCombo, run.combo, 1e-4f);
        run.fight.pursuerKills += 20;
        run.step(from, b, false, t, DT);
        assertEquals("capped", t.endlessComboMax, run.combo, 1e-4f);
        assertEquals(23, run.kills);
        run.fight.die(b.pos, Dogfight.DOWN_CRASH);
        run.step(from, b, false, t, DT);
        assertEquals(1f, run.combo, 1e-4f);
        assertEquals(1, run.downs);
        for (int i = 0; i < 300; i++) run.step(from, b, false, t, DT);   // the 2 s down
        assertFalse("revived in place, the run goes on", run.fight.dead);
        assertTrue(run.fight.takeRespawn());
        assertEquals(t.playerHp, run.fight.hp, 1e-4f);
    }

    @Test public void enemiesArriveWithTheTiersAndOnlyForGatesFlown() {
        SkyWorld world = gameWorld();
        Endless run = new Endless(world, 9L, t);
        int turretsSeen = 0;
        int[] perTier = new int[6];
        for (int i = 0; i < 6 * t.endlessTierGates; i++) {
            int tier = run.tier(t), hunters = run.fight.pursuersAlive();
            assertTrue("gate " + i + ": " + hunters + " hunters in tier " + tier, hunters <= Endless.huntersAt(run.next, t));
            if (run.next <= t.endlessTierGates) assertEquals("no hunters in the first tier", 0, hunters);
            for (Dogfight.Target g : run.fight.targets) {
                if (g.kind != Dogfight.TURRET) continue;
                assertTrue("no turrets in the warm-up", g.tag >= Endless.WARMUP);
                assertTrue("guards a gate already made", g.tag < run.made);
                float d = g.pos.dst(run.gate(g.tag).centre);
                if (g.tag >= run.made - Endless.SLOTS) assertTrue("near its gate, " + d + " m", d < Endless.TURRET_FAR + 200f);
            }
            turretsSeen = Math.max(turretsSeen, run.fight.turretCount());
            int live = 0;
            for (Dogfight.Target g : run.fight.targets) if (g.kind == Dogfight.TURRET && g.tag >= run.next - 2) live++;
            perTier[Math.min(5, tier)] += live;
            run.pass(t);   // strides the track without stepping the fight: nothing is taken away
        }
        StringBuilder sb = new StringBuilder("endless: turrets alive per tier");
        for (int k = 0; k < 6; k++) sb.append(String.format(" %d:%.1f", k, perTier[k] / (float) t.endlessTierGates));
        System.out.println(sb);
        assertTrue("turrets along the track, " + turretsSeen, turretsSeen >= 2);
        assertTrue("hunters by tier 3", run.fight.pursuersAlive() >= 1);

        // Loitering calls in nobody: hunters come only with gates flown.
        int before = run.fight.pursuersAlive();
        for (Dogfight.Target g : run.fight.targets) if (g.kind == Dogfight.PURSUER) g.alive = false;
        FlightModel b = at(run, run.gate(run.next), 300f, Vector3.Zero, t);
        for (int i = 0; i < 600; i++) run.step(new Vector3(b.pos), b, false, t, DT);
        assertTrue(before > 0);
        assertEquals("no new hunters without a gate", 0, run.fight.pursuersAlive());
        for (Dogfight.Target g : run.fight.targets)
            if (g.kind == Dogfight.TURRET) assertTrue("turrets more than 2 gates behind are taken away", g.tag >= run.next - 2);
    }
}
