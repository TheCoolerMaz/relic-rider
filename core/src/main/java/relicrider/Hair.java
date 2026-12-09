package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Her hair (assets/models/surfer.hair, art/surfer/export_hair.py from the master): the crown's cards, the scalp and
 * the cuffs ride the head bone; each pigtail hangs on a {@link HairChain} and its vertices follow the chain's segments.
 * Same rest space as surfer.skin, so a vertex goes to board space by the {@link Surfer}'s skin matrices. Pure (HairView
 * draws it).
 */
public final class Hair {
    public final String[] partName, partMaterial;
    final int[] partChain;
    final float[][] pos, nrm, uv;
    final byte[][] node;
    final float[][] w;
    public final short[][] idx;
    public final HairChain[] chains;
    final String[] sphereBone;
    final float[] sphereRest;   // xyz r per sphere, rest space
    public final int vertexCount;

    private int head = -1;
    private int[] sphereIdx;
    private final float[] spheres;

    public Hair(byte[] bytes) {
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (b.get() != 'H' || b.get() != 'A' || b.get() != 'R' || b.get() != '1') throw new IllegalArgumentException("not a hair file");
        String headBone = str(b);
        if (!"DEF-head".equals(headBone)) throw new IllegalArgumentException("hair rides " + headBone);
        int np = b.getInt();
        partName = new String[np]; partMaterial = new String[np]; partChain = new int[np];
        pos = new float[np][]; nrm = new float[np][]; uv = new float[np][]; node = new byte[np][]; w = new float[np][];
        idx = new short[np][];
        int total = 0;
        for (int p = 0; p < np; p++) {
            partName[p] = str(b); partMaterial[p] = str(b); partChain[p] = b.get();
            int nv = b.getInt(); total += nv;
            pos[p] = floats(b, nv * 3); nrm[p] = floats(b, nv * 3); uv[p] = floats(b, nv * 2);
            if (partChain[p] >= 0) {
                node[p] = new byte[nv * 3]; b.get(node[p]);
                w[p] = floats(b, nv * 3);
            }
            idx[p] = new short[b.getInt()];
            for (int i = 0; i < idx[p].length; i++) idx[p][i] = b.getShort();
        }
        vertexCount = total;
        chains = new HairChain[b.getInt()];
        for (int c = 0; c < chains.length; c++) {
            str(b);
            Vector3[] j = new Vector3[b.getInt()];
            for (int i = 0; i < j.length; i++) j[i] = new Vector3(b.getFloat(), b.getFloat(), b.getFloat());
            chains[c] = new HairChain(j);
        }
        int ns = b.getInt();
        sphereBone = new String[ns]; sphereRest = new float[ns * 4];
        for (int s = 0; s < ns; s++) {
            sphereBone[s] = str(b);
            for (int k = 0; k < 4; k++) sphereRest[s * 4 + k] = b.getFloat();
        }
        spheres = new float[ns * 4];
        for (int p = 0; p < np; p++)
            if (partChain[p] >= chains.length) throw new IllegalArgumentException("part " + partName[p] + " on chain " + partChain[p]);
    }

    /** Find the head and the spheres' bones in this surfer. */
    public void bind(Surfer s) {
        head = s.index("DEF-head");
        sphereIdx = new int[sphereBone.length];
        for (int i = 0; i < sphereBone.length; i++) sphereIdx[i] = s.index(sphereBone[i]);
    }

    /** Settle every pigtail on its rest shape where her head is now. */
    public void reset(Surfer s) {
        if (head < 0) bind(s);
        for (HairChain c : chains) c.reset(s.skin[head]);
    }

    private final Vector3 tmp = new Vector3();

    /** Run the pigtails for dt (see {@link HairChain#step}); call after the surfer's pose for this frame. */
    public void update(Surfer s, float dt, Vector3 gravity, Vector3 accel, Vector3 air, Tunables t) {
        if (head < 0) bind(s);
        for (int i = 0; i < sphereIdx.length; i++) {
            tmp.set(sphereRest[i * 4], sphereRest[i * 4 + 1], sphereRest[i * 4 + 2]).mul(s.skin[sphereIdx[i]]);
            spheres[i * 4] = tmp.x; spheres[i * 4 + 1] = tmp.y; spheres[i * 4 + 2] = tmp.z; spheres[i * 4 + 3] = sphereRest[i * 4 + 3];
        }
        for (HairChain c : chains) c.step(dt, s.skin[head], gravity, accel, air, spheres, sphereIdx.length, t);
    }

    // ---------------------------------------------------------------- skinning
    private final Quaternion hq = new Quaternion(), q = new Quaternion(), sq = new Quaternion();
    private final Vector3 d0 = new Vector3(), d1 = new Vector3(), ax = new Vector3(), p = new Vector3(), n = new Vector3(),
            accP = new Vector3(), accN = new Vector3();
    /** Per chain, per segment: rotation (rest -> now) and the rest and current joint it turns about. */
    private Quaternion[][] segQ;

    private void segments(Matrix4 headM) {
        if (segQ == null) {
            segQ = new Quaternion[chains.length][];
            for (int c = 0; c < chains.length; c++) {
                segQ[c] = new Quaternion[chains[c].rest.length];
                for (int k = 0; k < segQ[c].length; k++) segQ[c][k] = new Quaternion();
            }
        }
        headM.getRotation(hq, true);
        for (int c = 0; c < chains.length; c++) {
            HairChain ch = chains[c];
            for (int k = 1; k < ch.rest.length; k++) {
                d0.set(ch.rest[k]).sub(ch.rest[k - 1]).mul(hq).nor();   // where the head alone would point it
                d1.set(ch.x[k]).sub(ch.x[k - 1]).nor();
                ax.set(d0).crs(d1);
                float sin = ax.len(), cos = d0.dot(d1);
                if (sin > 1e-6f) q.setFromAxisRad(ax.scl(1f / sin), MathUtils.atan2(sin, cos));
                else q.idt();
                segQ[c][k].set(q).mul(hq);
            }
        }
    }

    /**
     * Write every part's vertices into out, in part order: position and normal in board space at stride floats per
     * vertex (the first six), the rest of each vertex left as it is.
     */
    public void skinInto(Surfer s, float[] out, int stride) {
        if (head < 0) bind(s);
        Matrix4 hm = s.skin[head];
        segments(hm);
        int o = 0;
        for (int pt = 0; pt < pos.length; pt++) {
            float[] P = pos[pt], N = nrm[pt];
            int nv = P.length / 3, c = partChain[pt];
            for (int v = 0; v < nv; v++, o += stride) {
                if (c < 0) {
                    p.set(P[v * 3], P[v * 3 + 1], P[v * 3 + 2]).mul(hm);
                    n.set(N[v * 3], N[v * 3 + 1], N[v * 3 + 2]).mul(hq).nor();
                } else {
                    accP.setZero(); accN.setZero();
                    HairChain ch = chains[c];
                    for (int k = 0; k < 3; k++) {
                        float wk = w[pt][v * 3 + k];
                        if (wk <= 0f) continue;
                        int j = node[pt][v * 3 + k];
                        if (j == 0) {
                            p.set(P[v * 3], P[v * 3 + 1], P[v * 3 + 2]).mul(hm);
                            n.set(N[v * 3], N[v * 3 + 1], N[v * 3 + 2]).mul(hq);
                        } else {   // about the segment's top joint: rest -> its place now, turned as the segment turned
                            sq.set(segQ[c][j]);
                            p.set(P[v * 3], P[v * 3 + 1], P[v * 3 + 2]).sub(ch.rest[j - 1]).mul(sq).add(ch.x[j - 1]);
                            n.set(N[v * 3], N[v * 3 + 1], N[v * 3 + 2]).mul(sq);
                        }
                        accP.mulAdd(p, wk); accN.mulAdd(n, wk);
                    }
                    p.set(accP); n.set(accN).nor();
                }
                out[o] = p.x; out[o + 1] = p.y; out[o + 2] = p.z;
                out[o + 3] = n.x; out[o + 4] = n.y; out[o + 5] = n.z;
            }
        }
    }

    private static float[] floats(ByteBuffer b, int n) {
        float[] f = new float[n];
        for (int i = 0; i < n; i++) f[i] = b.getFloat();
        return f;
    }

    private static String str(ByteBuffer b) {
        byte[] s = new byte[b.getInt()];
        b.get(s);
        return new String(s, StandardCharsets.UTF_8);
    }
}
