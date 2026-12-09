package relicrider;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.g3d.loader.G3dModelLoader;
import com.badlogic.gdx.graphics.g3d.model.data.ModelData;
import com.badlogic.gdx.graphics.g3d.model.data.ModelMesh;
import com.badlogic.gdx.graphics.g3d.model.data.ModelMeshPart;
import com.badlogic.gdx.graphics.g3d.model.data.ModelNode;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.ObjectMap;
import com.badlogic.gdx.utils.ShortArray;
import com.badlogic.gdx.utils.UBJsonReader;

/**
 * A pillar kit: hand-made pieces from Blender (art/pillars, art-brief.md) and how the game stacks
 * them into a pillar's box. Pure data and maths (no GL): {@link KitScenery} uploads the result.
 *
 * <p>Pieces come in width classes R (the authored half width). A pillar takes the largest class
 * that fits inside its narrower half width, turns all its pieces by the same quarter turn (so its
 * weather corner faces one of four ways), and widens each piece to its box by zones rather than by
 * scaling: |x| < a stays (panels live there), a..b stretches, past b (the corner zone: chamfers,
 * piers) shifts out unchanged. So detail keeps its size in metres. Along the shaft, whole sections
 * of 6, 9 or 12 m are stacked and stretched by the same factor, at most 12%; feet, collars and caps
 * never stretch. Every vertex stays inside the box: the pieces are modelled inside their footprint
 * and the stack's heights add up to the box's height exactly.
 *
 * <p>Vertex out (STRIDE floats): position, normal (flat, recomputed per triangle after the move),
 * mask (band coordinate, metal, wear, stone pick) and kit (height above the box's base, metres to
 * the next collar above: the patina streaks down from it, and the box's height: moss stays on the
 * top from afar, not on ledges too thin to see).
 */
final class Kit {
    static final int IN = 10, STRIDE = 13;
    static final int LODS = 3;   // 0 and 1 from Blender; 2 is the chamfered box itself
    static final float STRETCH = 0.12f;
    static final float NONE_ABOVE = 1000f;

    static final class Piece {
        String id, slot;
        int v, lod, tris;
        float R, h, a, b;
        float[] verts;
        short[] index;
    }

    static final class Placement {
        Piece piece;
        float y, sy;
    }

    /** A pillar's stack: width class, quarter turn, stone pick, its pieces bottom to top (lod 0). */
    static final class Layout {
        float R;
        int quarter;
        float stone, chamfer;
        final Array<Placement> parts = new Array<>();
        final FloatArray collarBottoms = new FloatArray();
    }

    final String name;
    final Array<Piece> pieces = new Array<>();
    private final ObjectMap<String, Piece> byId = new ObjectMap<>();
    private final ObjectMap<String, Array<Piece>> bySlot = new ObjectMap<>();
    private final float[] classes;
    /** Shaft sections are 2, 3 or 4 of these metres (3 for the tall kinds, 1.5 for the squat ones). */
    final float unit;
    /** The far box's corner chamfer by width class (the kit's own chamfers, so the swap doesn't show). */
    private final ObjectMap<String, Float> far = new ObjectMap<>();

    /** How a kind stacks a kit (KitSet): which top piece, how it may turn, where collars go. */
    static final class Style {
        String cap = "cap";
        /** 4: any quarter turn; 2: 0 or a half turn (a feature on the +-x faces stays there); 1: none. */
        int turns = 4;
        float spacingMin = 24f, spacingMax = 40f;
        /** At most this many collars (-1: as many as the spacing gives); `middle`: exactly one, halfway. */
        int maxCollars = -1;
        boolean middle;

        Style cap(String c) { cap = c; return this; }
        Style turns(int t) { turns = t; return this; }
        Style spacing(float lo, float hi) { spacingMin = lo; spacingMax = hi; return this; }
        Style collars(int n) { maxCollars = n; return this; }
        Style middle() { middle = true; maxCollars = 1; return this; }
    }

    static final Style DEFAULT = new Style();

    Kit(String name, JsonValue meta, ModelData data) {
        this.name = name;
        ObjectMap<String, float[]> vertsByPart = new ObjectMap<>();
        ObjectMap<String, short[]> indexByPart = new ObjectMap<>();
        for (ModelMesh m : data.meshes)
            for (ModelMeshPart part : m.parts) {
                vertsByPart.put(part.id, m.vertices);
                indexByPart.put(part.id, part.indices);
            }
        ObjectMap<String, String> partOfNode = new ObjectMap<>();
        for (ModelNode n : data.nodes) partOfNode.put(n.id, n.parts[0].meshPartId);
        unit = meta.getFloat("unit", 3f);
        if (meta.has("far")) for (JsonValue j = meta.get("far").child; j != null; j = j.next) far.put(j.name, j.asFloat());
        FloatArray cls = new FloatArray();
        for (JsonValue j = meta.get("pieces").child; j != null; j = j.next) {
            Piece p = new Piece();
            p.id = j.getString("id");
            p.slot = j.getString("slot");
            p.R = j.getFloat("R");
            p.v = j.getInt("v");
            p.lod = j.getInt("lod");
            p.h = j.getFloat("h");
            p.a = j.getFloat("a");
            p.b = j.getFloat("b");
            p.tris = j.getInt("tris");
            String part = partOfNode.get(p.id);
            p.verts = vertsByPart.get(part);
            p.index = indexByPart.get(part);
            if (p.verts == null) throw new IllegalStateException(name + ": no mesh for " + p.id);
            pieces.add(p);
            byId.put(p.id, p);
            String key = key(p.slot, p.R, p.lod);
            if (!bySlot.containsKey(key)) bySlot.put(key, new Array<Piece>());
            bySlot.get(key).add(p);
            if (!cls.contains(p.R)) cls.add(p.R);
        }
        cls.sort();
        classes = cls.toArray();
        for (float R : classes) if (!far.containsKey(classKey(R))) far.put(classKey(R), 0.42f);
    }

    /** Loads models/<name>.json and .g3db (binary G3D written by art/common/g3d.py). */
    static Kit load(String name, FileHandle dir) {
        JsonValue meta = new JsonReader().parse(dir.child(name + ".json"));
        ModelData data = new G3dModelLoader(new UBJsonReader()).loadModelData(dir.child(name + ".g3db"));
        return new Kit(name, meta, data);
    }

    /** A class's name in the kit's JSON ("far" keys): 4, 2.5 (Python's %g). */
    static String classKey(float R) { return R == (int) R ? Integer.toString((int) R) : Float.toString(R); }

    private static String key(String slot, float R, int lod) { return slot + "/" + classKey(R) + "/" + lod; }

    Array<Piece> slot(String slot, float R, int lod) {
        Array<Piece> a = bySlot.get(key(slot, R, lod));
        if (a == null) throw new IllegalStateException(name + ": no " + slot + " pieces for class " + R);
        return a;
    }

    boolean has(String slot) {
        for (Piece p : pieces) if (p.slot.equals(slot)) return true;
        return false;
    }

    /** The same piece at another LOD (Blender names them ..._lod0, ..._lod1). */
    Piece atLod(Piece p, int lod) {
        return lod == p.lod ? p : byId.get(p.id.substring(0, p.id.length() - 1) + lod);
    }

    /** The largest width class whose pieces fit a box of these half widths (the smallest if none). */
    float classFor(float halfW, float halfD) {
        float m = Math.min(halfW, halfD);
        float best = classes[0];
        for (float R : classes) if (R <= m + 1e-3f) best = R;
        return best;
    }

    // ---- Layout -------------------------------------------------------------------------------

    /** A seed from where the pillar stands: the same world builds the same pillars, whatever else is cleared. */
    static long seedOf(SkyWorld.Pillar p) {
        long x = Math.round(p.base.x * 4f), y = Math.round(p.base.y * 4f), z = Math.round(p.base.z * 4f);
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        return h ^ (h >>> 29) ^ 0x5DEECE66DL;
    }

    /**
     * A pillar's stone, by its index in the world's pillars: which of the theme's four and how
     * light (0.84-1). The box pillars are tinted by the same rule (RelicRiderGame.tintScenery), so a
     * pillar keeps its colour when it becomes a kit.
     */
    static int stonePick(int i) { return (int) ((MathUtils.sin(i * 1.37f + 0.6f) * 0.5f + 0.5f) * 4 * 0.999f); }

    static float stoneShade(int i) { return 0.92f + 0.08f * MathUtils.sin(i * 2.39f); }

    /** Both in one vertex value for the shader's stone(): pick + (shade - 0.84) / 0.16, over 4. */
    static float stoneCode(int i) { return (stonePick(i) + (stoneShade(i) - 0.84f) / 0.16f * 0.999f) / 4f; }

    Layout layout(SkyWorld.Pillar p) { return layout(p, 0, DEFAULT); }

    /** Pillar p, the `index`-th of the world's pillars (its stone), stacked in `style`. */
    Layout layout(SkyWorld.Pillar p, int index, Style style) {
        final float UNIT = unit;
        RandomXS128 rng = new RandomXS128(seedOf(p));
        Layout L = new Layout();
        L.R = classFor(p.halfW, p.halfD);
        int q = rng.nextInt(4);
        L.quarter = style.turns == 4 ? q : style.turns == 2 ? (q & 1) * 2 : 0;
        L.stone = stoneCode(index);
        L.chamfer = far.get(classKey(L.R));
        Array<Piece> feet = slot("foot", L.R, 0), caps = slot(style.cap, L.R, 0);
        Array<Piece> collars = style.maxCollars == 0 ? null : slot("collar", L.R, 0);
        Piece foot = feet.get(rng.nextInt(feet.size)), cap = caps.get(rng.nextInt(caps.size));
        float H = p.height;
        float spacing = style.spacingMin + (style.spacingMax - style.spacingMin) * rng.nextFloat();
        int ncol = collars == null ? 0 : Math.max(0, Math.round((H - foot.h - cap.h) / spacing) - 1);
        if (style.maxCollars >= 0) ncol = Math.min(ncol, style.maxCollars);
        if (style.middle) ncol = 1;
        Piece[] col = new Piece[ncol];
        float colH = 0f;
        for (int i = 0; i < ncol; i++) { col[i] = collars.get(rng.nextInt(collars.size)); colH += col[i].h; }
        // Fewer collars if the shaft would get too short for one 6 m section between each.
        while (ncol > 0 && H - foot.h - cap.h - colH < 2 * UNIT * (ncol + 1) * (1f - STRETCH)) {
            ncol--;
            colH -= col[ncol].h;
        }
        float S = H - foot.h - cap.h - colH;
        int units = units(S, ncol, UNIT);
        float sigma = S / (units * UNIT);
        if (Math.abs(sigma - 1f) > STRETCH) {   // another foot and cap may fit the height better
            for (Piece f : feet) for (Piece c : caps) {
                float s2 = H - f.h - c.h - colH;
                int u2 = units(s2, ncol, UNIT);
                float g2 = s2 / (u2 * UNIT);
                if (s2 > 0 && Math.abs(g2 - 1f) < Math.abs(sigma - 1f)) { foot = f; cap = c; S = s2; units = u2; sigma = g2; }
            }
        }
        float y = 0f;
        y = place(L, foot, y, 1f);
        for (int seg = 0; seg <= ncol; seg++) {
            int u = units / (ncol + 1) + (seg < units % (ncol + 1) ? 1 : 0);
            while (u > 0) {
                int c = u <= 4 && u != 1 ? u : u == 5 ? 2 : 2 + rng.nextInt(3);   // 2, 3 or 4 units: 6, 9, 12 m
                if (u - c == 1) c = c == 4 ? 3 : c + 1;                         // never leave a single unit
                Array<Piece> shafts = shaftsOf(L.R, c * UNIT);
                float r = rng.nextFloat();
                int v = r < 0.5f ? 0 : r < 0.8f ? 1 : 2;
                Piece s = shafts.get(Math.min(v, shafts.size - 1));
                y = place(L, s, y, sigma);
                u -= c;
            }
            if (seg < ncol) {
                L.collarBottoms.add(y);
                y = place(L, col[seg], y, 1f);
            }
        }
        place(L, cap, y, 1f);
        // Absorb float drift so the capstone's top is the box's top exactly.
        Placement last = L.parts.peek();
        last.y = H - last.piece.h;
        return L;
    }

    private static int units(float S, int ncol, float unit) { return Math.max(2 * (ncol + 1), Math.round(S / unit)); }

    private Array<Piece> shaftsOf(float R, float h) {
        Array<Piece> all = slot("shaft", R, 0), out = new Array<>();
        for (Piece p : all) if (Math.abs(p.h - h) < 0.01f) out.add(p);
        out.sort((a, b) -> a.v - b.v);
        return out;
    }

    private static float place(Layout L, Piece p, float y, float sy) {
        Placement pl = new Placement();
        pl.piece = p;
        pl.y = y;
        pl.sy = sy;
        L.parts.add(pl);
        return y + p.h * sy;
    }

    // ---- Vertices -----------------------------------------------------------------------------

    /** Widen one coordinate from a class-R piece to half width W by zones (see the class comment). */
    static float remap(float x, float R, float a, float b, float W) {
        float ax = Math.abs(x), s = x < 0 ? -1f : 1f;
        if (ax <= a) return x;
        if (ax <= b) return s * (a + (ax - a) * (W - R + b - a) / (b - a));
        return s * (ax + W - R);
    }

    /**
     * Append pillar p at `lod` (0, 1 or 2) to out/index: a vertex's number is its place in `out`
     * (out holds one mesh's vertices from 0). Returns the number of vertices written. LOD 1 merges
     * each run of shaft sections into one prism.
     */
    int emit(SkyWorld.Pillar p, Layout L, int lod, FloatArray out, ShortArray index) {
        int start = out.size / STRIDE;
        if (lod >= 2) {
            box(p, L, out, index);
            return out.size / STRIDE - start;
        }
        for (int i = 0; i < L.parts.size; ) i = emitPart(p, L, lod, i, out, index);
        return out.size / STRIDE - start;
    }

    /**
     * Append part i of pillar p at lod 0 or 1 (at lod 1, a run of shaft sections as one prism);
     * returns the next part's index (L.parts.size when the pillar is done). KitScenery builds the
     * full-detail pillars a few parts a frame with this.
     */
    int emitPart(SkyWorld.Pillar p, Layout L, int lod, int i, FloatArray out, ShortArray index) {
        Array<Placement> parts = L.parts;
        Placement pl = parts.get(i);
        Piece pc = atLod(pl.piece, lod);
        float y = pl.y, sy = pl.sy;
        if (lod == 1 && "shaft".equals(pc.slot)) {   // the run of shaft sections up to the next collar
            float top = pl.y + pl.piece.h * pl.sy;
            while (i + 1 < parts.size && "shaft".equals(parts.get(i + 1).piece.slot)) {
                i++;
                top = parts.get(i).y + parts.get(i).piece.h * parts.get(i).sy;
            }
            sy = (top - y) / pc.h;
        }
        piece(p, L, pc, y, sy, out, index);
        return i + 1;
    }

    /** Vertices a pillar adds at a LOD (to keep a mesh under 65,536). */
    int count(Layout L, int lod) {
        if (lod >= 2) return BOX_VERTS;
        int n = 0;
        Array<Placement> parts = L.parts;
        for (int i = 0; i < parts.size; i++) {
            Piece pc = atLod(parts.get(i).piece, lod);
            if (lod == 1 && "shaft".equals(pc.slot))
                while (i + 1 < parts.size && "shaft".equals(parts.get(i + 1).piece.slot)) i++;
            n += pc.verts.length / IN;
        }
        return n;
    }

    private void piece(SkyWorld.Pillar p, Layout L, Piece pc, float y0, float sy, FloatArray out, ShortArray index) {
        int first = out.size / STRIDE, from = index.size;
        float[] v = pc.verts;
        int n = v.length / IN;
        for (int i = 0; i < n; i++) {
            int o = i * IN;
            float x = v[o], y = v[o + 1], z = v[o + 2];
            // The pillar's quarter turn about up (all its pieces alike), then widen to the box.
            for (int q = 0; q < L.quarter; q++) { float t = x; x = -z; z = t; }
            vertex(p, L, remap(x, pc.R, pc.a, pc.b, p.halfW), y0 + y * sy, remap(z, pc.R, pc.a, pc.b, p.halfD),
                    v[o + 6], v[o + 7], v[o + 8], out);
        }
        for (short s : pc.index) index.add(first + (s & 0xFFFF));
        normals(out.items, index, from, index.size);
    }

    private static void vertex(SkyWorld.Pillar p, Layout L, float lx, float ly, float lz, float band, float metal, float wear, FloatArray out) {
        out.add(p.base.x + p.ax.x * lx + p.up.x * ly + p.az.x * lz);
        out.add(p.base.y + p.ax.y * lx + p.up.y * ly + p.az.y * lz);
        out.add(p.base.z + p.ax.z * lx + p.up.z * ly + p.az.z * lz);
        out.add(0f, 0f, 0f);
        out.add(band, metal, wear, L.stone);
        float under = NONE_ABOVE;
        for (int k = 0; k < L.collarBottoms.size; k++) {
            float c = L.collarBottoms.get(k);
            if (c >= ly - 1e-3f) { under = c - ly; break; }
        }
        out.add(ly, under, p.height);
    }

    /** Flat normals: each triangle's own, written to its three vertices (shared only within one flat face). */
    private static void normals(float[] o, ShortArray index, int from, int to) {
        for (int t = from; t < to; t += 3) {
            int ia = (index.get(t) & 0xFFFF) * STRIDE, ib = (index.get(t + 1) & 0xFFFF) * STRIDE, ic = (index.get(t + 2) & 0xFFFF) * STRIDE;
            float ux = o[ib] - o[ia], uy = o[ib + 1] - o[ia + 1], uz = o[ib + 2] - o[ia + 2];
            float vx = o[ic] - o[ia], vy = o[ic + 1] - o[ia + 1], vz = o[ic + 2] - o[ia + 2];
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l < 1e-12f) continue;
            nx /= l;
            ny /= l;
            nz /= l;
            o[ia + 3] = nx; o[ia + 4] = ny; o[ia + 5] = nz;
            o[ib + 3] = nx; o[ib + 4] = ny; o[ib + 5] = nz;
            o[ic + 3] = nx; o[ic + 4] = ny; o[ic + 5] = nz;
        }
    }

    private static void tri(ShortArray index, int a, int b, int c) {
        index.add(a);
        index.add(b);
        index.add(c);
    }

    static final float FAR_BOX = 0.1f;
    static final int BOX_VERTS = 8 * 4 + 8;

    /** LOD 2: the box with chamfered corners, its eight sides and top (the foot is under ground). */
    private static void box(SkyWorld.Pillar p, Layout L, FloatArray out, ShortArray index) {
        float c = L.chamfer, W = p.halfW, D = p.halfD, H = p.height;
        // The octagon, clockwise seen from above (+x toward +z); the triangles below are wound to face out.
        float[] ox = {W, W - c, -(W - c), -W, -W, -(W - c), W - c, W};
        float[] oz = {D - c, D, D, D - c, -(D - c), -D, -D, -(D - c)};
        for (int k = 0; k < 8; k++) {
            int k1 = (k + 1) % 8, first = out.size / STRIDE, from = index.size;
            float wear = k % 2 == 1 ? 0.55f : 0f;   // the odd sides are the chamfers
            // Band mask 0.1: no band faces here, the shader lights the sides with the collars' average.
            vertex(p, L, ox[k], 0f, oz[k], FAR_BOX, 0f, wear, out);
            vertex(p, L, ox[k1], 0f, oz[k1], FAR_BOX, 0f, wear, out);
            vertex(p, L, ox[k1], H, oz[k1], FAR_BOX, 0f, wear, out);
            vertex(p, L, ox[k], H, oz[k], FAR_BOX, 0f, wear, out);
            tri(index, first + 2, first + 1, first);
            tri(index, first, first + 3, first + 2);
            normals(out.items, index, from, index.size);
        }
        int top = out.size / STRIDE, from = index.size;
        for (int k = 0; k < 8; k++) vertex(p, L, ox[k], H, oz[k], 0f, 0f, 0f, out);
        for (int k = 1; k < 7; k++) tri(index, top + k + 1, top + k, top);
        normals(out.items, index, from, index.size);
    }
}
