package relicrider;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Calls that broke the globe once and look harmless on the flat world, so a review won't catch
 * them. CLAUDE.md points here; each rule's reason and incident is on its constant below.
 * Runs in `./gradlew build` and in the pre-commit hook (scripts/precommit.sh).
 */
public class BannedCallsTest {

    // ---- Matrix4.set(xAxis, yAxis, zAxis, pos) -------------------------------------------------

    /**
     * libGDX 1.14's {@code Matrix4.set(Vector3 xAxis, Vector3 yAxis, Vector3 zAxis, Vector3 pos)}
     * writes the axes as rows, i.e. the inverse rotation. With no rotation (the flat world) the
     * two agree, so it looked right there and tilted every globe pillar, ring and shadow.
     * {@code Basis.set(out, x, y, z, pos)} writes columns. The receiver is recognised as a Matrix4
     * when the file declares it as one, it is a ModelInstance's {@code .transform}, or it is a
     * {@code new Matrix4()}; Matrix4 has no other four-argument set.
     */
    static final String MATRIX4_SET = "Matrix4.set(x, y, z, pos) writes rows in libGDX 1.14 (the inverse rotation):"
            + " use Basis.set(out, x, y, z, pos)";

    private static final Pattern MATRIX4_DECL = Pattern.compile("\\bMatrix4(?:\\s*\\[\\s*\\])?\\s+(\\w+)");

    static final SourceScan.Rule MATRIX4_AXES_SET = code -> {
        Set<String> names = new LinkedHashSet<>();
        Matcher d = MATRIX4_DECL.matcher(code);
        while (d.find()) names.add(d.group(1));
        String receiver = "\\.transform\\b|\\bnew\\s+(?:[\\w.]*\\.)?Matrix4\\s*\\([^()]*\\)"
                + (names.isEmpty() ? "" : "|(?<![\\w])(?:" + String.join("|", names) + ")\\b");
        Matcher m = Pattern.compile("(?:" + receiver + ")\\s*\\.set\\s*\\(").matcher(code);
        List<Integer> at = new ArrayList<>();
        while (m.find()) if (topLevelArgs(code, m.end()) == 4) at.add(m.start());
        return at;
    };

    /** Number of arguments of the call whose '(' ends just before `from`. */
    private static int topLevelArgs(String code, int from) {
        int depth = 0, commas = 0;
        boolean any = false;
        for (int i = from; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '(' || c == '[' || c == '{') depth++;
            else if ((c == ')' || c == ']' || c == '}') && depth > 0) depth--;
            else if (c == ')') return any ? commas + 1 : 0;
            else if (c == ',' && depth == 0) commas++;
            if (!Character.isWhitespace(c)) any = true;
        }
        return -1;
    }

    @Test public void noMatrix4AxesSet() {
        SourceScan.assertNone(MATRIX4_SET, MATRIX4_AXES_SET, SourceScan.MAIN_SOURCES);
    }

    @Test public void matrix4RuleCatchesTheAxesSetOnly() {
        assertEquals(1, SourceScan.count(MATRIX4_AXES_SET, "Matrix4 m = new Matrix4(); m.set(ax, up, az, centre);"));
        assertEquals(1, SourceScan.count(MATRIX4_AXES_SET, "inst.transform.set(bx, by,\n bz, centre);"));
        assertEquals(1, SourceScan.count(MATRIX4_AXES_SET, "return new Matrix4().set(f(a, b), up, az, c);"));
        assertEquals(0, SourceScan.count(MATRIX4_AXES_SET, "Matrix4 m; m.set(pos, rot);"));
        assertEquals(0, SourceScan.count(MATRIX4_AXES_SET, "Quaternion rot; rot.set(v[i + 3], v[i + 4], v[i + 5], v[i + 6]);"));
        assertEquals(0, SourceScan.count(MATRIX4_AXES_SET, "Matrix4 m; // never m.set(x, y, z, pos)"));
        assertEquals(0, SourceScan.count(MATRIX4_AXES_SET, "Basis.set(m, x, y, z, pos);"));
    }

    // ---- acos / Quaternion.setFromCross --------------------------------------------------------

    /**
     * One physics step on the globe turns local up by ~0.04 deg; the dot product of the two ups is
     * then within a few float ulps of 1, where acos (and {@code Quaternion.setFromCross}, which
     * uses it) is quantised to ~0.02 deg steps. That error accumulated and made the globe's pitch
     * wander. atan2(|a x b|, a . b) is accurate at every angle.
     */
    static final String ACOS = "acos/Quaternion.setFromCross lose small angles in float:"
            + " use atan2(|cross|, dot) (see FlightModel.angleTo)";

    static final SourceScan.Rule ACOS_CALL = SourceScan.regex(Pattern.compile("\\b(?:acos|setFromCross)\\s*\\("));

    @Test public void noAcos() {
        SourceScan.assertNone(ACOS, ACOS_CALL, SourceScan.MAIN_SOURCES);
    }

    @Test public void acosRuleCatchesBothForms() {
        assertEquals(1, SourceScan.count(ACOS_CALL, "float a = (float) Math.acos(d);"));
        assertEquals(1, SourceScan.count(ACOS_CALL, "a = MathUtils.acos (d);"));
        assertEquals(1, SourceScan.count(ACOS_CALL, "q.setFromCross(from, to);"));
        assertEquals(0, SourceScan.count(ACOS_CALL, "// Quaternion.setFromCross's acos(d) is off near 1"));
        assertEquals(0, SourceScan.count(ACOS_CALL, "float a = (float) Math.atan2(s, c); String n = \"acos(\";"));
    }

    // ---- typed views of byte buffers ------------------------------------------------------------

    /**
     * On the web (TeaVM) a ByteBuffer's asFloatBuffer/asIntBuffer/asShortBuffer is a JavaScript typed array over
     * the same bytes, which must start at a multiple of its element size; the surfer's file has strings before
     * its floats, so the view threw a RangeError in the browser and the surfer never loaded there (2026-12-09),
     * while the desktop read it fine. Read with getFloat()/getInt()/getShort() in a loop.
     */
    static final String TYPED_VIEW = "asFloatBuffer/asIntBuffer/asShortBuffer throw on the web at an unaligned position:"
            + " read with getFloat()/getInt()/getShort() in a loop";

    static final SourceScan.Rule TYPED_VIEW_CALL = SourceScan.regex(
            Pattern.compile("\\.\\s*as(?:Float|Int|Short|Long|Double|Char)Buffer\\s*\\("));

    @Test public void noTypedViewsOfByteBuffers() {
        SourceScan.assertNone(TYPED_VIEW, TYPED_VIEW_CALL, SourceScan.MAIN_SOURCES);
    }

    @Test public void typedViewRuleCatchesEveryView() {
        assertEquals(1, SourceScan.count(TYPED_VIEW_CALL, "b.asFloatBuffer().get(f);"));
        assertEquals(1, SourceScan.count(TYPED_VIEW_CALL, "bytes.order(o).asShortBuffer ()"));
        assertEquals(0, SourceScan.count(TYPED_VIEW_CALL, "f[i] = b.getFloat(); // not asFloatBuffer()"));
    }

    // ---- world +Y as up ------------------------------------------------------------------------

    /**
     * Up is local: world +Y only on the flat world, away from the centre on a globe
     * (planetRadius > 0). Code that used world +Y as up worked flat and went wrong on the globe.
     * Local up comes from {@code Planet.upAt(pos, out)} or {@code FlightModel.localUp}. Model-space
     * +Y (the deck normal of a mesh built before its transform is set) is fine: allow-list it here.
     */
    static final String WORLD_UP = "Vector3.Y is world +Y, which is not up on the globe:"
            + " use Planet.upAt(pos, out) / FlightModel.localUp (model-space +Y: allow-list it in BannedCallsTest)";

    static final SourceScan.Rule VECTOR3_Y = SourceScan.regex(Pattern.compile("\\bVector3\\s*\\.\\s*Y\\b"));

    private static final SourceScan.Allow[] WORLD_UP_ALLOWED = {
        new SourceScan.Allow("relicrider/RelicRiderGame.java", "EllipseShapeBuilder.build(shp",
                "the shadow mesh's own normal, in model space; Basis.set(shadow.transform, sx, lu, sz, sp)"
                        + " turns it onto local up each frame"),
    };

    @Test public void noWorldUp() {
        SourceScan.assertNone(WORLD_UP, VECTOR3_Y, SourceScan.MAIN_SOURCES, WORLD_UP_ALLOWED);
    }

    @Test public void worldUpRuleCatchesVector3Y() {
        assertEquals(1, SourceScan.count(VECTOR3_Y, "up.set(Vector3.Y);"));
        assertEquals(1, SourceScan.count(VECTOR3_Y, "com.badlogic.gdx.math.Vector3.Y.cpy()"));
        assertEquals(0, SourceScan.count(VECTOR3_Y, "x.set(Vector3.Z); y = Vector3.Zero; // Vector3.Y"));
    }

    // ---- for-each over the shared target and pillar lists --------------------------------------

    /**
     * libGDX's Array hands out one cached iterator, and a second for-each over the same Array while
     * the first is running throws "#iterator() cannot be used nested". The targets and pillars are
     * walked from helpers (turretsAlive, hitsPillar, segmentHitsPillar, ...) that are called from
     * inside other walks of the same list: a pursuer spotting the player on patrol crashed the game
     * this way (fixed in d081fc7). Walk them by index.
     */
    static final String NESTED_ITERATION = "for-each over targets/pillars (a libGDX Array) throws when nested:"
            + " walk it by index (for (int i = 0; i < targets.size; i++))";

    static final SourceScan.Rule FOREACH_SHARED = SourceScan.regex(
            Pattern.compile("\\bfor\\s*\\([^;()]*:\\s*[\\w.]*\\b(?:targets|pillars)\\s*\\)"));

    @Test public void noForEachOverTargetsOrPillars() {
        SourceScan.assertNone(NESTED_ITERATION, FOREACH_SHARED, SourceScan.MAIN_SOURCES);
    }

    @Test public void forEachRuleCatchesBothLists() {
        assertEquals(1, SourceScan.count(FOREACH_SHARED, "for (Target g : targets) n++;"));
        assertEquals(1, SourceScan.count(FOREACH_SHARED, "for (SkyWorld.Pillar p : world.pillars) {"));
        assertEquals(1, SourceScan.count(FOREACH_SHARED, "if (d != null) for (Dogfight.Target g : dogfight.targets) {"));
        assertEquals(0, SourceScan.count(FOREACH_SHARED, "for (int i = 0; i < targets.size; i++) {"));
        assertEquals(0, SourceScan.count(FOREACH_SHARED, "for (Ring r : relays) r.taken = false;"));
        assertEquals(0, SourceScan.count(FOREACH_SHARED, "// never for (Target g : targets) here"));
    }
}
