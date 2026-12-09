package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ObjectIntMap;
import com.badlogic.gdx.utils.ShortArray;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * The pillar kits (art-brief.md) against the rules a crash has to be fair by: every scenery box
 * the game builds (seed 7, r 5000, relief 380) that a kit draws, stacked as the game stacks it
 * (KitSet: its kit, style and frame), at every LOD.
 */
public class KitTest {
    static KitSet kits;
    static Kit spire;
    static SkyWorld world;
    /** Every box a kit draws: the box, the frame it is stacked in, its kit, its stack. */
    static final Array<Stack> stacks = new Array<>();

    static final class Stack {
        SkyWorld.Pillar p, f;
        Kit kit;
        Kit.Style style;
        Kit.Layout L;
        int index;

        String name() { return kit.name + " #" + index + " (" + p.halfW + " x " + p.halfD + " x " + p.height + ")"; }
    }

    @BeforeClass public static void load() {
        if (world != null) return;
        kits = KitSet.load(new FileHandle(KitLoadTest.asset("models")));
        spire = kits.kit("spire");
        world = new SkyWorld(7L, new Planet().set(5000f, 380f));
        for (int i = 0; i < world.pillars.size; i++) {
            SkyWorld.Pillar p = world.pillars.get(i);
            Kit kit = kits.kitFor(p);
            if (kit == null) continue;
            Stack st = new Stack();
            st.p = p;
            st.f = KitSet.frame(p, world.pillars);
            st.kit = kit;
            st.style = kits.styleFor(p, kit);
            st.L = kit.layout(st.f, KitSet.stoneIndex(world.pillars, i), st.style);
            st.index = i;
            stacks.add(st);
        }
    }

    static FloatArray emit(Stack st, int lod, ShortArray index) {
        FloatArray out = new FloatArray();
        st.kit.emit(st.f, st.L, lod, out, index);
        return out;
    }

    /** The silhouette may stand in from a face by at most this much (art-brief.md): 1.5 m, or 8% of the half width. */
    static float limit(float half) { return Math.min(1.5f, 0.08f * half); }

    /** A pillar's vertices in its own frame: x along ax, y up from the base, z along az. */
    static float[] local(SkyWorld.Pillar p, FloatArray out) {
        float[] l = new float[out.size / Kit.STRIDE * 3];
        for (int i = 0, o = 0; o < out.size; i++, o += Kit.STRIDE) {
            float dx = out.get(o) - p.base.x, dy = out.get(o + 1) - p.base.y, dz = out.get(o + 2) - p.base.z;
            l[i * 3] = dx * p.ax.x + dy * p.ax.y + dz * p.ax.z;
            l[i * 3 + 1] = dx * p.up.x + dy * p.up.y + dz * p.up.z;
            l[i * 3 + 2] = dx * p.az.x + dy * p.az.y + dz * p.az.z;
        }
        return l;
    }

    @Test public void everyVertexStaysInsideItsHitbox() {
        ObjectIntMap<String> n = new ObjectIntMap<>();
        for (Stack st : stacks) {
            SkyWorld.Pillar p = st.p;
            for (int lod = 0; lod < Kit.LODS; lod++) {
                float[] l = local(p, emit(st, lod, new ShortArray()));
                // Positions are ~5 km from the origin in floats: allow their rounding (~1 mm).
                float eps = 0.01f;
                for (int i = 0; i < l.length; i += 3) {
                    String at = st.name() + " lod " + lod;
                    assertTrue(at + " x " + l[i], Math.abs(l[i]) <= p.halfW + eps);
                    assertTrue(at + " y " + l[i + 1], l[i + 1] >= -eps && l[i + 1] <= p.height + eps);
                    assertTrue(at + " z " + l[i + 2], Math.abs(l[i + 2]) <= p.halfD + eps);
                }
            }
            n.getAndIncrement(st.kit.name, 0, 1);
        }
        System.out.println("kit pillars tested: " + n);
        assertTrue("spires tested: " + n.get("spire", 0), n.get("spire", 0) > 1000);
    }

    @Test public void theOutlineFillsTheBoxOverAtLeast85PercentOfItsHeight() {
        for (Stack st : stacks) {
            SkyWorld.Pillar f = st.f;
            ShortArray index = new ShortArray();
            float[] l = local(f, emit(st, 0, index));
            // The widest the geometry reaches at each 0.1 m of height, along each axis: every
            // triangle edge sliced at each level it crosses (the outline there is on such an edge).
            int bins = (int) Math.ceil(f.height / 0.1f) + 1;
            float[] mx = new float[bins], mz = new float[bins];
            for (int t = 0; t < index.size; t += 3)
                for (int e = 0; e < 3; e++) {
                    int i = (index.get(t + e) & 0xFFFF) * 3, j = (index.get(t + (e + 1) % 3) & 0xFFFF) * 3;
                    float y0 = Math.min(l[i + 1], l[j + 1]), y1 = Math.max(l[i + 1], l[j + 1]);
                    for (int bn = Math.max(0, (int) Math.ceil(y0 / 0.1f - 1e-3f)); bn < bins && bn * 0.1f <= y1 + 1e-4f; bn++) {
                        float g = y1 - y0 < 1e-6f ? 0f : (bn * 0.1f - l[i + 1]) / (l[j + 1] - l[i + 1]);
                        g = Math.max(0f, Math.min(1f, g));
                        mx[bn] = Math.max(mx[bn], Math.abs(l[i] + (l[j] - l[i]) * g));
                        mz[bn] = Math.max(mz[bn], Math.abs(l[i + 2] + (l[j + 2] - l[i + 2]) * g));
                    }
                }
            int short_ = 0;
            for (int b = 0; b < bins; b++)
                if (mx[b] < f.halfW - limit(f.halfW) - 0.01f || mz[b] < f.halfD - limit(f.halfD) - 0.01f) short_++;
            assertTrue(st.name() + ": " + short_ + " of " + bins + " levels stand in too far", short_ <= 0.15f * bins);
        }
    }

    @Test public void perchTopsAreFlatUnderATurret() {
        int n = 0;
        for (Stack st : stacks) {
            SkyWorld.Pillar p = st.p;
            if (!p.perch) continue;
            assertSame("a perch is stacked in its own box", p, st.f);
            for (int lod = 0; lod < Kit.LODS; lod++) {
                ShortArray index = new ShortArray();
                float[] l = local(p, emit(st, lod, index));
                // A turret's base is 7 x 7 m (3.5 m each way, less on the narrowest tops' chamfers).
                float r = Math.min(3.5f, Math.min(p.halfW, p.halfD) - 0.8f);
                for (float sx = -r; sx <= r + 1e-3f; sx += r / 3f)
                    for (float sz = -r; sz <= r + 1e-3f; sz += r / 3f) {
                        float top = highest(l, index, sx, sz);
                        assertEquals(st.name() + " perch top at (" + sx + ", " + sz + ") lod " + lod, p.height, top, 0.05f);
                    }
            }
            n++;
        }
        assertTrue(n > 1000);
    }

    /** The highest point of the mesh straight above (x, z), or -inf. */
    static float highest(float[] l, ShortArray index, float x, float z) {
        float best = Float.NEGATIVE_INFINITY;
        for (int t = 0; t < index.size; t += 3) {
            int a = (index.get(t) & 0xFFFF) * 3, b = (index.get(t + 1) & 0xFFFF) * 3, c = (index.get(t + 2) & 0xFFFF) * 3;
            float d = (l[b + 2] - l[c + 2]) * (l[a] - l[c]) + (l[c] - l[b]) * (l[a + 2] - l[c + 2]);
            if (Math.abs(d) < 1e-9f) continue;   // vertical face
            float w1 = ((l[b + 2] - l[c + 2]) * (x - l[c]) + (l[c] - l[b]) * (z - l[c + 2])) / d;
            float w2 = ((l[c + 2] - l[a + 2]) * (x - l[c]) + (l[a] - l[c]) * (z - l[c + 2])) / d;
            float w3 = 1f - w1 - w2;
            if (w1 < -1e-4f || w2 < -1e-4f || w3 < -1e-4f) continue;
            best = Math.max(best, w1 * l[a + 1] + w2 * l[b + 1] + w3 * l[c + 1]);
        }
        return best;
    }

    /**
     * libGDX's BaseShader binds attribute locations by key (usage and unit): two attributes with
     * one key bind to one location, and the other reads garbage (2026-12-08: speckled grey stone).
     */
    @Test public void kitVertexAttributesHaveDistinctKeys() {
        com.badlogic.gdx.utils.IntArray keys = new com.badlogic.gdx.utils.IntArray();
        int floats = 0;
        for (com.badlogic.gdx.graphics.VertexAttribute a : KitScenery.ATTRS) {
            assertFalse(a.alias + " shares a key", keys.contains(a.getKey()));
            keys.add(a.getKey());
            floats += a.numComponents;
        }
        assertEquals(Kit.STRIDE, floats);
    }

    @Test public void theSameSeedBuildsTheSamePillar() {
        SkyWorld again = new SkyWorld(7L, new Planet().set(5000f, 380f));
        for (int k = 0; k < stacks.size; k += 23) {
            Stack st = stacks.get(k);
            SkyWorld.Pillar q = again.pillars.get(st.index);
            SkyWorld.Pillar qf = KitSet.frame(q, again.pillars);
            FloatArray b = new FloatArray();
            st.kit.emit(qf, st.kit.layout(qf, KitSet.stoneIndex(again.pillars, st.index), kits.styleFor(q, st.kit)), 0, b, new ShortArray());
            assertArrayEquals(st.name(), emit(st, 0, new ShortArray()).toArray(), b.toArray(), 0f);
        }
    }

    @Test public void shaftsStretchAtMost12PercentAndTheStackFillsTheBox() {
        for (Stack st : stacks) {
            for (Kit.Placement pl : st.L.parts) {
                if ("shaft".equals(pl.piece.slot))
                    assertEquals("shaft stretch in " + st.name(), 1f, pl.sy, Kit.STRETCH + 1e-4f);
                else assertEquals(1f, pl.sy, 0f);
            }
            Kit.Placement top = st.L.parts.peek();
            assertEquals(st.name(), st.f.height, top.y + top.piece.h, 1e-3f);
            assertEquals(st.style.cap, top.piece.slot);
            assertEquals("foot", st.L.parts.first().piece.slot);
        }
    }

    /** Triangle budgets (art-brief.md): per piece, and per pillar at each LOD. */
    @Test public void triangleBudgets() {
        for (Kit kit : kits.all())
            for (Kit.Piece pc : kit.pieces) {
                int budget = pc.lod == 0 ? 900 : 400;
                assertTrue(pc.id + ": " + pc.tris + " triangles, budget " + budget, pc.tris <= budget);
            }
        ObjectIntMap<String> worst0 = new ObjectIntMap<>(), worst1 = new ObjectIntMap<>(), count = new ObjectIntMap<>();
        ObjectIntMap<String> sum0 = new ObjectIntMap<>(), sum1 = new ObjectIntMap<>();
        for (Stack st : stacks) {
            int[] t = new int[Kit.LODS];
            for (int lod = 0; lod < Kit.LODS; lod++) {
                ShortArray index = new ShortArray();
                emit(st, lod, index);
                t[lod] = index.size / 3;
            }
            String k = st.kit.name;
            worst0.put(k, Math.max(worst0.get(k, 0), t[0]));
            worst1.put(k, Math.max(worst1.get(k, 0), t[1]));
            sum0.getAndIncrement(k, 0, t[0]);
            sum1.getAndIncrement(k, 0, t[1]);
            count.getAndIncrement(k, 0, 1);
            assertEquals(22, t[2]);
            // Full detail is drawn within 150 m only, a handful of pillars; the tallest cost most
            // (the 400-500 m monoliths).
            assertTrue(st.name() + " lod0 " + t[0], t[0] <= 16000);
            assertTrue(st.name() + " lod1 " + t[1], t[1] <= 3000);
        }
        for (ObjectIntMap.Entry<String> e : count)
            System.out.println(e.key + " x" + e.value + " triangles per pillar: lod0 mean " + sum0.get(e.key, 0) / e.value
                    + " worst " + worst0.get(e.key, 0) + ", lod1 mean " + sum1.get(e.key, 0) / e.value + " worst " + worst1.get(e.key, 0));
    }
}
