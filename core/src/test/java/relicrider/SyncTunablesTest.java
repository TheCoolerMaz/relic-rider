package relicrider;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * assets/tunables.json may hold the designer's live, uncommitted tuning. On 2026-12-06 a
 * wholesale regeneration of it wiped that tuning, so the file is only ever changed by
 * scripts/sync_tunables.py (adds new fields with their code defaults, drops removed ones, keeps
 * every existing value) or by editing single keys; the project's Claude hook
 * (scripts/claude-hooks/guard_tunables.py) blocks whole-file writes to it. This runs the script
 * on a fixture tree, never on the real assets/tunables.json.
 */
public class SyncTunablesTest {
    @Rule public final TemporaryFolder tmp = new TemporaryFolder();

    private static final String JAVA = "package relicrider;\npublic final class Tunables {\n"
            + "    public float maxThrust = 120f;\n"
            + "    public float addedFloat = 2.5f;\n"
            + "    public int laps = 3;\n"
            + "    public int addedInt = 9;\n"
            + "    public boolean race = true;\n"
            + "    public boolean addedFlag = true;\n"
            + "}\n";

    // The designer's values differ from every code default; `gone` is a field the code dropped.
    private static final String JSON = "{\n  \"race\": false,\n  \"maxThrust\": 400,\n  \"gone\": 1.0,\n"
            + "  \"laps\": 5\n}\n";

    private static final String EXPECTED = "{\n  \"maxThrust\": 400,\n  \"addedFloat\": 2.5,\n  \"laps\": 5,\n"
            + "  \"addedInt\": 9,\n  \"race\": false,\n  \"addedFlag\": true\n}\n";

    @Test public void syncKeepsEveryExistingValue() throws Exception {
        Path root = fixture();
        Path json = root.resolve("assets/tunables.json");

        assertEquals("--check reports the missing and extra keys", 1, run(root, "--check"));
        assertEquals("--check writes nothing", JSON, read(json));

        assertEquals(0, run(root));
        assertEquals("existing values kept, new fields at their defaults, dropped field gone, code order",
                EXPECTED, read(json));

        assertEquals("now in sync", 0, run(root, "--check"));
        assertEquals(0, run(root));
        assertEquals("a second run changes nothing", EXPECTED, read(json));
    }

    @Test public void checkCatchesMissingIntAndBooleanFields() throws Exception {
        Path root = fixture();
        Path json = root.resolve("assets/tunables.json");
        assertEquals(0, run(root));
        for (String key : new String[] {"addedInt", "addedFlag"}) {
            Files.write(json, read(json).replaceAll("\n  \"" + key + "\": [^,\n]*,?", "")
                    .replace(",\n}", "\n}").getBytes(StandardCharsets.UTF_8));
            assertEquals(key + " missing", 1, run(root, "--check"));
            assertEquals(0, run(root));
            assertEquals(EXPECTED, read(json));
        }
    }

    private Path fixture() throws IOException {
        Path root = tmp.getRoot().toPath();
        Path java = root.resolve("core/src/main/java/relicrider/Tunables.java");
        Files.createDirectories(java.getParent());
        Files.write(java, JAVA.getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(root.resolve("assets"));
        Files.write(root.resolve("assets/tunables.json"), JSON.getBytes(StandardCharsets.UTF_8));
        return root;
    }

    private static int run(Path root, String... extra) throws Exception {
        String script = SourceScan.projectRoot().resolve("scripts/sync_tunables.py").toString();
        String[] cmd = new String[4 + extra.length];
        cmd[0] = "python3";
        cmd[1] = script;
        cmd[2] = "--root";
        cmd[3] = root.toString();
        System.arraycopy(extra, 0, cmd, 4, extra.length);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.to(new File(root.toFile(), "sync.log"))).start();
        return p.waitFor();
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
