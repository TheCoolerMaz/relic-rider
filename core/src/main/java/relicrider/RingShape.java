package relicrider;

import com.badlogic.gdx.math.Interpolation;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

/**
 * The outline of the scenery rings and race gates in a look ({@link Theme#ringShape}): a circle,
 * or a regular polygon (4 a square, 6 a hexagon) with a bar of `tube` flat faces round it. Ring
 * space: the ring lies in local XY, facing +Z; local +Y is up (a scenery ring's local up, a gate's
 * screen up). Plain maths, no Gdx.* calls. A pass counts in a circle (a gate's raceGateRadius,
 * a scenery ring's RING_INNER opening), and every shape is drawn inside it ({@link #openingWithin}),
 * so wherever you fly through what you see, it counts.
 */
public final class RingShape {
    /** Sides of the outline: 0 = a circle. */
    public final int sides;
    /** Outward normal of the first flat side, degrees from local +X toward +Y: -90 = flat at the bottom. */
    public final float twistDeg;
    /** Flat faces round the bar: 0 = round (smooth). */
    public final int tube;

    // Exact, not MathUtils' lookup table (~1e-3 off): the corners must sit on the pass circle.
    private static float cos(float a) { return (float) Math.cos(a); }

    private static float sin(float a) { return (float) Math.sin(a); }

    public RingShape(int sides, float twistDeg, int tube) {
        this.sides = sides;
        this.twistDeg = twistDeg;
        this.tube = tube;
    }

    public boolean circle() { return sides < 3; }

    /** Apothem over corner radius, cos(pi / sides); 1 for a circle. */
    public float fit() { return circle() ? 1f : cos(MathUtils.PI / sides); }

    /**
     * The opening's apothem (centre to the middle of an inner side) for a ring whose every drawn
     * point stays within `outer` of its centre, with a bar `bar` wide: a race gate counts a pass
     * within its radius, so the whole gate is drawn inside that circle.
     */
    public float openingWithin(float outer, float bar) { return outer * fit() - bar; }

    /** How far the drawn ring reaches from its centre (its outer corners), for an opening `opening` and bar `bar`. */
    public float reach(float opening, float bar) { return (opening + bar) / fit(); }

    /**
     * A point of the bar: at corner j of the bar's centre line (apothem `centre`, outline turned
     * by `turnDeg`), offset `out` metres outward from the side (mitred at the corner, so the bar is
     * `2 * out` thick everywhere) and `z` along the facing. For a circle, j counts `segments` steps.
     */
    public Vector3 point(int j, int segments, float centre, float turnDeg, float out, float z, Vector3 dst) {
        int n = circle() ? segments : sides;
        float a = (twistDeg + turnDeg) * MathUtils.degreesToRadians + MathUtils.PI2 * j / n - (circle() ? 0f : MathUtils.PI / n);
        float r = (centre + out) / fit();
        return dst.set(cos(a) * r, sin(a) * r, z);
    }

    /** Outward normal (in the ring's plane) of side k, radians. */
    public float sideAngle(int k, float turnDeg) {
        return (twistDeg + turnDeg) * MathUtils.degreesToRadians + MathUtils.PI2 * k / sides;
    }

    /** Quads along the outline: one per side, or `segments` round a circle. */
    public int outlineSteps(int segments) { return circle() ? segments : sides; }

    /** Quads round the bar: its flat faces, or `roundTube` for a round bar. */
    public int barFaces(int roundTube) { return tube == 0 ? roundTube : tube; }

    /**
     * Corner q (0..3: start of the side and inner edge of the face, end, end and outer edge,
     * start) of the mesh quad at step k along the outline and face i round the bar: position and
     * normal, the outline unturned. The bar is `2 * half` thick exactly (flat faces are pushed
     * out so their middles sit at `half`), mitred at the corners. A round bar is smooth round
     * the tube; flat faces are flat; along a polygon's side the normal is the side's.
     */
    public void barVertex(int k, int i, int q, int segments, int roundTube, float centre, float half, Vector3 pos, Vector3 nor) {
        int m = barFaces(roundTube);
        boolean smooth = tube == 0;
        float rad = smooth ? half : half / cos(MathUtils.PI / m), face = MathUtils.PI2 * i / m;
        int j = k + (q == 1 || q == 2 ? 1 : 0);
        float w = smooth ? MathUtils.PI2 * (i + (q >= 2 ? 1 : 0)) / m : face + (q >= 2 ? 1 : -1) * MathUtils.PI / m;
        point(j, segments, centre, 0f, rad * cos(w), rad * sin(w), pos);
        // Outward in the ring's plane: the side's normal on a polygon, the radius on a circle.
        float sx, sy;
        if (circle()) {
            float a = (twistDeg * MathUtils.degreesToRadians) + MathUtils.PI2 * j / segments;
            sx = cos(a); sy = sin(a);
        } else {
            sx = cos(sideAngle(k, 0f)); sy = sin(sideAngle(k, 0f));
        }
        float nw = smooth ? w : face;
        nor.set(sx * cos(nw), sy * cos(nw), sin(nw));
    }

    /**
     * A clockwork turn, degrees: still for most of each `tick` seconds, then one side's step
     * (360 / sides) in the last quarter, overshooting a little as it lands. 0 when tick is 0.
     */
    public float tickTurn(float time, float tick) {
        if (tick <= 0f || circle()) return 0f;
        float steps = (float) Math.floor(time / tick), f = time / tick - steps;
        float move = f < 0.75f ? 0f : Interpolation.swingOut.apply((f - 0.75f) / 0.25f);
        return ((steps % sides) + move) * 360f / sides;
    }
}
