package relicrider;

import static relicrider.Palette.HUD_TRACK;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;

/**
 * The 2D layer over the 3D view, in screen pixels: one shape renderer, sprite batch and font set, and the drawing
 * helpers the HUD, the menu and the modes' overlays share (rounded panels, meters, dots on world points).
 */
final class Overlay implements Disposable {
    final ShapeRenderer shapes = new ShapeRenderer();
    final SpriteBatch batch = new SpriteBatch();
    final Fonts fonts = new Fonts();
    private final Matrix4 matrix = new Matrix4();
    private final ChaseCamera chase;
    /** The look on screen: its corner rounding. */
    Theme theme;
    /** Where {@link #marker} last drew. */
    float markX, markY;
    private final Vector3 marker = new Vector3();

    Overlay(ChaseCamera chase, Theme theme) {
        this.chase = chase;
        this.theme = theme;
    }

    /** The window in pixels, origin bottom left: set it on the shapes and the batch before drawing. */
    Matrix4 screen() { return matrix.setToOrtho2D(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight()); }

    /** HUD scale: 1 at 720p, up to 2.5 at 4K (as the menu). */
    static float hudScale(int h) { return MathUtils.clamp(h / 720f, 1f, 2.5f); }

    /** A filled rectangle with round corners (between shapes.begin(Filled) and end). */
    void roundRect(float x, float y, float w, float h, float r, Color c) {
        r = Math.min(r * theme.corner, Math.min(w, h) / 2f);
        if (r < 0.5f) { shapes.setColor(c); shapes.rect(x, y, w, h); return; }
        shapes.setColor(c);
        shapes.rect(x + r, y, w - 2 * r, h);
        shapes.rect(x, y + r, r, h - 2 * r);
        shapes.rect(x + w - r, y + r, r, h - 2 * r);
        int seg = Math.max(6, (int) (r * 1.5f));
        shapes.arc(x + r, y + r, r, 180f, 90f, seg);
        shapes.arc(x + w - r, y + r, r, 270f, 90f, seg);
        shapes.arc(x + w - r, y + h - r, r, 0f, 90f, seg);
        shapes.arc(x + r, y + h - r, r, 90f, 90f, seg);
    }

    /** A thin rounded bar filled to `fill` (0..1). */
    void meter(float x, float y, float w, float h, float fill, Color c) {
        roundRect(x, y, w, h, h / 2f, HUD_TRACK);
        if (fill > 0.01f) roundRect(x, y, Math.max(h, w * MathUtils.clamp(fill, 0f, 1f)), h, h / 2f, c);
    }

    /**
     * A dot on a world point, pinned to the screen edge when it is off screen or behind (then
     * drawn at `offSize`). Call between shapes.begin(Filled) and end.
     */
    void marker(Vector3 world, Color c, float size, float offSize) { marker(world, c, size, offSize, true); }

    /** As above; unpinned (`pin` false), a point off screen or behind is not drawn at all. */
    void marker(Vector3 world, Color c, float size, float offSize, boolean pin) {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        boolean behind = marker.set(world).sub(chase.cam.position).dot(chase.cam.direction) < 0;
        chase.cam.project(marker.set(world));
        float x = marker.x, y = marker.y, cx = w / 2f, cy = h / 2f;
        if (behind) { x = 2 * cx - x; y = 2 * cy - y; }
        float m = 30f;
        boolean off = behind || x < m || x > w - m || y < m || y > h - m;
        if (off && !pin) return;
        if (off) {   // push it out along its direction from the centre to the screen edge
            float dx = x - cx, dy = y - cy;
            float sc = Math.min((cx - m) / Math.max(1e-3f, Math.abs(dx)), (cy - m) / Math.max(1e-3f, Math.abs(dy)));
            x = cx + dx * sc;
            y = cy + dy * sc;
        }
        float r = off ? offSize : size;
        markX = x;
        markY = y;
        shapes.setColor(c);
        shapes.circle(x, y, r);
        shapes.setColor(Color.BLACK);
        shapes.circle(x, y, r * 0.4f);
    }

    /** True if a world point is in front of the camera and on screen. */
    boolean inView(Vector3 p) {
        if (marker.set(p).sub(chase.cam.position).dot(chase.cam.direction) <= 0) return false;
        chase.cam.project(marker.set(p));
        return marker.x >= 0 && marker.y >= 0 && marker.x <= Gdx.graphics.getWidth() && marker.y <= Gdx.graphics.getHeight();
    }

    @Override public void dispose() {
        batch.dispose();
        shapes.dispose();
        fonts.dispose();
    }
}
