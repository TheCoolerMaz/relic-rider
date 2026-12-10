package relicrider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.Test;

/**
 * The briefs (`*-brief.md` at the root) hold no TODO placeholders. A "Playtest notes: TODO" or
 * "Decision: TODO" reads as a fact to the next session: on 2026-12-10 a survey reported the race,
 * endless run, dogfight and campaign as never playtested from those lines, while the designer had
 * been playing all of them. Write what is known (who played it, what was decided) or leave the
 * section out.
 */
public class BriefsTest {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\bTODO\\b");

    static List<String> placeholders(String name, String text) {
        List<String> hits = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++)
            if (PLACEHOLDER.matcher(lines[i]).find()) hits.add(name + ":" + (i + 1) + ": " + lines[i].trim());
        return hits;
    }

    @Test public void briefsHoldNoTodoPlaceholders() throws IOException {
        List<String> hits = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> files = Files.list(SourceScan.projectRoot())) {
            for (Path f : files.filter(p -> p.getFileName().toString().endsWith("-brief.md")).collect(Collectors.toList())) {
                scanned++;
                hits.addAll(placeholders(f.getFileName().toString(), new String(Files.readAllBytes(f), StandardCharsets.UTF_8)));
            }
        }
        assertTrue("found the briefs", scanned >= 5);
        assertTrue("a TODO in a brief reads as 'not done' to the next session: write what is known "
                + "(who played it, what was decided) or drop the section: " + hits, hits.isEmpty());
    }

    @Test public void ruleCatchesPlaceholdersOnly() {
        assertEquals(2, placeholders("x", "## Playtest notes\n\nTODO\n\nDecision: TODO\n").size());
        assertEquals(0, placeholders("x", "## Decision\n\nDecision: keep (designer).\nTODOS are fine\n").size());
    }
}
