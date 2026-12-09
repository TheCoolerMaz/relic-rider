package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * The surfer on the board: a skinned mesh, its skeleton and its surf clips (assets/models/surfer.skin, written by
 * art/surfer/export_surfer.py), posed and skinned on the CPU. Pure maths, no Gdx.* calls (SurferView draws it).
 * <p>
 * In board space (the board model's own axes: nose -Z, deck normal +Y, right rail +X), the rider stands regular
 * (left foot toward the nose) facing the right rail. In flight {@link #poseFlight} adds the turn and pitch clips
 * onto the breathing stance; {@link #poseClip} plays one clip on its own (the menu's IK test). Then the leg IK
 * puts both feet back on their stance spots on the deck (the board bone carries them, so the flip keeps them
 * on), and each jiggle bone swings on a damped spring.
 */
public final class Surfer {
    /** Clip names in the file, in this order. */
    public static final String[] CLIPS = {"surf_stance", "surf_right", "surf_left", "surf_up", "surf_down", "surf_flip"};
    public static final int STANCE = 0, RIGHT = 1, LEFT = 2, UP = 3, DOWN = 4, FLIP = 5;
    /** The menu's names for the clips. */
    public static final String[] LABELS = {"Stance", "Turn right", "Turn left", "Up", "Down", "Flip"};

    public final int vertexCount;
    /** Rest positions and normals, xyz per vertex. */
    public final float[] restPos, restNrm;
    final short[] bone;
    final float[] weight;
    /** Texture coordinates, uv per vertex (OpenGL's: v up from the image's bottom row), or null (an SRF1 file). */
    public final float[] uv;
    public final String[] partNames;
    public final short[][] partIndices;

    public final int boneCount;
    public final String[] boneName;
    final int[] parent;
    final Matrix4[] restInv;
    final float[] length, stiffness, damping;
    final Clip[] clips;

    static final class Clip {
        String name;
        int frames;
        float fps;
        boolean loop;
        float[] data;   // [frame][bone][tx ty tz qx qy qz qw s]: SRF3; older files are widened with s = 1

        float duration() { return frames / fps; }
    }

    // the pose being built
    private final Vector3[] lt;
    private final Quaternion[] lq;
    /** Each bone's uniform scale (the designer shortens some fingers). */
    private final float[] ls;
    /** Each bone's posed matrix in board space. */
    public final Matrix4[] model;
    /** model x restInverse: what skinning applies. */
    public final Matrix4[] skin;

    private final int[] thigh = new int[2], shin = new int[2], foot = new int[2], toe = new int[2];
    /** Where each foot sits on the deck in the stance, relative to the board bone. */
    private final Matrix4[] footOnBoard = {new Matrix4(), new Matrix4()};
    private final Vector3[] tipPos, tipVel;
    private boolean springsLive;

    public Surfer(byte[] bytes) {
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (b.get() != 'S' || b.get() != 'R' || b.get() != 'F') throw new IllegalArgumentException("not a surfer file");
        byte version = b.get();
        if (version < '1' || version > '3') throw new IllegalArgumentException("unknown surfer file version " + (char) version);
        vertexCount = b.getInt();
        restPos = floats(b, vertexCount * 3);
        restNrm = floats(b, vertexCount * 3);
        bone = new short[vertexCount * 4];
        for (int i = 0; i < bone.length; i++) bone[i] = b.getShort();
        weight = floats(b, vertexCount * 4);
        uv = version >= '2' ? floats(b, vertexCount * 2) : null;
        int np = b.getInt();
        partNames = new String[np];
        partIndices = new short[np][];
        for (int p = 0; p < np; p++) {
            partNames[p] = str(b);
            partIndices[p] = new short[b.getInt()];
            for (int i = 0; i < partIndices[p].length; i++) partIndices[p][i] = b.getShort();
        }
        boneCount = b.getInt();
        boneName = new String[boneCount];
        parent = new int[boneCount];
        restInv = new Matrix4[boneCount];
        length = new float[boneCount];
        stiffness = new float[boneCount];
        damping = new float[boneCount];
        for (int i = 0; i < boneCount; i++) {
            boneName[i] = str(b);
            parent[i] = b.getInt();
            restInv[i] = new Matrix4(floats(b, 16)).inv();
            length[i] = b.getFloat();
            stiffness[i] = b.getFloat();
            damping[i] = b.getFloat();
        }
        clips = new Clip[b.getInt()];
        for (int c = 0; c < clips.length; c++) {
            Clip k = new Clip();
            k.name = str(b);
            k.frames = b.getInt();
            k.fps = b.getFloat();
            k.loop = b.get() != 0;
            k.data = frames(b, k.frames * boneCount, version >= '3');
            clips[c] = k;
        }
        for (int c = 0; c < CLIPS.length; c++)
            if (c >= clips.length || !clips[c].name.equals(CLIPS[c])) throw new IllegalArgumentException("clip " + c + " should be " + CLIPS[c]);
        lt = new Vector3[boneCount];
        lq = new Quaternion[boneCount];
        ls = new float[boneCount];
        model = new Matrix4[boneCount];
        skin = new Matrix4[boneCount];
        tipPos = new Vector3[boneCount];
        tipVel = new Vector3[boneCount];
        idleR = new Quaternion[boneCount];
        for (int i = 0; i < boneCount; i++) {
            idleR[i] = new Quaternion();
            lt[i] = new Vector3();
            lq[i] = new Quaternion();
            model[i] = new Matrix4();
            skin[i] = new Matrix4();
            tipPos[i] = new Vector3();
            tipVel[i] = new Vector3();
        }
        String[] side = {".L", ".R"};
        for (int s = 0; s < 2; s++) {
            thigh[s] = index("DEF-thigh" + side[s]);
            shin[s] = index("DEF-shin" + side[s]);
            foot[s] = index("DEF-foot" + side[s]);
            toe[s] = index("DEF-toe" + side[s]);
        }
        // the stance's feet, relative to the board bone
        poseOnly(STANCE, 0f);
        Matrix4 boardInv = new Matrix4(model[0]).inv();
        for (int s = 0; s < 2; s++) footOnBoard[s].set(boardInv).mul(model[foot[s]]);
    }

    public int index(String name) {
        for (int i = 0; i < boneCount; i++) if (boneName[i].equals(name)) return i;
        throw new IllegalArgumentException("no bone " + name);
    }

    public float duration(int clip) { return clips[clip].duration(); }

    public boolean loops(int clip) { return clips[clip].loop; }

    // ---------------------------------------------------------------- posing

    private final Vector3 t0 = new Vector3(), t1 = new Vector3(), dt = new Vector3();
    private final Quaternion q0 = new Quaternion(), q1 = new Quaternion(), dq = new Quaternion(), id = new Quaternion();

    /** Bone i of clip c at time s (looping clips wrap, the others hold their last frame). */
    private float sample(int c, float s, int i, Vector3 outT, Quaternion outQ) {
        Clip k = clips[c];
        float f = s * k.fps;
        int n = k.frames;
        float a;
        int f0, f1;
        if (k.loop) {
            f = ((f % n) + n) % n;
            f0 = (int) f;
            f1 = (f0 + 1) % n;
            a = f - f0;
        } else {
            f = MathUtils.clamp(f, 0f, n - 1);
            f0 = (int) f;
            f1 = Math.min(f0 + 1, n - 1);
            a = f - f0;
        }
        int o0 = (f0 * boneCount + i) * STRIDE, o1 = (f1 * boneCount + i) * STRIDE;
        float[] d = k.data;
        outT.set(d[o0], d[o0 + 1], d[o0 + 2]).lerp(t1.set(d[o1], d[o1 + 1], d[o1 + 2]), a);
        outQ.set(d[o0 + 3], d[o0 + 4], d[o0 + 5], d[o0 + 6]).slerp(q1.set(d[o1 + 3], d[o1 + 4], d[o1 + 5], d[o1 + 6]), a);
        return d[o0 + 7] + (d[o1 + 7] - d[o0 + 7]) * a;
    }

    /**
     * Add clip c at time s, as a change from the stance at the same time, at weight w. The lean clips loop in step
     * with the stance (the same length, the same breath), so what's added is the pose and its own motion.
     */
    private void add(int c, float s, float w, int i) {
        if (w <= 0f) return;
        float s0 = sample(STANCE, s, i, t0, q0);
        float sc = sample(c, s, i, dt, dq);
        dt.sub(t0);
        dq.mulLeft(q0.conjugate());           // stance^-1 * clip
        lt[i].mulAdd(dt, w);
        lq[i].mul(id.idt().slerp(dq, Math.min(w, 1f))).nor();
        ls[i] += (sc - s0) * w;
    }

    /**
     * The flight's pose at time s: the breathing stance, leaning into the turn (lean -1..1, + = right, over the
     * toes) and the pitch (pitch -1..1, + = nose up, weight on the back foot), feet on the deck.
     */
    public void poseFlight(float s, float lean, float pitch) {
        lean = MathUtils.clamp(lean, -1f, 1f);
        pitch = MathUtils.clamp(pitch, -1f, 1f);
        for (int i = 0; i < boneCount; i++) {
            ls[i] = sample(STANCE, s, i, lt[i], lq[i]);
            add(RIGHT, s, lean, i);
            add(LEFT, s, -lean, i);
            add(UP, s, pitch, i);
            add(DOWN, s, -pitch, i);
        }
        idle(s, 1f);
        finish();
    }

    /** Bank (deg) at which the turn pose is full; A/D's carve alone gives CARVE_LEAN of it. */
    public static final float FULL_BANK = 45f, CARVE_LEAN = 0.7f;
    /** The nose's climb (deg above the horizon, + up) at which the up pose is full, a dive the down pose. */
    public static final float FULL_CLIMB = 35f;

    /**
     * How far she leans into the turn in flight (designer 2026-12-09: the poses must show while flying, not only
     * while the roll changes): from the bank, sin(roll) so it is full from FULL_BANK to past 90 and gone flying
     * inverted, plus A/D's carve. + = right (over the toes). rollDeg + = banked right, tail +1 = D.
     */
    public static float flightLean(float rollDeg, float tail) {
        float bank = MathUtils.sinDeg(rollDeg) / MathUtils.sinDeg(FULL_BANK);
        return MathUtils.clamp(bank + CARVE_LEAN * tail, -1f, 1f);
    }

    /** The flight's pitch pose: the nose's climb angle (deg, + up) over FULL_CLIMB, + = up (weight back). */
    public static float flightPitch(float climbDeg) {
        return MathUtils.clamp(climbDeg / FULL_CLIMB, -1f, 1f);
    }

    /** One clip on its own at time s (the IK test), feet on the deck, idling by the same clock. */
    public void poseClip(int c, float s) { poseClip(c, s, s); }

    /** One clip at time s, with the idle layer at idleTime (a looping clip's clock may wrap; the idle's need not). */
    public void poseClip(int c, float s, float idleTime) {
        for (int i = 0; i < boneCount; i++) ls[i] = sample(c, s, i, lt[i], lq[i]);
        idle(idleTime, c == FLIP ? 0.35f : 1f);
        finish();
    }

    private final Vector3 bt = new Vector3();
    private final Quaternion bq = new Quaternion();

    /**
     * A cross-fade: clip a at time sa blended toward clip b at time sb by w (0 = all a, 1 = all b, eased), with
     * the idle layer at idleTime and the feet on the deck (the IK test's transitions).
     */
    public void poseBlend(int a, float sa, int b, float sb, float w, float idleTime) {
        w = MathUtils.clamp(w, 0f, 1f);
        w = w * w * (3f - 2f * w);
        for (int i = 0; i < boneCount; i++) {
            float la = sample(a, sa, i, lt[i], lq[i]);
            ls[i] = la + (sample(b, sb, i, bt, bq) - la) * w;
            lt[i].lerp(bt, w);
            lq[i].slerp(bq, w);
        }
        float amount = (a == FLIP ? 0.35f : 1f) * (1f - w) + (b == FLIP ? 0.35f : 1f) * w;
        idle(idleTime, amount);
        finish();
    }

    private void poseOnly(int c, float s) {
        for (int i = 0; i < boneCount; i++) ls[i] = sample(c, s, i, lt[i], lq[i]);
        idleOn = false;
        models();
    }

    private void finish() {
        models();
        solveLegs();
        skinning();
    }

    // ---------------------------------------------------------------- the idle layer

    /** The idle layer repeats every IDLE_PERIOD seconds: every wave in it is a whole number of cycles of it. */
    public static final float IDLE_PERIOD = 8f;
    private boolean idleOn;
    private final Quaternion[] idleR;
    private final Vector3 idleHips = new Vector3();
    private int iHips = -1, iSpine, iChest, iNeck, iHead, iArmL, iArmR, iForeL, iForeR, iHandL, iHandR;

    /** sin of k whole cycles per IDLE_PERIOD at time t, shifted by phase (radians). */
    private static float wave(float t, int k, float phase) {
        return MathUtils.sin(MathUtils.PI2 * k * (t % IDLE_PERIOD) / IDLE_PERIOD + phase);
    }

    private void spin(int i, float ax, float ay, float az, float deg) {
        idleR[i].mul(q1.setFromAxis(ax, ay, az, deg));
    }

    /**
     * Life on top of any clip, in board space (+X the right rail she faces, +Y up, +Z the tail): a knee pump and
     * a slow weight shift (the leg IK bends the knees to keep the feet down), breathing, the torso swaying, the
     * head looking about and the arms floating for balance. `amount` scales it all (the flip keeps a little).
     */
    private void idle(float t, float amount) {
        if (iHips < 0) {
            iHips = index("DEF-hips"); iSpine = index("DEF-spine.02"); iChest = index("DEF-chest");
            iNeck = index("DEF-neck"); iHead = index("DEF-head");
            iArmL = index("DEF-upperarm.L"); iArmR = index("DEF-upperarm.R");
            iForeL = index("DEF-forearm.L"); iForeR = index("DEF-forearm.R");
            iHandL = index("DEF-hand.L"); iHandR = index("DEF-hand.R");
        }
        for (Quaternion q : idleR) q.idt();
        float a = amount;
        // hips: a knee pump (5 per 8 s), the weight drifting toward the nose and back (1 per 8 s), a little roll
        idleHips.set(0.006f * a * wave(t, 2, 0.4f), 0.014f * a * wave(t, 5, 0f), 0.012f * a * wave(t, 1, 1.1f));
        spin(iHips, 1, 0, 0, 1.6f * a * wave(t, 1, 2.0f));
        // breathing in the chest (2 per 8 s), the torso swaying with the weight
        spin(iSpine, 1, 0, 0, 1.8f * a * wave(t, 1, 2.6f));
        spin(iChest, 0, 0, 1, 1.8f * a * wave(t, 2, 0f));
        spin(iChest, 0, 1, 0, 2.5f * a * wave(t, 1, 0.3f));
        // the head looks about: two slow turns and a nod, out of step with each other
        spin(iNeck, 0, 1, 0, 3f * a * wave(t, 1, 1.7f));
        spin(iHead, 0, 1, 0, 5f * a * wave(t, 1, 0.9f) + 2f * a * wave(t, 3, 0.2f));
        spin(iHead, 0, 0, 1, 2.5f * a * wave(t, 2, 1.3f));
        // arms float for balance: the front arm (toward the nose, -Z) lifts on +X turns, the back arm drops
        spin(iArmL, 1, 0, 0, 5f * a * wave(t, 3, 0f));
        spin(iArmR, 1, 0, 0, -5f * a * wave(t, 3, 1.9f) + 2f * a * wave(t, 4, 0.5f));
        spin(iForeL, 1, 0, 0, 6f * a * wave(t, 3, -0.6f));
        spin(iForeR, 1, 0, 0, -6f * a * wave(t, 3, 1.3f));
        spin(iHandL, 1, 0, 0, 8f * a * wave(t, 3, -1.2f));
        spin(iHandR, 1, 0, 0, -8f * a * wave(t, 3, 0.7f));
        idleOn = true;
    }

    private final Matrix4 tm = new Matrix4();
    private final Vector3 ts = new Vector3();
    private final Quaternion pq = new Quaternion(), iq = new Quaternion();

    private void models() {
        for (int i = 0; i < boneCount; i++) {
            if (idleOn && parent[i] >= 0) {
                model[parent[i]].getRotation(pq, true);
                if (i == iHips) lt[i].add(t0.set(idleHips).mul(iq.set(pq).conjugate()));
                if (!idleR[i].isIdentity()) {   // a turn in board space, about the bone's head: parent^-1 R parent, before the bone's own
                    iq.set(pq).conjugate().mul(idleR[i]).mul(pq);
                    lq[i].mulLeft(iq).nor();
                }
            }
            tm.set(lt[i], lq[i], ts.set(ls[i], ls[i], ls[i]));
            if (parent[i] < 0) model[i].set(tm);
            else model[i].set(model[parent[i]]).mul(tm);
        }
        idleOn = false;
    }

    private void skinning() {
        for (int i = 0; i < boneCount; i++) skin[i].set(model[i]).mul(restInv[i]);
    }

    // ---------------------------------------------------------------- leg IK

    private final Vector3 hip = new Vector3(), knee = new Vector3(), ankle = new Vector3(), target = new Vector3();
    private final Vector3 axis = new Vector3(), out = new Vector3(), newKnee = new Vector3(), v1 = new Vector3(), v2 = new Vector3();
    private final Matrix4 goal = new Matrix4(), rm = new Matrix4();
    private final Quaternion rq = new Quaternion();

    /** How far each foot ended from its spot on the deck after the last solve (metres). */
    public final float[] footMiss = new float[2];

    /** Two-bone IK per leg: the ankle onto its stance spot (carried by the board bone), the knee kept on its side. */
    private void solveLegs() {
        for (int s = 0; s < 2; s++) {
            goal.set(model[0]).mul(footOnBoard[s]);
            goal.getTranslation(target);
            model[thigh[s]].getTranslation(hip);
            model[shin[s]].getTranslation(knee);
            model[foot[s]].getTranslation(ankle);
            float l1 = hip.dst(knee), l2 = knee.dst(ankle);
            float d = MathUtils.clamp(hip.dst(target), Math.abs(l1 - l2) + 1e-4f, l1 + l2 - 1e-4f);
            axis.set(target).sub(hip).nor();
            out.set(knee).sub(hip);
            out.mulAdd(axis, -out.dot(axis));
            if (out.len2() < 1e-10f) out.set(axis).crs(0f, 0f, 1f);
            out.nor();
            float x = (l1 * l1 - l2 * l2 + d * d) / (2f * d), y = (float) Math.sqrt(Math.max(0f, l1 * l1 - x * x));
            newKnee.set(hip).mulAdd(axis, x).mulAdd(out, y);
            turnAbout(model[thigh[s]], hip, v1.set(knee).sub(hip), v2.set(newKnee).sub(hip));
            model[shin[s]].set(model[thigh[s]]).mul(tm.set(lt[shin[s]], lq[shin[s]]));
            model[foot[s]].set(model[shin[s]]).mul(tm.set(lt[foot[s]], lq[foot[s]]));
            model[foot[s]].getTranslation(ankle);
            turnAbout(model[shin[s]], newKnee, v1.set(ankle).sub(newKnee), v2.set(target).sub(newKnee));
            model[foot[s]].set(model[shin[s]]).mul(tm.set(lt[foot[s]], lq[foot[s]]));
            model[foot[s]].getTranslation(ankle);
            footMiss[s] = ankle.dst(target);
            // the foot lies as in the stance (flat on the deck), at the ankle the legs reached
            goal.getRotation(rq);
            model[foot[s]].set(ankle, rq);
            model[toe[s]].set(model[foot[s]]).mul(tm.set(lt[toe[s]], lq[toe[s]]));
        }
    }

    /** Turn m about the point p by the shortest rotation taking direction a onto b (atan2, not acos). */
    private void turnAbout(Matrix4 m, Vector3 p, Vector3 a, Vector3 b) {
        float la = a.len(), lb = b.len();
        if (la < 1e-8f || lb < 1e-8f) return;
        Vector3 c = t0.set(a).crs(b);
        float sin = c.len() / (la * lb), cos = a.dot(b) / (la * lb);
        if (sin < 1e-7f) return;
        rq.setFromAxisRad(c.scl(1f / c.len()), MathUtils.atan2(sin, cos));
        rm.idt().translate(p).rotate(rq).translate(-p.x, -p.y, -p.z);
        m.mulLeft(rm);
    }

    // ---------------------------------------------------------------- jiggle

    private final Vector3 tip = new Vector3(), head = new Vector3(), acc = new Vector3();

    /**
     * Swing the jiggle bones (those with a stiffness) on damped springs: each bone's tip lags where the pose puts
     * it and is pulled back. boardAccel is the board's own acceleration in board space (m/s^2): the masses feel
     * it backwards, so a jolt of the board shows; it is capped, as is the swing, so a hard turn at speed stays sane.
     */
    public void jiggle(float delta, Vector3 boardAccel) {
        if (delta <= 0f) return;
        delta = Math.min(delta, 1f / 20f);
        acc.set(boardAccel).limit(25f);
        for (int i = 0; i < boneCount; i++) {
            if (stiffness[i] <= 0f) continue;
            model[i].getTranslation(head);
            tip.set(-length[i], 0f, 0f).mul(model[i]);
            if (!springsLive) { tipPos[i].set(tip); tipVel[i].setZero(); continue; }
            float f = 2f + 4f * stiffness[i], w = MathUtils.PI2 * f, zeta = 0.15f + 0.5f * damping[i];
            // a = w^2 (tip - p) - 2 zeta w v - boardAccel
            Vector3 p = tipPos[i], v = tipVel[i];
            v1.set(tip).sub(p).scl(w * w).mulAdd(v, -2f * zeta * w).sub(acc);
            v.mulAdd(v1, delta);
            p.mulAdd(v, delta);
            // never further than 40% of the bone from where the pose puts the tip
            v2.set(p).sub(tip);
            float lim = 0.4f * length[i];
            if (v2.len() > lim) { p.set(tip).mulAdd(v2.nor(), lim); v.scl(0.5f); }
            turnAbout(model[i], head, v1.set(tip).sub(head), v2.set(p).sub(head));
            skin[i].set(model[i]).mul(restInv[i]);
        }
        springsLive = true;
    }

    /** Settle the springs where the pose is (after a jump in pose: a reset, the menu's clip changing). */
    public void settle() { springsLive = false; }

    // ---------------------------------------------------------------- skinning on the CPU

    /**
     * Skin into out: position xyz then normal xyz per vertex (the layout of Usage.Position | Usage.Normal),
     * scaled by `scale` about the board's origin.
     */
    public void skinInto(float[] out, float scale) { skinInto(out, scale, 6); }

    /** As {@link #skinInto(float[], float)}, `stride` floats a vertex (position and normal first; the rest kept). */
    public void skinInto(float[] out, float scale, int stride) {
        float[] p = restPos, n = restNrm;
        for (int v = 0; v < vertexCount; v++) {
            float x = p[v * 3], y = p[v * 3 + 1], z = p[v * 3 + 2];
            float nx = n[v * 3], ny = n[v * 3 + 1], nz = n[v * 3 + 2];
            float px = 0, py = 0, pz = 0, qx = 0, qy = 0, qz = 0;
            for (int k = 0; k < 4; k++) {
                float w = weight[v * 4 + k];
                if (w <= 0f) continue;
                float[] m = skin[bone[v * 4 + k]].val;
                px += w * (m[0] * x + m[4] * y + m[8] * z + m[12]);
                py += w * (m[1] * x + m[5] * y + m[9] * z + m[13]);
                pz += w * (m[2] * x + m[6] * y + m[10] * z + m[14]);
                qx += w * (m[0] * nx + m[4] * ny + m[8] * nz);
                qy += w * (m[1] * nx + m[5] * ny + m[9] * nz);
                qz += w * (m[2] * nx + m[6] * ny + m[10] * nz);
            }
            float l = (float) Math.sqrt(qx * qx + qy * qy + qz * qz);
            if (l > 1e-12f) { qx /= l; qy /= l; qz /= l; }
            int o = v * stride;
            out[o] = px * scale;
            out[o + 1] = py * scale;
            out[o + 2] = pz * scale;
            out[o + 3] = qx;
            out[o + 4] = qy;
            out[o + 5] = qz;
        }
    }

    /** Per frame and bone 8 floats (t, q, scale); an SRF1/2 file has 7 and its scale is 1. */
    static final int STRIDE = 8;

    private static float[] frames(ByteBuffer b, int n, boolean scaled) {
        float[] d = new float[n * STRIDE];
        for (int k = 0; k < n; k++) {
            for (int j = 0; j < 7; j++) d[k * STRIDE + j] = b.getFloat();
            d[k * STRIDE + 7] = scaled ? b.getFloat() : 1f;
        }
        return d;
    }

    private static float[] floats(ByteBuffer b, int n) {
        float[] f = new float[n];
        for (int i = 0; i < n; i++) f[i] = b.getFloat();   // not asFloatBuffer(): BannedCallsTest.TYPED_VIEW
        return f;
    }

    private static String str(ByteBuffer b) {
        byte[] s = new byte[b.getInt()];
        b.get(s);
        return new String(s, StandardCharsets.UTF_8);
    }
}
