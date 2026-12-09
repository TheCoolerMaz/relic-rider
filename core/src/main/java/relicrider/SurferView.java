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
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.utils.Disposable;

/**
 * Draws the {@link Surfer}: one dynamic mesh skinned on the CPU each frame. With a skin texture (and UVs in the
 * file) every part is painted with it (material "painted": the texture's own colours, WorldShader.PAINTED);
 * without, position and normal only, the parts ("suit", "skin") in the theme's suit and skin colours.
 * Its instance sits in board space: give it the board's transform.
 */
final class SurferView implements Disposable {
    final Surfer surfer;
    final Mesh mesh;
    final Model model;
    final ModelInstance inst;
    private final float[] verts;
    private final int stride;
    /** True when drawn with the skin texture (the theme's colours don't apply). */
    final boolean painted;

    SurferView(Surfer s) { this(s, null); }

    /** `skin`: the baked skin texture (models/surfer_skin.png), or null for the theme's flat colours. */
    SurferView(Surfer s, Texture skin) {
        surfer = s;
        int n = 0;
        for (short[] idx : s.partIndices) n += idx.length;
        short[] all = new short[n];
        int o = 0;
        for (short[] idx : s.partIndices) { System.arraycopy(idx, 0, all, o, idx.length); o += idx.length; }
        painted = skin != null && s.uv != null;
        stride = painted ? 8 : 6;
        mesh = painted
                ? new Mesh(false, s.vertexCount, n, VertexAttribute.Position(), VertexAttribute.Normal(), VertexAttribute.TexCoords(0))
                : new Mesh(false, s.vertexCount, n, VertexAttribute.Position(), VertexAttribute.Normal());
        verts = new float[s.vertexCount * stride];
        if (painted) {
            for (int v = 0; v < s.vertexCount; v++) {
                verts[v * 8 + 6] = s.uv[v * 2];
                verts[v * 8 + 7] = 1f - s.uv[v * 2 + 1];   // libGDX's Texture puts the image's top row at v 0
            }
        }
        s.poseFlight(0f, 0f, 0f);
        s.skinInto(verts, 1f, stride);
        mesh.setVertices(verts);
        mesh.setIndices(all);
        ModelBuilder mb = new ModelBuilder();
        mb.begin();
        o = 0;
        for (int p = 0; p < s.partNames.length; p++) {
            Material m = painted
                    ? new Material("painted", ColorAttribute.createDiffuse(Color.WHITE), TextureAttribute.createDiffuse(skin))
                    : new Material(s.partNames[p], ColorAttribute.createDiffuse(Color.WHITE));
            mb.part(s.partNames[p], mesh, GL20.GL_TRIANGLES, o, s.partIndices[p].length, m);
            o += s.partIndices[p].length;
        }
        model = mb.end();
        inst = new ModelInstance(model);
    }

    /** The theme's colours: the "suit" part in suit, the rest in skin (nothing when painted with the texture). */
    void paint(float[] suit, float[] skin) {
        if (painted) return;
        for (Material m : inst.materials) {
            float[] c = "suit".equals(m.id) ? suit : skin;
            ((ColorAttribute) m.get(ColorAttribute.Diffuse)).color.set(c[0], c[1], c[2], 1f);
        }
    }

    /** Skin the current pose into the mesh. */
    void upload() {
        surfer.skinInto(verts, 1f, stride);
        mesh.updateVertices(0, verts);
    }

    @Override public void dispose() { model.dispose(); }
}
