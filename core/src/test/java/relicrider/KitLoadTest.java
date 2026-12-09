package relicrider;

import static org.junit.Assert.assertEquals;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.g3d.loader.G3dModelLoader;
import com.badlogic.gdx.graphics.g3d.model.data.ModelData;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.UBJsonReader;
import java.io.File;
import org.junit.Test;

/** The Blender exporter (art/common/g3d.py) writes G3D that libGDX's own loader reads, binary and JSON alike. */
public class KitLoadTest {
    static File asset(String path) {
        File f = new File("assets", path);
        return f.exists() ? f : new File("../assets", path);
    }

    @Test public void spikeLoadsFromBothFormats() {
        ModelData b = new G3dModelLoader(new UBJsonReader()).loadModelData(new FileHandle(asset("models/spike.g3db")));
        ModelData j = new G3dModelLoader(new JsonReader()).loadModelData(new FileHandle(asset("models/spike.g3dj")));
        assertEquals(1, b.meshes.size);
        assertEquals(j.meshes.get(0).vertices.length, b.meshes.get(0).vertices.length);
        for (int i = 0; i < j.meshes.get(0).vertices.length; i++)
            assertEquals(j.meshes.get(0).vertices[i], b.meshes.get(0).vertices[i], 1e-4f);
        assertEquals(j.meshes.get(0).parts[0].indices.length, b.meshes.get(0).parts[0].indices.length);
        assertEquals("spike", b.nodes.get(0).id);
        assertEquals("rock", b.materials.get(0).id);
        System.out.println("spike: " + b.meshes.get(0).vertices.length / 10 + " verts, " + b.meshes.get(0).parts[0].indices.length / 3 + " tris");
    }
}
