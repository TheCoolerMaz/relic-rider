package relicrider;

import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Source-scan checks: a banned pattern, the source folders it applies to, an allow-list of
 * reviewed exceptions (each with its reason) and the message that names the fix. Comments and
 * string literals are blanked before matching, so prose explaining a ban never trips it.
 * An allow-list entry that no longer matches anything fails too, so the list can't go stale.
 */
final class SourceScan {

    /** Every hand-written source root of the game (core, desktop launcher, web launcher). */
    static final List<String> MAIN_SOURCES = Arrays.asList(
            "core/src/main/java", "lwjgl3/src/main/java", "teavm/src/main/java");

    /** Finds the offsets of violations in one file whose comments and strings are blanked. */
    interface Rule {
        List<Integer> find(String code);
    }

    /** A reviewed exception: a hit in a file ending with `file` on a line containing `line`. */
    static final class Allow {
        final String file, line, reason;

        Allow(String file, String line, String reason) {
            this.file = file;
            this.line = line;
            this.reason = reason;
        }
    }

    private SourceScan() {}

    static Rule regex(Pattern p) {
        return code -> {
            List<Integer> at = new ArrayList<>();
            Matcher m = p.matcher(code);
            while (m.find()) at.add(m.start());
            return at;
        };
    }

    /** Fails with `message` and every hit (path:line: source) not covered by `allow`. */
    static void assertNone(String message, Rule rule, List<String> roots, Allow... allow) {
        List<String> hits = new ArrayList<>();
        boolean[] used = new boolean[allow.length];
        Path root = projectRoot();
        for (String dir : roots) {
            Path base = root.resolve(dir);
            if (!Files.isDirectory(base)) continue;
            List<Path> files;
            try (Stream<Path> walk = Files.walk(base)) {
                files = walk.filter(p -> p.toString().endsWith(".java")).sorted().collect(Collectors.toList());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            for (Path file : files) {
                String name = root.relativize(file).toString().replace('\\', '/');
                String src = read(file);
                String[] lines = src.split("\n", -1);
                for (int offset : rule.find(blankCommentsAndStrings(src))) {
                    int lineNo = lineOf(src, offset);
                    String line = lines[lineNo - 1];
                    int a = allowed(name, line, allow);
                    if (a >= 0) used[a] = true;
                    else hits.add(name + ":" + lineNo + ": " + line.trim());
                }
            }
        }
        for (int i = 0; i < allow.length; i++) {
            if (!used[i]) hits.add("stale allow-list entry (nothing matches it any more, remove it): "
                    + allow[i].file + " / " + allow[i].line);
        }
        if (!hits.isEmpty()) fail(message + "\n  " + String.join("\n  ", hits));
    }

    /** Hits of `rule` in a snippet, for the checks' own tests. */
    static int count(Rule rule, String snippet) {
        return rule.find(blankCommentsAndStrings(snippet)).size();
    }

    private static int allowed(String name, String line, Allow[] allow) {
        for (int i = 0; i < allow.length; i++) {
            if (name.endsWith(allow[i].file) && line.contains(allow[i].line)) return i;
        }
        return -1;
    }

    /** The repository root: the nearest folder up from the test's working dir with settings.gradle. */
    static Path projectRoot() {
        Path p = Paths.get("").toAbsolutePath();
        while (p != null && !Files.exists(p.resolve("settings.gradle"))) p = p.getParent();
        if (p == null) throw new IllegalStateException("no settings.gradle above " + Paths.get("").toAbsolutePath());
        return p;
    }

    static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int lineOf(String src, int offset) {
        int n = 1;
        for (int i = 0; i < offset; i++) if (src.charAt(i) == '\n') n++;
        return n;
    }

    /** Replaces comments and string/char literal contents with spaces, keeping line breaks and offsets. */
    static String blankCommentsAndStrings(String src) {
        StringBuilder out = new StringBuilder(src);
        int i = 0, n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            char next = i + 1 < n ? src.charAt(i + 1) : 0;
            if (c == '/' && next == '/') {
                while (i < n && src.charAt(i) != '\n') out.setCharAt(i++, ' ');
            } else if (c == '/' && next == '*') {
                int end = src.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                for (; i < end; i++) if (src.charAt(i) != '\n') out.setCharAt(i, ' ');
            } else if (c == '"' || c == '\'') {
                i++;
                while (i < n && src.charAt(i) != c && src.charAt(i) != '\n') {
                    if (src.charAt(i) == '\\' && i + 1 < n) out.setCharAt(i++, ' ');
                    out.setCharAt(i++, ' ');
                }
                i++;
            } else {
                i++;
            }
        }
        return out.toString();
    }
}
