package relicrider;

import static relicrider.Palette.*;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;

/**
 * Rings and gates as drawn, in the look's shape (RingShape): the scenery rings (free flight and dogfights; races have
 * gates, levels their own rings: {@link LevelView}), a race's or the endless run's gates and the race's ghost, their
 * idle turn and glow, a pass's flash, pop and burst, and the dot on the next gate. Every gate is drawn inside its
 * pass radius (the race counts a pass within raceGateRadius of the centre), so wherever you fly through what you
 * see, it counts. Reads the game's state.
 */
final class RingView implements Disposable {
    /** Scenery ring bar width (the opening is inscribed in the boost's 9 m circle in every shape), and the gates' bar. */
    static final float RING_BAR = SkyWorld.RING_OUTER - SkyWorld.RING_INNER, GATE_BAR = 1.5f;
    /** A ring's flash and pop after a pass: how long, how much bigger at the peak. */
    private static final float RING_FLASH = 0.6f, RING_POP = 0.18f;
    /** Scenery rings light up while the board is lined up to fly through one within LOCK_AHEAD s. */
    private static final float LOCK_AHEAD = 0.4f, LOCK_RATE = 10f;
    private final RelicRiderGame g;
    private final Array<Model> models = new Array<>();
    private final Array<ModelInstance> ringInsts = new Array<>(), gateInsts = new Array<>(), endlessDrawn = new Array<>();
    private final Array<Vector3> ringCentres = new Array<>();
    /** Seconds since each ring / gate was flown through (large: long ago), for its flash and pop. */
    private float[] ringAge = new float[0], gateAge = new float[0];
    /** 0..1 per ring: lit while the board is lined up to fly through it within LOCK_AHEAD s. */
    private float[] ringLock = new float[0];
    RingShape shape;
    /** The gate / ring the sim just counted, for the view's burst; -1: none. */
    int gatePassed = -1, ringPassed = -1;
    /** The best lap's ghost: the board, translucent cyan. */
    ModelInstance ghost;
    private final Vector3 ghostPos = new Vector3();
    private final Quaternion ghostRot = new Quaternion();
    private final Vector3 ahead = new Vector3(), rax = new Vector3(), ray = new Vector3(), raz = new Vector3();
    private final Vector3 bx = new Vector3(), by = new Vector3(), bz = new Vector3();

    RingView(RelicRiderGame g) { this.g = g; }

    /** The scenery rings or the gates, in the look's shape. */
    void build() {
        for (Model m : models) m.dispose();
        models.clear();
        ringInsts.clear();
        ringCentres.clear();
        gateInsts.clear();
        Theme theme = g.theme;
        shape = theme.ringShape();
        ModelBuilder mb = new ModelBuilder();
        long pn = Usage.Position | Usage.Normal;
        if (g.track == null && g.levelRun == null && g.endless == null) {
            mb.begin();
            MeshPartBuilder rp = mb.part("ring", GL20.GL_TRIANGLES, pn,
                    new Material("ring", ColorAttribute.createDiffuse(Color.WHITE), ColorAttribute.createEmissive(Color.BLACK)));
            Meshes.ring(rp, shape, ringOpening() + RING_BAR / 2f, RING_BAR / 2f, 40, 10);
            Model ring = mb.end();
            models.add(ring);
            for (Matrix4 m : g.world.rings) {
                ModelInstance inst = new ModelInstance(ring);
                inst.transform.set(m);
                ringInsts.add(inst);
                ringCentres.add(m.getTranslation(new Vector3()));
            }
        } else if (g.track != null || g.endless != null) {   // race gates: big upright rings facing the camera, coloured by state each frame
            mb.begin();
            MeshPartBuilder gp = mb.part("gate", GL20.GL_TRIANGLES, pn,
                    new Material("gate", ColorAttribute.createDiffuse(Color.WHITE), ColorAttribute.createEmissive(Color.BLACK)));
            float open = shape.openingWithin(g.tunables.raceGateRadius, GATE_BAR);
            Meshes.ring(gp, shape, open + GATE_BAR / 2f, GATE_BAR / 2f, 48, 8);
            Model gateModel = mb.end();
            models.add(gateModel);
            int n = g.track != null ? g.track.gates.size : Endless.SLOTS;   // the endless run: one ring per slot, reused as gates are made
            for (int i = 0; i < n; i++) gateInsts.add(new ModelInstance(gateModel));
        }
        ringAge = new float[ringInsts.size];
        gateAge = new float[gateInsts.size];
        java.util.Arrays.fill(ringAge, 99f);
        ringLock = new float[ringInsts.size];
        java.util.Arrays.fill(gateAge, 99f);
        for (ModelInstance inst : ringInsts)
            inst.materials.get(0).set(ColorAttribute.createDiffuse(theme.ringDiffuse[0], theme.ringDiffuse[1], theme.ringDiffuse[2], 1f));
    }

    /** The clockwork turn of every ring and gate now, degrees. */
    private float ringTurn() { return shape.tickTurn(g.viewTime, g.theme.ringTick); }

    /** A pass's pop: up within 0.05 s, eased back to exactly 1 by RING_FLASH. */
    private static float ringPop(float age) {
        if (age >= RING_FLASH) return 1f;
        float f = 1f - age / RING_FLASH;
        return 1f + RING_POP * Math.min(1f, age / 0.05f) * f * f;
    }

    private static float ringFlash(float age) {
        if (age >= RING_FLASH) return 0f;
        float f = 1f - age / RING_FLASH;
        return 1.2f * f * f;
    }

    /** A scenery ring's opening apothem: the shape inscribed in the ring boost's RING_INNER circle. */
    private float ringOpening() { return shape.openingWithin(SkyWorld.RING_INNER, 0f); }

    /** Pose, pop and glow of the scenery rings within `cull` of the board, added to the scenery's visible list. */
    void drawRings(float delta, float cull) {
        Theme theme = g.theme;
        Array<ModelInstance> visible = g.scenery.visible;
        float turn = ringTurn(), t = g.viewTime;
        float pulse = theme.ringPulse > 0f ? 1f + theme.ringPulseDepth * MathUtils.sin(MathUtils.PI2 * t / theme.ringPulse) : 1f;
        float[] gl = theme.ringGlow, sp = theme.ringSpark;
        boolean paused = g.paused();
        for (int k = 0; k < ringInsts.size; k++) {
            if (!paused) ringAge[k] += delta;
            if (ringCentres.get(k).dst2(g.drawPos) >= cull * cull) continue;
            ModelInstance inst = ringInsts.get(k);
            float pop = ringPop(ringAge[k]), flash = ringFlash(ringAge[k]) + 0.5f * ringLock[k];
            inst.transform.set(g.world.rings.get(k));
            if (turn != 0f) inst.transform.rotate(0f, 0f, 1f, turn);
            if (pop != 1f) inst.transform.scale(pop, pop, pop);
            float glow = pulse;
            if (theme.ringFlicker > 0f) glow *= 1f + theme.ringFlicker * (0.55f * MathUtils.sin(t * 7.1f + k * 1.7f)
                    + 0.3f * MathUtils.sin(t * 12.9f + k * 0.9f) + 0.15f * MathUtils.sin(t * 23.3f + k * 2.3f));
            ((ColorAttribute) inst.materials.get(0).get(ColorAttribute.Emissive)).color.set(
                    gl[0] * glow + sp[0] * flash, gl[1] * glow + sp[1] * flash, gl[2] * glow + sp[2] * flash, 1f);
            visible.add(inst);
        }
    }

    /**
     * The ring or gate the sim just counted (the ring boost) flashes, pops and throws its outline forward in
     * light; scenery rings light up while the board is lined up to fly through one within LOCK_AHEAD s.
     */
    void passes(float delta) {
        FlightModel board = g.board;
        Vector3 carry = board.vel;
        float turn = ringTurn();
        if (gatePassed >= 0 && gatePassed < gateInsts.size) {
            gateAge[gatePassed] = 0f;
            Color c = gatePassed == 0 && g.track != null ? GATE_START : GATE_NEXT;
            rax.set(g.chase.cam.up).crs(raz.set(g.chase.cam.direction).scl(-1f)).nor();
            ray.set(raz).crs(rax);
            float open = shape.openingWithin(g.tunables.raceGateRadius, GATE_BAR);
            g.particles.ringBurst((g.track != null ? g.track.gates.get(gatePassed) : g.endless.slots.get(gatePassed)).centre, rax, ray, carry, shape, open + GATE_BAR / 2f,
                    turn, c.r, c.g, c.b);
        }
        gatePassed = -1;
        if (ringPassed >= 0 && ringPassed < ringInsts.size) {
            ringAge[ringPassed] = 0f;
            ringLock[ringPassed] = 0f;
            float[] m = g.world.rings.get(ringPassed).val, sp = g.theme.ringSpark;
            rax.set(m[Matrix4.M00], m[Matrix4.M10], m[Matrix4.M20]);
            ray.set(m[Matrix4.M01], m[Matrix4.M11], m[Matrix4.M21]);
            g.particles.ringBurst(ringCentres.get(ringPassed), rax, ray, carry, shape, ringOpening() + RING_BAR / 2f, turn,
                    sp[0], sp[1], sp[2]);
        }
        ringPassed = -1;
        Vector3 at = g.drawPos;
        float range = 30f + board.speed * LOCK_AHEAD;
        ahead.set(at).mulAdd(board.vel, LOCK_AHEAD);
        for (int k = 0; k < ringInsts.size; k++) {
            boolean lock = ringCentres.get(k).dst2(at) <= range * range
                    && SkyWorld.throughRing(g.world.rings.get(k), at, ahead, SkyWorld.RING_INNER);
            ringLock[k] += ((lock ? 1f : 0f) - ringLock[k]) * Math.min(1f, LOCK_RATE * delta);
        }
    }

    /** The race's gates, coloured by state (next green, start gold, flown grey), and the best lap's ghost. Inside modelBatch. */
    void drawRace(float delta) {
        Race race = g.race;
        boolean paused = g.paused();
        for (int k = 0; k < gateInsts.size; k++) {
            Color c = k == race.next ? GATE_NEXT : k == 0 ? GATE_START
                    : race.timing && k < race.next ? GATE_DONE : GATE_AHEAD;
            Material gm = gateInsts.get(k).materials.get(0);
            ((ColorAttribute) gm.get(ColorAttribute.Diffuse)).color.set(c);
            if (!paused) gateAge[k] += delta;
            float flash = ringFlash(gateAge[k]), pop = ringPop(gateAge[k]);
            Color fc = k == 0 ? GATE_START : GATE_NEXT;
            ((ColorAttribute) gm.get(ColorAttribute.Emissive)).color.set(c).mul(k == race.next ? 0.55f : 0.2f)
                    .add(fc.r * flash, fc.g * flash, fc.b * flash, 0f);
            ModelInstance gi = gateInsts.get(k);
            billboard(gi, g.track.gates.get(k).centre);
            float turn = ringTurn();
            if (turn != 0f) gi.transform.rotate(0f, 0f, 1f, turn);
            if (pop != 1f) gi.transform.scale(pop, pop, pop);
        }
        g.modelBatch.render(gateInsts, g.env);
        int ghostStep = Math.round(race.lapTime(g.stepCount * RelicRiderGame.STEP) / RelicRiderGame.STEP);
        if (race.timing && race.ghostPose(ghostStep, ghostPos, ghostRot)) {
            ghost.transform.set(ghostPos, ghostRot);
            g.modelBatch.render(ghost, g.env);
        }
    }

    /** The endless run's gates: the one just flown by, the next (green) and those made ahead; a slot's ring follows its gate. */
    void drawEndless(float delta) {
        Endless endless = g.endless;
        boolean paused = g.paused();
        endlessDrawn.clear();
        for (int i = Math.max(0, endless.next - 1); i < endless.made; i++) {
            int k = i % Endless.SLOTS;
            Color c = i == endless.next ? GATE_NEXT : i < endless.next ? GATE_DONE : GATE_AHEAD;
            ModelInstance gi = gateInsts.get(k);
            Material gm = gi.materials.get(0);
            ((ColorAttribute) gm.get(ColorAttribute.Diffuse)).color.set(c);
            if (!paused) gateAge[k] += delta;
            float flash = ringFlash(gateAge[k]), pop = ringPop(gateAge[k]);
            ((ColorAttribute) gm.get(ColorAttribute.Emissive)).color.set(c).mul(i == endless.next ? 0.55f : 0.2f)
                    .add(GATE_NEXT.r * flash, GATE_NEXT.g * flash, GATE_NEXT.b * flash, 0f);
            billboard(gi, endless.slots.get(k).centre);
            float turn = ringTurn();
            if (turn != 0f) gi.transform.rotate(0f, 0f, 1f, turn);
            if (pop != 1f) gi.transform.scale(pop, pop, pop);
            endlessDrawn.add(gi);
        }
        g.modelBatch.render(endlessDrawn, g.env);
    }

    /** A soft green halo on the next gate, pulsing (between billboards.begin and end). */
    void glows(Billboards billboards) {
        float a = 0.12f + 0.05f * MathUtils.sin(g.viewTime * 5f), size = g.tunables.raceGateRadius * 2.8f;
        if (g.endless != null) billboards.glow(g.endless.gate(g.endless.next).centre, size, GATE_NEXT.r, GATE_NEXT.g, GATE_NEXT.b, a);
        if (g.race != null) billboards.glow(g.track.gates.get(g.race.next).centre, size, GATE_NEXT.r, GATE_NEXT.g, GATE_NEXT.b, a);
    }

    /** A green dot on the next gate, pinned to the screen edge when it is off screen or behind. */
    void drawGateMarker() {
        Overlay o = g.overlay;
        o.shapes.setProjectionMatrix(o.screen());
        o.shapes.begin(ShapeRenderer.ShapeType.Filled);
        o.marker((g.race != null ? g.track.gates.get(g.race.next) : g.endless.gate(g.endless.next)).centre, GATE_NEXT, 8f, 12f);
        o.shapes.end();
    }

    /**
     * Turn a ring (mesh facing +Z) parallel to the screen. Facing the camera's position instead
     * left rings near the edge of the wide view stretched into ellipses; parallel to the image
     * plane, a circle always projects as a circle.
     */
    void billboard(ModelInstance inst, Vector3 centre) {
        bz.set(g.chase.cam.direction).scl(-1f);
        bx.set(g.chase.cam.up).crs(bz).nor();
        by.set(bz).crs(bx);
        Basis.set(inst.transform, bx, by, bz, centre);
    }

    @Override public void dispose() {
        for (Model m : models) m.dispose();
    }
}
