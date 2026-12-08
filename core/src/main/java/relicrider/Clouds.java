package relicrider;

import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * Fair-weather cumulus: clusters of soft puffs between {@link #MIN_ALT} and {@link #MAX_ALT}, above
 * every race gate and the pursuers' cruise, spread over the globe or the flat world. Scenery only:
 * nothing collides with them. Plain maths, no Gdx.* calls; drawn as billboards by the game.
 */
public final class Clouds {
    public static final float MIN_ALT = 190f, MAX_ALT = 460f;

    public static final class Puff {
        public final Vector3 pos = new Vector3();
        public float radius, shade;
    }

    public static final class Cluster {
        public final Vector3 centre = new Vector3();
        public float reach;   // centre to the far edge of its furthest puff
        public final Array<Puff> puffs = new Array<>();
    }

    public final Array<Cluster> clusters = new Array<>();

    /** Clusters as a multiple of the base count (a theme's cloudDensity). */
    public final float density;

    public Clouds(long seed, Planet planet) { this(seed, planet, 1f); }

    public Clouds(long seed, Planet planet, float density) {
        this.density = density;
        RandomXS128 rng = new RandomXS128(seed);
        Vector3 dir = new Vector3(), up = new Vector3(), ax = new Vector3(), az = new Vector3(), p = new Vector3();
        int count;
        if (planet.isGlobe()) {
            float area = 4f * (float) Math.PI * planet.radius * planet.radius;
            count = Math.min(1200, Math.round(area / 1e6f * 2.2f));
        } else count = 110;
        count = Math.round(count * density);
        for (int c = 0; c < count; c++) {
            float alt = MIN_ALT + 40f + rng.nextFloat() * (MAX_ALT - MIN_ALT - 80f);
            if (planet.isGlobe()) {
                float z = rng.nextFloat() * 2 - 1, a = rng.nextFloat() * 6.2831855f, s = (float) Math.sqrt(1 - z * z);
                dir.set(s * (float) Math.cos(a), z, s * (float) Math.sin(a));
                planet.pointAbove(dir, alt, p);
            } else p.set((rng.nextFloat() * 2 - 1) * 3200f, alt, (rng.nextFloat() * 2 - 1) * 3200f);
            planet.upAt(p, up);
            // Two horizontal axes: the cluster is stretched along ax.
            az.set(Math.abs(up.x) < 0.9f ? 1 : 0, Math.abs(up.x) < 0.9f ? 0 : 1, 0).crs(up).nor();
            az.rotate(up, rng.nextFloat() * 360f);
            ax.set(up).crs(az).nor();
            Cluster cl = new Cluster();
            cl.centre.set(p);
            int n = 5 + rng.nextInt(8);
            float length = 50f + rng.nextFloat() * 110f, width = 25f + rng.nextFloat() * 35f;
            for (int i = 0; i < n; i++) {
                float u = (rng.nextFloat() * 2 - 1), v = (rng.nextFloat() * 2 - 1);
                Puff pf = new Puff();
                float centreness = 1f - Math.abs(u);
                pf.radius = 22f + 30f * centreness + rng.nextFloat() * 14f;
                float h = (rng.nextFloat() * 2 - 1) * 10f + centreness * 18f;   // heaped up in the middle
                pf.pos.set(p).mulAdd(ax, u * length).mulAdd(az, v * width).mulAdd(up, h);
                pf.shade = 0.8f + 0.2f * Math.min(1f, (h + 10f) / 30f);       // flat grey bases, bright tops
                cl.puffs.add(pf);
                cl.reach = Math.max(cl.reach, pf.pos.dst(p) + pf.radius);
            }
            clusters.add(cl);
        }
    }
}
