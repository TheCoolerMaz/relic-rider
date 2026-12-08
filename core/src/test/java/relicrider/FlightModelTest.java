package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector3;
import org.junit.Before;
import org.junit.Test;

public class FlightModelTest {
    static final float DT = 1f / 60f;
    Tunables t;
    FlightModel m;
    BoardInput in;

    @Before public void setUp() {
        t = new Tunables();
        t.planetRadius = 0;   // these tests are for the flat world; globe tests set their own
        t.ceiling = 0;        // many fly at 1000 m for room; the ceiling's own tests turn it on
        m = new FlightModel();
        m.reset(t);
        in = new BoardInput();
    }

    void run(float seconds) {
        int steps = Math.round(seconds / DT);
        for (int i = 0; i < steps; i++) {
            m.step(in, t, DT);
            in.mouseDx = 0; in.mouseDy = 0;   // mouse deltas are one-shot
            assertFalse("NaN at step " + i, Float.isNaN(m.pos.x + m.pos.y + m.pos.z + m.vel.len()));
        }
    }

    /** Rotation only: no gravity, glide, thrust, drag or banking. */
    void noForces() {
        t.gravity = 0; t.sinkToSpeed = 0; t.climbCost = 0; t.headingFollow = 0;
        t.dragH = 0; t.dragV = 0; t.thrustAccel = 0; t.bankingStrength = 0;
        m.vel.setZero();
    }

    /** The round-2 vanilla elytra glide setup. */
    void vanilla() {
        t.liftScale = 1; t.follow3d = false; t.gravity = 32; t.headingFollow = 2.1f; t.dragH = 0.2f; t.dragV = 0.4f;
    }

    void pitchTo(float deg) {
        m.rot.setFromAxis(Vector3.X, deg);   // + = nose up (nose is -Z)
        m.updateAxes();
    }

    float horizSpeed() { return (float) Math.hypot(m.vel.x, m.vel.z); }

    // --- Input -------------------------------------------------------------------

    @Test public void mouseRightRollsRightRailDown() {
        noForces();
        in.mouseDx = 20f / t.mouseRollSens;
        run(2);
        assertEquals(20f, m.rollDeg, 0.5f);
        assertTrue(m.right.y < -0.1f);
    }

    @Test public void mouseRightAlsoSwingsTheNoseRight() {
        noForces();
        t.mouseRollSens = 0;                     // isolate the yaw part
        in.mouseDx = 20f / t.mouseYawSens;       // pixels for 20 degrees of turn
        run(3);
        assertEquals(20f, headingDeg(), 0.5f);
        assertEquals("no roll from it", 0f, m.rollDeg, 0.01f);
    }

    @Test public void mouseYawFollowsTheScreenWhenInverted() {
        noForces();
        t.mouseRollSens = 0;
        m.rot.setFromAxis(Vector3.Z, 180);       // upside down: screen right is world left
        m.updateAxes();
        in.mouseDx = 20f / t.mouseYawSens;
        run(3);
        assertTrue("nose should swing to world left, fwd=" + m.fwd, m.fwd.x < -0.3f);
    }

    @Test public void mouseYawFadesOutAtKnifeEdge() {
        noForces();
        t.mouseRollSens = 0;
        m.rot.setFromAxis(Vector3.Z, -90);       // rolled right 90
        m.updateAxes();
        in.mouseDx = 20f / t.mouseYawSens;
        run(3);
        assertEquals(0f, m.fwd.x, 0.01f);
        assertEquals(0f, m.fwd.y, 0.01f);
    }

    @Test public void mousePixelGivesSensDegreesWhateverTheDamping() {
        noForces();
        for (float damping : new float[] {1f, 6f, 12f}) {
            m.reset(t); m.vel.setZero();
            t.angularDamping = damping;
            in.mouseDy = 30f / t.mousePitchSens;
            run(15);
            assertEquals("damping " + damping, 30f, m.pitchDeg, 0.5f);
        }
    }

    @Test public void mouseUpRaisesNoseUnlessInverted() {
        noForces();
        in.mouseDy = 10;
        run(2);
        assertTrue(m.fwd.y > 0.05f);
        m.reset(t); m.vel.setZero();
        t.invertPitch = true;
        in.mouseDy = 10;
        run(2);
        assertTrue(m.fwd.y < -0.05f);
    }

    float headingDeg() { return (float) Math.toDegrees(Math.atan2(m.fwd.x, -m.fwd.z)); }   // + = right of -Z

    @Test public void withNoAirflowTheSpinTopsAtPushOverDamping() {
        noForces();
        in.tail = 1;
        run(0.1f);
        float early = m.tailSpin;
        run(3f);
        assertTrue("spin should build: " + early + " -> " + m.tailSpin, m.tailSpin > early * 3f);
        assertEquals("settles at tailPush / tailSpinDamping",
                t.tailPush / t.tailSpinDamping, (float) Math.toDegrees(m.tailSpin), 1f);
    }

    /**
     * Level flight at a held speed (thrust and drag off, gravity off) with D held for `seconds`, the
     * carve off: the skid alone, which is what a washed-out carve hands its share to.
     */
    void holdDAt(float speed, float seconds) {
        t.carveRate = 0;
        holdCarveAt(speed, seconds);
    }

    /** As holdDAt with the carve on (the default A/D). */
    void holdCarveAt(float speed, float seconds) {
        t.gravity = 0; t.dragH = 0; t.dragV = 0; t.thrustAccel = 0; t.bankingStrength = 0;
        t.turnDrag = 0;   // these measure slip at a held speed
        m.vel.set(0, 0, -speed);
        in.tail = 1;
        run(seconds);
    }

    float pathTurnRate() {   // deg/s the path is turning, from one more step
        float before = (float) Math.atan2(m.vel.x, -m.vel.z);
        m.step(in, t, DT);
        return (float) Math.toDegrees(((float) Math.atan2(m.vel.x, -m.vel.z) - before) / DT);
    }

    @Test public void at100msTheTailHoldsAModestSlipAndThePathTurns() {
        holdDAt(100, 4);
        assertTrue("tail out ~13 deg, got " + m.slipDeg, m.slipDeg > 8f && m.slipDeg < 20f);
        float rate = pathTurnRate();
        assertTrue("path turns right ~40 deg/s, got " + rate, rate > 25f && rate < 60f);
        assertEquals("a slide, not a brake", 100f, m.speed, 0.5f);
    }

    @Test public void fasterMeansLessTailOut() {
        holdDAt(200, 4);
        float slip200 = m.slipDeg, rate200 = pathTurnRate();
        assertTrue("at 200 m/s tail out ~4 deg, got " + slip200, slip200 > 2f && slip200 < 7f);
        assertTrue("and turns ~24 deg/s, got " + rate200, rate200 > 12f && rate200 < 36f);
        m.reset(t);
        holdDAt(50, 4);
        assertTrue("at 50 m/s it slides far more, got " + m.slipDeg, m.slipDeg > 25f);
    }

    @Test public void theSlideNeverSpinsOutAtSpeed() {
        holdDAt(100, 8);
        assertTrue("slip stays bounded, got " + m.slipDeg, m.slipDeg < 20f);
    }

    @Test public void releasedTheBoardStraightensUp() {
        holdDAt(100, 3);
        in.tail = 0;
        run(1.2f);
        assertTrue("slip back under 1 deg, got " + m.slipDeg, m.slipDeg < 1f);
        assertEquals(0f, (float) Math.toDegrees(m.tailSpin), 3f);
    }

    @Test public void mouseAndBankingTurnsCreateNoSlip() {
        t.gravity = 0; t.dragH = 0; t.dragV = 0;
        in.thrust = true;
        in.mouseDx = 40f / t.mouseRollSens;   // roll and a little yaw, then the bank turns it
        run(2);
        assertTrue("coordinated turns should not slide, slip " + m.slipDeg, m.slipDeg < 2f);
        assertTrue("but the board did turn, heading " + headingDeg(), headingDeg() > 20f);
    }

    @Test public void aMirrorsD() {
        noForces();
        in.tail = -1;
        run(1);
        assertTrue(headingDeg() < -20f);
    }

    @Test public void dSwingsTheTailOutWhileThePivotNearTheNoseHolds() {
        noForces();
        float arm = t.boardLength / 2 * t.yawPivot;
        Vector3 pivotBefore = new Vector3(m.fwd).scl(arm).add(m.pos);
        Vector3 tailBefore = new Vector3(m.fwd).scl(-t.boardLength / 2).add(m.pos);
        in.tail = 1;
        run(0.5f);
        Vector3 pivotAfter = new Vector3(m.fwd).scl(arm).add(m.pos);
        Vector3 tailAfter = new Vector3(m.fwd).scl(-t.boardLength / 2).add(m.pos);
        assertEquals("pivot point stays put", 0f, pivotAfter.dst(pivotBefore), 1e-3f);
        assertTrue("tail swings left (nose right), dx=" + (tailAfter.x - tailBefore.x), tailAfter.x - tailBefore.x < -0.5f);
        assertTrue("nose turns right", headingDeg() > 10f);
    }

    // --- A/D carve (2026-12-07, predicted to the designer before building) ----------

    /** Path heading's turn rate, deg/s, + = right, over one more step. */
    float carveRate() { return pathTurnRate(); }

    @Test public void dTipsTheBoardOntoItsRightRailIn0point3s() {
        holdCarveAt(320, 0.1f);
        assertEquals("a third of the way at 0.1 s", 15f, m.rollDeg, 1f);
        run(0.2f);
        assertEquals("full 45 deg edge at 0.3 s", 45f, m.rollDeg, 0.5f);
        assertTrue("right rail down", m.right.y < -0.5f);
        in.tail = 0;
        run(0.3f);
        assertEquals("flat again 0.3 s after release", 0f, m.rollDeg, 0.5f);
        assertEquals(0f, m.edge, 1e-6f);
    }

    @Test public void at320TheCarveTurnsAbout45WithNoSlip() {
        holdCarveAt(320, 1);
        assertEquals("predicted ~45 deg/s", 45f, carveRate(), 3f);
        assertTrue("the rail grips: slip under 2 deg, got " + m.slipDeg, m.slipDeg < 2f);
        assertEquals("clean, nothing washes out", 0f, m.washout, 1e-6f);
    }

    @Test public void slowerCarvesTighter() {
        holdCarveAt(100, 1);
        assertEquals("predicted ~70 deg/s at 100 m/s", 70f, carveRate(), 3f);
        assertTrue(m.slipDeg < 2f);
        m.reset(t);
        holdCarveAt(200, 1);
        float r200 = carveRate();
        assertTrue("200 m/s sits between, got " + r200, r200 > 47f && r200 < 68f);
    }

    @Test public void theTurnBuildsAsTheEdgeGoesInAndUnwindsAsItComesOut() {
        holdCarveAt(320, 0.1f);
        float early = carveRate();
        assertTrue("0.1 s in, well under half the full rate, got " + early, early < 22f);
        run(0.3f);
        float full = carveRate();
        assertEquals(45f, full, 3f);
        in.tail = 0;
        run(0.15f);
        float mid = carveRate();
        assertTrue("half-way out, half the rate, got " + mid, mid > 15f && mid < 30f);
        run(0.2f);
        assertEquals("straight once flat", 0f, carveRate(), 1f);
        assertTrue(m.slipDeg < 1f);
    }

    @Test public void aCarveHoldsItsHeightAtCruise() {
        liveCruise();
        float y0 = m.pos.y;
        in.tail = 1;
        run(2);
        assertEquals("no nose drop from the lean (banking ignores the edge)", y0, m.pos.y, 2f);
        assertEquals(0f, m.pitchDeg, 1f);
    }

    @Test public void aNinetyDegreeCarveAtCruiseKeepsMostOfItsSpeed() {
        liveCruise();
        in.tail = 1;
        float h0 = pathHeading();
        while (pathHeading() - h0 < 90f) run(DT);
        assertTrue("predicted ~94% of 320 (~300), got " + m.speed, m.speed > 290f && m.speed < 310f);
        float carved = m.speed;
        setUp();
        t.carveRate = 0;                          // the same turn as a skid bleeds more
        liveCruise();
        in.tail = 1;
        h0 = pathHeading();
        while (pathHeading() - h0 < 90f) run(DT);
        assertTrue("the skid ends slower (~278 vs ~297): " + m.speed + " vs carve " + carved, m.speed < carved - 15f);
    }

    float pathHeading() { return (float) Math.toDegrees(Math.atan2(m.vel.x, -m.vel.z)); }

    @Test public void aSlowBoardWashesOutIntoTheSkid() {
        holdCarveAt(50, 1.5f);
        assertTrue("at 50 m/s the rail can't hold it, washout " + m.washout, m.washout > 0.4f);
        assertTrue("so the tail slides out, slip " + m.slipDeg, m.slipDeg > 15f);
        m.reset(t);
        holdCarveAt(90, 1.5f);
        assertEquals("from ~85 m/s up it holds", 0f, m.washout, 1e-6f);
    }

    @Test public void theEdgeRidesOnTopOfTheMouseRoll() {
        noForces();                               // no airflow and no skid: nothing turns to tilt the roll readout
        t.tailPush = 0;
        in.tail = 1;
        in.mouseDx = 30f / t.mouseRollSens;      // the player's own 30 deg roll
        run(1);
        assertEquals(75f, m.rollDeg, 1f);
        in.tail = 0;
        run(0.5f);
        assertEquals("letting go gives back the mouse's roll, not flat", 30f, m.rollDeg, 1f);
    }

    /**
     * Switching A and D tips the edge through zero without landing on it; MathUtils.sin (a lookup
     * table) gave 0 for that tiny edge, the wanted rate was 0 and washout 0/0 = NaN, which blacked
     * out the view (round 20 playtest).
     */
    @Test public void switchingBetweenAAndDStaysFinite() {
        liveCruise();
        for (int i = 0; i < 20; i++) {
            in.tail = i % 2 == 0 ? 1 : -1;
            run(0.1f);                            // run() fails on any NaN
        }
        assertFalse(Float.isNaN(m.washout));
        assertTrue("still flying, speed " + m.speed, m.speed > 250f);
    }

    @Test public void zeroCarveRateIsTheSkidAlone() {
        t.carveRate = 0;
        holdCarveAt(200, 1);
        assertEquals(1f, m.washout, 1e-6f);
        assertTrue("the skid's ~4 deg slip, got " + m.slipDeg, m.slipDeg > 2f);
    }

    @Test public void rudderWorksInTheBoardsOwnFrame() {
        noForces();
        m.rot.setFromAxis(Vector3.Z, -90);   // rolled right 90: the board's right is world down
        m.updateAxes();
        in.tail = 1;
        run(0.5f);
        assertTrue("D should push the nose down in world terms, fwd=" + m.fwd, m.fwd.y < -0.2f);
    }

    float slipDeg() {
        Vector3 v = new Vector3(m.vel).nor();
        return (float) Math.toDegrees(Math.acos(Math.max(-1f, Math.min(1f, v.dot(m.fwd)))));
    }

    @Test public void oneMouseSwipeDoesABarrelRoll() {
        t.spawnAltitude = 1000;   // a slow-starting roll still banks a little; keep the ground out of it
        m.reset(t);
        in.thrust = true;
        float travelled = 0, last = m.rollAngle();
        float swipe = 360f / t.mouseRollSens;   // pixels for one full roll, over a quarter second
        for (int i = 0; i < Math.round(2f / DT); i++) {
            if (i < 15) in.mouseDx = swipe / 15f;
            m.step(in, t, DT);
            in.mouseDx = 0;
            float a = m.rollAngle();
            float d = a - last;
            if (d > Math.PI) d -= 2 * Math.PI;
            if (d < -Math.PI) d += 2 * Math.PI;
            travelled += d;
            last = a;
        }
        assertTrue("rolled " + Math.toDegrees(travelled) + " degrees", Math.toDegrees(travelled) > 330);
        assertTrue("should end upright, up=" + m.up, m.up.y > 0.9f);
        assertFalse(m.crashed);
    }

    /** Level at 320 m/s (the designer's maxThrust 400), 1000 m up, W held. */
    void liveCruise() {
        t.maxThrust = 400;
        m.reset(t);
        m.resetTo(t, new Vector3(0, 1000, 0), new Vector3(0, 0, -1), 320f);
        in.thrust = true;
    }

    /** A full right roll spread evenly over `seconds`, then 0.5 s for the momentum to settle. Returns metres lost. */
    float barrelRoll(float seconds) {
        liveCruise();
        int steps = Math.round(seconds / DT);
        for (int i = 0; i < steps; i++) { in.mouseDx = 360f / t.mouseRollSens / steps; m.step(in, t, DT); }
        in.mouseDx = 0;
        run(0.5f);
        return 1000f - m.pos.y;
    }

    /**
     * Designer, 2026-12-07: barrel rolls dived into the ground. Measured cause: banking's nose drop
     * (K (1 - cos roll), 103 deg/s inverted), not gravity (gravity 14, 7 or 0 lost 159, 158, 157 m
     * in a 1 s roll). bankRollFade 90 scales banking by 1 / (1 + (roll rate / 90 deg/s)^2).
     * Predicted and measured: a 1 s roll loses 15 m and ends 4 deg nose down (was 159 m, -48 deg);
     * a 0.5 s roll 3 m (was 76).
     */
    @Test public void aBarrelRollKeepsItsHeight() {
        float oneSecond = barrelRoll(1f);
        assertTrue("1 s roll: ~15 m lost, got " + oneSecond, oneSecond < 30f);
        assertEquals("nose ends near level", 0f, m.pitchDeg, 10f);
        assertTrue("upright again", m.up.y > 0.95f);
        assertTrue("0.5 s roll: ~3 m, got", barrelRoll(0.5f) < 10f);
        t.bankRollFade = 0;
        assertTrue("without the fade the same roll dives (~159 m)", barrelRoll(1f) > 120f);
    }

    // --- Ceiling (thin air) --------------------------------------------------------

    /** Live cruise at `alt`, nose `pitch` deg up, ceiling 700 m with its climbs flattening from 500 (a dogfight mode). */
    void underCeiling(float radius, float alt, float pitch) {
        t.planetRadius = radius;
        t.dogfight = true;
        t.ceiling = 700; t.ceilingBand = 200;
        liveCruise();
        Vector3 up = m.planet.upAt(new Vector3(0, alt, 0), new Vector3());
        Vector3 p = m.planet.isGlobe() ? m.planet.pointAbove(up, alt, new Vector3()) : new Vector3(0, alt, 0);
        m.resetTo(t, p, new Vector3(0, 0, -1), 320f);
        m.rot.mulLeft(new com.badlogic.gdx.math.Quaternion(m.right, pitch));
        m.updateAxes();
        m.vel.set(m.fwd).scl(320f);
    }

    /**
     * A vertical climb at full thrust (~300 m/s) is turned level by the ceiling, never above it.
     * Turn drag alone would keep e^(-0.25 x pi/2) = 68% of its speed; thrust through the ~1 s
     * level-off makes it ~80% (measured 244 of ~305 m/s). Flat world and globe alike.
     */
    @Test public void aVerticalClimbLevelsOffAtTheCeiling() {
        for (float radius : new float[] {0f, 5000f}) {
            underCeiling(radius, 300, 89.9f);
            float top = 0, slowest = 999;
            for (int i = 0; i < 6 * 60; i++) {
                m.step(in, t, DT);
                top = Math.max(top, m.altitude);
                slowest = Math.min(slowest, m.speed);
            }
            System.out.printf("ceiling, radius %.0f: vertical climb from 300 m tops out at %.1f m, slowest %.0f m/s, ends pitch %.1f deg at %.0f m/s%n",
                    radius, top, slowest, m.pitchDeg, m.speed);
            assertTrue("never above the ceiling: " + top, top <= 700.5f);
            assertTrue("reaches it: " + top, top > 690f);
            assertEquals("ends level", 0f, m.pitchDeg, 3f);
            assertTrue("pays for the turn: slowest " + slowest, slowest > 200f && slowest < 270f);
        }
    }

    /** Free flight and races keep the open sky (the globe's atmosphere is seen from km up). */
    @Test public void outsideTheDogfightModesThereIsNoCeiling() {
        underCeiling(5000f, 300, 89.9f);
        t.dogfight = false;
        run(6f);
        assertTrue("climbs on past 700 m: " + m.altitude, m.altitude > 1500f);
    }

    /** Below the band, and level inside it, the ceiling changes nothing. */
    @Test public void levelFlightUnderTheCeilingIsUntouched() {
        underCeiling(0f, 680, 0f);
        run(5f);
        float alt = m.altitude, speed = m.speed;
        t.ceiling = 0;
        underCeiling(0f, 680, 0f);
        t.ceiling = 0;
        run(5f);
        assertEquals(m.altitude, alt, 0.01f);
        assertEquals(m.speed, speed, 0.01f);
    }

    /** A 30 deg climb is first flattened 2/3 of the way up the band (633 m) and levels at the top. */
    @Test public void aShallowClimbIsFlattenedOnlyNearTheTop() {
        underCeiling(0f, 400, 30f);
        float firstTouched = -1, top = 0;
        for (int i = 0; i < 8 * 60; i++) {
            float pitch = m.pitchDeg;
            m.step(in, t, DT);
            if (firstTouched < 0 && m.pitchDeg < pitch - 0.05f) firstTouched = m.altitude;
            top = Math.max(top, m.altitude);
        }
        System.out.printf("ceiling: a 30 deg climb is first flattened at %.0f m, tops out at %.1f m%n", firstTouched, top);
        assertEquals(633f, firstTouched, 15f);
        assertTrue(top <= 700.5f);
    }

    /** Spawned or carried above it, a board can't climb and is turned into an 18 deg descent until under it. */
    @Test public void aboveTheCeilingItSinksBackUnderIt() {
        underCeiling(0f, 1000, 20f);
        float prev = m.altitude, time = 0;
        while (m.altitude > 700f && time < 10f) {
            m.step(in, t, DT);
            time += DT;
            assertTrue("never climbs above it", m.altitude <= prev + 1e-3f);
            prev = m.altitude;
        }
        System.out.printf("ceiling: from 1000 m nose up 20 deg, under it after %.1f s, pitch %.0f deg%n", time, m.pitchDeg);
        assertTrue("300 m at an 18 deg descent (~100 m/s): ~3 s, got " + time, time < 4f);
        assertTrue(m.pitchDeg > -19f);
    }

    /** Roll to 45 deg over 0.25 s and hold for 2 s; returns degrees of heading turned. */
    float heldBank() {
        liveCruise();
        for (int i = 0; i < 15; i++) { in.mouseDx = 45f / t.mouseRollSens / 15; m.step(in, t, DT); }
        in.mouseDx = 0;
        run(2f);
        return (float) Math.toDegrees(Math.atan2(m.vel.x, -m.vel.z));
    }

    @Test public void aHeldBankStillTurnsAsBefore() {
        float faded = heldBank();
        t.bankRollFade = 0;
        float full = heldBank();
        assertEquals("measured 76 vs 79 deg", full, faded, 0.1f * full);
    }

    // --- Banking and righting (Do a Barrel Roll) ---------------------------------

    @Test public void bankingRightTurnsRightAtTheModsRate() {
        noForces();
        t.bankingStrength = 20;   // the mod's default
        // Knife edge, level: 1.5 * 20 = 30 deg/s of turn, and the nose drops at the same rate.
        m.rot.setFromAxis(Vector3.Z, -90);   // roll right 90 about the nose
        m.updateAxes();
        assertEquals(90f, (float) Math.toDegrees(m.rollAngle()), 0.5f);
        m.step(in, t, DT);
        float turned = (float) Math.toDegrees(Math.atan2(m.fwd.x, -m.fwd.z));
        assertEquals(30f * DT, turned, 0.05f);
        assertEquals(-30f * DT, m.pitchDeg, 0.05f);
    }

    @Test public void uprightBoardDoesNotBank() {
        noForces();
        t.bankingStrength = 20;
        run(2);
        assertEquals(0f, m.fwd.x, 1e-4f);
        assertEquals(0f, m.fwd.y, 1e-4f);
    }

    @Test public void rightingLevelsSmallRollsButNotInverted() {
        noForces();
        t.rightingStrength = 50;
        in.mouseDx = 45f / t.mouseRollSens;
        run(4);
        assertEquals(0f, m.rollDeg, 3f);

        m.reset(t); m.vel.setZero();
        in.mouseDx = 150f / t.mouseRollSens;   // past the ~105 degree cutoff
        run(0.6f);
        float rolled = Math.abs(m.rollDeg);
        run(3);
        assertTrue("inverted flight should be left alone, roll " + m.rollDeg, Math.abs(m.rollDeg) >= rolled - 1f);
    }

    @Test public void rightingIsOffByDefaultLikeTheMod() {
        noForces();
        in.mouseDx = 30f / t.mouseRollSens;
        run(4);
        assertEquals(30f, m.rollDeg, 0.5f);
    }

    // --- Point and thrust (default) ----------------------------------------------

    @Test public void lookingUpWithThrustClimbs() {
        in.thrust = true;
        in.mouseDy = 30f / t.mousePitchSens;
        run(3);
        assertTrue("climb rate " + m.vel.y, m.vel.y > 15f);
        float offNose = (float) Math.toDegrees(Math.acos(Math.min(1f, m.fwd.dot(new Vector3(m.vel).nor()))));
        assertTrue("velocity should be near the nose, off by " + offNose, offNose < 10f);
    }

    @Test public void levelThrustHoldsRoughlyLevel() {
        in.thrust = true;
        run(10);
        assertTrue("altitude change " + (m.pos.y - t.spawnAltitude), Math.abs(m.pos.y - t.spawnAltitude) < 25f);
        assertTrue("speed " + m.speed, m.speed > 55f);
    }

    @Test public void slipStraightensOutAndKeepsSpeed() {
        t.gravity = 0; t.dragH = 0; t.dragV = 0; t.turnDrag = 0;
        m.vel.set(40, 0, 0);    // sliding sideways, nose along -Z
        run(3);
        assertTrue("nose and path should line up, slip " + m.slipDeg, m.slipDeg < 5f);
        assertEquals(40f, m.speed, 0.5f);
    }

    @Test public void coastingWithoutThrustSlowsAndSinks() {
        // No lift: only the velocity following the nose holds a fast board up, so coasting
        // level it bleeds speed and sinks more and more.
        run(4);
        float sinkEarly = m.vel.y;
        run(8);
        assertTrue("speed " + m.speed, m.speed < t.spawnSpeed * 0.6f);
        assertTrue("sink should grow as it slows: " + sinkEarly + " then " + m.vel.y, m.vel.y < sinkEarly - 1f);
    }

    @Test public void slowBoardStallsAndDrops() {
        m.vel.set(0, 0, -5);
        run(1);
        assertTrue("a slow board should drop, climb " + m.vel.y, m.vel.y < -6f);
        run(5);
        // Pulling out turns the path up to 90 deg, which turn drag charges for.
        assertTrue("then pull out into forward flight, vel " + m.vel, -m.vel.z > 10f);
    }

    @Test public void divingWithoutThrustGainsSpeed() {
        pitchTo(-45);
        m.vel.set(0, -30 * 0.7071f, -30 * 0.7071f);
        run(3);
        assertTrue("speed " + m.speed, m.speed > 45f);
    }

    // --- Turn drag ----------------------------------------------------------------

    void noSpeedSources() { t.gravity = 0; t.dragH = 0; t.dragV = 0; t.thrustAccel = 0; t.bankingStrength = 0; }

    @Test public void straightFlightCostsNothing() {
        noSpeedSources();
        run(5);
        assertEquals(t.spawnSpeed, m.speed, 0.01f);
    }

    @Test public void aNinetyDegreeTurnShedsAboutAThird() {
        noSpeedSources();
        t.mouseRollSens = 0;                      // a pure flat turn from mouse yaw
        in.mouseDx = 90f / t.mouseYawSens;
        run(3);
        assertEquals(90f, headingDeg(), 1f);
        float expected = t.spawnSpeed * (float) Math.exp(-t.turnDrag * Math.PI / 2);   // ~67.5%
        assertEquals(expected, m.speed, 0.3f);
    }

    /**
     * turnShed feeds the vapour trails (Trails.vapour). Measured 2026-12-07 at the 320 m/s cruise:
     * straight 0, held D carve ~19 m/s^2 (45 deg/s charged carveDrag 0.3), the skid alone ~24, 45 deg bank ~68.
     */
    @Test public void turnShedReadsTheSpeedTurnsCost() {
        liveCruise();
        run(1);
        assertEquals(0f, m.turnShed, 0.01f);
        in.tail = 1;
        run(0.75f);
        assertEquals(19f, m.turnShed, 3f);
        setUp();
        t.carveRate = 0;
        liveCruise();
        in.tail = 1;
        run(0.75f);
        assertEquals(24f, m.turnShed, 5f);
        setUp();
        liveCruise();
        m.rot.setFromAxis(Vector3.Z, -45);
        m.updateAxes();
        m.vel.set(m.fwd).scl(320);
        run(0.3f);
        assertEquals(68f, m.turnShed, 10f);
    }

    @Test public void aThirtyDegreePullUpAt200CostsAbout25() {
        noSpeedSources();
        m.vel.set(0, 0, -200);
        in.mouseDy = 30f / t.mousePitchSens;
        run(2);
        float loss = 200f - m.speed;
        assertTrue("predicted ~26 m/s (exactly 24.6), lost " + loss, loss > 22f && loss < 28f);
    }

    @Test public void turnDragZeroTurnsItOff() {
        noSpeedSources();
        t.turnDrag = 0;
        t.mouseRollSens = 0;
        in.mouseDx = 90f / t.mouseYawSens;
        run(3);
        assertEquals(t.spawnSpeed, m.speed, 0.05f);
    }

    @Test public void aHeldSlideAtFullThrustSettlesSlower() {
        t.carveRate = 0;   // the skid alone
        in.thrust = true;
        in.tail = 1;
        run(15);
        assertTrue("predicted ~180 m/s, got " + m.speed, m.speed > 160f && m.speed < 195f);
    }

    // --- Glide (vanilla elytra, liftScale 1 / follow3d false) ---------------------

    @Test public void levelGlideSinksFarSlowerThanFreeFall() {
        vanilla();
        t.maxThrust = 0;
        run(3);
        float drop = t.spawnAltitude - m.pos.y;
        float freeFall = 0.5f * t.gravity * 9f;
        assertTrue("drop " + drop + " vs free fall " + freeFall, drop < freeFall * 0.4f);
        assertTrue("still flying forward, " + horizSpeed(), horizSpeed() > 30f);
    }

    @Test public void divingTradesHeightForSpeed() {
        vanilla();
        pitchTo(-45);
        m.vel.set(0, 0, -30);
        run(3);
        assertTrue("45 deg dive, speed " + m.speed, m.speed > 40f);
        m.reset(t);
        vanilla();
        pitchTo(-75);
        m.vel.set(0, 0, -30);
        run(3);
        assertTrue("75 deg dive, speed " + m.speed, m.speed > 50f);
    }

    @Test public void nosingUpTradesSpeedForClimb() {
        vanilla();
        m.vel.set(0, 0, -60);
        pitchTo(30);
        run(1);
        assertTrue("climbing, vy " + m.vel.y, m.vel.y > 10f);
        assertTrue("horizontal speed spent, " + horizSpeed(), horizSpeed() < 50f);
    }

    @Test public void vanillaHorizontalVelocityFollowsTheNose() {
        vanilla();
        t.gravity = 0; t.dragH = 0; t.dragV = 0; t.turnDrag = 0;
        // Vanilla blends the velocity vector toward the heading, so a small offset keeps
        // nearly all its speed and a 90 degree slide loses a lot of it.
        m.vel.set(40 * (float) Math.sin(Math.toRadians(15)), 0, -40 * (float) Math.cos(Math.toRadians(15)));
        run(2);
        // The airflow also turns the nose toward the path, so they meet: check they line up.
        assertTrue("path and nose should line up, slip " + m.slipDeg, m.slipDeg < 1.5f);
        assertEquals(40f, horizSpeed(), 1f);

        m.reset(t);
        vanilla();
        t.gravity = 0; t.dragH = 0; t.dragV = 0; t.turnDrag = 0;
        m.vel.set(40, 0, 0);    // sliding sideways, nose along -Z
        run(2);
        assertTrue("path and nose should line up, slip " + m.slipDeg, m.slipDeg < 20f);
        assertTrue("and lose speed doing it, " + horizSpeed(), horizSpeed() < 30f);
    }

    // --- Thrust (Do a Barrel Roll) -----------------------------------------------

    @Test public void thrustFadesToNothingAtMaxThrust() {
        t.gravity = 0; t.dragH = 0; t.dragV = 0;
        in.thrust = true;
        run(20);
        assertTrue("speed " + m.speed, m.speed <= t.maxThrust + 0.01f && m.speed > t.maxThrust * 0.95f);
    }

    @Test public void thrustIsStrongestFromRest() {
        noForces();
        t.thrustAccel = 80;
        in.thrust = true;
        m.step(in, t, DT);
        assertEquals(80f * DT, m.speed, 1e-3f);
    }

    @Test public void cruiseWithThrustIsFast() {
        in.thrust = true;
        in.mouseDy = 4f / t.mousePitchSens;   // a few degrees nose up to hold height
        run(20);
        assertTrue("cruise speed " + m.speed, m.speed > 55f);
        assertFalse(m.crashed);
    }

    // --- Globe -------------------------------------------------------------------

    void globe() { t.planetRadius = 5000; t.terrainRelief = 0; m.reset(t); }   // the smooth sphere; TerrainTest flies the hills

    @Test public void globeGravityPointsAtTheCentre() {
        globe();
        t.sagCancel = 0; t.headingFollow = 0; t.sideGrip = 0; t.bankingStrength = 0;   // pure gravity
        // Hover still, a quarter of the way round (on the +X side of the planet).
        Vector3 dir = new Vector3(1, 0, 0);
        m.planet.pointAbove(dir, 100, m.pos);
        m.vel.setZero();
        run(1);
        Vector3 toCentre = new Vector3(m.planet.centre).sub(m.pos).nor();
        assertTrue("falling toward the centre, vel=" + m.vel, new Vector3(m.vel).nor().dot(toCentre) > 0.999f);
    }

    @Test public void globeLevelFlightFollowsTheCurve() {
        globe();
        in.thrust = true;
        float minAlt = Float.MAX_VALUE, maxAlt = -Float.MAX_VALUE;
        Vector3 start = new Vector3(m.pos);
        for (int i = 0; i < 60 * 60; i++) {
            m.step(in, t, DT);
            if (i > 120) { minAlt = Math.min(minAlt, m.altitude); maxAlt = Math.max(maxAlt, m.altitude); }
        }
        float arc = (float) (t.planetRadius * Math.acos(new Vector3(start).sub(m.planet.centre).nor()
                .dot(new Vector3(m.pos).sub(m.planet.centre).nor())));
        assertTrue("altitude held within +-5 m of 80, got " + minAlt + ".." + maxAlt, minAlt > 75f && maxAlt < 85f);
        assertTrue("covered over 12 km of arc in a minute (straight-line chord can't tell), arc " + arc, arc > 12000f || m.pos.dst(start) > 9000f);
        assertFalse(m.crashed);
    }

    @Test public void globeWithoutCurveFollowingClimbsAway() {
        globe();
        t.followCurve = false;
        in.thrust = true;
        run(20);
        assertTrue("straight flight leaves the curving ground, altitude " + m.altitude, m.altitude > 280f);
    }

    @Test public void globePitchAndRollAreRelativeToLocalUp() {
        globe();
        // Level on the +X side: local up is +X there, so turn the board's up (Y) onto X.
        m.planet.pointAbove(new Vector3(1, 0, 0), 100, m.pos);
        m.rot.setFromCross(Vector3.Y, Vector3.X);
        m.vel.set(0, 0, -50).mul(m.rot);
        in.clear();
        m.step(in, t, DT);
        assertEquals(0f, m.pitchDeg, 0.5f);
        assertEquals(0f, m.rollDeg, 0.5f);
        assertEquals(100f, m.altitude, 1f);
    }

    @Test public void globeHardLandingCrashesAnywhere() {
        globe();
        Vector3 dir = new Vector3(0, 0, 1);   // a quarter of the way round, on the +Z side
        m.planet.pointAbove(dir, 0.5f, m.pos);
        m.vel.set(dir).scl(-25);
        run(0.1f);
        assertTrue(m.crashed);
    }

    // --- Ground ------------------------------------------------------------------

    @Test public void hardLandingCrashesSoftLandingSlides() {
        m.pos.set(0, 0.5f, 0); m.vel.set(0, -25, -10);
        run(0.1f);
        assertTrue(m.crashed);
        m.reset(t);
        m.pos.set(0, 0.5f, 0); m.vel.set(0, -3, -20);
        run(0.5f);
        assertFalse(m.crashed);
        assertEquals(FlightModel.GROUND_CLEARANCE, m.pos.y, 0.2f);
    }
}
