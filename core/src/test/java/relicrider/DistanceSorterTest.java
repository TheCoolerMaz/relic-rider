package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.utils.Array;
import org.junit.Test;

public class DistanceSorterTest {
    Renderable at(float z, boolean blended) {
        Renderable r = new Renderable();
        r.material = blended ? new Material(new BlendingAttribute(0.5f)) : new Material();
        r.worldTransform.setToTranslation(0, 0, z);
        return r;
    }

    @Test public void ordersFarAwayRenderablesConsistently() {
        PerspectiveCamera cam = new PerspectiveCamera();
        cam.position.set(0, 0, 0);
        DistanceSorter s = new DistanceSorter();
        // Beyond ~1.5 km, 1000 x distance^2 no longer fits in an int (the default sorter's bug).
        Array<Renderable> list = new Array<>();
        float[] zs = {4000, 10, 2500, 30000, 1600, 200, 5000};
        for (float z : zs) list.add(at(z, false));
        list.add(at(3000, true));
        list.add(at(100, true));
        s.sort(cam, list);
        float[] expect = {10, 200, 1600, 2500, 4000, 5000, 30000, 3000, 100};   // opaque near-to-far, then blended far-to-near
        for (int i = 0; i < expect.length; i++) assertEquals(expect[i], list.get(i).worldTransform.getTranslation(new com.badlogic.gdx.math.Vector3()).z, 1e-3f);
        for (int i = 0; i < list.size; i++) for (int j = 0; j < list.size; j++)
            assertEquals(Integer.signum(s.compare(list.get(i), list.get(j))), -Integer.signum(s.compare(list.get(j), list.get(i))));
    }
}
