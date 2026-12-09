package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;

/**
 * The HUD's two typefaces, baked as distance fields by scripts/bake_fonts.py (Inter, OFL): `ui`
 * for labels and readouts, `display` (bold italic) for titles and big numbers. Drawn through an
 * SDF shader that stays sharp at any size and puts a soft dark outline round every glyph, so text
 * reads over bright sky, cloud and ground alike. Sizes are in pixels of cap-to-descender height,
 * as the font was baked.
 */
public final class Fonts implements Disposable {
    private static final String VERTEX =
            "attribute vec4 a_position;\n"
            + "attribute vec4 a_color;\n"
            + "attribute vec2 a_texCoord0;\n"
            + "uniform mat4 u_projTrans;\n"
            + "varying vec4 v_color;\n"
            + "varying vec2 v_texCoords;\n"
            + "void main() {\n"
            + "    v_color = a_color;\n"
            + "    v_color.a = v_color.a * (255.0 / 254.0);\n"
            + "    v_texCoords = a_texCoord0;\n"
            + "    gl_Position = u_projTrans * a_position;\n"
            + "}\n";

    private static final String FRAGMENT =
            "#ifdef GL_ES\n"
            + "precision mediump float;\n"
            + "#endif\n"
            + "varying vec4 v_color;\n"
            + "varying vec2 v_texCoords;\n"
            + "uniform sampler2D u_texture;\n"
            + "uniform float u_smoothing;\n"
            + "uniform float u_outline;\n"
            + "uniform vec4 u_outlineColor;\n"
            + "void main() {\n"
            + "    float d = texture2D(u_texture, v_texCoords).a;\n"
            + "    float fill = smoothstep(0.5 - u_smoothing, 0.5 + u_smoothing, d);\n"
            + "    float edge = smoothstep(0.5 - u_outline - u_smoothing, 0.5 - u_outline + u_smoothing, d);\n"
            + "    float a = max(fill, edge * u_outlineColor.a);\n"
            + "    vec3 c = mix(u_outlineColor.rgb, v_color.rgb, fill / max(a, 0.001));\n"
            + "    gl_FragColor = vec4(c, a * v_color.a);\n"
            + "}\n";

    public final BitmapFont ui, display;
    private final float uiSpread = 8f, displaySpread = 8f;   // as baked
    private final ShaderProgram shader;
    private final GlyphLayout layout = new GlyphLayout();
    private final Color outline = new Color(0.02f, 0.05f, 0.1f, 0.55f);

    public Fonts() {
        ui = load("fonts/ui.fnt");
        display = load("fonts/display.fnt");
        shader = SkyDome.compile(VERTEX, FRAGMENT, "sdf text");
    }

    private static BitmapFont load(String path) {
        BitmapFont f = new BitmapFont(Gdx.files.internal(path));
        f.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        f.setUseIntegerPositions(false);
        return f;
    }

    /** Switch the batch to distance-field text. */
    public void begin(SpriteBatch batch) {
        batch.setShader(shader);
        setSmooth = setWidth = Float.NaN;   // uniforms set afresh on the first draw
    }

    /** The uniforms last sent: strings that share them go out in one draw call instead of one each. */
    private float setSmooth = Float.NaN, setWidth = Float.NaN;
    private final Color setOutline = new Color();

    public void end(SpriteBatch batch) { batch.setShader(null); }

    /** Outline strength 0..1 for the following text (0: none). */
    public void outline(float alpha) { outline.a = alpha; }

    /**
     * Draw `text` with its top-left (Align.left), top-centre or top-right at x, y, `size` px tall.
     * Returns the width drawn.
     */
    public float draw(SpriteBatch batch, BitmapFont font, CharSequence text, float x, float y, float size, Color c, int align) {
        float scale = size / font.getData().lineHeight;
        font.getData().setScale(scale);
        float spread = font == display ? displaySpread : uiSpread;
        // One screen pixel is 1 / (2 spread scale) of the 0..1 distance range. The outline is ~1.3 px
        // (more on big text), and always ends inside the baked spread, or the glyph's box would show.
        float px = 1f / (2f * spread * scale), smooth = Math.min(0.2f, 0.55f * px);
        float width = Math.min(0.45f - smooth, 1.3f * px + size * 0.0012f);
        Color o = outline, so = setOutline;
        if (smooth != setSmooth || width != setWidth || o.r != so.r || o.g != so.g || o.b != so.b || o.a != so.a) {
            batch.flush();   // the text so far goes out with the uniforms it was drawn for
            shader.setUniformf("u_smoothing", smooth);
            shader.setUniformf("u_outline", width);
            shader.setUniformf("u_outlineColor", outline);
            setSmooth = smooth;
            setWidth = width;
            setOutline.set(outline);
        }
        font.setColor(c);
        layout.setText(font, text);
        float w = layout.width;
        float left = (align & Align.right) != 0 ? x - w : (align & Align.left) != 0 ? x : x - w / 2f;
        font.draw(batch, layout, left, y);
        font.getData().setScale(1f);
        return w;
    }

    /**
     * The y to pass to draw so the text's baseline lands on `baseline`: texts of different sizes on one line share it.
     * libGDX's cap height counts the glyph box, which carries the distance field's spread above and below.
     */
    public float onBaseline(BitmapFont font, float baseline, float size) {
        return baseline + font.getData().capHeight * size / font.getData().lineHeight;
    }

    /** Height of the capitals as drawn at `size` (the glyph box less the spread): what centring a line should use. */
    public float capHeight(BitmapFont font, float size) {
        float spread = font == display ? displaySpread : uiSpread;
        return (font.getData().capHeight - 2f * spread) * size / font.getData().lineHeight;
    }

    /** Width `text` would take at `size`. */
    public float width(BitmapFont font, CharSequence text, float size) {
        font.getData().setScale(size / font.getData().lineHeight);
        layout.setText(font, text);
        font.getData().setScale(1f);
        return layout.width;
    }

    @Override public void dispose() {
        ui.dispose();
        display.dispose();
        shader.dispose();
    }
}
