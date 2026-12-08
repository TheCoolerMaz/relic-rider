package relicrider;

import com.badlogic.gdx.math.Vector3;

/**
 * The globe's relief: hills, mountain ranges and lake basins on a cube-sphere grid, the same grid
 * the planet mesh is built from. The ground between nodes is exactly the drawn triangles, so the
 * board (0.3 m clearance) skims what you see, not a smooth function the facets cut through.
 * Plain maths, no Gdx.* calls.
 *
 * Heights are metres above sea level (the sphere of the planet's radius), never below it: lakes
 * sit at sea level, so their water is flat, and the ground rises from their shores. The spawn
 * basin round the north pole is kept low (flat within 250 m, a fifth of the relief to 700 m) and the
 * relief grows to its full height ~2.2 km out, so the spawn run, balloons and race loop stay
 * flyable while the far side of the globe has real mountains.
 */
public final class Terrain {
    /** Grid cells along each cube face edge (~61 m on a 5 km planet). */
    public static final int N = 128;
    /** Each face: its outward normal and the two axes u and w run along. */
    static final float[][][] FACES = {
            {{1, 0, 0}, {0, 0, -1}, {0, 1, 0}},
            {{-1, 0, 0}, {0, 0, 1}, {0, 1, 0}},
            {{0, 1, 0}, {1, 0, 0}, {0, 0, -1}},
            {{0, -1, 0}, {1, 0, 0}, {0, 0, 1}},
            {{0, 0, 1}, {1, 0, 0}, {0, 1, 0}},
            {{0, 0, -1}, {-1, 0, 0}, {0, 1, 0}}};

    /** The lake noise's threshold: below it the world shader draws water (and the ground is at sea level). */
    static final float LAKE = 0.279f;

    public final float radius, relief;
    // Node positions relative to the centre, with a one-node border round each face (for normals):
    // index (j + 1) * S + (i + 1) for grid node (i, j), i and j in -1..N+1.
    private static final int S = N + 3;
    private final float[][] pos = new float[6][S * S * 3];
    private final float[][] nor = new float[6][(N + 1) * (N + 1) * 3];

    private static Terrain cached;

    /** The terrain for this planet: built once and shared by every board and the mesh. */
    public static synchronized Terrain of(float radius, float relief) {
        if (cached == null || cached.radius != radius || cached.relief != relief) cached = new Terrain(radius, relief);
        return cached;
    }

    private Terrain(float radius, float relief) {
        this.radius = radius;
        this.relief = relief;
        for (int f = 0; f < 6; f++) {
            float[][] fa = FACES[f];
            float[] p = pos[f];
            for (int j = -1; j <= N + 1; j++) for (int i = -1; i <= N + 1; i++) {
                float u = 2f * i / N - 1f, w = 2f * j / N - 1f;
                float dx = fa[0][0] + fa[1][0] * u + fa[2][0] * w;
                float dy = fa[0][1] + fa[1][1] * u + fa[2][1] * w;
                float dz = fa[0][2] + fa[1][2] * u + fa[2][2] * w;
                float l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                dx /= l; dy /= l; dz /= l;
                float r = radius + height(dx, dy, dz);
                int k = ((j + 1) * S + (i + 1)) * 3;
                p[k] = dx * r; p[k + 1] = dy * r; p[k + 2] = dz * r;
            }
            // Normals from the neighbouring nodes (the border reaches over the face's edges, so
            // the shading has no seam there).
            float[] n = nor[f];
            for (int j = 0; j <= N; j++) for (int i = 0; i <= N; i++) {
                int e = idx(i + 1, j), wst = idx(i - 1, j), nn = idx(i, j + 1), s = idx(i, j - 1);
                float ax = p[e] - p[wst], ay = p[e + 1] - p[wst + 1], az = p[e + 2] - p[wst + 2];
                float bx = p[nn] - p[s], by = p[nn + 1] - p[s + 1], bz = p[nn + 2] - p[s + 2];
                float cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
                int c = idx(i, j);
                if (cx * p[c] + cy * p[c + 1] + cz * p[c + 2] < 0) { cx = -cx; cy = -cy; cz = -cz; }
                float l = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
                int k = (j * (N + 1) + i) * 3;
                n[k] = cx / l; n[k + 1] = cy / l; n[k + 2] = cz / l;
            }
        }
    }

    private static int idx(int i, int j) { return ((j + 1) * S + (i + 1)) * 3; }

    /** Grid node (i, j) of face f (0..N each): its position relative to the centre and its smooth normal. */
    public void node(int f, int i, int j, Vector3 posOut, Vector3 norOut) {
        float[] p = pos[f], n = nor[f];
        int k = idx(i, j), m = (j * (N + 1) + i) * 3;
        posOut.set(p[k], p[k + 1], p[k + 2]);
        norOut.set(n[m], n[m + 1], n[m + 2]);
    }

    private final Vector3 a = new Vector3(), b = new Vector3(), c = new Vector3(), e1 = new Vector3(), e2 = new Vector3();

    /**
     * Distance from the centre to the drawn ground along unit `dir`, and (if `normalOut` is not
     * null) the face normal of the triangle there. The face is the one dir points through most;
     * the cell and its triangle follow the mesh's split (corner (0,0) to (1,1)); the radius is
     * where the ray from the centre meets that triangle's plane.
     */
    public float groundRadius(Vector3 dir, Vector3 normalOut) {
        float ax = Math.abs(dir.x), ay = Math.abs(dir.y), az = Math.abs(dir.z);
        int f = ax >= ay && ax >= az ? (dir.x > 0 ? 0 : 1) : ay >= az ? (dir.y > 0 ? 2 : 3) : (dir.z > 0 ? 4 : 5);
        float[][] fa = FACES[f];
        float dn = dir.x * fa[0][0] + dir.y * fa[0][1] + dir.z * fa[0][2];
        float u = (dir.x * fa[1][0] + dir.y * fa[1][1] + dir.z * fa[1][2]) / dn;
        float w = (dir.x * fa[2][0] + dir.y * fa[2][1] + dir.z * fa[2][2]) / dn;
        float gu = Math.min(Math.max((u + 1f) * 0.5f * N, 0f), N - 1e-4f);
        float gw = Math.min(Math.max((w + 1f) * 0.5f * N, 0f), N - 1e-4f);
        int i = (int) gu, j = (int) gw;
        float fi = gu - i, fj = gw - j;
        float[] p = pos[f];
        load(p, idx(i, j), a);
        load(p, idx(i + 1, j + 1), c);
        if (fi >= fj) load(p, idx(i + 1, j), b); else load(p, idx(i, j + 1), b);
        e1.set(b).sub(a);
        e2.set(c).sub(a);
        e1.crs(e2);   // the triangle's normal (either winding)
        float den = e1.dot(dir);
        if (Math.abs(den) < 1e-12f) return a.len();
        float r = e1.dot(a) / den;
        if (normalOut != null) {
            if (den < 0) e1.scl(-1f);
            normalOut.set(e1).nor();
        }
        return r;
    }

    private static void load(float[] p, int k, Vector3 out) { out.set(p[k], p[k + 1], p[k + 2]); }

    // ---- The height function ---------------------------------------------------------------

    /** Smooth ground height above sea level toward unit direction (x, y, z) from the centre. */
    float height(float x, float y, float z) {
        if (relief <= 0f) return 0f;
        // The world point at sea level (centre (0, -R, 0)), as the world shader sees the ground.
        float wx = x * radius, wy = y * radius - radius, wz = z * radius;
        float lakes = fbm(wx * 0.0015f + 91f, wy * 0.0015f + 91f, wz * 0.0015f + 91f);
        float shore = smooth(LAKE, LAKE + 0.12f, lakes);
        if (shore <= 0f) return 0f;
        float arc = radius * (float) Math.atan2(Math.sqrt(x * x + z * z), y);   // metres from the north pole
        float home = 0.2f * smooth(250f, 700f, arc) + 0.8f * smooth(700f, 2200f, arc);
        if (home <= 0f) return 0f;
        // Rolling hills everywhere, and ridged ranges where a broad mask says so.
        float hills = smooth(0.25f, 0.8f, fbm(wx / 1300f + 3.1f, wy / 1300f + 5.7f, wz / 1300f + 1.3f));
        float r1 = 1f - Math.abs(2f * noise(wx / 1900f + 7.3f, wy / 1900f + 2.9f, wz / 1900f + 4.1f) - 1f);
        float r2 = 1f - Math.abs(2f * noise(wx / 800f + 1.7f, wy / 800f + 8.3f, wz / 800f + 6.2f) - 1f);
        float ridge = 0.75f * r1 * r1 * r1 + 0.25f * r2 * r2;
        float range = smooth(0.38f, 0.62f, noise(wx / 4200f + 11.1f, wy / 4200f + 13.7f, wz / 4200f + 17.3f));
        return relief * home * shore * (0.35f * hills + 0.65f * range * ridge);
    }

    static float smooth(float e0, float e1, float x) {
        float t = Math.min(Math.max((x - e0) / (e1 - e0), 0f), 1f);
        return t * t * (3f - 2f * t);
    }

    // The world shader's arithmetic hash and value noise (WorldShader: hash3, noise3, fbm), ported
    // exactly, so the lake basins here sit under the water it draws.
    static float fract(float v) { return v - (float) Math.floor(v); }

    static float hash3(float x, float y, float z) {
        x = fract(x * 0.1031f); y = fract(y * 0.1031f); z = fract(z * 0.1031f);
        float d = x * (z + 31.32f) + y * (y + 31.32f) + z * (x + 31.32f);
        x += d; y += d; z += d;
        return fract((x + y) * z);
    }

    static float noise(float x, float y, float z) {
        float ix = (float) Math.floor(x), iy = (float) Math.floor(y), iz = (float) Math.floor(z);
        float fx = x - ix, fy = y - iy, fz = z - iz;
        float ux = fx * fx * (3f - 2f * fx), uy = fy * fy * (3f - 2f * fy), uz = fz * fz * (3f - 2f * fz);
        float a = lerp(hash3(ix, iy, iz), hash3(ix + 1, iy, iz), ux);
        float b = lerp(hash3(ix, iy + 1, iz), hash3(ix + 1, iy + 1, iz), ux);
        float c = lerp(hash3(ix, iy, iz + 1), hash3(ix + 1, iy, iz + 1), ux);
        float d = lerp(hash3(ix, iy + 1, iz + 1), hash3(ix + 1, iy + 1, iz + 1), ux);
        return lerp(lerp(a, b, uy), lerp(c, d, uy), uz);
    }

    static float fbm(float x, float y, float z) {
        return 0.5f * noise(x, y, z) + 0.3f * noise(x * 2.03f + 17f, y * 2.03f + 17f, z * 2.03f + 17f)
                + 0.2f * noise(x * 4.01f + 41f, y * 4.01f + 41f, z * 4.01f + 41f);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
