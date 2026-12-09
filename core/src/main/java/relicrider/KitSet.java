package relicrider;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ObjectMap;

/**
 * Which kit draws which scenery box, stacked how and in what frame (art-brief.md). Pure: the
 * tests use it as the game does.
 *
 * <p>Most kinds stack their kit up the box. Two don't: an arch's lintel lies on its side, so it
 * is stacked along its length (end blocks, sections, the keystone halfway: {@link #frame} turns
 * the box so its length is "up"), and an arch leg stops just inside its lintel's underside (the
 * rest of the leg's box is inside the lintel's). A kind whose kit has not been exported stays a
 * plain box ({@link #kitFor} null).
 */
final class KitSet {
    static final String[] NAMES = {"spire", "needle", "stump", "grove", "leg", "lintel", "tier", "mesa", "monolith"};

    private final ObjectMap<String, Kit> kits = new ObjectMap<>();

    private static final Kit.Style SPIRE = new Kit.Style(), LEANING = new Kit.Style().cap("head"),
            NEEDLE = new Kit.Style().spacing(20f, 28f), NONE = new Kit.Style().collars(0),
            LEG = new Kit.Style().turns(2).spacing(25f, 40f), LINTEL = new Kit.Style().turns(1).middle(),
            MESA = new Kit.Style().spacing(40f, 60f), MONOLITH = new Kit.Style().spacing(110f, 170f).collars(3);

    /** Loads every kit of NAMES found in `dir` (models/<name>.json and .g3db). */
    static KitSet load(FileHandle dir) {
        KitSet s = new KitSet();
        for (String n : NAMES) if (dir.child(n + ".json").exists()) s.kits.put(n, Kit.load(n, dir));
        return s;
    }

    Kit kit(String name) { return kits.get(name); }

    Iterable<Kit> all() { return kits.values(); }

    /** A tower box this tall is its obelisk (tiers are 14-30.5 m); a mesa box this narrow is the spire on its top. */
    static boolean obelisk(SkyWorld.Pillar p) { return p.kind == SkyWorld.TIER && p.height > 35f; }

    static boolean crown(SkyWorld.Pillar p) { return p.kind == SkyWorld.MESA && Math.min(p.halfW, p.halfD) < 15f; }

    private static String nameFor(SkyWorld.Pillar p) {
        switch (p.kind) {
            case SkyWorld.SPIRE: case SkyWorld.LEANING: return "spire";
            case SkyWorld.NEEDLE: return "needle";
            case SkyWorld.STUMP: return "stump";
            case SkyWorld.GROVE: return "grove";
            case SkyWorld.ARCH: return "leg";
            case SkyWorld.LINTEL: return "lintel";
            case SkyWorld.TIER: return obelisk(p) ? "needle" : "tier";
            case SkyWorld.MESA: return crown(p) ? "spire" : "mesa";
            case SkyWorld.MONOLITH: return "monolith";
            default: return null;
        }
    }

    /** The kit that draws p, or null (it stays a box). */
    Kit kitFor(SkyWorld.Pillar p) {
        String n = nameFor(p);
        return n == null ? null : kits.get(n);
    }

    Kit.Style styleFor(SkyWorld.Pillar p, Kit kit) {
        switch (p.kind) {
            case SkyWorld.LEANING: return kit.has("head") ? LEANING : SPIRE;
            case SkyWorld.NEEDLE: return NEEDLE;
            case SkyWorld.STUMP: case SkyWorld.GROVE: return NONE;
            case SkyWorld.ARCH: return LEG;
            case SkyWorld.LINTEL: return LINTEL;
            case SkyWorld.TIER: return obelisk(p) ? NEEDLE : NONE;
            case SkyWorld.MESA: return crown(p) ? SPIRE : MESA;
            case SkyWorld.MONOLITH: return MONOLITH;
            default: return SPIRE;
        }
    }

    /**
     * Which pillar's stone pillar i takes (Kit.stonePick): the first of its group, so a structure
     * (an arch's legs and lintel, a tower's tiers, a mesa and its spire, a grove) is one stone.
     * Groups are numbered in placement order, so the first of a group is found walking back.
     */
    static int stoneIndex(Array<SkyWorld.Pillar> all, int i) {
        int g = all.get(i).group;
        while (i > 0 && all.get(i - 1).group == g) i--;
        return i;
    }

    /**
     * The box the kit is stacked in: p itself, the lintel turned so its length is up (handedness
     * kept: ax' = -up, up' = ax, az' = az, so faces still wind outward), or an arch leg cut off
     * 0.5 m inside its lintel's underside. Always inside p's box.
     */
    static SkyWorld.Pillar frame(SkyWorld.Pillar p, Array<SkyWorld.Pillar> all) {
        if (p.kind == SkyWorld.LINTEL) {
            SkyWorld.Pillar f = copy(p);
            f.ax.set(p.up).scl(-1f);
            f.up.set(p.ax);
            f.base.set(p.base).mulAdd(p.up, p.height / 2).mulAdd(p.ax, -p.halfW);
            f.halfW = p.height / 2;
            f.height = 2 * p.halfW;
            f.perch = false;
            return f;
        }
        if (p.kind == SkyWorld.ARCH) {
            for (SkyWorld.Pillar l : all)
                if (l.kind == SkyWorld.LINTEL && l.group == p.group) {
                    float under = new com.badlogic.gdx.math.Vector3(l.base).sub(p.base).dot(p.up);
                    SkyWorld.Pillar f = copy(p);
                    f.height = Math.max(6f, Math.min(p.height, under + 0.5f));
                    return f;
                }
        }
        return p;
    }

    private static SkyWorld.Pillar copy(SkyWorld.Pillar p) {
        SkyWorld.Pillar f = new SkyWorld.Pillar();
        f.base.set(p.base);
        f.up.set(p.up);
        f.ax.set(p.ax);
        f.az.set(p.az);
        f.halfW = p.halfW;
        f.halfD = p.halfD;
        f.height = p.height;
        f.kind = p.kind;
        f.group = p.group;
        f.perch = p.perch;
        return f;
    }
}
