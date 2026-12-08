package relicrider;

import java.util.EnumSet;

/**
 * One level of the campaign (levels-brief.md): what is flown (a race, a dogfight or pursuers), its layout, and what completes it. Plain data; the numbers it sets on
 * the tunables replace the file's for the level only (the game re-reads the file for every other
 * mode). Places are polar from the spawn: metres along the ground, degrees right of the spawn
 * heading, metres above the ground.
 *
 * The ladder introduces one mechanic at a time (introduce, develop, twist, conclude): gates, then
 * the gun, then a relic to shoot down, then flak (with the healing rings that answer it), then
 * pursuers, then escaping home under fire. LevelTest holds the ladder to that.
 */
public final class Level {
    public enum Kind { RACE, DOGFIGHT, PURSUIT }

    /** How the level's relic (an ancient core, destroyed with the gun) is shielded and what its fall asks. */
    public enum Relic {
        NONE,
        /** Shielded until every relay ring has been flown through; destroying it completes the level. */
        RELAYS,
        /** Shielded until every turret is down; destroying it completes the level. */
        GUARDED,
        /** Open, among turrets; destroying it launches the pursuer waves, then the board must reach the
         * home beacon, which opens once the waves are down. Dying rebuilds it. */
        HEIST
    }

    /** What a player has to know to finish a level; each level adds at most one (LevelTest). */
    public enum Mechanic { GATES, CORE, GUN, FLAK, PURSUERS, ESCAPE }

    public final int number;            // 1-based place in the campaign
    public final String name, blurb, intro;
    public final Kind kind;
    public final Relic relic;
    public final EnumSet<Mechanic> mechanics;
    /**
     * The look the level is flown in (view only), so a player climbing the ladder meets every look
     * (levels-brief.md, "Looks"). Each look's fixed sun must stand over the level's objectives
     * (LevelTest): Bronze's sun sits behind the spawn heading and sets ~1 km out ahead.
     */
    public Theme look = Theme.DAY;

    // Race
    public int gates = 20, laps = 1;
    public float loopRadius = 1500f, wobble = 250f, gateRadius = 15f, minHeight = 30f, maxHeight = 105f;
    public float parSpeed;              // m/s: par is the loop's length at this average speed (0 = no par)
    public long trackSeed = 11L;
    // Dogfight
    public int balloons;
    public float[][] clusters = {};     // {turrets, distance, azimuth deg}
    // Pursuit
    public int waves;
    // Extras: polar places {distance, azimuth deg, height}
    public float[][] heals = {}, relays = {};
    public float[] core;                // the relic, or null
    public float healAmount = 30f;      // hull points a healing ring gives back

    Level(int number, String name, String blurb, String intro, Kind kind, Relic relic, EnumSet<Mechanic> mechanics) {
        this.number = number;
        this.name = name;
        this.blurb = blurb;
        this.intro = intro;
        this.kind = kind;
        this.relic = relic;
        this.mechanics = mechanics;
    }

    public int turrets() {
        int n = 0;
        for (float[] c : clusters) n += (int) c[0];
        return n;
    }

    /** True if this level has the gun. */
    public boolean armed() { return kind == Kind.DOGFIGHT || kind == Kind.PURSUIT; }

    /** Set the mode switches and the level's own numbers on the tunables (fresh from the file). */
    public void apply(Tunables t) {
        t.race = kind == Kind.RACE;
        t.dogfight = armed();
        t.pursuit = kind == Kind.PURSUIT;
        if (kind == Kind.RACE) {
            t.raceGates = gates;
            t.raceLoopRadius = loopRadius;
            t.raceWobble = wobble;
            t.raceGateRadius = gateRadius;
            t.raceMinHeight = minHeight;
            t.raceMaxHeight = maxHeight;
        }
        t.dogfightBalloons = balloons;
        t.dogfightTurrets = turrets();
        t.pursuitWaves = Math.max(1, waves);
    }

    /** The menu mode this level flies as (what "flying now" and the HUD's controls follow). */
    public GameMode mode() {
        switch (kind) {
            case RACE: return GameMode.RACE;
            case DOGFIGHT: return GameMode.DOGFIGHT;
            case PURSUIT: return GameMode.PURSUIT;
            default: return GameMode.FREE;
        }
    }

    private static EnumSet<Mechanic> of(Mechanic first, Mechanic... rest) { return EnumSet.of(first, rest); }

    /** The campaign, in order. */
    public static final Level[] ALL = build();

    private static Level[] build() {
        Mechanic G = Mechanic.GATES, C = Mechanic.CORE, U = Mechanic.GUN, F = Mechanic.FLAK, P = Mechanic.PURSUERS, K = Mechanic.ESCAPE;

        Level l1 = new Level(1, "First Light", "Six wide gates on a gentle loop",
                "Hold W for thrust, steer with the mouse. Fly through the green gate.", Kind.RACE, Relic.NONE, of(G));
        l1.gates = 6; l1.loopRadius = 700f; l1.wobble = 60f; l1.gateRadius = 22f; l1.minHeight = 50f; l1.maxHeight = 75f;
        l1.look = Theme.DAY;
        l1.parSpeed = 230f; l1.trackSeed = 3L;

        Level l2 = new Level(2, "Pillar Circuit", "Twelve gates, low between the pillars",
                "Tighter gates, lower and further apart. A and D swing the tail for sharp carves.", Kind.RACE, Relic.NONE, of(G));
        l2.gates = 12; l2.loopRadius = 1100f; l2.wobble = 180f; l2.gateRadius = 15f; l2.minHeight = 30f; l2.maxHeight = 95f;
        l2.look = Theme.ECLIPSE;
        l2.parSpeed = 200f; l2.trackSeed = 5L;

        Level l3 = new Level(3, "Target Practice", "Six balloons that don't shoot back",
                "Hold left mouse to fire. A target near your nose locks; green brackets mean you'll hit.", Kind.DOGFIGHT, Relic.NONE, of(U));
        l3.balloons = 6;
        l3.look = Theme.EMBER;

        // The core needs the gun, so the first relic follows the first shooting.
        Level l4 = new Level(4, "The Sleeping Core", "Wake five relays, then destroy the core",
                "Something old sleeps out there. Fly through its five relay rings to break the seal, then shoot it down.",
                Kind.DOGFIGHT, Relic.RELAYS, of(U, C));
        l4.relays = new float[][] {{400, -5, 45}, {750, 5, 35}, {1100, -4, 55}, {1450, 6, 30}, {1800, -3, 45}};
        l4.look = Theme.RELIC;
        l4.core = new float[] {2050, 0, 28};

        Level l5 = new Level(5, "Flak Alley", "Three flak turrets, and rings that mend",
                "Turrets glow, then fire where you're going: change your turn after the glow. Green rings mend the hull.",
                Kind.DOGFIGHT, Relic.NONE, of(U, F));
        l5.clusters = new float[][] {{3, 1300, 20}};
        l5.look = Theme.EMBER;
        l5.heals = new float[][] {{750, 12, 70}, {1000, 32, 60}, {1100, 6, 95}};

        Level l6 = new Level(6, "The Guarded Core", "Six turrets shield a relic",
                "The core's shield holds while any turret stands. Take them down, then destroy it.",
                Kind.DOGFIGHT, Relic.GUARDED, of(U, F, C));
        l6.clusters = new float[][] {{3, 1300, 34}, {3, 1600, -52}};
        l6.look = Theme.RELIC;
        l6.core = new float[] {1450, -8, 45};
        l6.heals = new float[][] {{850, 22, 70}, {1050, 46, 60}, {1150, -36, 80}, {1350, -62, 60}};

        Level l7 = new Level(7, "First Contact", "One board that hunts you",
                "A pursuer: slower than you, and it turns wider. Turn into it and shoot it down.",
                Kind.PURSUIT, Relic.NONE, of(U, P));
        l7.waves = 1;
        l7.look = Theme.BRONZE;
        l7.heals = new float[][] {{600, 90, 150}, {600, -90, 150}};

        Level l8 = new Level(8, "The Pack", "Waves of one, two, then three",
                "They warn each other. Use the rings to stay in the fight.", Kind.PURSUIT, Relic.NONE, of(U, P));
        l8.waves = 3;
        l8.look = Theme.BRONZE;
        l8.heals = new float[][] {{700, 45, 150}, {700, 135, 150}, {700, -45, 150}, {700, -135, 150}};

        Level l9 = new Level(9, "The Heist", "Destroy the core and get home",
                "Destroying the core wakes the hunters. Shoot them down, then fly home through the beacon.",
                Kind.PURSUIT, Relic.HEIST, of(U, F, P, C, K));
        l9.look = Theme.ECLIPSE;
        l9.clusters = new float[][] {{3, 1800, 24}};
        l9.core = new float[] {1800, 24, 40};
        l9.waves = 2;
        l9.heals = new float[][] {{1350, 18, 80}, {1500, 40, 70}, {850, 10, 100}, {450, -12, 110}};

        return new Level[] {l1, l2, l3, l4, l5, l6, l7, l8, l9};
    }
}
