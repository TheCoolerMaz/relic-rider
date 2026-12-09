package relicrider;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.*;

/**
 * Her pigtails' feel (2026-12-09, predicted before building): still or in level flight they keep their rest shape;
 * slow (30 m/s) they hang; ~45 deg back at 100 m/s; near flat (over 70 deg) at the 320 m/s cruise; a jolt dies out
 * within 1.5 s; they never sink into the colliders. Plus the exported file: the rest pose skins back onto itself.
 */
public class HairTest {
    private static final Vector3 NONE = new Vector3();
    private final Tunables t = new Tunables();
    private final Matrix4 head = new Matrix4();

    /** A pigtail 0.45 m long hanging straight down from (0.08, 1.39, 0.05), in four segments. */
    private static HairChain pigtail() {
        Vector3[] j = new Vector3[5];
        for (int i = 0; i < 5; i++) j[i] = new Vector3(0.08f, 1.39f - 0.1125f * i, 0.05f);
        return new HairChain(j);
    }

    private void run(HairChain c, float seconds, Vector3 accel, Vector3 air, float[] s, int ns) {
        for (float e = 0; e < seconds; e += 1f / 60f) c.step(1f / 60f, head, NONE, accel, air, s, ns, t);
    }

    /** Degrees the root-to-tip line has turned from its rest direction. */
    private static float swung(HairChain c) {
        Vector3 now = new Vector3(c.x[4]).sub(c.x[0]), rest = new Vector3(c.rest[4]).sub(c.rest[0]);
        Vector3 cr = new Vector3(now).crs(rest);
        return MathUtils.atan2(cr.len(), now.dot(rest)) * MathUtils.radDeg;
    }

    private float streamAt(float speed) {
        HairChain c = pigtail();
        c.reset(head);
        run(c, 4f, NONE, new Vector3(0, 0, speed), null, 0);   // air from the nose (-Z) toward the tail
        return swung(c);
    }

    @Test public void stillTheyKeepTheirRestShape() {
        HairChain c = pigtail();
        c.reset(head);
        run(c, 3f, NONE, NONE, null, 0);
        assertTrue("tip off rest by " + c.x[4].dst(c.rest[4]), c.x[4].dst(c.rest[4]) < 0.01f);
    }

    @Test public void slowTheyHang() {
        float a = streamAt(30f);
        assertTrue("30 m/s swung " + a, a < 10f);
    }

    @Test public void atAHundredTheyStreamBackAboutFortyFive() {
        float a = streamAt(100f);
        assertTrue("100 m/s swung " + a, a > 35f && a < 55f);
    }

    @Test public void atCruiseTheyStreamNearlyFlat() {
        float a = streamAt(320f);
        assertTrue("320 m/s swung " + a, a > 70f);
    }

    @Test public void theStreamFollowsTheAir() {
        HairChain c = pigtail();
        c.reset(head);
        run(c, 4f, NONE, new Vector3(0, 0, 200f), null, 0);
        assertTrue("tip should trail toward +Z, at " + c.x[4], c.x[4].z > c.x[0].z + 0.2f);
    }

    @Test public void aJoltDiesOutWithinOneAndAHalfSeconds() {
        HairChain c = pigtail();
        c.reset(head);
        run(c, 0.2f, new Vector3(25f, 0, 0), NONE, null, 0);   // the board jerks sideways (capped like the jiggle)
        float moved = c.x[4].dst(c.rest[4]);
        assertTrue("the jolt should show, tip moved " + moved, moved > 0.03f);
        run(c, 1.5f, NONE, NONE, null, 0);
        assertTrue("still off by " + c.x[4].dst(c.rest[4]) + " after 1.5 s", c.x[4].dst(c.rest[4]) < 0.02f);
    }

    @Test public void theyStayOutOfTheColliders() {
        HairChain c = pigtail();
        c.reset(head);
        float[] s = {0.08f, 1.15f, 0.20f, 0.11f};   // her back, just downstream of the rope
        float min = Float.MAX_VALUE;
        for (float e = 0; e < 4f; e += 1f / 60f) {
            c.step(1f / 60f, head, NONE, NONE, new Vector3(0, 0, 320f), s, 1, t);
            for (int i = 1; i < 5; i++) min = Math.min(min, c.x[i].dst(s[0], s[1], s[2]) - s[3] - HairChain.RADIUS);
        }
        assertTrue("sank " + (-min) + " m into the sphere", min > -0.002f);
    }

    @Test public void theSegmentsKeepTheirLengths() {
        HairChain c = pigtail();
        c.reset(head);
        run(c, 2f, new Vector3(10f, 0, 0), new Vector3(0, 0, 320f), null, 0);
        for (int i = 1; i < 5; i++) assertEquals(c.len[i], c.x[i].dst(c.x[i - 1]), 1e-3f);
    }

    // ---------------------------------------------------------------- the exported hair

    private static byte[] asset(String name) throws Exception {
        File f = new File("assets/models/" + name);
        if (!f.exists()) f = new File("../assets/models/" + name);
        return Files.readAllBytes(f.toPath());
    }

    @Test public void theMeshFollowsTheChain() throws Exception {
        Surfer s = new Surfer(asset("surfer.skin"));
        Hair h = new Hair(asset("surfer.hair"));
        for (Matrix4 m : s.skin) m.idt();
        h.reset(s);
        Vector3 air = new Vector3(0, 0, 320f);   // streaming toward the tail (+Z)
        for (int i = 0; i < 240; i++) h.update(s, 1f / 60f, new Vector3(), new Vector3(), air, t);
        assertTrue("chain tip should trail to +Z, at " + h.chains[0].x[4], h.chains[0].x[4].z > h.chains[0].rest[4].z + 0.15f);
        float[] out = new float[h.vertexCount * 6];
        h.skinInto(s, out, 6);
        // the pigtail parts' vertices, on average, move toward +Z with the chain
        int o = 0; double moved = 0; int n = 0;
        for (int p = 0; p < h.pos.length; p++)
            for (int i = 0; i < h.pos[p].length; i += 3, o += 6)
                if (h.partChain[p] >= 0) { moved += out[o + 2] - h.pos[p][i + 2]; n++; }
        assertTrue("pigtail vertices moved " + moved / n + " in z on average", moved / n > 0.08);
    }

    @Test public void theFileSkinsItsRestPoseBackOntoItself() throws Exception {
        Surfer s = new Surfer(asset("surfer.skin"));
        Hair h = new Hair(asset("surfer.hair"));
        assertEquals(2, h.chains.length);
        // the rest pose: every skin matrix the identity
        for (Matrix4 m : s.skin) m.idt();
        h.reset(s);
        float[] out = new float[h.vertexCount * 6];
        h.skinInto(s, out, 6);
        float worst = 0;
        int o = 0;
        for (int p = 0; p < h.pos.length; p++)
            for (int i = 0; i < h.pos[p].length; i += 3, o += 6)
                worst = Math.max(worst, new Vector3(out[o], out[o + 1], out[o + 2]).dst(h.pos[p][i], h.pos[p][i + 1], h.pos[p][i + 2]));
        assertTrue("rest vertex moved " + worst, worst < 1e-4f);
    }
}
