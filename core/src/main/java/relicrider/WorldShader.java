package relicrider;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.Shader;
import com.badlogic.gdx.graphics.g3d.shaders.DefaultShader;
import com.badlogic.gdx.graphics.g3d.utils.DefaultShaderProvider;
import com.badlogic.gdx.graphics.g3d.utils.RenderContext;
import com.badlogic.gdx.math.Vector3;

/**
 * The world's look in one shader, on top of libGDX's DefaultShader (which still binds the material
 * uniforms and render state): per-pixel sun and sky light with local up (so the globe is lit the
 * same all the way round), a rim of sky light on objects, procedural ground (meadows, woods, lakes)
 * and banded rock on pillars, fog that fades into the sky colour in that direction, and a light
 * colour grade. A material's id picks the variant: "ground", "rock", anything else is plain.
 * GLSL ES 1.00, so the web build runs it too.
 */
public final class WorldShader {
    private WorldShader() { }

    // Per-frame state the game sets before modelBatch.begin.
    /** Unit vector toward the sun. */
    public static final Vector3 sunDir = new Vector3(Theme.DAY.sunAtPole);
    /** Local up at the camera: the sky gradient's up. */
    public static final Vector3 viewUp = new Vector3(0, 1, 0);
    /** Planet centre and radius (radius 0: flat world, up is +Y everywhere). */
    public static final Vector3 planetCentre = new Vector3();
    public static float planetRadius, fogDensity = 1e-6f;
    /** View time in seconds, wrapped by the game (glyph pulse, trace shimmer). */
    public static float time;
    /** Bases of the pillars nearest the camera (x, y, z each), for the circuit traces' glow. */
    static final int PYLONS = 8;
    public static final float[] pylons = new float[PYLONS * 3];
    static { java.util.Arrays.fill(pylons, 1e6f); }

    /** Fog reaching ~97% at `end` metres (1 - e^-3.5). */
    public static void setFogEnd(float end) { fogDensity = 3.5f / (end * end); }

    static final String HEADER =
            "#ifdef GL_ES\n"
            + "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
            + "precision highp float;\n"
            + "#else\n"
            + "precision mediump float;\n"
            + "#endif\n"
            + "#endif\n";

    private static String f(float v) { return Float.toString(v); }

    private static String v3(float[] c) { return "vec3(" + f(c[0]) + ", " + f(c[1]) + ", " + f(c[2]) + ")"; }

    private static String constant(String name, float[] c) { return "const vec3 " + name + " = " + v3(c) + ";\n"; }

    private static String constant(String name, float v) { return "const float " + name + " = " + f(v) + ";\n"; }

    /**
     * The sky gradient, sun glow and colour grade, shared by the sky dome and the world's fog, with
     * the theme's numbers baked in as constants. The horizon warms toward the sun by HOT_AMOUNT
     * (0 in Day); the grade tints the shadows by SHADOW_TINT.
     */
    static String sky(Theme t) {
        return "uniform vec3 u_sunDir;\n"
                + "uniform vec3 u_viewUp;\n"
                + "uniform vec4 u_planet;\n"
                + constant("AIR_H", Look.AIR_HEIGHT) + constant("AIR_TOP", Look.AIR_TOP) + constant("AIR_K", Look.AIR_OPACITY)
                + constant("HORIZON", t.horizon) + constant("ZENITH", t.zenith) + constant("HAZE", t.haze)
                + constant("HOT", t.hot) + constant("SUNCOL", t.sunCol) + constant("SHADOW_TINT", t.shadowTint)
                + constant("ZENITH_POW", t.zenithPow) + constant("HOT_POW", t.hotPow) + constant("HOT_FALL", t.hotFall)
                + constant("HOT_AMOUNT", t.hotAmount) + constant("GLOW_WIDE", t.glowWide) + constant("GLOW_WIDE_POW", t.glowWidePow)
                + constant("GLOW_TIGHT", t.glowTight) + constant("GLOW_TIGHT_POW", t.glowTightPow)
                + constant("SATURATION", t.saturation) + constant("CURVE", t.curve)
                + constant("N_HORIZON", t.nightHorizon) + constant("N_ZENITH", t.nightZenith) + constant("N_HAZE", t.nightHaze)
                + constant("TWILIGHT", t.twilight) + constant("DUSK", t.dusk)
                // Day where the sun is up over the local horizon, night ~7 degrees below it (Look.daylight).
                + "float daylight(float sunHeight) { return smoothstep(-0.12, 0.10, sunHeight); }\n"
                // The sun's colour reddens toward the twilight colour as it nears the horizon (DUSK 0: never).
                + "vec3 sunColor(float sunHeight) { return mix(SUNCOL, TWILIGHT, DUSK * (1.0 - smoothstep(0.02, 0.3, sunHeight))); }\n"
                // The sky's colour toward dir, e its elevation over the horizon (a sine: 1 straight up),
                // sunE the sun's height where that air is, day its daylight there: the night palette where the sun has set there,
                // a sunset band toward it while it is near the horizon, its glow fading as it sinks.
                + "vec3 palette(vec3 dir, float e, float sunE, float day) {\n"
                + "    vec3 c = mix(mix(N_HORIZON, HORIZON, day), mix(N_ZENITH, ZENITH, day), pow(clamp(e, 0.0, 1.0), ZENITH_POW));\n"
                + "    float s = max(dot(dir, u_sunDir), 0.0);\n"
                + "    c = mix(c, HOT, HOT_AMOUNT * day * pow(s, HOT_POW) * (1.0 - clamp(e * HOT_FALL, 0.0, 1.0)));\n"
                + "    float dusk = DUSK * (1.0 - smoothstep(0.0, 0.3, abs(sunE + 0.03)));\n"
                + "    c = mix(c, TWILIGHT, dusk * pow(s, 2.0) * (1.0 - clamp(e * 3.0, 0.0, 1.0)));\n"
                + "    c = mix(c, mix(N_HAZE, HAZE, day), clamp(-e * 3.0, 0.0, 1.0));\n"
                + "    return c + sunColor(sunE) * smoothstep(-0.15, 0.05, sunE) * (GLOW_WIDE * pow(s, GLOW_WIDE_POW) + GLOW_TIGHT * pow(s, GLOW_TIGHT_POW));\n"
                + "}\n"
                // The flat world: one horizon, level, everywhere.
                + "vec3 skyColor(vec3 dir) { float sunE = dot(u_sunDir, u_viewUp); return palette(dir, dot(dir, u_viewUp), sunE, daylight(sunE)); }\n"
                // The globe: a shell of air AIR_TOP deep whose density falls by e every AIR_H metres up
                // (Look.airMetres). Along the ray from o toward d, cut at the ground and at tEnd: rgb is
                // the air's colour, a the metres of sea-level air crossed. Each sample is lit by the sun
                // where it is (day over the day side, the planet's shadow on the far horizon at sunset,
                // a dark limb over the night side). The colour runs from the horizon's haze for a long
                // path to the zenith's for a short one (one column of air or less, or thin air high
                // up), so the haze band sits on the true horizon however far it dips, and from above the
                // air the planet's limb fades from haze through blue to space. info: x that elevation
                // (below 0 where the ray ends on the ground), y the sun's height and z the daylight,
                // both averaged over the air.
                + "vec4 air(vec3 o, vec3 d, float tEnd, out vec3 info) {\n"
                + "    vec3 oc = o - u_planet.xyz;\n"
                + "    float R = u_planet.w;\n"
                + "    float r = length(oc);\n"
                + "    float b = dot(oc, d);\n"
                + "    float top = R + AIR_TOP;\n"
                + "    float hA = b * b - (r - top) * (r + top);\n"
                + "    float t0 = 0.0, t1 = 0.0;\n"
                + "    if (hA > 0.0) { hA = sqrt(hA); t0 = max(0.0, -b - hA); t1 = max(0.0, -b + hA); }\n"
                + "    float hG = b * b - (r - R) * (r + R);\n"
                + "    if (hG > 0.0 && -b - sqrt(hG) > 0.0) t1 = min(t1, -b - sqrt(hG));\n"
                + "    t1 = max(min(t1, tEnd), t0);\n"
                + "    float dt = (t1 - t0) / " + Look.AIR_SAMPLES + ".0;\n"
                + "    float m = 0.0, se = 0.0, dy = 0.0;\n"
                + "    for (int i = 0; i < " + Look.AIR_SAMPLES + "; i++) {\n"
                + "        vec3 p = oc + d * (t0 + (float(i) + 0.5) * dt);\n"
                + "        float lp = length(p);\n"
                + "        float rho = exp(-max(lp - R, 0.0) / AIR_H);\n"
                + "        float sE = dot(u_sunDir, p) / lp;\n"
                + "        m += rho;\n"
                + "        se += rho * sE;\n"
                + "        dy += rho * daylight(sE);\n"
                + "    }\n"
                + "    float sunE = m > 0.0 ? se / m : dot(u_sunDir, oc / r);\n"
                + "    float day = m > 0.0 ? dy / m : daylight(sunE);\n"
                + "    m *= dt;\n"
                + "    float sinDip = sqrt(max(1.0 - (R / r) * (R / r), 0.0));\n"
                + "    float eRel = (dot(d, oc / r) + sinDip) / (1.0 + sinDip);\n"
                // Columns of air crossed, against the most a ray from the ground can cross (to its horizon).
                + "    float graze = 1.0 / sqrt(1.5707963 * R / AIR_H);\n"
                + "    float cols = max(m / AIR_H, 0.001);\n"
                + "    float x = (1.0 / cols - graze) / (1.0 - graze);\n"
                // Eased into 0 and 1 (no kink: a kink shows as a bright ring in the sky).
                + "    x = x < 0.15 ? (x < -0.15 ? 0.0 : (x + 0.15) * (x + 0.15) / 0.6) : x < 0.6 ? x : x < 1.4 ? x - (x - 0.6) * (x - 0.6) / 1.6 : 1.0;\n"
                + "    float e = eRel < 0.0 ? eRel : x;\n"
                + "    info = vec3(e, sunE, day);\n"
                + "    return vec4(palette(d, e, sunE, day), m);\n"
                + "}\n"
                + "vec3 grade(vec3 c) {\n"
                + "    c = clamp(c, 0.0, 1.0);\n"
                + "    float l = dot(c, vec3(0.299, 0.587, 0.114));\n"
                + "    c = clamp(mix(vec3(l), c, SATURATION), 0.0, 1.0);\n"
                + "    c = mix(c, c * c * (3.0 - 2.0 * c), CURVE);\n"
                + "    return clamp(c + SHADOW_TINT * (1.0 - smoothstep(0.0, 0.5, l)), 0.0, 1.0);\n"
                + "}\n";
    }

    static final String VERTEX = HEADER
            + "attribute vec3 a_position;\n"
            + "attribute vec3 a_normal;\n"
            + "uniform mat4 u_projViewTrans;\n"
            + "uniform mat4 u_worldTrans;\n"
            + "uniform mat3 u_normalMatrix;\n"
            + "varying vec3 v_pos;\n"
            + "varying vec3 v_normal;\n"
            + "#ifdef kindRock\n"
            + "varying float v_hb;\n"
            + "#endif\n"
            + "#ifdef kitFlag\n"
            + "attribute vec4 a_mask;\n"
            + "attribute vec3 a_kit;\n"
            + "#endif\n"
            + "#ifdef kitFlag\n"
            + "varying vec4 v_mask;\n"
            + "varying float v_under;\n"
            + "varying float v_top;\n"
            + "#endif\n"
            // A toon prop's per-vertex tint (art/props/build.py: the copper's rust, the gem's facets).
            + "#if defined(colorFlag) && defined(kindToon)\n"
            + "attribute vec4 a_color;\n"
            + "varying vec4 v_tint;\n"
            + "#endif\n"
            + "#ifdef diffuseTextureFlag\n"
            + "attribute vec2 a_texCoord0;\n"
            + "uniform vec4 u_diffuseUVTransform;\n"
            + "varying vec2 v_uv;\n"
            + "#endif\n"
            + "void main() {\n"
            + "    vec4 p = u_worldTrans * vec4(a_position, 1.0);\n"
            + "    v_pos = p.xyz;\n"
            + "    v_normal = normalize(u_normalMatrix * a_normal);\n"
            // Height above the box's own base (unit box, y -0.5..0.5, scaled by its height): the
            // foot darkens and glows there wherever the box stands, on a hill or a mesa top.
            + "#ifdef kindRock\n"
            + "#ifdef kitFlag\n"
            // Kit pillars (KitScenery): merged world-space meshes, so the height and masks come per vertex.
            + "    v_hb = a_kit.x;\n"
            + "    v_mask = a_mask;\n"
            + "    v_under = a_kit.y;\n"
            + "    v_top = step(a_kit.z - 0.05, a_kit.x);\n"
            + "#else\n"
            + "    v_hb = (a_position.y + 0.5) * length(u_worldTrans[1].xyz);\n"
            + "#endif\n"
            + "#endif\n"
            + "#ifdef diffuseTextureFlag\n"
            + "    v_uv = u_diffuseUVTransform.xy + a_texCoord0 * u_diffuseUVTransform.zw;\n"
            + "#endif\n"
            + "#if defined(colorFlag) && defined(kindToon)\n"
            + "    v_tint = a_color;\n"
            + "#endif\n"
            + "    gl_Position = u_projViewTrans * p;\n"
            + "}\n";

    static String fragment(Theme t) {
        return HEADER + sky(t)
            + constant("GRASS", t.grass) + constant("GRASS2", t.grass2) + constant("WOODS", t.woods)
            + constant("DRY", t.dry) + constant("DRY_AMOUNT", t.dryAmount) + constant("SHORE", t.shore)
            + constant("WATER_DEEP", t.waterDeep) + constant("CRACKS", t.cracks) + constant("MOSS", t.moss)
            + constant("ROCK_GLOW", t.rockGlow) + constant("AMBIENT_DOWN", t.ambientDown) + constant("AMBIENT_UP", t.ambientUp)
            + constant("SUN_STRENGTH", t.sunStrength) + constant("RIM", t.rim) + constant("RIM_AMOUNT", t.rimAmount)
            + constant("RIM_SUN", t.rimSun)
            + constant("N_AMBIENT_UP", t.nightAmbientUp) + constant("N_AMBIENT_DOWN", t.nightAmbientDown)
            + constant("CRACK_COLOR", t.crackColor) + constant("CRACK_GLOW", t.crackGlow)
            + constant("BAND_GLOW", t.bandGlow) + constant("BAND_SPACING", Math.max(t.bandSpacing, 1f))
            + constant("BAND_WIDTH", t.bandWidth) + constant("BAND_ALBEDO", t.bandAlbedo) + constant("SEAM", t.seam)
            + constant("RUNES", t.runes) + constant("PULSE", t.pulse) + constant("PATINA", t.patina)
            + constant("CIRCUIT", t.circuit) + constant("CIRCUIT_BASE", t.circuitBase) + constant("CIRCUIT_NEAR", t.circuitNear)
            + constant("BAND_AVG", bandCoverage(t)) + constant("GLINT", t.glint)
            + constant("SPEC_ROCK", t.specRock) + constant("SPEC_PLAIN", t.specPlain) + constant("SPEC_POW", t.specPow)
            + constant("S0", t.stones[0]) + constant("S1", t.stones[1]) + constant("S2", t.stones[2]) + constant("S3", t.stones[3])
            + constant("KIT_BAND_AVG", 0.16f + 0.384f * t.runes) + constant("KIT_SIDE_AVG", 0.11f * (0.16f + 0.384f * t.runes))
            + (t.lava ? "#define themeLava\n" : "")
            + (t.cracks > 0f ? "#define themeCracks\n" : "")
            + (t.bandSpacing > 0f ? "#define themeBands\n" : "")
            + (t.circuitBase + t.circuitNear > 0f ? "#define themeCircuits\n" : "")
            + (t.specRock + t.specPlain > 0f ? "#define themeSpec\n" : "")
            + "varying vec3 v_pos;\n"
            + "varying vec3 v_normal;\n"
            + "#ifdef kindRock\n"
            + "varying float v_hb;\n"
            + "#endif\n"
            + "#ifdef kitFlag\n"
            + "varying vec4 v_mask;\n"
            + "varying float v_under;\n"
            + "varying float v_top;\n"
            + "#endif\n"
            + "uniform vec4 u_cameraPosition;\n"
            + "uniform float u_fogDensity;\n"
            + "uniform float u_time;\n"
            + "#ifdef themeCircuits\n"
            + "uniform vec3 u_pylons[" + PYLONS + "];\n"
            + "#endif\n"
            + "#ifdef diffuseColorFlag\n"
            + "uniform vec4 u_diffuseColor;\n"
            + "#endif\n"
            + "#if defined(colorFlag) && defined(kindToon)\n"
            + "varying vec4 v_tint;\n"
            + "#endif\n"
            + "#ifdef diffuseTextureFlag\n"
            + "uniform sampler2D u_diffuseTexture;\n"
            + "varying vec2 v_uv;\n"
            + "#endif\n"
            + "#ifdef emissiveColorFlag\n"
            + "uniform vec4 u_emissiveColor;\n"
            + "#endif\n"
            + "#ifdef blendedFlag\n"
            + "uniform float u_opacity;\n"
            + "#endif\n"
            // Arithmetic hash (no sin: the same on every GPU) and value noise.
            + "float hash3(vec3 p) {\n"
            + "    p = fract(p * 0.1031);\n"
            + "    p += dot(p, p.zyx + 31.32);\n"
            + "    return fract((p.x + p.y) * p.z);\n"
            + "}\n"
            + "float noise3(vec3 p) {\n"
            + "    vec3 i = floor(p);\n"
            + "    vec3 f = fract(p);\n"
            + "    vec3 u = f * f * (3.0 - 2.0 * f);\n"
            + "    float a = mix(hash3(i), hash3(i + vec3(1.0, 0.0, 0.0)), u.x);\n"
            + "    float b = mix(hash3(i + vec3(0.0, 1.0, 0.0)), hash3(i + vec3(1.0, 1.0, 0.0)), u.x);\n"
            + "    float c = mix(hash3(i + vec3(0.0, 0.0, 1.0)), hash3(i + vec3(1.0, 0.0, 1.0)), u.x);\n"
            + "    float d = mix(hash3(i + vec3(0.0, 1.0, 1.0)), hash3(i + vec3(1.0, 1.0, 1.0)), u.x);\n"
            + "    return mix(mix(a, b, u.y), mix(c, d, u.y), u.z);\n"
            + "}\n"
            // A kit pillar's stone: one of the theme's four, a little lighter or darker (KitScenery).
            + "vec3 stone(float h) {\n"
            + "    float v = 0.84 + 0.16 * fract(h * 4.0);\n"   // Kit.stoneCode: pick and shade in one
            + "    return v * (h < 0.25 ? S0 : h < 0.5 ? S1 : h < 0.75 ? S2 : S3);\n"
            + "}\n"
            + "float fbm(vec3 p) {\n"
            + "    return 0.5 * noise3(p) + 0.3 * noise3(p * 2.03 + 17.0) + 0.2 * noise3(p * 4.01 + 41.0);\n"
            + "}\n"
            + "void main() {\n"
            + "    vec3 up = u_planet.w > 0.0 ? normalize(v_pos - u_planet.xyz) : vec3(0.0, 1.0, 0.0);\n"
            + "    vec3 toCam = u_cameraPosition.xyz - v_pos;\n"
            + "    float dist = length(toCam);\n"
            + "    vec3 V = toCam / max(dist, 0.001);\n"
            + "    vec3 N = normalize(v_normal);\n"
            + "#ifdef kindHair\n"
            + "    if (!gl_FrontFacing) N = -N;\n"   // cards are drawn from both sides
            + "#endif\n"
            + "    vec4 base = vec4(1.0);\n"
            + "#ifdef diffuseColorFlag\n"
            + "    base = u_diffuseColor;\n"
            + "#endif\n"
            + "    vec3 albedo = base.rgb;\n"
            // A prop's detail map (art/props/tile.py): grey, base at 0.5, so 2 x the texel keeps the colour.
            // It darkens the glow too, so a lit gyro ring still shows its slabs and cracks.
            + "    float detailMap = 1.0;\n"
            + "#if defined(diffuseTextureFlag) && !defined(kindGround)\n"
            + "    vec4 texel = texture2D(u_diffuseTexture, v_uv);\n"
            // A painted material (the surfer's baked skin): the texture is the colour itself, not a detail map.
            + "#ifdef kindPainted\n"
            + "    albedo *= texel.rgb;\n"
            // Hair cards (HairView): the strand atlas's alpha cuts them out; no blending, so no sorting and MSAA stays.
            + "#ifdef kindHair\n"
            + "    if (texel.a < 0.5) discard;\n"
            + "#endif\n"
            + "#else\n"
            + "    detailMap = 2.0 * texel.r;\n"
            // Toon (the designer, 2026-12-08): the map's lines are a darker shade of the colour, never black;
            // its G is a shade on top (the balloon's dark crown and neck, bake.py paper; 0.5 = none).
            + "#ifdef kindToon\n"
            + "    detailMap = max(detailMap, TOON_LINE) * 2.0 * texel.g;\n"
            + "#endif\n"
            + "    albedo *= detailMap;\n"
            + "#endif\n"
            + "#endif\n"
            + "#if defined(colorFlag) && defined(kindToon)\n"
            + "    albedo *= v_tint.rgb;\n"   // the copper's rust toward the envelope, the gem's orange facets
            + "#endif\n"
            + "    vec3 glow = vec3(0.0);\n"
            + "    float water = 0.0;\n"
            + "    float vein = 0.0;\n"
            + "#ifdef kindGround\n"
            // The terrain's own normal (local up on the flat world and a smooth globe), so hills
            // are lit by the sun; lakes from the point at sea level under this one (Terrain dug
            // their basins from the same noise there), so the water lies flat in them.
            + "    float hgt = u_planet.w > 0.0 ? length(v_pos - u_planet.xyz) - u_planet.w : 0.0;\n"
            + "    vec3 sea = v_pos - up * hgt;\n"
            + "    float n = fbm(v_pos * 0.0028);\n"
            + "    float m = noise3(v_pos * 0.013 + 5.0);\n"
            + "    float lakes = fbm(sea * 0.0015 + 91.0);\n"
            + "    albedo = mix(GRASS, GRASS2, m);\n"
            + "    albedo = mix(albedo, WOODS, smoothstep(0.55, 0.66, n));\n"
            + "    albedo = mix(albedo, DRY, smoothstep(0.40, 0.30, n) * DRY_AMOUNT);\n"
            // Slopes steeper than ~25 deg bare their rock (the dry tone, darker), high ground dries.
            + "    float slope = 1.0 - dot(N, up);\n"
            + "    albedo = mix(albedo, DRY, smoothstep(120.0, 260.0, hgt) * 0.5);\n"
            + "    albedo = mix(albedo, DRY * 0.62 * (0.8 + 0.4 * noise3(v_pos * 0.05)), smoothstep(0.08, 0.2, slope));\n"
            + "    albedo = mix(albedo, SHORE, smoothstep(0.2835, 0.2795, lakes));\n"
            + "    water = smoothstep(0.279, 0.2765, lakes);\n"
            + "#ifdef diffuseTextureFlag\n"
            + "    float detail = texture2D(u_diffuseTexture, v_uv).r * texture2D(u_diffuseTexture, v_uv * 0.173).r;\n"
            + "    albedo *= mix(1.3 * detail, 1.0, water);\n"
            + "#endif\n"
            + "#ifdef themeCracks\n"
            // Thin cracks through the ground near the pools, fading out with distance (no
            // derivatives in GLSL ES 1.00 to filter them, so far ones would shimmer): a vein of
            // CRACK_COLOR in the ground, or glowing over the light (CRACK_GLOW 1).
            + "    vein = 1.0 - smoothstep(0.0, 0.018, abs(noise3(v_pos * 0.021 + 7.0) - 0.5));\n"
            + "    vein *= smoothstep(0.36, 0.30, lakes) * smoothstep(0.35, 0.6, noise3(v_pos * 0.008 + 13.0)) * (1.0 - smoothstep(180.0, 650.0, dist)) * CRACKS * (1.0 - water);\n"
            + "    albedo = mix(albedo, CRACK_COLOR, vein * (1.0 - CRACK_GLOW));\n"
            + "#endif\n"
            + "#endif\n"
            + "#ifdef kindRock\n"
            + "    float hg = u_planet.w > 0.0 ? length(v_pos - u_planet.xyz) - u_planet.w : v_pos.y;\n"
            + "#ifdef kitFlag\n"
            // Stone per pillar; worn edges (mask b) lighter, metal and panel floors (mask g) darker.
            // Stone per pillar; worn edges (mask b) lighter, metal and panel floors (mask g) darker.
            + "    albedo = stone(v_mask.w) * (1.0 + 0.14 * v_mask.z) * (1.0 - 0.32 * v_mask.y);\n"
            + "#endif\n"
            + "    float band = noise3(vec3(hg * 0.07, 0.0, 0.0) + v_pos * 0.003);\n"
            + "    float fine = noise3(v_pos * 0.25);\n"
            + "    albedo *= (0.7 + 0.45 * band) * (0.94 + 0.12 * fine) * mix(0.68, 1.0, smoothstep(0.0, 35.0, v_hb));\n"
            + "    float mossy = smoothstep(0.7, 0.9, dot(N, up));\n"
            + "#ifdef kitFlag\n"
            // Ledges and lips are a few tenths of a metre: mossed, they break into green dashes at range.
            + "    mossy *= max(1.0 - smoothstep(80.0, 250.0, dist), v_top);\n"
            + "#endif\n"
            + "    albedo = mix(albedo, MOSS * (0.85 + 0.3 * band), mossy);\n"
            + "    glow += ROCK_GLOW * (1.0 - smoothstep(0.0, 7.0, v_hb)) * (0.6 + 0.8 * fine);\n"
            + "#ifdef themeBands\n"
            // Bands every BAND_SPACING m of height on the sides: glowing edge lines with blocky
            // runes between them (a cell hash along the face and up it), a plate tone inside,
            // darkened seams, and patina streaking down from each band (noise squashed along up).
            + "    float side = step(0.5, 1.0 - abs(dot(N, up)));\n"
            + "    vec3 tg = cross(N, up);\n"
            + "    float along = dot(v_pos, tg / max(length(tg), 0.001));\n"
            + "    float cu = along * 1.6;\n"
            + "#ifdef kitFlag\n"
            // Kit pillars: the bands are the collars' band faces (mask r 0.5..1 across the band, bottom
            // to top), so they land on the collars at any height; runes vary per pillar.
            + "    float bt = clamp(v_mask.x * 2.0 - 1.0, 0.0, 1.0);\n"
            + "    float inBand = step(0.25, v_mask.x) * side;\n"
            + "    float eb = min(bt, 1.0 - bt);\n"
            + "    float edgeLine = (1.0 - smoothstep(0.05, 0.11, eb)) * inBand;\n"
            + "    float rune = step(1.0 - RUNES, hash3(vec3(floor(cu), floor(bt * 2.0), v_mask.w * 97.0)))\n"
            + "        * step(0.18, fract(cu)) * step(fract(cu), 0.82) * step(0.2, eb) * inBand;\n"
            + "    float farBox = step(0.05, v_mask.x) * (1.0 - step(0.25, v_mask.x));\n"
            + "#else\n"
            + "    float dB = abs(fract(hg / BAND_SPACING + 0.5) - 0.5) * BAND_SPACING;\n"
            + "    float hw = BAND_WIDTH * 0.5;\n"
            + "    float inBand = (1.0 - smoothstep(hw - 0.04, hw, dB)) * side;\n"
            + "    float edgeLine = smoothstep(hw - 0.14, hw - 0.05, dB) * inBand;\n"
            + "    float rune = step(1.0 - RUNES, hash3(vec3(floor(cu), floor((hg + hw) / max(hw * 0.67, 0.01)), 3.0)))\n"
            + "        * step(0.18, fract(cu)) * step(fract(cu), 0.82) * (1.0 - smoothstep(hw - 0.22, hw - 0.14, dB)) * inBand;\n"
            + "#endif\n"
            + "    float beat = PULSE > 0.0 ? 0.75 + 0.25 * sin(u_time * 6.2831853 / max(PULSE, 0.001) - hg * 0.08) : 1.0;\n"
            + "    albedo *= mix(1.0, BAND_ALBEDO, inBand) * (1.0 - SEAM * edgeLine);\n"
            + "#ifdef kitFlag\n"
            + "    float under = v_under;\n"
            + "#else\n"
            + "    float under = max(BAND_SPACING * (1.0 - fract(hg / BAND_SPACING)) - hw, 0.0);\n"
            + "#endif\n"
            + "    vec3 sp = v_pos * 0.9;\n"
            + "    sp -= up * dot(sp, up) * 0.96;\n"
            + "    float streak = smoothstep(0.4, 0.7, noise3(sp));\n"
            + "    albedo = mix(albedo, MOSS, PATINA * streak * exp(-under / 6.0) * side * (1.0 - inBand));\n"
            // Far away the thin lines would break into sparkling dots: blend to their average glow.
            + "#ifdef kitFlag\n"
            // Far: the band faces' average glow; the far box (no collars, mask r 0.1) its sides' share.
            + "    glow += BAND_GLOW * beat * (mix(edgeLine + rune, KIT_BAND_AVG * inBand, smoothstep(220.0, 600.0, dist)) + KIT_SIDE_AVG * side * farBox);\n"
            + "#else\n"
            + "    glow += BAND_GLOW * beat * mix(edgeLine + rune, BAND_AVG * side, smoothstep(220.0, 600.0, dist));\n"
            + "#endif\n"
            + "#endif\n"
            + "#endif\n"
            // The sun stands still in the world: here it may be low, set (the planet in the way:
            // no direct light, even on a face turned toward it) or long gone (the night ambient).
            + "    float sunUp = dot(up, u_sunDir);\n"
            + "    float lit = smoothstep(-0.06, 0.06, sunUp);\n"
            + "    float dayHere = daylight(sunUp);\n"
            + "    float sun = max(dot(N, u_sunDir), 0.0) * lit;\n"
            + "    vec3 ambient = mix(mix(N_AMBIENT_DOWN, AMBIENT_DOWN, dayHere), mix(N_AMBIENT_UP, AMBIENT_UP, dayHere), dot(N, up) * 0.5 + 0.5);\n"
            + "    vec3 sunCol = sunColor(sunUp);\n"
            + "#ifdef kindToon\n"
            // Toon: the sun in three flat bands (shade, half, full) and one ambient for every facing.
            + "    sun = (0.55 * smoothstep(0.0, 0.04, sun) + 0.45 * smoothstep(0.42, 0.46, sun)) * lit;\n"
            + "    ambient = mix(mix(N_AMBIENT_DOWN, AMBIENT_DOWN, dayHere), mix(N_AMBIENT_UP, AMBIENT_UP, dayHere), 0.6);\n"
            + "#endif\n"
            + "    vec3 c = albedo * (sunCol * SUN_STRENGTH * sun + ambient) + glow;\n"
            + "#ifdef kindGround\n"
            + "    c = mix(c, CRACK_COLOR, vein * CRACK_GLOW);\n"
            + "#ifdef themeCircuits\n"
            // Circuit traces: a Manhattan grid of 14 m cells on the plane facing local up (the
            // dominant axis, so the lines stay straight on the globe), each cell edge a trace or
            // not, nodes at some corners, glowing brighter near the nearest pillars' bases.
            + "    vec3 au = abs(up);\n"
            + "    vec2 q = (au.y >= au.x && au.y >= au.z ? v_pos.xz : (au.x >= au.z ? v_pos.yz : v_pos.xy)) / 14.0;\n"
            + "    vec2 cell = floor(q);\n"
            + "    vec2 f = fract(q);\n"
            + "    float tr = max(step(0.6, hash3(vec3(cell, 5.0))) * (1.0 - smoothstep(0.02, 0.035, f.y)),\n"
            + "                   step(0.6, hash3(vec3(cell, 9.0))) * (1.0 - smoothstep(0.02, 0.035, f.x)));\n"
            + "    tr = max(tr, step(0.6, hash3(vec3(cell, 13.0))) * (1.0 - step(0.06, max(f.x, f.y))));\n"
            + "    float pyl = 0.0;\n"
            + "    for (int i = 0; i < " + PYLONS + "; i++) {\n"
            + "        vec3 dp = v_pos - u_pylons[i];\n"
            + "        pyl = max(pyl, exp(-dot(dp, dp) / 900.0));\n"
            + "    }\n"
            + "    float shimmer = 0.8 + 0.2 * sin(u_time * 2.0 + (cell.x + cell.y) * 1.7);\n"
            + "    c += CIRCUIT * tr * (CIRCUIT_BASE + CIRCUIT_NEAR * pyl) * shimmer * (1.0 - smoothstep(120.0, 450.0, dist)) * (1.0 - water);\n"
            + "#endif\n"
            // Water: the sky reflected (more at grazing angles), a sun glint, a little depth colour.
            + "#ifdef themeLava\n"
            // Lava: a glowing crust broken by brighter flow lines, hottest away from the shore.
            + "    float flow = noise3(v_pos * 0.05 + vec3(0.0, 3.0, 0.0));\n"
            + "    float heat = smoothstep(0.279, 0.262, lakes);\n"
            + "    vec3 lc = WATER_DEEP * (0.25 + 0.75 * heat) * (0.55 + 0.9 * flow) + vec3(0.25, 0.12, 0.0) * smoothstep(0.65, 0.85, flow) * heat;\n"
            + "    float crust = smoothstep(0.5, 0.68, noise3(v_pos * 0.035 + 29.0));\n"
            + "    lc = mix(lc, vec3(0.06, 0.035, 0.03), crust * 0.85);\n"
            + "    c = mix(c, lc, water);\n"
            + "#else\n"
            + "    vec3 R = reflect(-V, up);\n"
            + "    float fres = 0.25 + 0.75 * pow(1.0 - max(dot(V, up), 0.0), 4.0);\n"
            + "    vec3 wc = mix(WATER_DEEP, palette(R, dot(R, up), sunUp, dayHere), fres) + sunCol * pow(max(dot(R, u_sunDir), 0.0), 120.0) * GLINT * lit;\n"
            + "    c = mix(c, wc, water);\n"
            + "#endif\n"
            + "#else\n"
            + "#ifdef kindGem\n"
            // The balloon's gem: the sky mirrored in its facets (more at grazing angles, tinted by the
            // gem) and a facet that flashes white when it catches the sun.
            + "    vec3 Rg = reflect(-V, N);\n"
            + "    float fr = 0.4 + 0.5 * pow(1.0 - max(dot(N, V), 0.0), 2.0);\n"
            // Facets mirroring the open sky above are bright, those mirroring the ground dark: a toon mirror.
            + "    float skyward = step(0.25, dot(Rg, up));\n"
            + "    vec3 mirror = palette(Rg, dot(Rg, up), sunUp, dayHere) * albedo * (0.35 + 1.1 * skyward);\n"
            + "    c = mix(c, mirror * 1.4, fr);\n"
            + "    c += sunCol * SUN_STRENGTH * step(0.9, dot(N, normalize(V + u_sunDir))) * lit;\n"
            + "#endif\n"
            + "#ifndef kindToon\n"   // toon parts stay flat: no rim, no highlight
            // Rim: a cool edge of sky light, and in a backlit theme the sun's colour round the silhouette.
            + "    float edge = pow(1.0 - max(dot(N, V), 0.0), 4.0);\n"
            + "    c += RIM * edge * RIM_AMOUNT + sunCol * edge * RIM_SUN * lit * pow(max(dot(-V, u_sunDir), 0.0), 2.0);\n"
            + "#ifdef themeSpec\n"
            // A sharp sun highlight for metal and glass.
            + "    float spec = pow(max(dot(N, normalize(V + u_sunDir)), 0.0), SPEC_POW) * step(0.0, dot(N, u_sunDir)) * lit;\n"
            + "#ifdef kindRock\n"
            + "#ifdef kitFlag\n"
            + "    c += sunCol * SUN_STRENGTH * spec * SPEC_ROCK * (0.4 + 1.6 * v_mask.y);\n"   // the metal shines
            + "#else\n"
            + "    c += sunCol * SUN_STRENGTH * spec * SPEC_ROCK;\n"
            + "#endif\n"
            + "#else\n"
            + "    c += sunCol * SUN_STRENGTH * spec * SPEC_PLAIN;\n"
            + "#endif\n"
            + "#endif\n"
            + "#endif\n"
            + "#endif\n"
            + "#ifdef emissiveColorFlag\n"
            + "    c += u_emissiveColor.rgb * min(detailMap, 1.0);\n"
            + "#endif\n"
            // Fog by the air between here and the eye: on the globe, thin air from high up leaves
            // the ground below clear while the horizon still fades into the haze.
            + "    float fog;\n"
            + "    vec3 fogCol;\n"
            + "    if (u_planet.w > 0.0) {\n"
            + "        vec3 info;\n"
            + "        vec4 a = air(u_cameraPosition.xyz, -V, dist, info);\n"
            + "        fog = 1.0 - exp(-a.w * a.w * u_fogDensity);\n"
            + "        fogCol = a.rgb;\n"
            + "    } else {\n"
            + "        fog = 1.0 - exp(-dist * dist * u_fogDensity);\n"
            + "        fogCol = skyColor(-V);\n"
            + "    }\n"
            + "    c = mix(c, fogCol, fog);\n"
            + "    float alpha = 1.0;\n"
            + "#ifdef blendedFlag\n"
            + "    alpha = u_opacity * base.a;\n"
            + "#if defined(colorFlag) && defined(kindToon)\n"
            + "    alpha *= v_tint.a;\n"   // the shield's cells: clearer in the middle, solid at the edge
            + "#endif\n"
            + "#endif\n"
            + "    gl_FragColor = vec4(grade(c), alpha);\n"
            + "}\n";
    }

    /**
     * The share of a pillar side the band lines and runes light, for the far blend: two edge lines
     * ~0.09 m each, and runes (64% of a cell wide) over the band's core, per band spacing.
     */
    static float bandCoverage(Theme t) {
        if (t.bandSpacing <= 0f) return 0f;
        return (0.18f + t.runes * 0.64f * Math.max(0f, t.bandWidth - 0.44f)) / t.bandSpacing;
    }

    static final int PLAIN = 0, GROUND = 1, ROCK = 2, KIT = 3, TOON = 4, GEM = 5, PAINTED = 6, HAIR = 7, TOON_PAINTED = 8;
    /** The darkest a toon detail map takes its colour to (its lines: a darker shade, not black). */
    static final float TOON_LINE = 0.42f;
    private static final String[] DEFINES = {"", "#define kindGround\n", "#define kindRock\n", "#define kindRock\n#define kitFlag\n",
        "#define kindToon\n#define TOON_LINE " + TOON_LINE + "\n",
        "#define kindToon\n#define kindGem\n#define TOON_LINE " + TOON_LINE + "\n",
        "#define kindPainted\n", "#define kindPainted\n#define kindHair\n",
        "#define kindToon\n#define kindPainted\n#define TOON_LINE " + TOON_LINE + "\n"};

    /** Toon-shaded materials (the balloon, 2026-12-08): its envelope, its copper, its silver decor, the core's shield, and every outline
     *  shell ("...Line", art/props/build.py); the gem is toon with a mirror and a glint. */
    static boolean toon(String id) {
        return id.equals("balloon") || id.startsWith("copper") || id.equals("silver") || id.equals("shield") || id.endsWith("Line");
    }

    /** By material id; "rock" on a kit mesh (one with the a_mask attribute, KitScenery) is KIT. */
    static int kindOf(Renderable r) {
        String id = r.material == null ? "" : r.material.id;
        if ("rock".equals(id)) {
            com.badlogic.gdx.graphics.VertexAttributes va = r.meshPart.mesh.getVertexAttributes();
            for (int i = 0; i < va.size(); i++) if ("a_mask".equals(va.get(i).alias)) return KIT;
            return ROCK;
        }
        if ("balloonSeed".equals(id)) return GEM;
        if ("painted".equals(id) || id.startsWith("painted_")) return PAINTED;   // a colour texture (the surfer's skin, SurferView)
        if (id.startsWith("toonPainted_") && !id.endsWith("Line")) return TOON_PAINTED;   // toon bands on a colour texture (no game model uses it now)
        if ("hair".equals(id)) return HAIR;         // the strand atlas, tinted, cut out by its alpha (HairView)
        if (toon(id)) return TOON;
        return "ground".equals(id) ? GROUND : PLAIN;
    }

    /** DefaultShader with this file's GLSL and the per-frame uniforms above. */
    static final class WorldVariant extends DefaultShader {
        private final int kind, uSun, uUp, uPlanet, uFog, uTime, uPylons;

        WorldVariant(Renderable r, Config c, int kind) {
            super(r, c, createPrefix(r, c) + DEFINES[kind]);
            this.kind = kind;
            uSun = register(new Uniform("u_sunDir"));
            uUp = register(new Uniform("u_viewUp"));
            uPlanet = register(new Uniform("u_planet"));
            uFog = register(new Uniform("u_fogDensity"));
            uTime = register(new Uniform("u_time"));
            uPylons = register(new Uniform("u_pylons"));
        }

        @Override public boolean canRender(Renderable r) { return kindOf(r) == kind && super.canRender(r); }

        @Override public void begin(Camera camera, RenderContext context) {
            super.begin(camera, context);
            set(uSun, sunDir);
            set(uUp, viewUp);
            set(uPlanet, planetCentre.x, planetCentre.y, planetCentre.z, planetRadius);
            set(uFog, fogDensity);
            set(uTime, time);
            if (has(uPylons)) program.setUniform3fv(loc(uPylons), pylons, 0, pylons.length);
        }
    }

    public static final class Provider extends DefaultShaderProvider {
        public Provider(Theme theme) { super(new DefaultShader.Config(VERTEX, fragment(theme))); }

        @Override protected Shader createShader(Renderable r) {
            return new WorldVariant(r, config, kindOf(r));
        }
    }
}
