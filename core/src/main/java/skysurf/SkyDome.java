package skysurf;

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
                + "void main() {\n"
                + "    vec3 d = normalize(v_dir);\n"
                + "    vec3 c = skyColor(d);\n"
                + "    float s = dot(d, u_sunDir);\n"
                // The disc (and a corona) fades out as the sun sinks below the horizon here: on a 5 km
                // globe the ground only hides the sky ~10 degrees below it, so a set sun would hang
                // over a night sky.
                + "    float risen = smoothstep(-0.12, -0.01, dot(u_sunDir, u_viewUp));\n"
                + "    float disc = smoothstep(" + t.discFrom + ", " + t.discTo + ", s) * risen;\n"
                + "#ifdef themeStars\n"
                // Stars: a few cells of a 3D grid over view directions hold a dot, dimmer near the horizon.
                + "    vec3 sc = d * 300.0;\n"
                + "    float pick = hash3(floor(sc));\n"
                // Seen by day in a starry look, and wherever the sun has set.
                + "    float star = step(1.0 - " + (0.006f * Math.max(t.stars, t.nightStars)) + ", pick) * (1.0 - smoothstep(0.12, 0.38, length(fract(sc) - 0.5)));\n"
                + "    float seen = clamp(" + (t.stars > 0f ? 1f : 0f) + " + 1.0 - daylight(dot(u_sunDir, u_viewUp)), 0.0, 1.0);\n"
                + "    c += vec3(0.85, 0.9, 1.0) * star * seen * (0.4 + 0.6 * hash3(floor(sc) + 7.0)) * smoothstep(0.03, 0.3, dot(d, u_viewUp));\n"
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
        quad.render(shader, GL20.GL_TRIANGLES);
        Gdx.gl.glDepthMask(true);
    }

    @Override public void dispose() {
        shader.dispose();
        quad.dispose();
    }
}
