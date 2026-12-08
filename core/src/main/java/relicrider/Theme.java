package relicrider;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.Vector3;

/**
 * A visual type: every colour and lighting number the view uses, so the same world can be drawn
 * in different moods. View only: nothing in the simulation reads it. Plain data, no Gdx.* calls.
 * {@link WorldShader} bakes the GLSL numbers into its source as constants (a switch recompiles the
 * shaders); the HUD and overlay colours are copied into the game's palette.
 *
 * DAY is the 2026-12-07 polish pass, unchanged. EMBER is the darker, edgier prototype: a low red
 * sun under a storm front, black basalt and ash, glowing lava pools and cracks, backlit rims,
 * cyan rings against the warm world, a near-square HUD with a hot accent.
 */
public final class Theme {
    public final String label;

    // Sun and sky.
    /**
     * Toward the sun, fixed in the world: as seen at the spawn (the north pole / the flat world).
     * On the globe the far side is night: the sky and light blend to the night palette as the sun
     * sinks below the local horizon ({@link Look#daylight}).
     */
    public final Vector3 sunAtPole;
    float[] sunCol, sunDisc, horizon, zenith, haze, hot;
    float sunStrength, glowWide, glowWidePow, glowTight, glowTightPow, zenithPow, hotPow, hotFall, hotAmount;
    /** Sun disc edge (cosine of the angle from its centre: start and full). */
    float discFrom, discTo;
    // Ground.
    float[] grass, grass2, woods, dry, shore, waterDeep;
    float dryAmount, cracks;
    /** Lakes are lava (glowing) instead of water. */
    boolean lava;
    // Rock.
    float[] moss, rockGlow;
    // Light.
    float[] ambientDown, ambientUp, rim;
    float rimAmount, rimSun;
    // Grade.
    float saturation, curve;
    float[] shadowTint;
    /** Fog distance, as a multiple of the world's base fog end. */
    public float fogScale;

    // Features off by default (Day and Ember leave them so; numbers that are 0 add nothing).
    /** Ground cracks: colour, and 1 = glowing (drawn over the light), 0 = a lit vein in the ground. */
    float[] crackColor = c(0f, 0f, 0f);
    float crackGlow = 1f;
    /**
     * Bands round the pillars every bandSpacing m of height (0: none), bandWidth m thick: glowing
     * edges in bandGlow with blocky runes inside (runes 0..1, how many), pulsing over `pulse` s
     * (0: steady), the plate inside scaled by bandAlbedo, its edges darkened by seam, and patina
     * (0..1, in the moss colour) streaking down from each band.
     */
    float[] bandGlow = c(0f, 0f, 0f);
    float bandSpacing = 0f, bandWidth = 1f, bandAlbedo = 1f, seam = 0f, runes = 0f, pulse = 0f, patina = 0f;
    /** Circuit traces on the ground: colour, glow everywhere, extra glow near pillar bases (0: none). */
    float[] circuit = c(0f, 0f, 0f);
    float circuitBase = 0f, circuitNear = 0f;
    /** Stars in the sky by day too (0: only at night, 1: the full count). */
    float stars = 0f;
    /** A corona round the sun disc (an eclipse: a dark disc), fading out to coronaFrom (cosine). */
    float[] corona = c(0f, 0f, 0f);
    float coronaFrom = 0.996f;
    /** Sun highlight on pillars and on everything else (board, rings, turrets), and its sharpness. */
    float specRock = 0f, specPlain = 0f, specPow = 40f;
    /** The sun's glint on water. */
    float glint = 1.5f;
    /** Cloud clusters, as a multiple of the base count. */
    public float cloudDensity = 1f;

    // Night: where the sun is below the local horizon (the far side of the globe).
    float[] nightHorizon, nightZenith, nightHaze, nightAmbientUp, nightAmbientDown, nightCloudLo, nightCloudHi;
    /** Stars at night (0..), on top of `stars` by day. */
    float nightStars;
    /** A sunset band toward the sun while it is near the horizon, and how strong (0: none). */
    float[] twilight = c(0f, 0f, 0f);
    float dusk;

    private Theme night(float[] horizon, float[] zenith, float[] haze, float[] ambUp, float[] ambDown,
                        float[] cloudLo, float[] cloudHi, float stars) {
        nightHorizon = horizon; nightZenith = zenith; nightHaze = haze; nightAmbientUp = ambUp; nightAmbientDown = ambDown;
        nightCloudLo = cloudLo; nightCloudHi = cloudHi; nightStars = stars;
        return this;
    }

    // Billboards, trails, overlays.
    float[] cloudLo, cloudHi, dust, trail, streak, veil, flash, vignette;
    float vignetteAlpha;
    boolean trailAdditive;
    // Materials.
    float[][] stones;
    float[] deck, accent, suit, skin, ringDiffuse, ringGlow;

    /**
     * Rings and gates ({@link RingShape}): sides of the outline (0 a circle, 4 a square, 6 a
     * hexagon), the first side's outward normal in degrees (-90 = flat at the bottom), flat faces
     * round the bar (0 = round). How they move: a clockwork step of one side every `ringTick` s,
     * the glow breathing over `ringPulse` s by `ringPulseDepth`, a smoulder `ringFlicker` (0..1);
     * 0 = still. `ringSpark` colours the burst when you fly through one.
     */
    int ringSides = 0, ringTube = 0;
    float ringTwist = -90f, ringTick = 0f, ringPulse = 0f, ringPulseDepth = 0f, ringFlicker = 0f;
    float[] ringSpark = c(1f, 0.72f, 0.3f);

    public RingShape ringShape() { return new RingShape(ringSides, ringTwist, ringTube); }

    // HUD and menu.
    final Color hudText, hudMuted, hudGood, hudBad, hudTrack, hudAccent, hudChip, hudDebug,
            menuDim, menuPanel, menuRow, menuText, menuMuted;
    /** Corner radius, as a multiple of the base radii: 1 round, near 0 square. */
    float corner;

    private Theme(String label, Vector3 sun, Color[] hud) {
        this.label = label;
        sunAtPole = sun.nor();
        hudText = hud[0]; hudMuted = hud[1]; hudGood = hud[2]; hudBad = hud[3]; hudTrack = hud[4];
        hudAccent = hud[5]; hudChip = hud[6]; hudDebug = hud[7]; menuDim = hud[8]; menuPanel = hud[9];
        menuRow = hud[10]; menuText = hud[11]; menuMuted = hud[12];
    }

    private static float[] c(float r, float g, float b) { return new float[]{r, g, b}; }

    public static final Theme DAY = day(), EMBER = ember(), RELIC = relic(), BRONZE = bronze(), ECLIPSE = eclipse();
    /** In menu order. The three after Ember are for the jam theme "ancient technology" (looks-brief.md). */
    public static final Theme[] ALL = {DAY, EMBER, RELIC, BRONZE, ECLIPSE};

    /** The theme with this label (case ignored), or DAY. */
    public static Theme named(String label) {
        for (Theme t : ALL) if (t.label.equalsIgnoreCase(label)) return t;
        return DAY;
    }

    public int index() {
        for (int i = 0; i < ALL.length; i++) if (ALL[i] == this) return i;
        return 0;
    }

    private static Theme day() {
        Theme t = new Theme("Day", new Vector3(0.55f, 0.7f, 0.45f), new Color[]{
                new Color(0.97f, 0.98f, 1f, 1f), new Color(0.84f, 0.89f, 0.96f, 0.9f), new Color(0.45f, 0.95f, 0.5f, 1f),
                new Color(1f, 0.38f, 0.3f, 1f), new Color(0.05f, 0.08f, 0.13f, 0.5f), new Color(1f, 0.72f, 0.2f, 1f),
                new Color(0.06f, 0.09f, 0.14f, 0.6f), new Color(0f, 0.02f, 0.05f, 0.6f), new Color(0.03f, 0.05f, 0.08f, 0.55f),
                new Color(0.09f, 0.11f, 0.15f, 0.94f), new Color(0.17f, 0.21f, 0.28f, 1f), new Color(0.95f, 0.96f, 0.98f, 1f),
                new Color(0.66f, 0.71f, 0.79f, 1f)});
        t.sunCol = c(1f, 0.92f, 0.76f); t.sunDisc = c(1f, 0.98f, 0.92f);
        t.horizon = c(0.72f, 0.84f, 0.95f); t.zenith = c(0.22f, 0.45f, 0.84f); t.haze = c(0.62f, 0.72f, 0.80f);
        t.hot = t.horizon;
        t.sunStrength = 0.95f; t.glowWide = 0.20f; t.glowWidePow = 5f; t.glowTight = 0.35f; t.glowTightPow = 40f;
        t.zenithPow = 0.55f; t.hotPow = 3f; t.hotFall = 2f; t.hotAmount = 0f;
        t.discFrom = 0.99955f; t.discTo = 0.99975f;
        t.grass = c(0.30f, 0.45f, 0.21f); t.grass2 = c(0.42f, 0.52f, 0.25f); t.woods = c(0.17f, 0.30f, 0.15f);
        t.dry = c(0.60f, 0.57f, 0.36f); t.dryAmount = 0.7f; t.shore = c(0.80f, 0.74f, 0.55f);
        t.waterDeep = c(0.10f, 0.25f, 0.35f); t.cracks = 0f; t.lava = false;
        t.moss = c(0.30f, 0.46f, 0.20f); t.rockGlow = c(0f, 0f, 0f);
        t.ambientDown = c(0.36f, 0.37f, 0.30f); t.ambientUp = c(0.54f, 0.64f, 0.80f);
        t.rim = c(0.55f, 0.70f, 0.95f); t.rimAmount = 0.28f; t.rimSun = 0f;
        t.saturation = 1.12f; t.curve = 0.3f; t.shadowTint = c(0f, 0f, 0f);
        t.fogScale = 1f;
        t.cloudLo = c(0.8f, 0.8f, 0.824f); t.cloudHi = c(1f, 1f, 1.03f);
        t.dust = c(0.62f, 0.57f, 0.47f); t.trail = c(1f, 1f, 1f); t.streak = c(0.95f, 0.97f, 1f); t.trailAdditive = false;
        t.veil = c(0.94f, 0.96f, 1f); t.flash = c(0.94f, 0.96f, 1f);
        t.vignette = c(0f, 0.02f, 0.06f); t.vignetteAlpha = 0.42f;
        t.stones = new float[][]{c(0.78f, 0.70f, 0.60f), c(0.74f, 0.64f, 0.52f), c(0.70f, 0.54f, 0.46f), c(0.68f, 0.68f, 0.66f)};
        t.deck = c(0.96f, 0.95f, 0.91f); t.accent = c(0.95f, 0.33f, 0.2f); t.suit = c(0.14f, 0.22f, 0.45f); t.skin = c(0.86f, 0.66f, 0.52f);
        t.ringDiffuse = c(1f, 0.55f, 0.18f); t.ringGlow = c(0.35f, 0.14f, 0.02f);
        t.corner = 1f;
        t.twilight = c(0.95f, 0.50f, 0.25f); t.dusk = 0.9f;
        return t.night(c(0.09f, 0.12f, 0.20f), c(0.01f, 0.015f, 0.04f), c(0.04f, 0.05f, 0.07f), c(0.14f, 0.18f, 0.30f),
                c(0.04f, 0.045f, 0.05f), c(0.04f, 0.045f, 0.07f), c(0.12f, 0.14f, 0.20f), 1f);
    }

    private static Theme ember() {
        // The sun sits ~9 degrees up, ahead and to the right of the spawn heading (-Z): the first view
        // looks into the sunset, pillars stand as silhouettes with lit orange edges.
        Theme t = new Theme("Ember", new Vector3(0.5f, 0.16f, -0.85f), new Color[]{
                new Color(0.98f, 0.95f, 0.92f, 1f), new Color(0.82f, 0.76f, 0.72f, 0.9f), new Color(0.45f, 0.95f, 0.5f, 1f),
                new Color(1f, 0.30f, 0.25f, 1f), new Color(0.08f, 0.04f, 0.03f, 0.6f), new Color(1f, 0.40f, 0.14f, 1f),
                new Color(0.20f, 0.10f, 0.07f, 0.78f), new Color(0.02f, 0.01f, 0.01f, 0.66f), new Color(0.02f, 0.01f, 0.01f, 0.6f),
                new Color(0.05f, 0.045f, 0.045f, 0.95f), new Color(0.17f, 0.085f, 0.06f, 1f), new Color(0.96f, 0.93f, 0.90f, 1f),
                new Color(0.62f, 0.57f, 0.54f, 1f)});
        t.sunCol = c(1f, 0.50f, 0.24f); t.sunDisc = c(1f, 0.82f, 0.58f);
        t.horizon = c(0.17f, 0.13f, 0.15f); t.zenith = c(0.035f, 0.04f, 0.07f); t.haze = c(0.09f, 0.06f, 0.06f);
        t.hot = c(0.80f, 0.30f, 0.12f);
        t.sunStrength = 1.5f; t.glowWide = 0.30f; t.glowWidePow = 4f; t.glowTight = 0.55f; t.glowTightPow = 30f;
        t.zenithPow = 0.45f; t.hotPow = 3f; t.hotFall = 2.5f; t.hotAmount = 1f;
        t.discFrom = 0.9990f; t.discTo = 0.9994f;
        t.grass = c(0.20f, 0.18f, 0.15f); t.grass2 = c(0.28f, 0.24f, 0.17f); t.woods = c(0.08f, 0.075f, 0.07f);
        t.dry = c(0.30f, 0.17f, 0.10f); t.dryAmount = 0.6f; t.shore = c(0.07f, 0.045f, 0.04f);
        t.waterDeep = c(0.85f, 0.24f, 0.03f); t.cracks = 1f; t.lava = true;
        t.crackColor = c(0.68f, 0.192f, 0.024f); t.crackGlow = 1f;
        t.moss = c(0.24f, 0.22f, 0.21f); t.rockGlow = c(0.55f, 0.14f, 0.03f);
        t.ambientDown = c(0.30f, 0.14f, 0.08f); t.ambientUp = c(0.26f, 0.27f, 0.36f);
        t.rim = c(0.35f, 0.45f, 0.75f); t.rimAmount = 0.35f; t.rimSun = 1.2f;
        t.saturation = 1.05f; t.curve = 0.35f; t.shadowTint = c(-0.01f, 0.015f, 0.03f);
        t.fogScale = 0.85f;
        t.cloudLo = c(0.06f, 0.055f, 0.07f); t.cloudHi = c(0.40f, 0.23f, 0.17f);
        t.dust = c(0.16f, 0.13f, 0.12f); t.trail = c(1f, 0.42f, 0.12f); t.streak = c(1f, 0.78f, 0.62f); t.trailAdditive = true;
        t.veil = c(0.10f, 0.08f, 0.09f); t.flash = c(1f, 0.86f, 0.72f);
        t.vignette = c(0.02f, 0f, 0f); t.vignetteAlpha = 0.78f;
        t.stones = new float[][]{c(0.20f, 0.19f, 0.19f), c(0.16f, 0.15f, 0.16f), c(0.25f, 0.15f, 0.13f), c(0.27f, 0.25f, 0.24f)};
        t.deck = c(0.30f, 0.30f, 0.32f); t.accent = c(1f, 0.36f, 0.10f); t.suit = c(0.12f, 0.12f, 0.13f); t.skin = c(0.70f, 0.52f, 0.42f);
        t.ringDiffuse = c(0.25f, 0.85f, 1f); t.ringGlow = c(0.10f, 0.55f, 0.75f);
        // Basalt-column hexagons, point up, faceted, smouldering.
        t.ringSides = 6; t.ringTwist = 0f; t.ringTube = 6; t.ringFlicker = 0.45f; t.ringSpark = c(0.45f, 0.95f, 1f);
        t.corner = 0.15f;
        return t.night(c(0.08f, 0.04f, 0.05f), c(0.01f, 0.008f, 0.015f), c(0.03f, 0.015f, 0.015f), c(0.10f, 0.08f, 0.12f),
                c(0.18f, 0.07f, 0.03f), c(0.03f, 0.02f, 0.02f), c(0.12f, 0.06f, 0.05f), 0.6f);
    }

    private static Color[] hud(float[] text, float[] muted, float[] bad, float[] track, float[] accent, float[] chip,
                               float[] debug, float[] dim, float[] panel, float[] row, float[] menuMuted) {
        return new Color[]{new Color(text[0], text[1], text[2], 1f), new Color(muted[0], muted[1], muted[2], 0.9f),
                new Color(0.45f, 0.95f, 0.5f, 1f), new Color(bad[0], bad[1], bad[2], 1f), new Color(track[0], track[1], track[2], 0.6f),
                new Color(accent[0], accent[1], accent[2], 1f), new Color(chip[0], chip[1], chip[2], 0.78f),
                new Color(debug[0], debug[1], debug[2], 0.66f), new Color(dim[0], dim[1], dim[2], 0.6f),
                new Color(panel[0], panel[1], panel[2], 0.95f), new Color(row[0], row[1], row[2], 1f),
                new Color(text[0], text[1], text[2], 1f), new Color(menuMuted[0], menuMuted[1], menuMuted[2], 1f)};
    }

    /** A buried machine waking at night: moon, stars, obelisks with pulsing cyan glyphs, circuit traces. */
    private static Theme relic() {
        Theme t = new Theme("Relic", new Vector3(0.3f, 0.42f, -0.86f), hud(c(0.90f, 0.97f, 0.97f), c(0.70f, 0.82f, 0.84f),
                c(1f, 0.38f, 0.3f), c(0.02f, 0.06f, 0.07f), c(0.35f, 0.95f, 0.88f), c(0.05f, 0.16f, 0.17f), c(0.01f, 0.03f, 0.04f),
                c(0.01f, 0.02f, 0.03f), c(0.03f, 0.06f, 0.07f), c(0.06f, 0.16f, 0.17f), c(0.58f, 0.70f, 0.72f)));
        t.sunCol = c(0.55f, 0.70f, 0.85f); t.sunDisc = c(0.85f, 0.92f, 0.95f);
        t.horizon = c(0.06f, 0.12f, 0.15f); t.zenith = c(0.01f, 0.02f, 0.04f); t.haze = c(0.03f, 0.05f, 0.06f);
        t.hot = t.horizon;
        t.sunStrength = 0.6f; t.glowWide = 0.12f; t.glowWidePow = 6f; t.glowTight = 0.15f; t.glowTightPow = 60f;
        t.zenithPow = 0.55f; t.hotPow = 3f; t.hotFall = 2f; t.hotAmount = 0f;
        t.discFrom = 0.9975f; t.discTo = 0.9985f; t.stars = 1f;
        t.grass = c(0.07f, 0.10f, 0.09f); t.grass2 = c(0.10f, 0.13f, 0.11f); t.woods = c(0.03f, 0.05f, 0.05f);
        t.dry = c(0.14f, 0.15f, 0.14f); t.dryAmount = 0.6f; t.shore = c(0.12f, 0.14f, 0.13f);
        t.waterDeep = c(0.01f, 0.03f, 0.04f); t.cracks = 0f; t.lava = false;
        t.circuit = c(0.2f, 0.9f, 0.85f); t.circuitBase = 0.35f; t.circuitNear = 1f;
        t.moss = c(0.10f, 0.16f, 0.13f); t.rockGlow = c(0f, 0f, 0f);
        t.bandGlow = c(0.25f, 1f, 0.92f); t.bandSpacing = 20f; t.bandWidth = 1.4f; t.runes = 0.35f; t.pulse = 3f;
        t.ambientDown = c(0.04f, 0.06f, 0.06f); t.ambientUp = c(0.10f, 0.16f, 0.20f);
        t.rim = c(0.3f, 0.9f, 0.85f); t.rimAmount = 0.30f; t.rimSun = 0.4f;
        t.saturation = 1f; t.curve = 0.3f; t.shadowTint = c(-0.01f, 0.01f, 0.02f);
        t.fogScale = 0.9f;
        t.cloudLo = c(0.05f, 0.07f, 0.09f); t.cloudHi = c(0.30f, 0.38f, 0.45f);
        t.dust = c(0.10f, 0.12f, 0.12f); t.trail = c(0.3f, 1f, 0.9f); t.streak = c(0.6f, 0.9f, 1f); t.trailAdditive = true;
        t.veil = c(0.10f, 0.14f, 0.16f); t.flash = c(0.8f, 1f, 1f);
        t.vignette = c(0f, 0.02f, 0.03f); t.vignetteAlpha = 0.65f;
        t.stones = new float[][]{c(0.16f, 0.18f, 0.18f), c(0.13f, 0.15f, 0.16f), c(0.20f, 0.20f, 0.18f), c(0.11f, 0.13f, 0.13f)};
        t.deck = c(0.75f, 0.80f, 0.80f); t.accent = c(0.25f, 0.95f, 0.88f); t.suit = c(0.08f, 0.10f, 0.12f); t.skin = c(0.70f, 0.56f, 0.48f);
        t.ringDiffuse = c(0.14f, 0.17f, 0.17f); t.ringGlow = c(0.15f, 0.75f, 0.70f);
        // Square stone frames like the obelisks, their glow pulsing with the glyph bands.
        t.ringSides = 4; t.ringTube = 4; t.ringPulse = 3f; t.ringPulseDepth = 0.7f; t.ringSpark = c(0.3f, 1f, 0.92f);
        t.corner = 0.3f;
        // Its "sun" is the moon: past moonset, darker still, more stars.
        return t.night(c(0.02f, 0.05f, 0.07f), c(0.004f, 0.01f, 0.02f), c(0.01f, 0.02f, 0.03f), c(0.05f, 0.09f, 0.11f),
                c(0.02f, 0.03f, 0.03f), c(0.02f, 0.03f, 0.04f), c(0.10f, 0.13f, 0.16f), 1.3f);
    }

    /** A clockwork forge under amber smog: bronze pylons with plate bands and verdigris, slag, oil pools, brass rings. */
    private static Theme bronze() {
        // The sun ~15 degrees up behind-left of the spawn heading: you fly toward lit pillar faces.
        Theme t = new Theme("Bronze", new Vector3(-0.55f, 0.26f, 0.80f), hud(c(0.98f, 0.94f, 0.86f), c(0.88f, 0.80f, 0.68f),
                c(1f, 0.35f, 0.25f), c(0.10f, 0.07f, 0.03f), c(0.95f, 0.72f, 0.35f), c(0.22f, 0.15f, 0.07f), c(0.04f, 0.03f, 0.02f),
                c(0.04f, 0.03f, 0.02f), c(0.08f, 0.06f, 0.04f), c(0.20f, 0.14f, 0.07f), c(0.72f, 0.64f, 0.52f)));
        t.sunCol = c(1f, 0.70f, 0.40f); t.sunDisc = c(1f, 0.75f, 0.45f);
        t.horizon = c(0.42f, 0.28f, 0.15f); t.zenith = c(0.10f, 0.07f, 0.05f); t.haze = c(0.22f, 0.15f, 0.09f);
        t.hot = c(0.70f, 0.42f, 0.18f);
        t.sunStrength = 0.95f; t.glowWide = 0.25f; t.glowWidePow = 3f; t.glowTight = 0.3f; t.glowTightPow = 25f;
        t.zenithPow = 0.5f; t.hotPow = 2f; t.hotFall = 2f; t.hotAmount = 0.6f;
        t.discFrom = 0.9985f; t.discTo = 0.9990f;
        t.grass = c(0.16f, 0.12f, 0.09f); t.grass2 = c(0.22f, 0.16f, 0.10f); t.woods = c(0.08f, 0.06f, 0.05f);
        t.dry = c(0.30f, 0.20f, 0.10f); t.dryAmount = 0.6f; t.shore = c(0.10f, 0.07f, 0.05f);
        t.waterDeep = c(0.01f, 0.01f, 0.01f); t.lava = false;
        t.cracks = 0.4f; t.crackColor = c(0.85f, 0.45f, 0.20f); t.crackGlow = 0f;
        t.moss = c(0.18f, 0.55f, 0.45f); t.rockGlow = c(0f, 0f, 0f);
        t.bandSpacing = 14f; t.bandWidth = 1.2f; t.bandAlbedo = 1.18f; t.seam = 0.7f; t.patina = 1f;
        t.specRock = 0.3f; t.specPlain = 1.2f; t.specPow = 40f;
        t.ambientDown = c(0.16f, 0.10f, 0.06f); t.ambientUp = c(0.30f, 0.24f, 0.18f);
        t.rim = c(0.9f, 0.6f, 0.3f); t.rimAmount = 0.2f; t.rimSun = 0.5f;
        t.saturation = 0.9f; t.curve = 0.4f; t.shadowTint = c(0.01f, 0f, -0.01f);
        t.fogScale = 0.75f; t.cloudDensity = 1.5f;
        t.cloudLo = c(0.18f, 0.12f, 0.08f); t.cloudHi = c(0.55f, 0.38f, 0.22f);
        t.dust = c(0.30f, 0.22f, 0.14f); t.trail = c(1f, 0.85f, 0.55f); t.streak = c(0.9f, 0.8f, 0.6f); t.trailAdditive = false;
        t.veil = c(0.35f, 0.25f, 0.15f); t.flash = c(1f, 0.9f, 0.7f);
        t.vignette = c(0.05f, 0.02f, 0f); t.vignetteAlpha = 0.6f;
        t.stones = new float[][]{c(0.45f, 0.30f, 0.15f), c(0.40f, 0.26f, 0.13f), c(0.50f, 0.34f, 0.18f), c(0.36f, 0.24f, 0.14f)};
        t.deck = c(0.20f, 0.14f, 0.10f); t.accent = c(0.95f, 0.72f, 0.35f); t.suit = c(0.12f, 0.10f, 0.08f); t.skin = c(0.78f, 0.58f, 0.45f);
        t.ringDiffuse = c(0.95f, 0.70f, 0.30f); t.ringGlow = c(0f, 0f, 0f);
        // Brass hex nuts, flat-faced, ticking round a side at a time like clockwork.
        t.ringSides = 6; t.ringTube = 4; t.ringTick = 1.5f; t.ringSpark = c(1f, 0.82f, 0.45f);
        t.corner = 0.4f;
        // Smog hides the stars; the forge glow keeps the haze warm.
        return t.night(c(0.14f, 0.08f, 0.04f), c(0.02f, 0.015f, 0.01f), c(0.06f, 0.04f, 0.02f), c(0.16f, 0.12f, 0.09f),
                c(0.12f, 0.07f, 0.04f), c(0.05f, 0.035f, 0.02f), c(0.16f, 0.10f, 0.06f), 0f);
    }

    /** The dead star's observatory: an endless eclipse, pale bone sand, black glass monoliths with gold seams. */
    private static Theme eclipse() {
        Theme t = new Theme("Eclipse", new Vector3(-0.25f, 0.34f, -0.9f), hud(c(0.97f, 0.95f, 0.90f), c(0.82f, 0.78f, 0.86f),
                c(1f, 0.35f, 0.3f), c(0.05f, 0.03f, 0.08f), c(1f, 0.82f, 0.42f), c(0.14f, 0.10f, 0.18f), c(0.02f, 0.01f, 0.03f),
                c(0.02f, 0.01f, 0.03f), c(0.04f, 0.03f, 0.06f), c(0.14f, 0.10f, 0.18f), c(0.66f, 0.62f, 0.70f)));
        t.sunCol = c(1f, 0.88f, 0.70f); t.sunDisc = c(0.01f, 0.005f, 0.02f);
        t.horizon = c(0.16f, 0.10f, 0.20f); t.zenith = c(0.02f, 0.01f, 0.04f); t.haze = c(0.10f, 0.08f, 0.10f);
        t.hot = c(0.35f, 0.18f, 0.40f);
        t.sunStrength = 0.35f; t.glowWide = 0.15f; t.glowWidePow = 8f; t.glowTight = 0f; t.glowTightPow = 40f;
        t.zenithPow = 0.5f; t.hotPow = 2f; t.hotFall = 2f; t.hotAmount = 0.5f;
        t.discFrom = 0.9990f; t.discTo = 0.9992f; t.corona = c(1f, 0.92f, 0.70f); t.coronaFrom = 0.996f; t.stars = 0.6f;
        t.grass = c(0.62f, 0.57f, 0.50f); t.grass2 = c(0.70f, 0.64f, 0.55f); t.woods = c(0.48f, 0.44f, 0.40f);
        t.dry = c(0.75f, 0.70f, 0.62f); t.dryAmount = 0.6f; t.shore = c(0.40f, 0.36f, 0.33f);
        t.waterDeep = c(0.02f, 0.01f, 0.03f); t.cracks = 0f; t.lava = false;
        t.moss = c(0.06f, 0.05f, 0.07f); t.rockGlow = c(0f, 0f, 0f);
        t.bandGlow = c(1f, 0.78f, 0.35f); t.bandSpacing = 18f; t.bandWidth = 0.6f; t.runes = 0f; t.pulse = 0f; t.glint = 0.25f;
        t.specRock = 3f; t.specPlain = 1f; t.specPow = 60f;
        t.ambientDown = c(0.30f, 0.27f, 0.24f); t.ambientUp = c(0.30f, 0.26f, 0.38f);
        t.rim = c(0.6f, 0.5f, 0.8f); t.rimAmount = 0.3f; t.rimSun = 1.4f;
        t.saturation = 1f; t.curve = 0.45f; t.shadowTint = c(0.01f, -0.01f, 0.03f);
        t.fogScale = 1f; t.cloudDensity = 0.5f;
        t.cloudLo = c(0.10f, 0.07f, 0.13f); t.cloudHi = c(0.45f, 0.38f, 0.50f);
        t.dust = c(0.70f, 0.64f, 0.56f); t.trail = c(1f, 0.85f, 0.5f); t.streak = c(0.9f, 0.85f, 1f); t.trailAdditive = true;
        t.veil = c(0.12f, 0.09f, 0.15f); t.flash = c(1f, 0.95f, 0.85f);
        t.vignette = c(0.02f, 0f, 0.04f); t.vignetteAlpha = 0.7f;
        t.stones = new float[][]{c(0.05f, 0.04f, 0.06f), c(0.07f, 0.06f, 0.08f), c(0.04f, 0.04f, 0.05f), c(0.09f, 0.07f, 0.10f)};
        t.deck = c(0.95f, 0.92f, 0.85f); t.accent = c(1f, 0.78f, 0.35f); t.suit = c(0.10f, 0.08f, 0.14f); t.skin = c(0.78f, 0.60f, 0.50f);
        t.ringDiffuse = c(1f, 0.80f, 0.40f); t.ringGlow = c(0.35f, 0.25f, 0.08f);
        // Circles like the eclipse itself, in cut gold, breathing slowly.
        t.ringTube = 8; t.ringPulse = 6f; t.ringPulseDepth = 0.6f; t.ringSpark = c(1f, 0.85f, 0.5f);
        t.corner = 0f;
        // The sand stays faintly lit, so the black monoliths still stand out against it.
        return t.night(c(0.06f, 0.03f, 0.09f), c(0.008f, 0.004f, 0.02f), c(0.04f, 0.03f, 0.05f), c(0.14f, 0.11f, 0.20f),
                c(0.14f, 0.12f, 0.11f), c(0.04f, 0.03f, 0.06f), c(0.15f, 0.12f, 0.20f), 1.2f);
    }
}
