package relicrider;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.IntAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.utils.Disposable;

/**
 * Draws her {@link Hair}: one dynamic mesh, re-posed on the CPU each frame like SurferView. The cards are material
 * "hair" (WorldShader.HAIR: the strand atlas tinted gold, cut out by its alpha, both sides), the scalp under them a
 * flat dark gold, the cuffs bronze. Its instance sits in board space: give it the board's transform.
 */
final class HairView implements Disposable {
    static final Color TINT = new Color(1.0f, 0.80f, 0.45f, 1f), SCALP = new Color(0.42f, 0.25f, 0.09f, 1f),
            BRONZE = new Color(0.72f, 0.48f, 0.24f, 1f);
    final Hair hair;
    final Surfer surfer;
    final Mesh mesh;
    final Model model;
    final ModelInstance inst;
    private final float[] verts;
    private static final int STRIDE = 8;

    HairView(Hair h, Surfer s, Texture atlas) {
        hair = h; surfer = s;
        int ni = 0;
        for (short[] ix : h.idx) ni += ix.length;
        short[] all = new short[ni];
        verts = new float[h.vertexCount * STRIDE];
        int o = 0, base = 0, vo = 0;
        for (int p = 0; p < h.idx.length; p++) {
            for (short i : h.idx[p]) all[o++] = (short) (i + base);
            int nv = h.uv[p].length / 2;
            for (int v = 0; v < nv; v++, vo++) {
                verts[vo * STRIDE + 6] = h.uv[p][v * 2];
                verts[vo * STRIDE + 7] = 1f - h.uv[p][v * 2 + 1];   // libGDX's Texture: the image's top row at v 0
            }
            base += nv;
        }
        mesh = new Mesh(false, h.vertexCount, ni, VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0));
        h.reset(s);
        h.skinInto(s, verts, STRIDE);
        mesh.setVertices(verts);
        mesh.setIndices(all);
        ModelBuilder mb = new ModelBuilder();
        mb.begin();
        o = 0;
        for (int p = 0; p < h.idx.length; p++) {
            String m = h.partMaterial[p];
            Material mat = "hair".equals(m)
                    ? new Material("hair", ColorAttribute.createDiffuse(TINT), TextureAttribute.createDiffuse(atlas),
                            IntAttribute.createCullFace(GL20.GL_NONE))
                    : new Material(m, ColorAttribute.createDiffuse("cuff".equals(m) ? BRONZE : SCALP));
            mb.part(h.partName[p], mesh, GL20.GL_TRIANGLES, o, h.idx[p].length, mat);
            o += h.idx[p].length;
        }
        model = mb.end();
        inst = new ModelInstance(model);
    }

    /** Re-pose the hair into the mesh (after Hair.update). */
    void upload() {
        hair.skinInto(surfer, verts, STRIDE);
        mesh.updateVertices(0, verts);
    }

    @Override public void dispose() { model.dispose(); }
}
