package skysurf;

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
    /** Toward the sun from the north pole / the flat world (carried round the globe by Look.sunDir). */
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

    // Billboards, trails, overlays.
    float[] cloudLo, cloudHi, dust, trail, streak, veil, flash, vignette;
    float vignetteAlpha;
    boolean trailAdditive;
    // Materials.
    float[][] stones;
    float[] deck, accent, suit, skin, ringDiffuse, ringGlow;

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

    public static final Theme DAY = day(), EMBER = ember();
    /** In menu order. */
    public static final Theme[] ALL = {DAY, EMBER};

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
        return t;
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
        t.corner = 0.15f;
        return t;
    }
}
