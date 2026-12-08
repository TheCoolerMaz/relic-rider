package skysurf;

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
    public static final Vector3 sunDir = new Vector3(Look.SUN_AT_POLE);
    /** Local up at the camera: the sky gradient's up. */
    public static final Vector3 viewUp = new Vector3(0, 1, 0);
    /** Planet centre and radius (radius 0: flat world, up is +Y everywhere). */
    public static final Vector3 planetCentre = new Vector3();
    public static float planetRadius, fogDensity = 1e-6f;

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

    /** The sky gradient, sun glow and colour grade, shared by the sky dome and the world's fog. */
    static final String SKY =
            "uniform vec3 u_sunDir;\n"
            + "uniform vec3 u_viewUp;\n"
            + "const vec3 HORIZON = vec3(0.72, 0.84, 0.95);\n"
            + "const vec3 ZENITH = vec3(0.22, 0.45, 0.84);\n"
            + "const vec3 HAZE = vec3(0.62, 0.72, 0.80);\n"
            + "const vec3 SUNCOL = vec3(1.0, 0.92, 0.76);\n"
            + "vec3 skyColor(vec3 dir) {\n"
            + "    float e = dot(dir, u_viewUp);\n"
            + "    vec3 c = mix(HORIZON, ZENITH, pow(clamp(e, 0.0, 1.0), 0.55));\n"
            + "    c = mix(c, HAZE, clamp(-e * 3.0, 0.0, 1.0));\n"
            + "    float s = max(dot(dir, u_sunDir), 0.0);\n"
            + "    return c + SUNCOL * (0.20 * pow(s, 5.0) + 0.35 * pow(s, 40.0));\n"
            + "}\n"
            + "vec3 grade(vec3 c) {\n"
            + "    c = clamp(c, 0.0, 1.0);\n"
            + "    float l = dot(c, vec3(0.299, 0.587, 0.114));\n"
            + "    c = clamp(mix(vec3(l), c, 1.12), 0.0, 1.0);\n"
            + "    return mix(c, c * c * (3.0 - 2.0 * c), 0.3);\n"
            + "}\n";

    static final String VERTEX = HEADER
            + "attribute vec3 a_position;\n"
            + "attribute vec3 a_normal;\n"
            + "uniform mat4 u_projViewTrans;\n"
            + "uniform mat4 u_worldTrans;\n"
            + "uniform mat3 u_normalMatrix;\n"
            + "varying vec3 v_pos;\n"
            + "varying vec3 v_normal;\n"
            + "#ifdef diffuseTextureFlag\n"
            + "attribute vec2 a_texCoord0;\n"
            + "uniform vec4 u_diffuseUVTransform;\n"
            + "varying vec2 v_uv;\n"
            + "#endif\n"
            + "void main() {\n"
            + "    vec4 p = u_worldTrans * vec4(a_position, 1.0);\n"
            + "    v_pos = p.xyz;\n"
            + "    v_normal = normalize(u_normalMatrix * a_normal);\n"
            + "#ifdef diffuseTextureFlag\n"
            + "    v_uv = u_diffuseUVTransform.xy + a_texCoord0 * u_diffuseUVTransform.zw;\n"
            + "#endif\n"
            + "    gl_Position = u_projViewTrans * p;\n"
            + "}\n";

    static final String FRAGMENT = HEADER + SKY
            + "varying vec3 v_pos;\n"
            + "varying vec3 v_normal;\n"
            + "uniform vec4 u_cameraPosition;\n"
            + "uniform vec4 u_planet;\n"
            + "uniform float u_fogDensity;\n"
            + "#ifdef diffuseColorFlag\n"
            + "uniform vec4 u_diffuseColor;\n"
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
            + "float fbm(vec3 p) {\n"
            + "    return 0.5 * noise3(p) + 0.3 * noise3(p * 2.03 + 17.0) + 0.2 * noise3(p * 4.01 + 41.0);\n"
            + "}\n"
            + "void main() {\n"
            + "    vec3 up = u_planet.w > 0.0 ? normalize(v_pos - u_planet.xyz) : vec3(0.0, 1.0, 0.0);\n"
            + "    vec3 toCam = u_cameraPosition.xyz - v_pos;\n"
            + "    float dist = length(toCam);\n"
            + "    vec3 V = toCam / max(dist, 0.001);\n"
            + "    vec3 N = normalize(v_normal);\n"
            + "    vec4 base = vec4(1.0);\n"
            + "#ifdef diffuseColorFlag\n"
            + "    base = u_diffuseColor;\n"
            + "#endif\n"
            + "    vec3 albedo = base.rgb;\n"
            + "    float water = 0.0;\n"
            + "#ifdef kindGround\n"
            + "    N = up;\n"
            + "    float n = fbm(v_pos * 0.0028);\n"
            + "    float m = noise3(v_pos * 0.013 + 5.0);\n"
            + "    float lakes = fbm(v_pos * 0.0015 + 91.0);\n"
            + "    albedo = mix(vec3(0.30, 0.45, 0.21), vec3(0.42, 0.52, 0.25), m);\n"
            + "    albedo = mix(albedo, vec3(0.17, 0.30, 0.15), smoothstep(0.55, 0.66, n));\n"
            + "    albedo = mix(albedo, vec3(0.60, 0.57, 0.36), smoothstep(0.40, 0.30, n) * 0.7);\n"
            + "    albedo = mix(albedo, vec3(0.80, 0.74, 0.55), smoothstep(0.2835, 0.2795, lakes));\n"
            + "    water = smoothstep(0.279, 0.2765, lakes);\n"
            + "#ifdef diffuseTextureFlag\n"
            + "    float detail = texture2D(u_diffuseTexture, v_uv).r * texture2D(u_diffuseTexture, v_uv * 0.173).r;\n"
            + "    albedo *= mix(1.3 * detail, 1.0, water);\n"
            + "#endif\n"
            + "#endif\n"
            + "#ifdef kindRock\n"
            + "    float hg = u_planet.w > 0.0 ? length(v_pos - u_planet.xyz) - u_planet.w : v_pos.y;\n"
            + "    float band = noise3(vec3(hg * 0.07, 0.0, 0.0) + v_pos * 0.003);\n"
            + "    float fine = noise3(v_pos * 0.25);\n"
            + "    albedo *= (0.7 + 0.45 * band) * (0.94 + 0.12 * fine) * mix(0.68, 1.0, smoothstep(0.0, 35.0, hg));\n"
            + "    albedo = mix(albedo, vec3(0.30, 0.46, 0.20) * (0.85 + 0.3 * band), smoothstep(0.7, 0.9, dot(N, up)));\n"
            + "#endif\n"
            + "    float sun = max(dot(N, u_sunDir), 0.0);\n"
            + "    vec3 ambient = mix(vec3(0.36, 0.37, 0.30), vec3(0.54, 0.64, 0.80), dot(N, up) * 0.5 + 0.5);\n"
            + "    vec3 c = albedo * (SUNCOL * 0.95 * sun + ambient);\n"
            + "#ifdef kindGround\n"
            // Water: the sky reflected (more at grazing angles), a sun glint, a little depth colour.
            + "    vec3 R = reflect(-V, up);\n"
            + "    float fres = 0.25 + 0.75 * pow(1.0 - max(dot(V, up), 0.0), 4.0);\n"
            + "    vec3 wc = mix(vec3(0.10, 0.25, 0.35), skyColor(R), fres) + SUNCOL * pow(max(dot(R, u_sunDir), 0.0), 120.0) * 1.5;\n"
            + "    c = mix(c, wc, water);\n"
            + "#else\n"
            + "    c += vec3(0.55, 0.70, 0.95) * pow(1.0 - max(dot(N, V), 0.0), 4.0) * 0.28;\n"
            + "#endif\n"
            + "#ifdef emissiveColorFlag\n"
            + "    c += u_emissiveColor.rgb;\n"
            + "#endif\n"
            + "    float fog = 1.0 - exp(-dist * dist * u_fogDensity);\n"
            + "    c = mix(c, skyColor(-V), fog);\n"
            + "    float alpha = 1.0;\n"
            + "#ifdef blendedFlag\n"
            + "    alpha = u_opacity * base.a;\n"
            + "#endif\n"
            + "    gl_FragColor = vec4(grade(c), alpha);\n"
            + "}\n";

    static final int PLAIN = 0, GROUND = 1, ROCK = 2;
    private static final String[] DEFINES = {"", "#define kindGround\n", "#define kindRock\n"};

    static int kindOf(Renderable r) {
        String id = r.material == null ? "" : r.material.id;
        return "ground".equals(id) ? GROUND : "rock".equals(id) ? ROCK : PLAIN;
    }

    /** DefaultShader with this file's GLSL and the per-frame uniforms above. */
    static final class WorldVariant extends DefaultShader {
        private final int kind, uSun, uUp, uPlanet, uFog;

        WorldVariant(Renderable r, Config c, int kind) {
            super(r, c, createPrefix(r, c) + DEFINES[kind]);
            this.kind = kind;
            uSun = register(new Uniform("u_sunDir"));
            uUp = register(new Uniform("u_viewUp"));
            uPlanet = register(new Uniform("u_planet"));
            uFog = register(new Uniform("u_fogDensity"));
        }

        @Override public boolean canRender(Renderable r) { return kindOf(r) == kind && super.canRender(r); }

        @Override public void begin(Camera camera, RenderContext context) {
            super.begin(camera, context);
            set(uSun, sunDir);
            set(uUp, viewUp);
            set(uPlanet, planetCentre.x, planetCentre.y, planetCentre.z, planetRadius);
            set(uFog, fogDensity);
        }
    }

    public static final class Provider extends DefaultShaderProvider {
        public Provider() { super(new DefaultShader.Config(VERTEX, FRAGMENT)); }

        @Override protected Shader createShader(Renderable r) {
            return new WorldVariant(r, config, kindOf(r));
        }
    }
}
