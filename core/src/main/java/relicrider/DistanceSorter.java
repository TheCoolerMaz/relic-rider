package relicrider;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.utils.RenderableSorter;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import java.util.Comparator;

/**
 * libGDX's DefaultRenderableSorter order (opaque first, front to back; blended last, back to
 * front) compared on float distances. The default casts squared distance x 1000 to int, which
 * overflows beyond ~1.5 km: Java clamps it, but compiled to JavaScript it wraps, the order
 * contradicts itself and the sort throws "Comparison method violates its general contract".
 */
public final class DistanceSorter implements RenderableSorter, Comparator<Renderable> {
    private Camera camera;
    private final Vector3 a = new Vector3(), b = new Vector3();

    @Override public void sort(Camera camera, Array<Renderable> renderables) {
        this.camera = camera;
        renderables.sort(this);
    }

    private static boolean blended(Renderable r) {
        BlendingAttribute ba = (BlendingAttribute) r.material.get(BlendingAttribute.Type);
        return ba != null && ba.blended;
    }

    private static Vector3 centre(Renderable r, Vector3 out) {
        return out.set(r.meshPart.center).mul(r.worldTransform);
    }

    @Override public int compare(Renderable o1, Renderable o2) {
        boolean b1 = blended(o1), b2 = blended(o2);
        if (b1 != b2) return b1 ? 1 : -1;
        int r = Float.compare(camera.position.dst2(centre(o1, a)), camera.position.dst2(centre(o2, b)));
        return b1 ? -r : r;
    }
}
