package stau.metro.changes;

import com.intellij.openapi.application.ReadAction;
import com.intellij.psi.PsiFile;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/// The same text has the same values in a file of the project and in a copy in memory, for every metric that is
/// compared. The corpus is the Java code of the plugin and the Java and Kotlin samples of its tests, which are about
/// every construct that some metric counts.
public class TextCopyTest extends ChangesFixture {

    private static final Pattern SAMPLE = Pattern.compile("\"\"\"\\n(.*?)\"\"\"", Pattern.DOTALL);
    private static final Path MAIN = Path.of("src/main/java");

    public void testACopyHasTheValuesOfTheFile() throws IOException {
        final Map<String, String> corpus = new LinkedHashMap<>();
        for (final Path file : javaFiles(MAIN.resolve("stau/metro/run"))) {
            corpus.put(MAIN.relativize(file).toString(), Files.readString(file));
        }
        int samples = 0;
        for (final Path file : javaFiles(Path.of("src/test/java/stau/metro"))) {
            final Matcher matcher = SAMPLE.matcher(Files.readString(file));
            while (matcher.find()) {
                final String text = matcher.group(1).stripIndent();
                if (!text.contains("%s") && (text.contains("class ") || text.contains("fun "))) {
                    corpus.put("sample" + samples++ + "/Sample" + (text.contains("fun ") ? ".kt" : ".java"), text);
                }
            }
        }
        final Map<String, Integer> compared = new TreeMap<>();
        final List<String> different = new ArrayList<>();
        for (final Map.Entry<String, String> each : corpus.entrySet()) {
            final PsiFile file = myFixture.addFileToProject(each.getKey(), each.getValue());
            final Map<String, String> real = inBackground(() -> ReadAction.computeBlocking(() -> valuesOf(file)));
            final Map<String, String> copy = inBackground(() -> ReadAction.computeBlocking(
                    () -> valuesOf(TextCopy.of(getProject(), file.getName(), file.getText(), file))));
            if (!real.equals(copy)) {
                real.entrySet().stream().filter(value -> !value.getValue().equals(copy.get(value.getKey())))
                        .forEach(value -> different.add(each.getKey() + " " + value + " " + copy.get(value.getKey())));
                assertEquals(each.getKey(), real.keySet(), copy.keySet());
            }
            compared.merge(file.getLanguage().getID(), real.size(), Integer::sum);
        }
        assertEquals(List.of(), different);
        assertTrue(compared.toString(), compared.get("JAVA") > 10_000 && compared.get("kotlin") > 10_000);
    }

    private static List<Path> javaFiles(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(file -> file.toString().endsWith(".java")).sorted().toList();
        }
    }

    private static Map<String, String> valuesOf(PsiFile file) {
        final Map<String, String> values = new TreeMap<>();
        for (final MeasuredElement element : FileMetrics.of(file, true).elements()) {
            for (final LiveValue value : element.values()) {
                if (ComparableMetrics.contains(value.metric())) {
                    values.put(element.key() + "@" + element.offset() + " " + value.metric().getId(),
                            String.valueOf(value.value()));
                }
            }
        }
        return values;
    }

    public void testAFileOfAnotherLanguageIsNotMeasured() {
        assertFalse(inBackground(() -> ReadAction.computeBlocking(
                () -> FileMetrics.measures(TextCopy.of(getProject(), "notes.txt", "class A {}", null)))));
    }
}
