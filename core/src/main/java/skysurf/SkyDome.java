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
        return WorldShader.HEADER + WorldShader.sky(t)
                + "varying vec3 v_dir;\n"
                + "void main() {\n"
                + "    vec3 d = normalize(v_dir);\n"
                + "    vec3 c = skyColor(d);\n"
                + "    float s = dot(d, u_sunDir);\n"
                + "    c = mix(c, vec3(" + t.sunDisc[0] + ", " + t.sunDisc[1] + ", " + t.sunDisc[2] + "), smoothstep("
                + t.discFrom + ", " + t.discTo + ", s));\n"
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
