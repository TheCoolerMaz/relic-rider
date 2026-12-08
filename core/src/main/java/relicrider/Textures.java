package relicrider;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;

/** Textures made in code at start-up (no image files to ship or load in the browser). */
final class Textures {
    private Textures() { }

    /**
     * Grey ground detail, tiling, 0.75-1.0: mottled grass at two scales and faint field lines on
     * the tile edges. It is the speed and height reference the checkerboard used to be.
     */
    static Texture groundDetail() {
        int n = 128;
        Pixmap pm = blank(n);
        float[] a = lattice(8, 1), b = lattice(32, 2);
        RandomXS128 rng = new RandomXS128(3);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            float v = 0.55f * sample(a, 8, x / (float) n, y / (float) n) + 0.3f * sample(b, 32, x / (float) n, y / (float) n)
                    + 0.15f * rng.nextFloat();
            float edge = Math.min(Math.min(x, n - 1 - x), Math.min(y, n - 1 - y));
            float g = 0.76f + 0.24f * v;
            if (edge < 1) g *= 0.93f;
            pm.drawPixel(x, y, rgba(g, g, g, 1f));
        }
        Texture t = new Texture(pm, true);
        pm.dispose();
        t.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
        t.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
        t.setAnisotropicFilter(8f);
        return t;
    }

    /** A soft round dot (Gaussian), white: glows, sparks, fire. */
    static Texture softDot() {
        int n = 64;
        Pixmap pm = blank(n);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            float dx = (x + 0.5f) / n * 2 - 1, dy = (y + 0.5f) / n * 2 - 1, r2 = dx * dx + dy * dy;
            float a = r2 >= 1f ? 0f : (float) Math.exp(-r2 * 4.5f) * (1f - r2);
            pm.drawPixel(x, y, rgba(1f, 1f, 1f, a));
        }
        return linear(pm);
    }

    /** A cloud or smoke puff: a round, lumpy, soft-edged blob, lighter on top. */
    static Texture puff() {
        int n = 128;
        Pixmap pm = blank(n);
        float[] lat = lattice(8, 5);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            float dx = (x + 0.5f) / n * 2 - 1, dy = (y + 0.5f) / n * 2 - 1;
            float r = (float) Math.sqrt(dx * dx + dy * dy);
            float a = puffProfile(r, sample(lat, 8, x / (float) n, y / (float) n));
            float shade = 0.86f + 0.14f * MathUtils.clamp(0.5f - dy * 0.6f, 0f, 1f);   // pixmap y runs down: top is lit
            pm.drawPixel(x, y, rgba(shade, shade, shade, a));
        }
        return linear(pm);
    }

    /** The puff's alpha `r` (0 middle, 1 rim) out from its middle where the lumps read `lump` (0..1). */
    static float puffProfile(float r, float lump) {
        float a = MathUtils.clamp((0.62f + 0.3f * lump - r) / 0.32f, 0f, 1f);
        return a * a * (3 - 2 * a);
    }

    /** A small hard-edged shard for debris. */
    static Texture chunk() {
        int n = 16;
        Pixmap pm = blank(n);
        pm.setColor(0, 0, 0, 0);
        pm.fill();
        pm.setColor(1, 1, 1, 1);
        pm.fillTriangle(2, 3, 14, 6, 6, 14);
        return linear(pm);
    }

    /** Screen-edge darkening in the theme's colour: clear in the middle, its vignetteAlpha at the corners' edge. */
    static Texture vignette(Theme t) {
        int n = 128;
        Pixmap pm = blank(n);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            float dx = (x + 0.5f) / n * 2 - 1, dy = (y + 0.5f) / n * 2 - 1;
            float r = (float) Math.sqrt(dx * dx + dy * dy) / 1.414f;
            float a = MathUtils.clamp((r - 0.45f) / 0.55f, 0f, 1f);
            pm.drawPixel(x, y, rgba(t.vignette[0], t.vignette[1], t.vignette[2], t.vignetteAlpha * a * a));
        }
        return linear(pm);
    }

    /** Drawn pixels replace what is there (Pixmap blends by default, which would darken soft edges). */
    private static Pixmap blank(int n) {
        Pixmap pm = new Pixmap(n, n, Pixmap.Format.RGBA8888);
        pm.setBlending(Pixmap.Blending.None);
        return pm;
    }

    private static Texture linear(Pixmap pm) {
        Texture t = new Texture(pm);
        pm.dispose();
        t.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        return t;
    }

    private static int rgba(float r, float g, float b, float a) {
        return ((int) (r * 255) << 24) | ((int) (g * 255) << 16) | ((int) (b * 255) << 8) | (int) (a * 255);
    }

    private static float[] lattice(int cells, long seed) {
        RandomXS128 rng = new RandomXS128(seed);
        float[] v = new float[cells * cells];
        for (int i = 0; i < v.length; i++) v[i] = rng.nextFloat();
        return v;
    }

    /** Smooth value noise on a wrapping lattice, u and v in 0..1. */
    private static float sample(float[] lat, int cells, float u, float v) {
        float x = u * cells, y = v * cells;
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        float fx = x - x0, fy = y - y0;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        int xa = ((x0 % cells) + cells) % cells, xb = (xa + 1) % cells, ya = ((y0 % cells) + cells) % cells, yb = (ya + 1) % cells;
        float top = lat[ya * cells + xa] * (1 - fx) + lat[ya * cells + xb] * fx;
        float bot = lat[yb * cells + xa] * (1 - fx) + lat[yb * cells + xb] * fx;
        return top * (1 - fy) + bot * fy;
    }
}
