package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * Free flight's endless run (race-brief.md, "Endless run"): gates generated ahead of the player as
 * they fly, never a lap, the track wandering round the globe (or round the flat world's middle);
 * turrets on pillar tops beside the gates and, from the second tier, hunters ahead. Score is gates
 * times a combo that kills raise and a missed gate or going down resets. Plain maths, no Gdx.*
 * calls; the game draws the gates from {@link #slots} and the fight from {@link #fight}.
 *
 * Gate i lives in slot i % SLOTS, so the game keeps one drawn ring per slot. Gates up to AHEAD past
 * the next are always made; the slots behind them hold the last few passed.
 */
public final class Endless {
    public static final int SLOTS = 10, AHEAD = 6;
    /** A crossing of the next gate's plane further than this from its centre is not a miss (the player is lost, not past it). */
    static final float MISS_RANGE = 800f;
    /** The first gates of the run, and of every tier, call in no new enemies: a breath before it gets harder. */
    static final int WARMUP = 4, REST = 2;
    /** Hunters this far from the board have lost the run: taken away (the next gate calls in another). */
    static final float LOST = 4000f;
    /** Free clearance round a gate's centre from any pillar, beyond its radius, and around each leg's line. */
    static final float GATE_CLEAR = 20f, LEG_CLEAR = 8f;
    /** Turrets stand on perches this far (across the ground) from the gate they guard. */
    static final float TURRET_NEAR = 150f, TURRET_FAR = 450f;

    public static final int NONE = 0, PASS = 1, MISS = 2;

    public final Array<RaceTrack.Gate> slots = new Array<>();
    public final Dogfight fight;
    /** Index of the gate to fly through next; gates [made - SLOTS, made) exist. */
    public int next, made;
    public float score, combo = 1f, best;
    public int passed, missed, downs, kills;
    /** Gates the generator could not clear of pillars or hills and placed high instead (tests count them). */
    public int forced;

    private final SkyWorld world;
    private final Planet planet;
    private final long seed;
    /** The track's draws and the enemies' apart: retuning the turrets leaves the track as it was. */
    private RandomXS128 rng, foes;
    // The generator's frame at the last gate made: where it is, the leg's heading and the course the track drifts along.
    private final Vector3 at = new Vector3(), head = new Vector3(), course = new Vector3();
    private final Array<SkyWorld.Pillar> perched = new Array<>();
    private int seenTurretKills, seenHunterDowns;
    private boolean wasDead;
    private final Vector3 a = new Vector3(), b = new Vector3(), c = new Vector3(), up = new Vector3(), cand = new Vector3(),
            candHead = new Vector3(), candCourse = new Vector3(), axis = new Vector3();

    public Endless(SkyWorld world, long seed, Tunables t) {
        this.world = world;
        this.planet = world.planet;
        this.seed = seed;
        for (int i = 0; i < SLOTS; i++) slots.add(new RaceTrack.Gate());
        fight = Dogfight.open(world, t);
        restart(t);
    }

    /** A fresh run on the same track: gate 0 again, score and combo back, every enemy gone. The best score stays. */
    public void restart(Tunables t) {
        rng = new RandomXS128(seed);
        foes = new RandomXS128(seed * 31L + 7L);
        next = made = 0;
        score = 0f;
        combo = 1f;
        passed = missed = downs = kills = forced = 0;
        perched.clear();
        fight.restart(t);
        seenTurretKills = seenHunterDowns = 0;
        wasDead = false;
        // The generator starts over the spawn point heading down the spawn run (-Z at the pole).
        planet.pointAtPolar(0f, 0f, (t.raceMinHeight + t.raceMaxHeight) / 2f, at);
        planet.pointAtPolar(10f, 0f, 0f, head).sub(planet.pointAtPolar(0f, 0f, 0f, a));
        level(head, at);
        course.set(head);
        fill(t);
    }

    public RaceTrack.Gate gate(int i) { return slots.get(i % SLOTS); }

    /** The gate to respawn after: the last one flown past (through or by), or null before the first. */
    public RaceTrack.Gate behind() { return next > 0 ? gate(next - 1) : null; }

    /** How far into the run gate i is: 0 for the first endlessTierGates gates, then 1, 2, ... */
    public static int tier(int i, Tunables t) { return i / Math.max(1, t.endlessTierGates); }

    public int tier(Tunables t) { return tier(next, t); }

    /** Hunters gate i's tier allows alive at once. */
    public static int huntersAt(int i, Tunables t) { return Math.min(Math.max(0, t.endlessMaxHunters), tier(i, t)); }

    /**
     * Chance that gate i gets a turret beside it: none in the warm-up, then from 20 % up by 8 points a
     * tier to 60 %. With turrets kept from 2 gates behind to AHEAD ahead, that is ~2 alive in the first
     * tiers and ~5 by the fifth: a dogfight cluster's worth (3), spread along 4 km. 25 % rising to 80 %,
     * two a gate from the fourth tier, put 11 along the track at gate 40 and took 45 hp in 3 s.
     */
    public static float turretChance(int i, Tunables t) {
        return i < WARMUP ? 0f : Math.min(0.6f, 0.2f + 0.08f * tier(i, t));
    }

    // ---- Step -----------------------------------------------------------------------------------

    /**
     * One fixed step, after the board has moved from `from` (crashes are the game's: it calls
     * fight.die). Steps the fight, scores the gate, the kills and a death. Returns PASS, MISS or NONE.
     */
    public int step(Vector3 from, FlightModel board, boolean trigger, Tunables t, float dt) {
        int result = fight.dead ? NONE : cross(from, board.pos, t);
        fight.step(board, trigger, t, dt);
        int downsNow = fight.pursuerKills + fight.pursuerCrashes;
        int newTurrets = fight.turretKills - seenTurretKills, newHunters = downsNow - seenHunterDowns;
        seenTurretKills = fight.turretKills;
        seenHunterDowns = downsNow;
        kills += newTurrets + newHunters;
        combo = Math.min(t.endlessComboMax, combo + newTurrets * t.endlessTurretCombo + newHunters * t.endlessHunterCombo);
        if (fight.dead && !wasDead) { combo = 1f; downs++; }
        wasDead = fight.dead;
        dropBehind(board.pos);
        return result;
    }

    /** Gates: through the next (or the one after it, cutting the corner past the next) or past its plane. */
    private int cross(Vector3 from, Vector3 to, Tunables t) {
        RaceTrack.Gate g = gate(next);
        if (RaceTrack.crossesGate(g, from, to)) {
            pass(t);
            return PASS;
        }
        if (RaceTrack.crossesGate(gate(next + 1), from, to)) {   // the next gate skipped: missed, and this one flown
            miss(t);
            pass(t);
            return MISS;
        }
        float d0 = a.set(from).sub(g.centre).dot(g.forward), d1 = b.set(to).sub(g.centre).dot(g.forward);
        if (d0 < 0f && d1 >= 0f && to.dst2(g.centre) < MISS_RANGE * MISS_RANGE) {
            miss(t);
            return MISS;
        }
        return NONE;
    }

    void pass(Tunables t) {
        score += combo;
        best = Math.max(best, score);
        passed++;
        fight.heal(t.endlessGateHeal, t);
        callHunter(t);
        next++;
        fill(t);
    }

    void miss(Tunables t) {
        combo = 1f;
        missed++;
        next++;
        fill(t);
    }

    /** Gates and their turrets up to AHEAD past the next. */
    private void fill(Tunables t) {
        while (made <= next + AHEAD) {
            makeGate(made, t);
            placeTurrets(made, t);
            made++;
        }
    }

    /** Turrets left 2 gates behind and hunters that have lost the board go. */
    private void dropBehind(Vector3 board) {
        for (int i = fight.targets.size - 1; i >= 0; i--) {
            Dogfight.Target g = fight.targets.get(i);
            boolean gone = g.kind == Dogfight.TURRET ? g.tag < next - 2
                    : g.kind == Dogfight.PURSUER && (!g.alive || g.pos.dst2(board) > LOST * LOST);
            if (gone) fight.removeTarget(i);
        }
        for (int i = perched.size - 1; i >= 0; i--) if (!turretOn(perched.get(i))) perched.removeIndex(i);
    }

    private boolean turretOn(SkyWorld.Pillar p) {
        for (int i = 0; i < fight.targets.size; i++) {
            Dogfight.Target g = fight.targets.get(i);
            if (g.kind == Dogfight.TURRET && g.pos.dst2(c.set(p.base).mulAdd(p.up, p.height + 2.5f)) < 1f) return true;
        }
        return false;
    }

    // ---- Generation -----------------------------------------------------------------------------

    /**
     * Gate i, one leg on from the last: the heading turns up to endlessTurn either way, pulled back
     * toward a course that itself drifts a few degrees a gate (so the track wanders but keeps going
     * round the globe, not in circles), leg endlessLegMin-Max, raceMin-MaxHeight above the ground.
     * A candidate must stand GATE_CLEAR clear of pillars, with a straight leg from the last gate
     * clear of pillars and of the hills by the gate's radius + 10 m (the far end is lifted to
     * clear them); tries widen the turn until one does.
     */
    private void makeGate(int i, Tunables t) {
        planet.upAt(at, up);
        // Drift the course, then turn the heading back toward it: off by x, the leg turns x/3 back on average.
        course.rotate(up, (rng.nextFloat() * 2f - 1f) * 8f);
        if (!planet.isGlobe()) homeward(t);
        float off = signedDeg(head, course, up);
        // The flat world steers back harder (half the way a gate): its scenery ends 1.8 km out.
        float pull = planet.isGlobe() ? MathUtils.clamp(off / 3f, -t.endlessTurn, t.endlessTurn) : MathUtils.clamp(off / 2f, -1.5f * t.endlessTurn, 1.5f * t.endlessTurn);
        float yaw = i == 0 ? 0f : (rng.nextFloat() * 2f - 1f) * t.endlessTurn + pull;
        float leg = MathUtils.lerp(t.endlessLegMin, t.endlessLegMax, rng.nextFloat());
        float clear = t.raceGateRadius + 10f;
        boolean found = false;
        for (int k = 0; k < 24 && !found; k++) {
            float tryYaw = yaw + (k == 0 ? 0f : ((k & 1) == 0 ? 1 : -1) * 10f * ((k + 1) / 2));
            float h = MathUtils.lerp(t.raceMinHeight, t.raceMaxHeight, rng.nextFloat());
            step(tryYaw, k < 12 ? leg : leg * 0.7f, h);
            float lift = clear - RaceTrack.lowestAlong(planet, at, cand);
            if (lift > 0f) {
                if (lift > 200f) continue;
                cand.mulAdd(planet.upAt(cand, a), lift + 1f);
                if (RaceTrack.lowestAlong(planet, at, cand) < clear) continue;
            }
            found = !world.hitsPillar(cand, t.raceGateRadius + GATE_CLEAR) && world.segmentHitsPillar(at, cand, LEG_CLEAR) < 0f;
        }
        if (!found) {   // nothing clear: the plain turn, high over whatever is there
            forced++;
            step(yaw, leg, t.raceMaxHeight);
            for (int n = 0; n < 40 && (world.hitsPillar(cand, t.raceGateRadius + GATE_CLEAR)
                    || RaceTrack.lowestAlong(planet, at, cand) < clear); n++) cand.mulAdd(planet.upAt(cand, a), 25f);
        }
        RaceTrack.Gate g = gate(i);
        g.radius = t.raceGateRadius;
        g.centre.set(cand);
        planet.upAt(cand, g.up);
        g.forward.set(cand).sub(at);
        level(g.forward, cand);
        at.set(cand);
        head.set(candHead);
        course.set(candCourse);
        level(head, at);
        level(course, at);
    }

    /**
     * The candidate one leg on: `cand` `height` above the ground, `leg` along the ground from `at`
     * on the heading turned `yawDeg` (positive turns left about up); candHead and candCourse are the
     * heading and course carried along to it (on the globe, rotated with the move round the centre).
     */
    private void step(float yawDeg, float leg, float height) {
        candHead.set(head).rotate(up, yawDeg);
        candCourse.set(course);
        if (planet.isGlobe()) {
            axis.set(up).crs(candHead).nor();
            float deg = leg / planet.radius * MathUtils.radDeg;
            a.set(up).rotate(axis, deg);   // right-handed about up x heading: up tips toward the heading
            planet.pointAbove(a, height, cand);
            candHead.rotate(axis, deg);
            candCourse.rotate(axis, deg);
        } else {
            cand.set(at).mulAdd(candHead, leg);
            cand.y = height;
        }
    }

    /**
     * Flat world: the course runs round the middle ~1.2 km out (whichever way the track is going),
     * leaning in when further and out when nearer, so the track circles among the scenery (it
     * spreads 1.8 km out) instead of straying off it. Pointing it straight home sent the track
     * through the middle and as far out the other side.
     */
    private void homeward(Tunables t) {
        a.set(at.x, 0f, at.z);
        float d = a.len();
        if (d < 1f) return;
        a.scl(1f / d);                                   // outward
        b.set(-a.z, 0f, a.x);                            // round the middle
        if (b.dot(head) < 0f) b.scl(-1f);
        course.set(b).mulAdd(a, -MathUtils.clamp((d - 1200f) / 400f, -1f, 4f)).nor();   // 2.8 km out: 76 deg in
    }

    /** A turret for gate i (turretChance), on a perch TURRET_NEAR-FAR from it that sees it. */
    private void placeTurrets(int i, Tunables t) {
        if (foes.nextFloat() >= turretChance(i, t)) return;
        RaceTrack.Gate g = gate(i);
        SkyWorld.Pillar bestP = null;
        float bestD = Float.MAX_VALUE;
        for (int pj = 0; pj < world.pillars.size; pj++) {
            SkyWorld.Pillar p = world.pillars.get(pj);
            if (!p.perch || p.height < 35f || p.height > 140f || perched.contains(p, true)) continue;
            a.set(p.base).sub(g.centre);
            a.mulAdd(g.up, -a.dot(g.up));
            float d = a.len();
            if (d < TURRET_NEAR || d > TURRET_FAR) continue;
            float score = Math.abs(d - 300f) + foes.nextFloat() * 100f;   // ~300 m off, a little random
            if (score >= bestD) continue;
            if (!fight.clearLine(b.set(p.base).mulAdd(p.up, p.height + 4f), g.centre)) continue;   // it covers the gate
            bestD = score;
            bestP = p;
        }
        if (bestP == null) return;   // no perch near: this gate goes unguarded
        perched.add(bestP);
        fight.addTurret(bestP, i, t);
    }

    /** After a gate flown through: one more hunter, ahead on the track, if the tier allows another and this is not a rest gate. */
    private void callHunter(Tunables t) {
        int i = next;
        if (i % Math.max(1, t.endlessTierGates) < REST || fight.pursuersAlive() >= huntersAt(i, t)) return;
        RaceTrack.Gate g = gate(Math.min(made - 1, next + 4));   // ~2 km ahead
        planet.upAt(g.centre, up);
        a.set(g.forward).crs(up).nor().scl((foes.nextFloat() * 2f - 1f) * 300f);   // off to one side
        b.set(g.centre).add(a);
        float alt = t.pursuerAltitude;
        for (int k = 0; k < 10; k++) {   // not inside a pillar: go higher
            if (planet.isGlobe()) planet.pointAbove(planet.upAt(b, c), alt, b); else b.y = alt;
            if (!world.hitsPillar(b, 25f)) break;
            alt += 40f;
        }
        c.set(gate(Math.max(0, next - 1)).centre).sub(b).nor();   // nose back down the track, at the player
        fight.addPursuer(b, c, seed * 1000L + i, t);
    }

    // ---- Helpers --------------------------------------------------------------------------------

    /** v laid onto the horizon at p, unit length. */
    private void level(Vector3 v, Vector3 p) {
        planet.upAt(p, a);
        v.mulAdd(a, -v.dot(a)).nor();
    }

    /** Degrees from `from` to `to` about `axis` (positive = left turn about up), both on the horizon. */
    static float signedDeg(Vector3 from, Vector3 to, Vector3 axis) {
        float cross = from.y * to.z - from.z * to.y, crossY = from.z * to.x - from.x * to.z, crossZ = from.x * to.y - from.y * to.x;
        float s = cross * axis.x + crossY * axis.y + crossZ * axis.z;
        return (float) Math.atan2(s, from.dot(to)) * MathUtils.radDeg;
    }
}
