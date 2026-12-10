package relicrider;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.model.Node;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.BoxShapeBuilder;
import com.badlogic.gdx.graphics.g3d.utils.shapebuilders.SphereShapeBuilder;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

/** Low-poly, flat-shaded meshes built in code: the surfboard and its rider, the pursuers' hunter, and the rings and gates in each look's shape. */
final class Meshes {
    private Meshes() { }

    /** Nose and tail of the board (local -Z is the nose). Same length as the old box board: 2.43 m. */
    static final float NOSE_Z = -1.23f, TAIL_Z = 1.2f;
    /** The rider's node; its local transform leans the rider about the board's long axis. */
    static final String RIDER = "rider";

    // Half-width along the board (t 0 = nose, 1 = tail): pointed nose, wide middle, squash tail.
    private static final float[] T = {0f, 0.04f, 0.1f, 0.18f, 0.28f, 0.4f, 0.52f, 0.64f, 0.76f, 0.86f, 0.93f, 0.98f, 1f};
    private static final float[] W = {0f, 0.1f, 0.2f, 0.29f, 0.36f, 0.41f, 0.42f, 0.405f, 0.37f, 0.31f, 0.25f, 0.2f, 0.17f};

    /** Nose rocker and a little tail kick, metres above the flat middle. */
    static float rocker(float t) {
        float nose = Math.max(0f, 1f - t / 0.32f), tail = Math.max(0f, (t - 0.84f) / 0.16f);
        return 0.17f * nose * nose + 0.035f * tail * tail;
    }

    static float thickness(float t) { return 0.035f + 0.05f * MathUtils.sin(MathUtils.PI * t); }

    /**
     * Materials in this order (other code colours them by index): 0 deck, 1 accent (nose, stripe,
     * fin, helmet), 2 suit, 3 skin. The rider stands in a crouched surf stance facing the right
     * rail, no taller than the old capsule rider, so it never covers the middle of the view.
     */
    static Model board(ModelBuilder mb, long attrs, Material deck, Material accent, Material suit, Material skin) {
        mb.begin();
        int n = T.length;
        Vector3[] tl = new Vector3[n], tr = new Vector3[n], bl = new Vector3[n], br = new Vector3[n];
        for (int i = 0; i < n; i++) {
            float t = T[i], z = NOSE_Z + (TAIL_Z - NOSE_Z) * t, y = rocker(t), h = thickness(t) / 2f;
            tl[i] = new Vector3(-W[i], y + h, z);
            tr[i] = new Vector3(W[i], y + h, z);
            bl[i] = new Vector3(-W[i], y - h, z);
            br[i] = new Vector3(W[i], y - h, z);
        }
        Vector3 upV = new Vector3(0, 1, 0), downV = new Vector3(0, -1, 0), left = new Vector3(-1, 0, 0), right = new Vector3(1, 0, 0);
        // ModelBuilder writes into the part begun last, so each part is finished before the next starts.
        MeshPartBuilder d = mb.part("deck", GL20.GL_TRIANGLES, attrs, deck);
        for (int i = 0; i < n - 1; i++) {
            if (i >= 2) quad(d, tl[i], tr[i], tr[i + 1], tl[i + 1], upV);   // deck top (the nose is the accent's)
            quad(d, bl[i], br[i], br[i + 1], bl[i + 1], downV);
            quad(d, tl[i], tl[i + 1], bl[i + 1], bl[i], left);              // rails
            quad(d, tr[i], tr[i + 1], br[i + 1], br[i], right);
        }
        quad(d, tl[n - 1], tr[n - 1], br[n - 1], bl[n - 1], new Vector3(0, 0, 1));   // tail
        MeshPartBuilder a = mb.part("accent", GL20.GL_TRIANGLES, attrs, accent);
        for (int i = 0; i < 2; i++) quad(a, tl[i], tr[i], tr[i + 1], tl[i + 1], upV);
        // A stripe down the middle of the deck, just above it.
        for (int i = 2; i < n - 1; i++) {
            float sw = 0.035f, lift = 0.004f;
            Vector3 p0 = new Vector3(-sw, tl[i].y + lift, tl[i].z), p1 = new Vector3(sw, tl[i].y + lift, tl[i].z);
            Vector3 p2 = new Vector3(sw, tl[i + 1].y + lift, tl[i + 1].z), p3 = new Vector3(-sw, tl[i + 1].y + lift, tl[i + 1].z);
            quad(a, p0, p1, p2, p3, upV);
        }
        // Fin under the tail.
        float ft = 0.9f, fz = NOSE_Z + (TAIL_Z - NOSE_Z) * ft, fy = rocker(ft) - thickness(ft) / 2f;
        BoxShapeBuilder.build(a, 0, fy - 0.1f, fz, 0.025f, 0.2f, 0.26f);

        // The rider, in its own node, standing on the deck (top at y ~0.045 mid-board).
        Node node = mb.node();
        node.id = RIDER;
        node.translation.set(0, 0.04f, 0.08f);
        Matrix4 m = new Matrix4();
        MeshPartBuilder s = mb.part("suit", GL20.GL_TRIANGLES, attrs, suit);
        // Legs: front foot ahead, back foot behind, knees bent toward the right rail.
        limb(s, m, new Vector3(0, 0.02f, -0.19f), new Vector3(0.06f, 0.13f, -0.15f), 0.055f);
        limb(s, m, new Vector3(0.06f, 0.13f, -0.15f), new Vector3(0f, 0.23f, -0.06f), 0.065f);
        limb(s, m, new Vector3(0, 0.02f, 0.2f), new Vector3(0.06f, 0.12f, 0.15f), 0.055f);
        limb(s, m, new Vector3(0.06f, 0.12f, 0.15f), new Vector3(0f, 0.23f, 0.06f), 0.065f);
        // Torso leaning forward over the knees, arms out along the board for balance.
        limb(s, m, new Vector3(0f, 0.22f, 0f), new Vector3(0.05f, 0.39f, -0.03f), 0.12f);
        limb(s, m, new Vector3(0.05f, 0.37f, -0.07f), new Vector3(0.08f, 0.33f, -0.27f), 0.04f);
        limb(s, m, new Vector3(0.05f, 0.37f, 0.02f), new Vector3(0.03f, 0.36f, 0.24f), 0.04f);
        MeshPartBuilder k = mb.part("skin", GL20.GL_TRIANGLES, attrs, skin);
        k.setVertexTransform(m.setToTranslation(0.08f, 0.33f, -0.28f));
        SphereShapeBuilder.build(k, 0.045f, 0.045f, 0.045f, 6, 4);   // hands
        k.setVertexTransform(m.setToTranslation(0.03f, 0.36f, 0.25f));
        SphereShapeBuilder.build(k, 0.045f, 0.045f, 0.045f, 6, 4);
        k.setVertexTransform(m.setToTranslation(0.07f, 0.45f, -0.04f));
        SphereShapeBuilder.build(k, 0.11f, 0.12f, 0.11f, 8, 6);       // head
        k.setVertexTransform(null);
        MeshPartBuilder h = mb.part("helmet", GL20.GL_TRIANGLES, attrs, accent);
        h.setVertexTransform(m.setToTranslation(0.065f, 0.475f, -0.04f));
        SphereShapeBuilder.build(h, 0.125f, 0.1f, 0.125f, 8, 4, 0f, 360f, 0f, 90f);   // helmet: half a sphere
        h.setVertexTransform(null);
        return mb.end();
    }

    /** A sphere of radius 1, white, emissive black, blended (opacity 1): balloons and the core without the art pass, recoloured per instance. */
    static Model glowSphere(ModelBuilder mb, long attrs) {
        return mb.createSphere(2f, 2f, 2f, 20, 14, new Material(ColorAttribute.createDiffuse(Color.WHITE),
                ColorAttribute.createEmissive(Color.BLACK), new BlendingAttribute(1f)), attrs);
    }

    /**
     * A pursuer (levels-brief.md): no surfer, a geometric hunter. A faceted diamond (nose at -Z,
     * Pursuer.NOSE ahead of its centre, 15 m long, 10 wide, 6 tall: three times the 2.5x board it
     * replaced) in `body`, with a halo ring round its waist and an eye on the nose in `glow`; sizes
     * from Pursuer's HULL_/HALO_/EYE constants, which the ram test (Dogfight.rams) reads too.
     * Part 0 is the body, part 1 the glow.
     */
    static Model hunter(ModelBuilder mb, long attrs, Material body, Material glow) {
        mb.begin();
        MeshPartBuilder b = mb.part("body", GL20.GL_TRIANGLES, attrs, body);
        diamond(b, new Vector3(0, 0, -Pursuer.HULL_AHEAD), Pursuer.NOSE - Pursuer.HULL_AHEAD, Pursuer.TAIL + Pursuer.HULL_AHEAD,
                Pursuer.HULL_W, Pursuer.HULL_H);
        MeshPartBuilder g = mb.part("glow", GL20.GL_TRIANGLES, attrs, glow);
        torus(g, Pursuer.HALO_R, Pursuer.HALO_TUBE, 8, 4);
        float e = Pursuer.EYE;
        diamond(g, new Vector3(0, Pursuer.EYE_UP, -Pursuer.EYE_AHEAD), e, e, e, e);
        return mb.end();
    }

    /** A flat-shaded octahedron about c: `front` toward -Z, `back` toward +Z, half-width w, half-height h. */
    private static void diamond(MeshPartBuilder p, Vector3 c, float front, float back, float w, float h) {
        Vector3 nose = new Vector3(c).add(0, 0, -front), tail = new Vector3(c).add(0, 0, back);
        Vector3[] rim = {new Vector3(c).add(w, 0, 0), new Vector3(c).add(0, h, 0), new Vector3(c).add(-w, 0, 0), new Vector3(c).add(0, -h, 0)};
        for (int i = 0; i < 4; i++) {
            Vector3 r0 = rim[i], r1 = rim[(i + 1) % 4];
            tri(p, nose, r0, r1, c);
            tri(p, tail, r0, r1, c);
        }
    }

    /** A flat-shaded triangle, wound to face away from `inside`. */
    private static void tri(MeshPartBuilder p, Vector3 a, Vector3 b, Vector3 c, Vector3 inside) {
        Vector3 nrm = new Vector3(b).sub(a).crs(new Vector3(c).sub(a));
        Vector3 out = new Vector3(a).add(b).add(c).scl(1f / 3f).sub(inside);
        if (nrm.dot(out) < 0) { Vector3 t = b; b = c; c = t; nrm.scl(-1f); }
        nrm.nor();
        p.triangle(new MeshPartBuilder.VertexInfo().setPos(a).setNor(nrm), new MeshPartBuilder.VertexInfo().setPos(b).setNor(nrm),
                new MeshPartBuilder.VertexInfo().setPos(c).setNor(nrm));
    }

    /** A box from `from` to `to`, `w` thick, through the part's vertex transform. */
    private static void limb(MeshPartBuilder p, Matrix4 m, Vector3 from, Vector3 to, float w) {
        Vector3 y = new Vector3(to).sub(from);
        float len = y.len();
        y.scl(1f / len);
        Vector3 x = new Vector3(Math.abs(y.z) > 0.9f ? 1 : 0, 0, Math.abs(y.z) > 0.9f ? 0 : 1).crs(y).nor();
        Vector3 z = new Vector3(x).crs(y).nor();
        Basis.set(m, x, y, z, new Vector3(from).add(to).scl(0.5f));
        p.setVertexTransform(m);
        BoxShapeBuilder.build(p, 0, 0, 0, w, len + w * 0.5f, w);
        p.setVertexTransform(null);
    }

    /** A flat-shaded quad, wound so its normal points along `outward`. */
    private static void quad(MeshPartBuilder p, Vector3 a, Vector3 b, Vector3 c, Vector3 d, Vector3 outward) {
        Vector3 nrm = new Vector3(b).sub(a).crs(new Vector3(d).sub(a));
        if (nrm.len2() < 1e-12f) nrm.set(new Vector3(c).sub(b).crs(new Vector3(a).sub(b)));   // a degenerate corner at the nose
        if (nrm.dot(outward) < 0) { Vector3 t = b; b = d; d = t; nrm.scl(-1f); }
        nrm.nor();
        MeshPartBuilder.VertexInfo va = new MeshPartBuilder.VertexInfo().setPos(a).setNor(nrm);
        MeshPartBuilder.VertexInfo vb = new MeshPartBuilder.VertexInfo().setPos(b).setNor(nrm);
        MeshPartBuilder.VertexInfo vc = new MeshPartBuilder.VertexInfo().setPos(c).setNor(nrm);
        MeshPartBuilder.VertexInfo vd = new MeshPartBuilder.VertexInfo().setPos(d).setNor(nrm);
        p.rect(va, vb, vc, vd);
    }

    /**
     * A ring or gate in a look's shape, facing +Z: the bar's centre line has apothem `centre`, the
     * bar is `2 * half` thick (exactly: flat tube faces are pushed out so their middles sit at
     * `half`), mitred at the corners. A round circle is the plain torus (`segments` round,
     * `roundTube` round the bar); a round bar is smooth, flat faces are flat-shaded.
     */
    static void ring(MeshPartBuilder p, RingShape s, float centre, float half, int segments, int roundTube) {
        if (s.circle() && s.tube == 0) { torus(p, centre, half, segments, roundTube); return; }
        MeshPartBuilder.VertexInfo[] v = new MeshPartBuilder.VertexInfo[4];
        for (int q = 0; q < 4; q++) v[q] = new MeshPartBuilder.VertexInfo();
        Vector3 pos = new Vector3(), nor = new Vector3();
        for (int k = 0; k < s.outlineSteps(segments); k++) for (int i = 0; i < s.barFaces(roundTube); i++) {
            for (int q = 0; q < 4; q++) {
                s.barVertex(k, i, q, segments, roundTube, centre, half, pos, nor);
                v[q].setPos(pos).setNor(nor);
            }
            p.rect(v[0], v[1], v[2], v[3]);
        }
    }

    /** A torus about local Z (like an upright ring facing +Z): major radius R, tube radius r. */
    static void torus(MeshPartBuilder p, float R, float r, int around, int tube) {
        MeshPartBuilder.VertexInfo[] v = new MeshPartBuilder.VertexInfo[4];
        for (int k = 0; k < 4; k++) v[k] = new MeshPartBuilder.VertexInfo();
        Vector3 pos = new Vector3(), nor = new Vector3();
        for (int i = 0; i < around; i++) for (int j = 0; j < tube; j++) {
            for (int k = 0; k < 4; k++) {
                int ii = i + (k == 1 || k == 2 ? 1 : 0), jj = j + (k >= 2 ? 1 : 0);
                float u = MathUtils.PI2 * ii / around, w = MathUtils.PI2 * jj / tube;
                float cu = MathUtils.cos(u), su = MathUtils.sin(u), cw = MathUtils.cos(w), sw = MathUtils.sin(w);
                nor.set(cu * cw, su * cw, sw);
                pos.set(cu * (R + r * cw), su * (R + r * cw), r * sw);
                v[k].setPos(pos).setNor(nor);
            }
            p.rect(v[0], v[1], v[2], v[3]);
        }
    }
}
