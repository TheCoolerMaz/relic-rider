package relicrider;

import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g3d.decals.CameraGroupStrategy;
import com.badlogic.gdx.graphics.g3d.decals.Decal;
import com.badlogic.gdx.graphics.g3d.decals.DecalBatch;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;

/**
 * Camera-facing sprites in the 3D world: clouds, particles and glow halos (the cheap stand-in
 * for bloom, which would need an off-screen pass and lose the window's MSAA). One DecalBatch
 * sorts them back to front. Clouds are faded into the sky by distance like the world's fog, and
 * faded out when the camera is inside one, where {@link #inCloud} drives a white veil instead.
 */
public final class Billboards implements Disposable {
    private final DecalBatch batch;
    private final Texture dot, puff, chunk;
    private final TextureRegion[] regions;
    private final Array<Decal> pool = new Array<>();
    private int used;
    private final PerspectiveCamera cam;
    private final Vector3 facing = new Vector3(), tmp = new Vector3(), ray = new Vector3();

    /** 0..1: how deep inside a cloud the camera is, for the veil over the screen. */
    public float inCloud;

    public Billboards(PerspectiveCamera cam) {
        this.cam = cam;
        batch = new DecalBatch(6000, new CameraGroupStrategy(cam));
        dot = Textures.softDot();
        puff = Textures.puff();
        chunk = Textures.chunk();
        regions = new TextureRegion[]{new TextureRegion(dot), new TextureRegion(puff), new TextureRegion(chunk)};
    }

    /** Decal colours are packed into bytes: anything over 1 spills into the next channel. */
    private static void color(Decal d, float r, float g, float b, float a) {
        d.setColor(Math.min(1f, Math.max(0f, r)), Math.min(1f, Math.max(0f, g)), Math.min(1f, Math.max(0f, b)), Math.min(1f, Math.max(0f, a)));
    }

    private Decal next(int tex, boolean additive) {
        if (used == pool.size) pool.add(Decal.newDecal(1, 1, regions[tex], true));
        Decal d = pool.get(used++);
        d.setTextureRegion(regions[tex]);
        d.setBlending(GL20.GL_SRC_ALPHA, additive ? GL20.GL_ONE : GL20.GL_ONE_MINUS_SRC_ALPHA);
        return d;
    }

    private void place(Decal d, Vector3 pos, float size, float angle) {
        d.setPosition(pos);
        d.setDimensions(size, size);
        d.setRotation(facing, cam.up);
        if (angle != 0f) d.rotateZ(angle);
        batch.add(d);
    }

    /** Start a frame. */
    public void begin() {
        used = 0;
        facing.set(cam.direction).scl(-1f);
    }

    /**
     * Clouds within `range`, coloured by the theme (its night colours where the sun is down over
     * the cluster), fading into the horizon colour at the viewer (`viewDay`: daylight there) toward `fogEnd`.
     */
    public void clouds(Clouds clouds, float range, float fogEnd, Theme theme, float viewDay) {
        float deepest = 0f;
        float[] hd = theme.horizon, hn = theme.nightHorizon;
        for (int k = 0; k < 3; k++) hz[k] = hn[k] + (hd[k] - hn[k]) * viewDay;
        for (Clouds.Cluster c : clouds.clusters) {
            float dc = c.centre.dst(cam.position);
            if (dc - c.reach > range) continue;
            // Skip clusters well behind the camera.
            if (tmp.set(c.centre).sub(cam.position).dot(cam.direction) < -c.reach) continue;
            // Day or night over this cluster: its up is away from the planet's centre (flat world: +Y).
            if (WorldShader.planetRadius > 0f) tmp.set(c.centre).sub(WorldShader.planetCentre).nor();
            else tmp.set(0f, 1f, 0f);
            float day = Look.daylight(WorldShader.sunDir, tmp);
            for (int k = 0; k < 3; k++) {
                lo[k] = theme.nightCloudLo[k] + (theme.cloudLo[k] - theme.nightCloudLo[k]) * day;
                hi[k] = theme.nightCloudHi[k] + (theme.cloudHi[k] - theme.nightCloudHi[k]) * day;
            }
            for (Clouds.Puff p : c.puffs) {
                float d = p.pos.dst(cam.position);
                deepest = Math.max(deepest, MathUtils.clamp(1.1f - d / p.radius, 0f, 1f));
                float near = MathUtils.clamp((d - p.radius * 0.45f) / (p.radius * 0.9f), 0f, 1f);
                // Fog by the air on the way (the globe: thin from high up), as the world shader does.
                float air = WorldShader.planetRadius > 0f
                        ? Look.airMetres(cam.position, ray.set(p.pos).sub(cam.position).scl(1f / Math.max(d, 1e-3f)), d, WorldShader.planetCentre, WorldShader.planetRadius)
                        : d;
                float fog = Look.fog(air, fogEnd);
                float a = 0.92f * near * (1f - fog * 0.85f);
                if (a <= 0.01f) continue;
                Decal dl = next(Particles.PUFF, false);
                // Shade 0.8 (flat base) to 1 (lit top) runs from the theme's low to high cloud colour.
                float t = (p.shade - 0.8f) / 0.2f;
                float r = Math.min(1f, lo[0] + (hi[0] - lo[0]) * t), g = Math.min(1f, lo[1] + (hi[1] - lo[1]) * t),
                        bl = Math.min(1f, lo[2] + (hi[2] - lo[2]) * t);
                color(dl, r + (hz[0] - r) * fog, g + (hz[1] - g) * fog, bl + (hz[2] - bl) * fog, a);
                place(dl, p.pos, p.radius * 2.6f, (p.radius * 37f) % 360f);
            }
        }
        inCloud = deepest;
    }

    public void particles(Particles ps) {
        for (Particles.P p : ps.live) {
            float a = p.alphaNow();
            if (a <= 0.005f) continue;
            Decal d = next(p.tex, p.additive);
            color(d, p.r, p.g, p.b, a);
            place(d, p.pos, p.sizeNow(), p.angle);
        }
    }

    /**
     * The contrail's smoke puffs ({@link Trails#puff}), in the theme's trail colour: each faces the camera with its
     * long side along the path as seen, so seen end-on (the path running at the lens) it is round.
     */
    public void contrail(Trails t) {
        float[] c = t.trailColor;
        for (int i = 0, n = t.puffCount(); i < n; i++) {
            if (!t.puff(i, cam, tmp, ray, spec)) continue;
            Decal d = next(Particles.PUFF, t.additive);
            color(d, c[0], c[1], c[2], spec[2]);
            // Up = the path's direction minus its part toward the viewer: its length is how much of the puff shows.
            along.set(ray).mulAdd(facing, -ray.dot(facing));
            float shows = along.len();
            if (shows < 1e-3f) along.set(cam.up); else along.scl(1f / shows);
            d.setPosition(tmp);
            d.setDimensions(spec[0], Math.max(spec[0], spec[1] * shows));
            d.setRotation(facing, along);
            if (spec[3] != 0f) d.rotateZ(spec[3]);
            batch.add(d);
        }
    }

    private final float[] spec = new float[4];
    private final Vector3 along = new Vector3();

    /** A one-frame additive halo. */
    public void glow(Vector3 pos, float size, float r, float g, float b, float a) {
        Decal d = next(Particles.DOT, true);
        color(d, r, g, b, a);
        place(d, pos, size, 0f);
    }

    public void end() { batch.flush(); }

    private final float[] hz = new float[3], lo = new float[3], hi = new float[3];

    @Override public void dispose() {
        batch.dispose();
        dot.dispose();
        puff.dispose();
        chunk.dispose();
    }
}
