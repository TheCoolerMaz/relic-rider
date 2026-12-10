package relicrider;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.loader.G3dModelLoader;
import com.badlogic.gdx.graphics.g3d.utils.TextureProvider;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.UBJsonReader;

/** The art pass's props (art/props/build.py): models/<name>.g3db, each standing in for a code-built shape at its size. */
final class Props {
    private Props() { }

    /**
     * models/<name>.g3db, added to `owned` (its owner disposes it), or `plain` without the art pass (`art` false:
     * -Pkit=false) or the file.
     */
    static Model load(String name, Model plain, boolean art, Array<Model> owned) {
        FileHandle f = Gdx.files.internal("models/" + name + ".g3db");
        if (!art || !f.exists()) return plain;
        // Mipmapped and repeating: the detail maps tile over the turret, balloon and gyro, and shimmer unfiltered at range.
        Model m = new G3dModelLoader(new UBJsonReader()).loadModel(f,
            new TextureProvider.FileTextureProvider(Texture.TextureFilter.MipMapLinearLinear,
                Texture.TextureFilter.Linear, Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat, true));
        owned.add(m);
        return m;
    }
}
