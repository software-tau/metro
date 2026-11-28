package stau.metro;

import junit.framework.TestCase;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Structural rules of the package layout, checked on the source tree (no libraries): the Kotlin integration is
 * isolated, the plugin descriptors only name classes that exist, the forms are bound to their classes and the old
 * packages are gone.
 */
public class ArchitectureTest extends TestCase {

    private static final Path MAIN_JAVA = Path.of("src/main/java");
    private static final Path TEST_JAVA = Path.of("src/test/java");
    private static final Path ROOT = Path.of("stau/metro");
    private static final String KOTLIN_PACKAGE_DIR = "stau/metro/metrics/kotlin/";
    private static final Pattern DESCRIPTOR_CLASS = Pattern.compile(
            "(?<![\\w-])(?:implementation|instance|factoryClass|class|interface)=\"(stau\\.metro\\.[^\"]+)\"");
    private static final Pattern PACKAGE_DECLARATION = Pattern.compile("^package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern BIND_TO_CLASS = Pattern.compile("bind-to-class=\"([^\"]+)\"");

    public void testOnlyKotlinPackageTouchesKotlin() throws IOException {
        final List<String> offenders = new ArrayList<>();
        for (final Path file : files(MAIN_JAVA, ".java")) {
            final String path = MAIN_JAVA.relativize(file).toString().replace('\\', '/');
            if (path.startsWith(KOTLIN_PACKAGE_DIR)) continue;
            final String text = Files.readString(file, StandardCharsets.UTF_8);
            if (text.contains("org.jetbrains.kotlin") || text.contains("stau.metro.metrics.kotlin")) {
                offenders.add(path);
            }
        }
        assertTrue("Only stau.metro.metrics.kotlin may use the Kotlin plugin: " + offenders, offenders.isEmpty());
    }

    public void testDescriptorClassesExist() throws Exception {
        final List<String> missing = new ArrayList<>();
        int found = 0;
        for (final String descriptor : List.of("src/main/resources/META-INF/plugin.xml",
                "src/main/resources/META-INF/stau.metro-kotlin.xml")) {
            final Matcher matcher = DESCRIPTOR_CLASS.matcher(Files.readString(Path.of(descriptor)));
            while (matcher.find()) {
                found++;
                try {
                    Class.forName(matcher.group(1), false, ArchitectureTest.class.getClassLoader());
                } catch (final ClassNotFoundException | LinkageError e) {
                    missing.add(descriptor + ": " + matcher.group(1));
                }
            }
        }
        assertTrue("No class found in the plugin descriptors", found > 0);
        assertTrue("Classes named by a plugin descriptor cannot be loaded: " + missing, missing.isEmpty());
    }

    public void testFormsBindToTheirClass() throws IOException {
        final List<String> wrong = new ArrayList<>();
        final List<Path> forms = files(MAIN_JAVA, ".form");
        for (final Path form : forms) {
            final String path = MAIN_JAVA.relativize(form).toString().replace('\\', '/');
            final String expected = path.substring(0, path.length() - ".form".length()).replace('/', '.');
            final Matcher matcher = BIND_TO_CLASS.matcher(Files.readString(form, StandardCharsets.UTF_8));
            if (!matcher.find() || !matcher.group(1).equals(expected)) wrong.add(path + " should bind to " + expected);
        }
        assertTrue("Forms bound to another class: " + wrong, wrong.isEmpty());
    }

    public void testNoLegacyPackages() throws IOException {
        final List<String> problems = new ArrayList<>();
        for (final Path source : List.of(MAIN_JAVA, TEST_JAVA)) {
            for (final String legacy : List.of("stau/metro/stockmetrics", "stau/metro/metrics/ui")) {
                final Path dir = source.resolve(legacy);
                if (Files.exists(dir) && !files(dir, ".java").isEmpty()) problems.add("files under: " + dir);
            }
            for (final Path file : files(source, ".java")) {
                final Matcher matcher = PACKAGE_DECLARATION.matcher(Files.readString(file, StandardCharsets.UTF_8));
                if (matcher.find() && !matcher.group(1).equals(matcher.group(1).toLowerCase())) {
                    problems.add("capitals in package declaration: " + file);
                }
            }
            final Path base = source.resolve(ROOT);
            try (Stream<Path> paths = Files.walk(base)) {
                paths.filter(Files::isDirectory).forEach(dir -> {
                    final String name = dir.getFileName().toString();
                    if (!name.equals(name.toLowerCase())) problems.add("capitals in package name: " + dir);
                });
            }
        }
        assertTrue("Legacy or badly named packages: " + problems, problems.isEmpty());
    }

    private static List<Path> files(final Path base, final String extension) throws IOException {
        try (Stream<Path> paths = Files.walk(base)) {
            return paths.filter(p -> p.toString().endsWith(extension)).toList();
        }
    }
}
