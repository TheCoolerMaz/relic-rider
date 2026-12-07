package skysurf;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import com.badlogic.gdx.utils.Array;

/** Greybox scenery: pillars to dodge and rings for depth and speed reference (no scoring). */
public final class SkyWorld {
    public static final float HALF_SIZE = 3000f;
    public static final float RING_OUTER = 12f, RING_INNER = 9f;

    public final Array<BoundingBox> pillars = new Array<>();
    public final Array<Matrix4> rings = new Array<>();

    public SkyWorld(long seed) {
        RandomXS128 rng = new RandomXS128(seed);
        while (pillars.size < 220) {
            float x = (rng.nextFloat() * 2 - 1) * 1800, z = (rng.nextFloat() * 2 - 1) * 1800;
            if (Math.abs(x) < 60 && z > -500 && z < 60) continue;   // keep the spawn run clear
            float w = 8 + rng.nextFloat() * 25, d = 8 + rng.nextFloat() * 25;
            float h = 30 + rng.nextFloat() * rng.nextFloat() * 260;
            pillars.add(new BoundingBox(new Vector3(x - w / 2, 0, z - d / 2), new Vector3(x + w / 2, h, z + d / 2)));
        }
        // A loose line of rings down the spawn run, then scattered ones.
        for (int i = 0; i < 6; i++)
            rings.add(new Matrix4().setToTranslation((rng.nextFloat() - 0.5f) * 30, 45 + rng.nextFloat() * 20, -120 - i * 110));
        while (rings.size < 50) {
            float x = (rng.nextFloat() * 2 - 1) * 1500, z = (rng.nextFloat() * 2 - 1) * 1500;
            float y = 20 + rng.nextFloat() * 120;
            rings.add(new Matrix4().setToTranslation(x, y, z).rotate(Vector3.Y, rng.nextFloat() * 360));
        }
    }

    /** True if a point (the board's centre, padded by margin) is inside a pillar. */
    public boolean hitsPillar(Vector3 p, float margin) {
        for (BoundingBox b : pillars) {
            if (p.x > b.min.x - margin && p.x < b.max.x + margin
                    && p.y < b.max.y + margin
                    && p.z > b.min.z - margin && p.z < b.max.z + margin) return true;
        }
        return false;
    }
}
