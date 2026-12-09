package relicrider;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.RenderableProvider;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.LongMap;
import com.badlogic.gdx.utils.Pool;
import com.badlogic.gdx.utils.ShortArray;

/**
 * The kit pillars on screen (art-brief.md): every pillar of the kit's kinds is merged into static
 * meshes, one per ~800 m cell and LOD, so the GPU sees a few dozen draw calls where it saw one per
 * pillar. Each frame a cell draws at LOD 1 (Blender pieces, shafts merged) within LOD1 m of the
 * camera, else LOD 2 (the chamfered box); a pillar within LOD0 m draws on its own at full detail,
 * and its cell's mesh skips its index range. LOD 2 meshes are built at load; LOD 1 cells and LOD 0
 * pillars are built as they come near (within a 3 ms budget a frame) and dropped when far behind. Cells outside
 * the view frustum or beyond the pillars' reach (4 km + 4 x height, as the box pillars) are culled.
 */
final class KitScenery implements RenderableProvider, Disposable {
    static final float LOD0 = 150f, LOD1 = 700f, CELL = 800f;
    /** Building stops for the frame once this much time went on it (one build always runs: a tall spire at full detail is ~5 ms in the browser). */
    static final long BUILD_BUDGET_NS = 3_000_000L;
    /**
     * Distinct units on the two Generic attributes: BaseShader maps locations by usage and unit,
     * so with both on unit 0 one is bound in the other's place (masks read as garbage, speckled stone).
     */
    static final VertexAttributes ATTRS = new VertexAttributes(VertexAttribute.Position(), VertexAttribute.Normal(),
            new VertexAttribute(Usage.Generic, 4, "a_mask", 0), new VertexAttribute(Usage.Generic, 3, "a_kit", 1));

    /** A run of pillars sharing one mesh, with each one's index range. */
    static final class Chunk {
        Mesh mesh;
        final IntArray members = new IntArray(), start = new IntArray(), count = new IntArray();
    }

    static final class Cell {
        final IntArray pillars = new IntArray();
        final Vector3 centre = new Vector3();
        float radius, reach;
        Array<Chunk> lod1, lod2;
        int lod;              // this frame: 1, 2, or -1 culled
    }

    /** Each member's kit, its frame (KitSet.frame: the box it is stacked in) and its stack. */
    private final Array<Kit> kits = new Array<>();
    private final Array<SkyWorld.Pillar> pillars = new Array<>();
    private final Array<Kit.Layout> layouts = new Array<>();
    private final Array<Cell> cells = new Array<>();
    private final Mesh[] near;
    private final boolean[] nearNow;
    private final float[] dist;
    private final int[] cellOf;
    private final Material material;
    private final Vector3 cam = new Vector3(), tmp = new Vector3();
    /** Draw calls and triangles submitted last frame (for the F3 HUD and the bench). */
    int drawCalls, triangles;

    /** Every pillar of `all` that the set has a kit for (the rest stay boxes: drawn(p) false). */
    KitScenery(KitSet set, Array<SkyWorld.Pillar> all, Material material) {
        this.material = material;
        for (int i = 0; i < all.size; i++) {
            SkyWorld.Pillar p = all.get(i);
            Kit kit = set.kitFor(p);
            if (kit == null) continue;
            SkyWorld.Pillar f = KitSet.frame(p, all);
            kits.add(kit);
            pillars.add(f);
            layouts.add(kit.layout(f, KitSet.stoneIndex(all, i), set.styleFor(p, kit)));
        }
        near = new Mesh[pillars.size];
        nearNow = new boolean[pillars.size];
        dist = new float[pillars.size];
        cellOf = new int[pillars.size];
        LongMap<Cell> byKey = new LongMap<>();
        for (int i = 0; i < pillars.size; i++) {
            SkyWorld.Pillar p = pillars.get(i);
            long key = key((int) Math.floor(p.base.x / CELL), (int) Math.floor(p.base.y / CELL), (int) Math.floor(p.base.z / CELL));
            Cell c = byKey.get(key);
            if (c == null) { c = new Cell(); byKey.put(key, c); cells.add(c); }
            cellOf[i] = cells.indexOf(c, true);
            c.pillars.add(i);
        }
        for (Cell c : cells) {
            for (int k = 0; k < c.pillars.size; k++) c.centre.add(mid(pillars.get(c.pillars.get(k)), tmp));
            c.centre.scl(1f / c.pillars.size);
            for (int k = 0; k < c.pillars.size; k++) {
                SkyWorld.Pillar p = pillars.get(c.pillars.get(k));
                float r = mid(p, tmp).dst(c.centre) + p.height / 2 + p.halfW + p.halfD;
                c.radius = Math.max(c.radius, r);
                c.reach = Math.max(c.reach, 4000f + 4f * p.height);
            }
            c.lod2 = build(c, 2);
        }
    }

    private static long key(int x, int y, int z) { return ((long) (x & 0xFFFFF) << 40) | ((long) (y & 0xFFFFF) << 20) | (z & 0xFFFFF); }

    private static Vector3 mid(SkyWorld.Pillar p, Vector3 out) { return out.set(p.base).mulAdd(p.up, p.height / 2); }

    /** A cell's pillars at a LOD, in as few meshes as fit 16-bit indices. */
    private Array<Chunk> build(Cell c, int lod) {
        Array<Chunk> out = new Array<>();
        FloatArray verts = new FloatArray();
        ShortArray index = new ShortArray();
        Chunk ch = new Chunk();
        for (int k = 0; k < c.pillars.size; k++) {
            int i = c.pillars.get(k);
            if (verts.size / Kit.STRIDE + kits.get(i).count(layouts.get(i), lod) > 65535) {
                out.add(finish(ch, verts, index));
                ch = new Chunk();
                verts.clear();
                index.clear();
            }
            ch.members.add(i);
            ch.start.add(index.size);
            kits.get(i).emit(pillars.get(i), layouts.get(i), lod, verts, index);
            ch.count.add(index.size - ch.start.peek());
        }
        if (ch.members.size > 0) out.add(finish(ch, verts, index));
        return out;
    }

    private static Chunk finish(Chunk ch, FloatArray verts, ShortArray index) {
        ch.mesh = new Mesh(true, verts.size / Kit.STRIDE, index.size, ATTRS);
        ch.mesh.setVertices(verts.items, 0, verts.size);
        ch.mesh.setIndices(index.items, 0, index.size);
        return ch;
    }

    /**
     * The full-detail pillar being built, a few parts a frame (a tall spire is ~20k triangles: in
     * one go that was a 10-20 ms frame in the browser). Its cell draws it at LOD 1 meanwhile.
     */
    private int pending = -1, pendingPart;
    private final FloatArray pendingVerts = new FloatArray();
    private final ShortArray pendingIndex = new ShortArray();

    /** Carry on with the pending pillar until the frame's budget is spent; true if anything was done. */
    private boolean continueNear(long start) {
        Kit.Layout L = layouts.get(pending);
        boolean did = false;
        while (pendingPart < L.parts.size && (!did || com.badlogic.gdx.utils.TimeUtils.nanoTime() - start < BUILD_BUDGET_NS)) {
            pendingPart = kits.get(pending).emitPart(pillars.get(pending), L, 0, pendingPart, pendingVerts, pendingIndex);
            did = true;
        }
        if (pendingPart >= L.parts.size) {
            Mesh m = new Mesh(true, pendingVerts.size / Kit.STRIDE, pendingIndex.size, ATTRS);
            m.setVertices(pendingVerts.items, 0, pendingVerts.size);
            m.setIndices(pendingIndex.items, 0, pendingIndex.size);
            near[pending] = m;
            pending = -1;
        }
        return did;
    }

    /** Distance from the camera to a pillar's box (its axis, less its half width). */
    private float distTo(SkyWorld.Pillar p) {
        tmp.set(cam).sub(p.base);
        float h = Math.max(0f, Math.min(p.height, tmp.dot(p.up)));
        tmp.mulAdd(p.up, -h);
        return Math.max(0f, tmp.len() - Math.max(p.halfW, p.halfD));
    }

    /** Pick each cell's LOD and build what has come near; call once a frame before rendering. */
    void update(Camera camera) {
        cam.set(camera.position);
        long start = com.badlogic.gdx.utils.TimeUtils.nanoTime();
        boolean built = false;
        if (pending >= 0 && distTo(pillars.get(pending)) > LOD0 * 1.6f) pending = -1;   // flew off: drop it
        for (int i = 0; i < pillars.size; i++) {
            float d = dist[i] = distTo(pillars.get(i));
            if (d < LOD0 && near[i] == null && pending < 0) {
                pending = i;
                pendingPart = 0;
                pendingVerts.clear();
                pendingIndex.clear();
            }
            else if (d > LOD0 * 1.6f && near[i] != null) { near[i].dispose(); near[i] = null; }
        }
        if (pending >= 0) built = continueNear(start);
        for (int i = 0; i < pillars.size; i++) nearNow[i] = near[i] != null && dist[i] < LOD0;
        for (Cell c : cells) {
            float d = cam.dst(c.centre) - c.radius;
            if (d > c.reach || !camera.frustum.sphereInFrustum(c.centre, c.radius)) c.lod = -1;
            else if (d < LOD1) {
                if (c.lod1 == null && mayBuild(built, start)) {
                    long t0 = com.badlogic.gdx.utils.TimeUtils.nanoTime();
                    c.lod1 = build(c, 1);
                    int tris = 0;
                    for (Chunk ch : c.lod1) tris += ch.mesh.getNumIndices() / 3;
                    slow("cell of " + c.pillars.size, tris, t0);
                    built = true;
                }
                c.lod = c.lod1 != null ? 1 : 2;
            } else c.lod = 2;
            if (c.lod1 != null && d > LOD1 * 1.5f) { dispose(c.lod1); c.lod1 = null; }
        }
    }

    @Override public void getRenderables(Array<Renderable> out, Pool<Renderable> pool) {
        drawCalls = 0;
        triangles = 0;
        for (Cell c : cells) {
            if (c.lod < 0) continue;
            for (Chunk ch : c.lod == 1 ? c.lod1 : c.lod2) {
                // Runs of members not drawn on their own at full detail.
                int runStart = -1, runEnd = -1;
                for (int k = 0; k < ch.members.size; k++) {
                    int i = ch.members.get(k);
                    if (nearNow[i]) {
                        if (runStart >= 0) add(out, pool, ch.mesh, runStart, runEnd - runStart, c);
                        runStart = -1;
                        add(out, pool, near[i], 0, near[i].getNumIndices(), c);
                        continue;
                    }
                    if (runStart < 0) runStart = ch.start.get(k);
                    runEnd = ch.start.get(k) + ch.count.get(k);
                }
                if (runStart >= 0) add(out, pool, ch.mesh, runStart, runEnd - runStart, c);
            }
        }
    }

    private void add(Array<Renderable> out, Pool<Renderable> pool, Mesh mesh, int offset, int size, Cell c) {
        if (size <= 0) return;
        Renderable r = pool.obtain();
        r.material = material;
        r.environment = null;
        r.worldTransform.idt();
        r.meshPart.set("kit", mesh, offset, size, GL20.GL_TRIANGLES);
        r.meshPart.center.set(c.centre);
        r.meshPart.halfExtents.set(c.radius, c.radius, c.radius);
        r.meshPart.radius = c.radius;
        r.bones = null;
        r.shader = null;
        r.userData = null;
        out.add(r);
        drawCalls++;
        triangles += size / 3;
    }

    private static boolean mayBuild(boolean built, long start) {
        return !built || com.badlogic.gdx.utils.TimeUtils.nanoTime() - start < BUILD_BUDGET_NS;
    }

    /** Builds slower than 4 ms are logged: they are what a frame can hitch on (the web build most). */
    private static void slow(String what, int tris, long t0) {
        long us = (com.badlogic.gdx.utils.TimeUtils.nanoTime() - t0) / 1000;
        if (us > 4000) com.badlogic.gdx.Gdx.app.log("RelicRider", "kit build " + what + ": " + tris + " triangles, " + us / 1000 + " ms");
    }

    private static void dispose(Array<Chunk> chunks) { for (Chunk ch : chunks) ch.mesh.dispose(); }

    @Override public void dispose() {
        for (Cell c : cells) {
            if (c.lod1 != null) dispose(c.lod1);
            dispose(c.lod2);
        }
        for (Mesh m : near) if (m != null) m.dispose();
    }
}
