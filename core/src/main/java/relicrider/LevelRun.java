package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * A level being flown (levels-brief.md): its healing rings, relay rings, relic (core) and home
 * beacon, the clock, and whether it is complete. The core is a Dogfight target the gun destroys;
 * this holds its shield (Dogfight.coreShield) and what its fall means. Plain maths, no Gdx.* calls; the game wires it
 * to the race or dogfight it runs alongside and draws what it holds.
 *
 * Healing rings are the answer to damage, placed inside the flak's reach so mending costs risk.
 * Each mends once per life and only a damaged board takes it (a full-health pass leaves it lit), so
 * the healing a level gives is fixed by its layout: no farming a ring between bursts.
 */
public final class LevelRun {
    public static final float HEAL_RADIUS = 14f, RELAY_RADIUS = 14f, SHIELD_RADIUS = 12f, HOME_RADIUS = 22f;

    public static final class Ring {
        public final Vector3 centre = new Vector3(), up = new Vector3();
        public float radius;
        public boolean taken;
    }

    // What update() reports (bits).
    public static final int EV_HEAL = 1, EV_HEALTH_FULL = 2, EV_RELAY = 4, EV_UNSEALED = 8, EV_DESTROYED = 16,
            EV_COMPLETE = 64, EV_HOME_SHUT = 128;

    public final Level level;
    public final Array<Ring> heals = new Array<>(), relays = new Array<>();
    public final Ring home;             // the heist's beacon, else null
    public final Vector3 core = new Vector3(), coreUp = new Vector3();
    public final boolean hasCore;
    public boolean coreDown, complete;
    public float time, result = -1f;    // result: the clock (or the lap) when completed
    /** Where the last heal or relay event happened, for the view's effects. */
    public final Vector3 eventAt = new Vector3();
    private boolean wasSealed;
    private float homeNote;              // s until "beacon shut" may be reported again

    public LevelRun(Level level, SkyWorld world) {
        this.level = level;
        Planet planet = world.planet;
        for (float[] h : level.heals) heals.add(ring(planet, h, HEAL_RADIUS));
        for (float[] r : level.relays) relays.add(ring(planet, r, RELAY_RADIUS));
        hasCore = level.core != null;
        if (hasCore) {
            planet.pointAtPolar(level.core[0], level.core[1] * MathUtils.degRad, level.core[2], core);
            planet.upAt(core, coreUp);
        }
        // The heist's beacon stands just behind the spawn (not on it: the board would start inside it).
        home = level.relic == Level.Relic.HEIST ? ring(planet, new float[] {250f, 180f, 90f}, HOME_RADIUS) : null;
        // Keep every ring and the core clear of pillars (a ring inside a pillar can't be flown).
        for (Ring r : heals) world.clearAround(r.centre, r.radius + 20f);
        for (Ring r : relays) world.clearAround(r.centre, r.radius + 20f);
        if (hasCore) world.clearAround(core, SHIELD_RADIUS + 20f);
        if (home != null) world.clearAround(home.centre, home.radius + 20f);
        homeNote = 0f;
        restart();
    }

    private static Ring ring(Planet planet, float[] p, float radius) {
        Ring r = new Ring();
        planet.pointAtPolar(p[0], p[1] * MathUtils.degRad, p[2], r.centre);
        planet.upAt(r.centre, r.up);
        r.radius = radius;
        return r;
    }

    /** Everything back to the start: rings lit, relays dark, the core whole, the clock at zero. */
    public void restart() {
        for (Ring r : heals) r.taken = false;
        for (Ring r : relays) r.taken = false;
        coreDown = complete = false;
        time = 0f;
        result = -1f;
        wasSealed = level.relic == Level.Relic.RELAYS || level.relic == Level.Relic.GUARDED;   // the heist's core has no shield
    }

    /**
     * Shot down or crashed. Healing rings come back (health is full again). A dogfight level and
     * the heist restart whole (the dogfight rebuilds the core and turrets), so their clock and relays
     * do too: a lit relay kept across a reset clock would let a death buy a faster time. A pursuit
     * level restarts only the wave, and its clock runs on.
     */
    public void onDeath() {
        if (complete) return;
        for (Ring r : heals) r.taken = false;
        if (level.kind == Level.Kind.DOGFIGHT || level.relic == Level.Relic.HEIST) {
            for (Ring r : relays) r.taken = false;
            coreDown = false;
            time = 0f;
            wasSealed = level.relic == Level.Relic.RELAYS || level.relic == Level.Relic.GUARDED;
        }
    }

    public int relaysLit() {
        int n = 0;
        for (Ring r : relays) if (r.taken) n++;
        return n;
    }

    public int healsLeft() {
        int n = 0;
        for (Ring r : heals) if (!r.taken) n++;
        return n;
    }

    /** True while the core's shield is up. */
    public boolean sealed(Dogfight df) {
        if (!hasCore || coreDown) return false;
        if (level.relic == Level.Relic.RELAYS) return relaysLit() < relays.size;
        if (level.relic == Level.Relic.GUARDED) return df == null || df.turretsAlive() > 0;
        return false;
    }

    /** True while the home beacon lets the board in: the heist's waves are all down. */
    public boolean homeOpen(Dogfight df) { return home != null && df != null && df.cleared; }

    /**
     * One fixed step after the board moved from `from` to `to`. `df` and `race` are the dogfight
     * and race the level runs with (either may be null). Returns EV_* bits.
     */
    public int update(Vector3 from, Vector3 to, Dogfight df, Race race, Tunables t, float dt) {
        int ev = 0;
        homeNote = Math.max(0f, homeNote - dt);
        if (complete) return 0;
        boolean dead = df != null && df.dead;
        if (!dead) time += dt;
        if (dead) return 0;
        for (Ring r : heals) {
            if (r.taken || !passes(r.centre, r.radius, from, to)) continue;
            if (df == null || df.hp >= t.playerHp) { ev |= EV_HEALTH_FULL; continue; }
            df.heal(level.healAmount, t);
            r.taken = true;
            eventAt.set(r.centre);
            ev |= EV_HEAL;
        }
        for (Ring r : relays) {
            if (r.taken || !passes(r.centre, r.radius, from, to)) continue;
            r.taken = true;
            eventAt.set(r.centre);
            ev |= EV_RELAY;
        }
        boolean sealed = sealed(df);
        if (df != null) df.coreShield = sealed;
        if (hasCore && !coreDown) {
            if (wasSealed && !sealed) ev |= EV_UNSEALED;
            if (df != null && df.core != null && !df.core.alive) {   // the gun brought it down
                coreDown = true;
                eventAt.set(core);
                ev |= EV_DESTROYED;
                if (level.relic == Level.Relic.HEIST) df.releaseWaves();
            }
        }
        wasSealed = sealed;
        if (home != null && coreDown && passes(home.centre, home.radius, from, to)) {
            if (homeOpen(df)) {
                ev |= finish(df, time);
            } else if (homeNote <= 0f) { ev |= EV_HOME_SHUT; homeNote = 3f; }
        }
        if (!complete) {
            switch (level.relic) {
                case RELAYS: case GUARDED: if (coreDown) ev |= finish(df, time); break;
                case HEIST: break;
                default:
                    if (level.kind == Level.Kind.RACE) {
                        if (race != null && race.laps >= level.laps) ev |= finish(df, race.lastLap);
                    } else if (df != null && df.cleared) ev |= finish(df, time);
                    break;
            }
        }
        return ev;
    }

    /** Captures only (-PlevelDone): the level won now, to show its result card. */
    void finishNow(Dogfight df) { if (!complete) finish(df, time); }

    private int finish(Dogfight df, float clock) {
        complete = true;
        result = clock;
        if (df != null) df.ceaseFire = true;   // the level is won: nothing shoots the player any more
        return EV_COMPLETE;
    }

    /** The race par for a track: its length at the level's par speed, or -1 without one. */
    public static float par(Level level, RaceTrack track) {
        return level.parSpeed > 0f && track != null ? track.length() / level.parSpeed : -1f;
    }

    private static final Vector3 seg = new Vector3(), rel = new Vector3();   // one game thread

    /**
     * True if the step from a to b passed within `radius` of `centre` (rings are drawn facing the
     * camera, so "through the circle you see" is "near its centre", as the race gates are).
     */
    public static boolean passes(Vector3 centre, float radius, Vector3 a, Vector3 b) {
        seg.set(b).sub(a);
        float len2 = seg.len2();
        float f = len2 > 1e-9f ? MathUtils.clamp(rel.set(centre).sub(a).dot(seg) / len2, 0f, 1f) : 0f;
        return seg.scl(f).add(a).dst2(centre) <= radius * radius;
    }
}
