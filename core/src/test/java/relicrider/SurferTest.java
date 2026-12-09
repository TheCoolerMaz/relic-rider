package relicrider;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector3;

import java.io.File;
import java.nio.file.Files;

import org.junit.Test;

/**
 * The surfer on the board (designer, 2026-12-08: "put the surfer in the game ... give surfer IK animations for
 * turning right, left, up, down, and flip"). Board space: nose -Z, deck normal +Y, right rail +X; the deck's
 * top is at y 0.0425 mid-board.
 */
public class SurferTest {
    static Surfer load() throws Exception {
        File f = new File("assets/models/surfer.skin");
        if (!f.exists()) f = new File("../assets/models/surfer.skin");
        return new Surfer(Files.readAllBytes(f.toPath()));
    }

    private static Vector3 at(Surfer s, String bone) {
        return s.model[s.index(bone)].getTranslation(new Vector3());
    }

    @Test public void theFileHoldsTheSkeletonAndTheSixClips() throws Exception {
        Surfer s = load();
        assertEquals("board", s.boneName[0]);
        assertEquals(6, Surfer.CLIPS.length);
        assertTrue(s.loops(Surfer.STANCE));
        assertEquals("the flip takes 1.5 s", 1.5f, s.duration(Surfer.FLIP), 0.05f);
        assertTrue(s.vertexCount > 1000);
        for (String n : new String[] {"DEF-thigh.L", "DEF-foot.R", "JIG-breast.L", "JIG-butt.R", "JIG-belly"}) s.index(n);
    }

    /** Leg IK: whatever the blend, both ankles end on their stance spots (within 2 mm). */
    @Test public void theFeetStayOnTheDeckInEveryBlend() throws Exception {
        Surfer s = load();
        for (float lean : new float[] {-1f, -0.5f, 0f, 0.5f, 1f})
            for (float pitch : new float[] {-1f, 0f, 1f})
                for (float t : new float[] {0f, 0.6f, 1.3f}) {
                    s.poseFlight(t, lean, pitch);
                    for (float miss : s.footMiss) assertEquals("lean " + lean + " pitch " + pitch, 0f, miss, 0.002f);
                }
    }

    /** Right leans over the toes (the right rail, +X), left sits back (-X); up puts the weight on the tail (+Z). */
    @Test public void theLeansGoTheRightWay() throws Exception {
        Surfer s = load();
        s.poseFlight(0f, 0f, 0f);
        Vector3 mid = at(s, "DEF-hips");
        s.poseFlight(0f, 1f, 0f);
        assertTrue("right: hips toward the right rail", at(s, "DEF-hips").x > mid.x + 0.04f);
        s.poseFlight(0f, -1f, 0f);
        assertTrue("left: hips toward the left rail", at(s, "DEF-hips").x < mid.x - 0.03f);
        s.poseFlight(0f, 0f, 1f);
        assertTrue("up: over the back foot", at(s, "DEF-hips").z > mid.z + 0.04f);
        s.poseFlight(0f, 0f, -1f);
        assertTrue("down: over the front foot", at(s, "DEF-hips").z < mid.z - 0.04f);
        s.poseFlight(0f, 0f, 0f);
        assertTrue("regular stance: the left foot toward the nose", at(s, "DEF-foot.L").z < at(s, "DEF-foot.R").z - 0.3f);
    }

    /** The flip goes over with the board (upside down half way) and the feet stay on it; it lands where it began. */
    @Test public void theFlipTurnsTheBoardWithTheRiderOnIt() throws Exception {
        Surfer s = load();
        float len = s.duration(Surfer.FLIP);
        float minUp = 1f;
        for (int k = 0; k <= 30; k++) {
            s.poseClip(Surfer.FLIP, len * k / 30f);
            Vector3 up = new Vector3(0f, 1f, 0f).rot(s.skin[0]).nor();   // the board bone's move from rest
            minUp = Math.min(minUp, up.y);
            for (float miss : s.footMiss) assertEquals("frame " + k, 0f, miss, 0.002f);
        }
        assertTrue("upside down at some point: " + minUp, minUp < -0.9f);
        s.poseClip(Surfer.FLIP, 0f);
        Vector3 start = at(s, "board");
        s.poseClip(Surfer.FLIP, len);
        assertEquals("lands where it began", 0f, at(s, "board").dst(start), 0.05f);
    }

    /**
     * Designer, 2026-12-08: "add some loop idle motion to all animations so it won't look still": every clip moves
     * over time (head, hips, arms), the feet stay down, and the motion loops every Surfer.IDLE_PERIOD seconds.
     */
    @Test public void everyClipIdlesAndTheIdleLoops() throws Exception {
        Surfer s = load();
        for (int c = 0; c < Surfer.CLIPS.length; c++) {
            if (c == Surfer.FLIP) continue;
            float headMove = 0f, handMove = 0f;
            s.poseClip(c, 0f, 0f);
            Vector3 head0 = at(s, "DEF-head"), hand0 = at(s, "DEF-hand.L");
            for (float t = 0.25f; t < Surfer.IDLE_PERIOD; t += 0.25f) {
                s.poseClip(c, 0f, t);
                headMove = Math.max(headMove, at(s, "DEF-head").dst(head0));
                handMove = Math.max(handMove, at(s, "DEF-hand.L").dst(hand0));
                for (float miss : s.footMiss) assertEquals(Surfer.CLIPS[c] + " at " + t, 0f, miss, 0.002f);
            }
            assertTrue(Surfer.CLIPS[c] + " head moves: " + headMove, headMove > 0.01f && headMove < 0.08f);
            assertTrue(Surfer.CLIPS[c] + " hand floats: " + handMove, handMove > 0.02f && handMove < 0.15f);
        }
        s.poseClip(Surfer.RIGHT, 0f, 1.7f);
        Vector3 a = at(s, "DEF-head");
        s.poseClip(Surfer.RIGHT, 0f, 1.7f + Surfer.IDLE_PERIOD);
        assertEquals("the idle loops", 0f, at(s, "DEF-head").dst(a), 1e-4f);
    }

    /** The IK test's transitions: a cross-fade starts on one clip, ends on the other, and never lifts a foot. */
    @Test public void aCrossFadeRunsFromOneClipToTheNext() throws Exception {
        Surfer s = load();
        s.poseClip(Surfer.RIGHT, 0f, 0.5f);
        Vector3 a = at(s, "DEF-hips");
        s.poseClip(Surfer.UP, 0f, 0.5f);
        Vector3 b = at(s, "DEF-hips");
        s.poseBlend(Surfer.RIGHT, 0f, Surfer.UP, 0f, 0f, 0.5f);
        assertEquals(0f, at(s, "DEF-hips").dst(a), 1e-4f);
        s.poseBlend(Surfer.RIGHT, 0f, Surfer.UP, 0f, 1f, 0.5f);
        assertEquals(0f, at(s, "DEF-hips").dst(b), 1e-4f);
        Vector3 prev = a;
        for (int k = 1; k <= 20; k++) {
            s.poseBlend(Surfer.RIGHT, 0f, Surfer.UP, 0f, k / 20f, 0.5f);
            Vector3 h = at(s, "DEF-hips");
            assertTrue("no jumps", h.dst(prev) < 0.25f * a.dst(b));
            prev = h;
            for (float miss : s.footMiss) assertEquals(0f, miss, 0.002f);
        }
    }

    /** Skinned, the soles rest on the deck and the crouch is about a metre and a quarter tall. */
    @Test public void theSkinnedStanceStandsOnTheDeck() throws Exception {
        Surfer s = load();
        s.poseFlight(0f, 0f, 0f);
        float[] v = new float[s.vertexCount * 6];
        s.skinInto(v, 1f);
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int i = 0; i < s.vertexCount; i++) { lo = Math.min(lo, v[i * 6 + 1]); hi = Math.max(hi, v[i * 6 + 1]); }
        assertEquals("soles on the deck", 0.0425f, lo, 0.02f);
        assertTrue("crouched: " + (hi - lo), hi - lo > 1.0f && hi - lo < 1.45f);
    }

    /** A jolt swings the soft parts, never past 40% of the bone, and they settle within 1.5 s. */
    @Test public void theJiggleSwingsAndSettles() throws Exception {
        Surfer s = load();
        int b = s.index("JIG-breast.L");
        s.poseFlight(0f, 0f, 0f);
        s.jiggle(1f / 60f, new Vector3());
        Vector3 rest = new Vector3(-1f, 0f, 0f).rot(s.model[b]).nor();
        float peak = 0f, last = 0f;
        for (int k = 0; k < 120; k++) {
            s.poseFlight(0f, 0f, 0f);
            s.jiggle(1f / 60f, new Vector3(0f, k < 6 ? 20f : 0f, 0f));   // a 0.1 s shove upward
            Vector3 dir = new Vector3(-1f, 0f, 0f).rot(s.model[b]).nor();
            float deg = (float) Math.toDegrees(Math.atan2(dir.cpy().crs(rest).len(), dir.dot(rest)));
            peak = Math.max(peak, deg);
            if (k >= 90) last = Math.max(last, deg);
        }
        assertTrue("it swings: " + peak, peak > 3f);
        assertTrue("within 40% of the bone (~22 deg): " + peak, peak < 24f);
        assertTrue("settled after 1.5 s: " + last, last < 1f);
    }

    /**
     * Designer, 2026-12-09: "it doesn't show in the real flight". The lean and pitch came from the roll and climb
     * rates, so a held bank or climb showed the plain stance. Now they come from the bank and the climb angle.
     */
    @Test public void heldBanksAndClimbsHoldTheirPoses() {
        assertEquals("level, no keys: the stance", 0f, Surfer.flightLean(0f, 0f), 1e-6f);
        assertEquals("a 30 deg bank right: most of the turn", 0.71f, Surfer.flightLean(30f, 0f), 0.01f);
        assertEquals("a 45 deg bank: the full turn", 1f, Surfer.flightLean(45f, 0f), 1e-4f);
        assertEquals("a 60 deg bank left: the full left turn", -1f, Surfer.flightLean(-60f, 0f), 1e-6f);
        assertEquals("inverted: no lean", 0f, Surfer.flightLean(180f, 0f), 1e-4f);
        assertEquals("D alone: the carve", Surfer.CARVE_LEAN, Surfer.flightLean(0f, 1f), 1e-6f);
        assertEquals("A against a right bank cancels", 0f, Surfer.flightLean(29.6f, -1f), 0.01f);
        assertEquals("a 20 deg climb", 0.57f, Surfer.flightPitch(20f), 0.01f);
        assertEquals("a steep dive: the full down pose", -1f, Surfer.flightPitch(-49f), 1e-6f);
    }
}
