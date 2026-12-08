package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.GdxRuntimeException;

/**
 * The sky behind everything: one full-screen quad whose pixels each look up their view ray's
 * colour (the gradient from horizon to zenith about local up, the sun's glow and disc). Drawn
 * first, without depth, so the world covers it. Shares its colours with the world's fog
 * ({@link WorldShader#sky}), so distant pillars fade into exactly the sky behind them.
 */
public final class SkyDome implements Disposable {
    private static final String VERTEX = WorldShader.HEADER
            + "attribute vec2 a_position;\n"
            + "uniform mat4 u_invProjView;\n"
            + "uniform vec3 u_camPos;\n"
            + "varying vec3 v_dir;\n"
            + "void main() {\n"
            + "    vec4 far = u_invProjView * vec4(a_position, 1.0, 1.0);\n"
            + "    v_dir = far.xyz / far.w - u_camPos;\n"
            + "    gl_Position = vec4(a_position, 0.999, 1.0);\n"
            + "}\n";

    private static String fragment(Theme t) {
        String v = "vec3(" + t.sunDisc[0] + ", " + t.sunDisc[1] + ", " + t.sunDisc[2] + ")";
        String cor = "vec3(" + t.corona[0] + ", " + t.corona[1] + ", " + t.corona[2] + ")";
        return WorldShader.HEADER + WorldShader.sky(t)
                + "varying vec3 v_dir;\n"
                + (Math.max(t.stars, t.nightStars) > 0f ? "#define themeStars\n" : "")
                + "float hash3(vec3 p) {\n"
                + "    p = fract(p * 0.1031);\n"
                + "    p += dot(p, p.zyx + 31.32);\n"
                + "    return fract((p.x + p.y) * p.z);\n"
                + "}\n"
                + "uniform vec3 u_camPos;\n"
                + "void main() {\n"
                + "    vec3 d = normalize(v_dir);\n"
                + "    vec3 c;\n"
                // On the globe, the air along the ray over space: thinning as you climb, a ring round
                // the planet from above it. The flat world keeps its level gradient.
                + "    float clear = 0.0, eUp = dot(d, u_viewUp), dayRay = daylight(dot(u_sunDir, u_viewUp));\n"
                + "    if (u_planet.w > 0.0) {\n"
                + "        vec3 info;\n"
                + "        vec4 a = air(u_camPos, d, 100000.0, info);\n"
                + "        float alpha = 1.0 - exp(-AIR_K * a.w / AIR_H);\n"
                + "        c = mix(N_ZENITH, a.rgb, alpha);\n"
                + "        clear = 1.0 - alpha;\n"
                + "        eUp = info.x;\n"
                + "        dayRay = info.z;\n"
                + "    } else {\n"
                + "        c = skyColor(d);\n"
                + "    }\n"
                + "    float s = dot(d, u_sunDir);\n"
                // The disc sets behind the planet's edge (the ground covers it there too).
                + "    vec3 oc = u_camPos - u_planet.xyz;\n"
                + "    float b = dot(oc, u_sunDir);\n"
                + "    float risen = u_planet.w > 0.0 && b < 0.0 ? smoothstep(u_planet.w - 20.0, u_planet.w + 20.0, sqrt(max(dot(oc, oc) - b * b, 0.0))) : 1.0;\n"
                + "    float disc = smoothstep(" + t.discFrom + ", " + t.discTo + ", s) * risen;\n"
                + "#ifdef themeStars\n"
                // Stars: a few cells of a 3D grid over view directions hold a dot, dimmer near the horizon.
                + "    vec3 sc = d * 300.0;\n"
                + "    float pick = hash3(floor(sc));\n"
                // Seen by day in a starry look, wherever the sun has set, and through thin air.
                + "    float star = step(1.0 - " + (0.006f * Math.max(t.stars, t.nightStars)) + ", pick) * (1.0 - smoothstep(0.12, 0.38, length(fract(sc) - 0.5)));\n"
                + "    float seen = clamp(" + (t.stars > 0f ? 1f : 0f) + " + 1.0 - dayRay + clear, 0.0, 1.0);\n"
                + "    c += vec3(0.85, 0.9, 1.0) * star * seen * (0.4 + 0.6 * hash3(floor(sc) + 7.0)) * max(smoothstep(0.03, 0.3, eUp), clear);\n"
                + "#endif\n"
                + "    c = mix(c, " + v + ", disc);\n"
                // A corona just outside the disc (an eclipse); zero in the other looks.
                + "    c += " + cor + " * pow(clamp((s - " + t.coronaFrom + ") / (" + t.discFrom + " - " + t.coronaFrom + "), 0.0, 1.0), 3.0) * (1.0 - disc) * risen;\n"
                + "    gl_FragColor = vec4(grade(c), 1.0);\n"
                + "}\n";
    }

    private final ShaderProgram shader;
    private final Mesh quad;

    public SkyDome(Theme theme) {
        shader = compile(VERTEX, fragment(theme), "sky " + theme.label);
        quad = new Mesh(true, 4, 6, new VertexAttribute(Usage.Position, 2, "a_position"));
        quad.setVertices(new float[]{-1, -1, 1, -1, 1, 1, -1, 1});
        quad.setIndices(new short[]{0, 1, 2, 2, 3, 0});
    }

    /** Fail loudly with the driver's log; log warnings on success. */
    static ShaderProgram compile(String vertex, String fragment, String name) {
        ShaderProgram p = new ShaderProgram(vertex, fragment);
        if (!p.isCompiled()) {
            String log = p.getLog();
            p.dispose();
            throw new GdxRuntimeException(name + " shader:\n" + log);
        }
        if (!p.getLog().isEmpty()) Gdx.app.log("Shader", name + ": " + p.getLog());
        return p;
    }

    public void render(Camera cam) {
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDepthMask(false);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        shader.bind();
        shader.setUniformMatrix("u_invProjView", cam.invProjectionView);
        shader.setUniformf("u_camPos", cam.position);
        shader.setUniformf("u_sunDir", WorldShader.sunDir);
        shader.setUniformf("u_viewUp", WorldShader.viewUp);
        shader.setUniformf("u_planet", WorldShader.planetCentre.x, WorldShader.planetCentre.y, WorldShader.planetCentre.z, WorldShader.planetRadius);
        quad.render(shader, GL20.GL_TRIANGLES);
        Gdx.gl.glDepthMask(true);
    }

    @Override public void dispose() {
        shader.dispose();
        quad.dispose();
    }
}
