package relicrider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.Test;

/**
 * Words the game shows the player (every string literal in the main sources: HUD labels, flashes,
 * level intros). The rider is on a hoverboard, not a ship (designer, 2026-12-09): her damage is
 * "health", never "hull". The pursuers' hull is their body's shape in code and comments only.
 */
public class WordingTest {

    private static final Pattern LITERAL = Pattern.compile("\"(?:[^\"\\\\\\n]|\\\\.)*\"");
    private static final Pattern SHIP_WORDS = Pattern.compile("(?i)\\bhull");

    static List<String> shipWords(String source) {
        List<String> hits = new ArrayList<>();
        Matcher m = LITERAL.matcher(source);
        while (m.find()) if (SHIP_WORDS.matcher(m.group()).find()) hits.add(m.group());
        return hits;
    }

    @Test public void noShipWordsInPlayerText() throws IOException {
        List<String> hits = new ArrayList<>();
        int scanned = 0;
        for (String root : SourceScan.MAIN_SOURCES) {
            Path dir = SourceScan.projectRoot().resolve(root);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path f : files.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList())) {
                    scanned++;
                    for (String s : shipWords(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)))
                        hits.add(f.getFileName() + ": " + s);
                }
            }
        }
        assertTrue("found the game's sources", scanned > 20);
        assertTrue("say health, not hull (a hoverboard, not a ship): " + hits, hits.isEmpty());
    }

    @Test public void ruleCatchesLiteralsOnly() {
        assertEquals(1, shipWords("flash(\"Hull full\"); // the hull").size());
        assertEquals(0, shipWords("float hullW = Pursuer.HULL_W; // the hull's width").size());
        assertEquals(0, shipWords("flash(\"Health full\");").size());
    }
}
