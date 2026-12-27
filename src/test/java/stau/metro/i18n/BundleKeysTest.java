package stau.metro.i18n;

import junit.framework.TestCase;
import stau.metro.testutil.BundleFiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The code and the bundle of the interface name the same keys: a key that is renamed in only one of the two shows as
 * "!key!" where the text should be, and nothing else fails until somebody opens that window. Checked on the sources, as
 * text: what a call to a bundle asks for, any other string that looks like a key, as those that a helper gets, and the
 * plugin descriptors.
 */
public class BundleKeysTest extends TestCase {

    private static final Path MAIN_JAVA = Path.of("src/main/java");
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Set<String> KEYS = BundleFiles.properties("MetroBundle", null).stringPropertyNames();
    // The calls whose first argument is a key, and the bundle that has it
    private static final Pattern CALL =
            Pattern.compile("\\b(?:(Metro|MetricHelp|MetricNames)Bundle\\.(?:message|messagePointer|english)"
                    + "|HtmlReport\\.text)\\(");
    private static final Pattern LITERAL = Pattern.compile("\"((?:\\\\.|[^\"\\\\\n])*)\"");
    private static final Pattern COMMENT = Pattern.compile("^\\s*(?://|\\*|/\\*).*$", Pattern.MULTILINE);
    private static final Pattern KEY_SHAPE = Pattern.compile("[A-Za-z][\\w-]*(?:\\.[\\w<>-]+)+");
    // Strings that look like a key of the bundle and are something else. Add yours here if the test asks for it
    private static final Set<String> NOT_KEYS = Set.of(
            // the names of files, and of an IDE option
            "metrics.yml", "settings.gradle", "settings.gradle.kts", "project.open.type",
            // the names of the keyboard actions of the map, and of a property of Swing
            "map.enter", "map.out", "map.first", "map.last", "map.select", "html.disable");
    // Strings that end in a dot and are not the start of the keys that they look like: that of the texts of any action,
    // when only those of the descriptors count, and that of the names of the keyboard actions of the map
    private static final Set<String> NOT_STARTS = Set.of("action.", "map.");
    private static final Pattern DESCRIPTOR_KEY = Pattern.compile("\\b(?:key|\\w+Key)=\"([^\"]+)\"");
    private static final Pattern DESCRIPTOR_ACTION =
            Pattern.compile("<(action|group|toolWindow)\\b[^>]*?\\bid=\"([^\"]+)\"[^>]*>");

    public void testTheCodeNamesOnlyKeysThatExist() throws IOException {
        final Map<String, String> missing = new TreeMap<>();
        for (Path file : files(MAIN_JAVA, ".java")) {
            final String code = code(file);
            final Matcher call = CALL.matcher(code);
            while (call.find()) {
                final String bundle = call.group(1) == null ? "Metro" : call.group(1);
                final Set<String> keys = bundle.equals("Metro") ? KEYS
                        : BundleFiles.properties(bundle + "Bundle", null).stringPropertyNames();
                for (String key : keysAskedFor(code, call.end())) {
                    if (key.endsWith(".") ? keys.stream().noneMatch(each -> each.startsWith(key))
                            : !keys.contains(key)) {
                        missing.put(key, file.getFileName().toString());
                    }
                }
            }
        }
        assertEquals("Texts that the code asks for and the bundles do not have. Was the key renamed?", Map.of(),
                missing);
    }

    // A helper gets the key as any other string, in a constant or in a variable. What looks like a key of the bundle,
    // from its first word on, is one or is in the list of what is not
    public void testWhatLooksLikeAKeyIsOne() throws IOException {
        final Set<String> firstWords = new HashSet<>();
        KEYS.forEach(key -> firstWords.add(firstWord(key)));
        final Set<String> ofMetrics = new HashSet<>();
        for (String bundle : List.of("MetricNamesBundle", "MetricHelpBundle")) {
            for (String key : BundleFiles.properties(bundle, null).stringPropertyNames()) {
                ofMetrics.add(key);
                // "method.cc.name" is the text of the metric "method.cc"
                ofMetrics.add(key.substring(0, Math.max(0, key.lastIndexOf('.'))));
            }
        }
        final Map<String, String> unknown = new TreeMap<>();
        for (Path file : files(MAIN_JAVA, ".java")) {
            for (String text : literals(code(file))) {
                if (KEY_SHAPE.matcher(text).matches() && firstWords.contains(firstWord(text)) && !KEYS.contains(text)
                        && !ofMetrics.contains(text) && !NOT_KEYS.contains(text)) {
                    unknown.put(text, file.getFileName().toString());
                }
            }
        }
        assertEquals("Strings that look like a key that MetroBundle does not have. If one is not a key, add it to "
                + "NOT_KEYS", Map.of(), unknown);
    }

    public void testTheDescriptorsNameOnlyKeysThatExist() throws IOException {
        final Map<String, String> missing = new TreeMap<>();
        for (Path file : files(RESOURCES, ".xml")) {
            keysOfDescriptor(file).stream().filter(key -> !KEYS.contains(key))
                    .forEach(key -> missing.put(key, file.getFileName().toString()));
        }
        assertEquals("Texts that the plugin descriptors ask for and MetroBundle does not have", Map.of(), missing);
    }

    // A key is used when a string of the code or a descriptor has it whole, or a string that ends in a dot has its
    // start, as "smell." for the texts of the design smells
    public void testEveryTextIsUsed() throws IOException {
        final Set<String> unused = new TreeSet<>(KEYS);
        for (Path file : files(RESOURCES, ".xml")) {
            unused.removeAll(keysOfDescriptor(file));
        }
        for (Path file : files(MAIN_JAVA, ".java")) {
            for (String text : literals(code(file))) {
                unused.remove(text);
                if (text.length() > 1 && text.endsWith(".") && !NOT_STARTS.contains(text)) {
                    unused.removeIf(key -> key.startsWith(text));
                }
            }
        }
        assertEquals("Texts of MetroBundle that nothing shows. Delete them in both languages", Set.of(), unused);
    }

    private static String firstWord(String key) {
        return key.substring(0, key.indexOf('.') < 0 ? key.length() : key.indexOf('.'));
    }

    // The keys that a descriptor gives to its extensions and those that the platform looks for by the id of an action,
    // a group or a tool window
    private static Set<String> keysOfDescriptor(Path file) throws IOException {
        final String text = Files.readString(file, StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "");
        final Set<String> keys = new TreeSet<>();
        final Matcher key = DESCRIPTOR_KEY.matcher(text);
        while (key.find()) {
            keys.add(key.group(1));
        }
        final Matcher action = DESCRIPTOR_ACTION.matcher(text);
        while (action.find()) {
            if (action.group(1).equals("toolWindow")) {
                keys.add("toolwindow.stripe." + action.group(2));
            } else if (!action.group().contains(" text=") && isShown(action)) {
                keys.add(action.group(1) + '.' + action.group(2) + ".text");
                keys.add(action.group(1) + '.' + action.group(2) + ".description");
            }
        }
        return keys;
    }

    // A group that opens no menu only puts its actions together, and nobody sees its name
    private static boolean isShown(Matcher declaration) {
        return !declaration.group(1).equals("group") || declaration.group().contains("popup=\"true\"");
    }

    // The strings of the first argument of a call that starts there, but those of the calls inside it: with "a ? b : c"
    // and a switch, the keys it can be; one that another string follows, only if it ends in a dot, as the start of a
    // key
    private static List<String> keysAskedFor(String code, int start) {
        final List<String> keys = new ArrayList<>();
        final List<Boolean> calls = new ArrayList<>();
        int at = start;
        while (at < code.length()) {
            final char c = code.charAt(at);
            if (c == '"') {
                final Matcher literal = LITERAL.matcher(code).region(at, code.length());
                if (!literal.lookingAt()) {
                    return keys;   // a text block, which is not a key
                }
                final String before = code.substring(start, at).stripTrailing();
                final String after = code.substring(literal.end(), Math.min(code.length(), literal.end() + 80))
                        .stripLeading();
                if (!calls.contains(true) && !before.endsWith("+")
                        && (!after.startsWith("+") || literal.group(1).endsWith("."))) {
                    keys.add(literal.group(1));
                }
                at = literal.end();
                continue;
            }
            if (c == '(' || c == '{' || c == '[') {
                final String before = code.substring(start, at);
                calls.add(c == '(' && !before.isEmpty()
                        && Character.isJavaIdentifierPart(before.charAt(before.length() - 1)));
            } else if (c == ')' || c == '}' || c == ']') {
                if (calls.isEmpty()) {
                    return keys;
                }
                calls.removeLast();
            } else if (c == ',' && calls.isEmpty()) {
                return keys;
            }
            at++;
        }
        return keys;
    }

    private static List<String> literals(String code) {
        return LITERAL.matcher(code).results().map(literal -> literal.group(1)).toList();
    }

    private static String code(Path file) throws IOException {
        return COMMENT.matcher(Files.readString(file, StandardCharsets.UTF_8)).replaceAll("");
    }

    private static List<Path> files(Path base, String extension) throws IOException {
        try (Stream<Path> paths = Files.walk(base)) {
            return paths.filter(path -> path.toString().endsWith(extension)).sorted().toList();
        }
    }
}
