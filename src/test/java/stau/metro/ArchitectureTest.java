package stau.metro;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import stau.metro.testutil.PlainTestCase;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Structural rules of the package layout, checked on the source tree (no libraries): the Kotlin integration and the
 * charts are isolated, the charts are optional content modules, the headless command has no user interface and the
 * exports do not depend on it, the plugin descriptors only name classes that exist, the forms are bound to their
 * classes and the old packages are gone.
 */
public class ArchitectureTest extends PlainTestCase {

    private static final Path MAIN_JAVA = Path.of("src/main/java");
    private static final Path TEST_JAVA = Path.of("src/test/java");
    private static final Path ROOT = Path.of("stau/metro");
    private static final String KOTLIN_PACKAGE_DIR = "stau/metro/metrics/kotlin/";
    private static final String CHARTS_PACKAGE = "stau.metro.ui.charts";
    private static final String CHARTS_PACKAGE_DIR = "stau/metro/ui/charts/";
    // The charts module of the IDE and lets-plot, which it bundles
    private static final List<String> CHARTS_LIBRARIES = List.of("com.intellij.charts", "org.jetbrains.letsPlot");
    private static final String CHARTS_LIBRARY_USER = CHARTS_PACKAGE_DIR + "PlotRenderer.java";
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Path PLUGIN_XML = RESOURCES.resolve("META-INF/plugin.xml");
    private static final Path KOTLIN_XML = RESOURCES.resolve("META-INF/stau.metro-kotlin.xml");
    // One for each place the charts module of the IDE has been: a platform module, then a module of a plugin
    private static final Set<String> CHARTS_MODULES = Set.of("stau.metro.charts.platform", "stau.metro.charts.plugin");
    private static final String GIT_MODULE = "stau.metro.git";
    private static final String VCS_MODULE = "stau.metro.vcs";
    private static final Path GIT_XML = RESOURCES.resolve(GIT_MODULE + ".xml");
    private static final Path VCS_XML = RESOURCES.resolve(VCS_MODULE + ".xml");
    private static final String GIT_PACKAGE_DIR = "stau/metro/git/";
    private static final String MCP_MODULE = "stau.metro.mcp";
    private static final Path MCP_XML = RESOURCES.resolve(MCP_MODULE + ".xml");
    private static final String MCP_PACKAGE_DIR = "stau/metro/mcp/";
    private static final String VCS_PACKAGE_DIR = "stau/metro/vcs/";
    private static final Pattern VCS_CLASS = Pattern.compile("\\bcom\\.intellij\\.(?:openapi\\.vcs|dvcs|vcsUtil)\\.");
    private static final String CLI_PACKAGE_DIR = "stau/metro/cli/";
    private static final String EXPORT_PACKAGE_DIR = "stau/metro/export/";
    private static final Pattern DESCRIPTOR_CLASS = Pattern.compile(
            "(?<![\\w-])(?:implementation|instance|factoryClass|class|interface)=\"(stau\\.metro\\.[^\"]+)\"");
    private static final Pattern PACKAGE_DECLARATION = Pattern.compile("^package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern BIND_TO_CLASS = Pattern.compile("bind-to-class=\"([^\"]+)\"");
    private static final Pattern XINCLUDE = Pattern.compile("<(\\w+:)?include\\b");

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

    // Without the charts module of the IDE the main class loader must never need a class of the charts
    public void testOnlyTheChartsPackageTouchesTheCharts() throws IOException {
        final List<String> offenders = new ArrayList<>();
        for (final Path file : files(MAIN_JAVA, ".java")) {
            final String path = MAIN_JAVA.relativize(file).toString().replace('\\', '/');
            final String text = Files.readString(file, StandardCharsets.UTF_8);
            final boolean charts = path.startsWith(CHARTS_PACKAGE_DIR);
            if (!charts && text.contains(CHARTS_PACKAGE)) {
                offenders.add(path + " uses " + CHARTS_PACKAGE);
            }
            for (final String library : CHARTS_LIBRARIES) {
                if (text.contains(library) && !path.equals(CHARTS_LIBRARY_USER)) {
                    offenders.add(path + " uses " + library);
                }
            }
        }
        assertTrue("Only " + CHARTS_PACKAGE + " may use the charts, and only PlotRenderer the charts module and "
                + "lets-plot: " + offenders, offenders.isEmpty());
    }

    // The plugin itself does not depend on the charts: they are optional content modules, and the descriptors that
    // always load name none of their classes
    public void testTheChartsAreOptionalContentModules() throws Exception {
        final Element plugin = parse(PLUGIN_XML);
        final List<String> problems = new ArrayList<>();
        for (final Element depends : children(plugin, "depends")) {
            if (depends.getTextContent().contains("charts")) {
                problems.add("plugin.xml depends on " + depends.getTextContent());
            }
        }
        for (final Element dependencies : children(plugin, "dependencies")) {
            if (hasAttributeContaining(dependencies, "charts")) {
                problems.add("plugin.xml has a dependency on the charts");
            }
        }
        if (XINCLUDE.matcher(Files.readString(PLUGIN_XML, StandardCharsets.UTF_8)).find()) {
            problems.add("plugin.xml includes another descriptor");
        }
        final List<String> modules = new ArrayList<>();
        for (final Element content : children(plugin, "content")) {
            for (final Element module : children(content, "module")) {
                final String name = module.getAttribute("name");
                if (List.of(GIT_MODULE, VCS_MODULE, MCP_MODULE).contains(name)) continue;
                modules.add(name);
                final String loading = module.getAttribute("loading");
                if (!loading.isEmpty() && !loading.equals("optional")) {
                    problems.add(name + " is loaded " + loading);
                }
                problems.addAll(chartsModuleProblems(name));
            }
        }
        for (final Path descriptor : List.of(PLUGIN_XML, KOTLIN_XML)) {
            final Matcher matcher = DESCRIPTOR_CLASS.matcher(Files.readString(descriptor, StandardCharsets.UTF_8));
            while (matcher.find()) {
                if (matcher.group(1).startsWith(CHARTS_PACKAGE + ".")) {
                    problems.add(descriptor + " names " + matcher.group(1));
                }
            }
        }
        assertEquals(CHARTS_MODULES, Set.copyOf(modules));
        assertEquals("a content module declared twice", CHARTS_MODULES.size(), modules.size());
        assertTrue("The charts must be optional content modules: " + problems, problems.isEmpty());
    }

    // The descriptor of a charts module: the charts package, a dependency on the charts module of the IDE, and only
    // classes of the charts
    private static List<String> chartsModuleProblems(final String name) throws Exception {
        final Path file = RESOURCES.resolve(name + ".xml");
        if (!Files.exists(file)) return List.of("no descriptor " + file);
        final List<String> problems = new ArrayList<>();
        final Element module = parse(file);
        if (!CHARTS_PACKAGE.equals(module.getAttribute("package"))) {
            problems.add(name + " is not the charts package");
        }
        final List<String> dependencies = new ArrayList<>();
        for (final Element element : children(module, "dependencies")) {
            for (final Element dependency : children(element, "module")) {
                dependencies.add(dependency.getAttribute("name"));
            }
            if (!children(element, "plugin").isEmpty()) {
                problems.add(name + " depends on a plugin");
            }
        }
        if (dependencies.size() != 1 || !dependencies.get(0).startsWith("intellij.charts")) {
            problems.add(name + " depends on " + dependencies + ", not on one charts module");
        }
        final Matcher matcher = DESCRIPTOR_CLASS.matcher(Files.readString(file, StandardCharsets.UTF_8));
        while (matcher.find()) {
            if (!matcher.group(1).startsWith(CHARTS_PACKAGE + ".")) {
                problems.add(name + " names " + matcher.group(1));
            }
        }
        return problems;
    }

    // The Git plugin is an optional dependency: a class outside its package that used it would fail to load, and with
    // it the plugin, when the Git plugin is disabled
    public void testOnlyGitPackageTouchesGit() throws IOException {
        final List<String> offenders = new ArrayList<>();
        for (final Path file : files(MAIN_JAVA, ".java")) {
            final String path = MAIN_JAVA.relativize(file).toString().replace('\\', '/');
            if (path.startsWith(GIT_PACKAGE_DIR)) continue;
            final String text = Files.readString(file, StandardCharsets.UTF_8);
            if (text.contains("git4idea") || text.contains("stau.metro.git")) {
                offenders.add(path);
            }
        }
        assertTrue("Only stau.metro.git may use the Git plugin: " + offenders, offenders.isEmpty());
    }

    // The version control support is optional for this plugin, as Git is. From 2026.3 on it is a plugin of its own
    public void testOnlyTheVersionControlPackagesTouchIt() throws IOException {
        final List<String> offenders = new ArrayList<>();
        for (final Path file : files(MAIN_JAVA, ".java")) {
            final String path = MAIN_JAVA.relativize(file).toString().replace('\\', '/');
            if (path.startsWith(GIT_PACKAGE_DIR) || path.startsWith(VCS_PACKAGE_DIR)) continue;
            final String text = Files.readString(file, StandardCharsets.UTF_8);
            if (VCS_CLASS.matcher(text).find() || text.contains(VCS_MODULE)) {
                offenders.add(path);
            }
        }
        assertTrue("Only stau.metro.vcs and stau.metro.git may use the version control support: " + offenders,
                offenders.isEmpty());
    }

    // An optional <depends> on the Git plugin is not enough: from 2026.3 on the IDE leaves the whole plugin out when the
    // Git plugin is disabled. A content module is left out on its own
    public void testTheGitPartIsAnOptionalContentModule() throws Exception {
        final Element plugin = parse(PLUGIN_XML);
        final List<String> depends = children(plugin, "depends").stream().map(Element::getTextContent).toList();
        assertEquals(List.of("com.intellij.java", "org.jetbrains.kotlin", "com.intellij.platform.vcs"), depends);
        assertOptionalContentModule(GIT_MODULE, GIT_XML, "Git4Idea");
    }

    public void testTheVersionControlPartIsAnOptionalContentModule() throws Exception {
        assertOptionalContentModule(VCS_MODULE, VCS_XML, "intellij.platform.vcs.impl");
    }

    // The MCP Server plugin is an optional dependency too: with it disabled, the package that uses it does not load
    public void testOnlyMcpPackageTouchesTheMcpServer() throws IOException {
        final List<String> offenders = new ArrayList<>();
        for (final Path file : files(MAIN_JAVA, ".java")) {
            final String path = MAIN_JAVA.relativize(file).toString().replace('\\', '/');
            final String text = Files.readString(file, StandardCharsets.UTF_8);
            if (!path.startsWith(MCP_PACKAGE_DIR)
                    && (text.contains("import com.intellij.mcpserver") || text.contains("import stau.metro.mcp"))) {
                offenders.add(path);
            }
        }
        assertTrue("Only stau.metro.mcp may use the MCP server: " + offenders, offenders.isEmpty());
    }

    public void testTheMcpPartIsAnOptionalContentModule() throws Exception {
        assertOptionalContentModule(MCP_MODULE, MCP_XML, "com.intellij.mcpServer");
    }

    // Declared once in plugin.xml, which names none of its classes, and with a single dependency
    private static void assertOptionalContentModule(final String name, final Path descriptor, final String dependency)
            throws Exception {
        final List<String> loading = new ArrayList<>();
        for (final Element content : children(parse(PLUGIN_XML), "content")) {
            for (final Element module : children(content, "module")) {
                if (module.getAttribute("name").equals(name)) loading.add(module.getAttribute("loading"));
            }
        }
        assertTrue("Declared once, and optional: " + loading,
                loading.equals(List.of("")) || loading.equals(List.of("optional")));
        assertFalse("The main descriptor must not name classes of " + name,
                Files.readString(PLUGIN_XML).contains("=\"" + name + "."));

        final Element module = parse(descriptor);
        assertEquals(name, module.getAttribute("package"));
        final List<String> dependencies = new ArrayList<>();
        for (final Element element : children(module, "dependencies")) {
            for (final Element each : children(element, "plugin")) dependencies.add(each.getAttribute("id"));
            for (final Element each : children(element, "module")) dependencies.add(each.getAttribute("name"));
        }
        assertEquals(List.of(dependency), dependencies);
        final List<String> classes = new ArrayList<>();
        final Matcher matcher = DESCRIPTOR_CLASS.matcher(Files.readString(descriptor));
        while (matcher.find()) classes.add(matcher.group(1));
        assertFalse("No class in " + descriptor, classes.isEmpty());
        assertTrue("Only classes of its package: " + classes,
                classes.stream().allMatch(each -> each.startsWith(name + ".")));
    }

    // The headless command runs without a user interface: it reuses the runner, the exports and the snapshots, never
    // the tool window or the actions
    public void testTheHeadlessCommandUsesNoUserInterface() throws IOException {
        final List<String> offenders = new ArrayList<>();
        final List<Path> sources = files(MAIN_JAVA.resolve(CLI_PACKAGE_DIR), ".java");
        for (final Path file : sources) {
            final String text = Files.readString(file, StandardCharsets.UTF_8);
            for (final String forbidden : List.of("stau.metro.ui", "stau.metro.action", "javax.swing")) {
                if (text.contains(forbidden)) offenders.add(MAIN_JAVA.relativize(file) + " uses " + forbidden);
            }
        }
        assertFalse("No sources in " + CLI_PACKAGE_DIR, sources.isEmpty());
        assertTrue("The headless command must not depend on the user interface: " + offenders, offenders.isEmpty());
    }

    // The exports serve the IDE and the headless command alike: the command uses them, never the other way round
    public void testTheExportsDoNotDependOnTheHeadlessCommand() throws IOException {
        final List<String> offenders = new ArrayList<>();
        final List<Path> sources = files(MAIN_JAVA.resolve(EXPORT_PACKAGE_DIR), ".java");
        for (final Path file : sources) {
            if (Files.readString(file, StandardCharsets.UTF_8).contains("stau.metro.cli")) {
                offenders.add(MAIN_JAVA.relativize(file).toString());
            }
        }
        assertFalse("No sources in " + EXPORT_PACKAGE_DIR, sources.isEmpty());
        assertTrue("The exports must not depend on the headless command: " + offenders, offenders.isEmpty());
    }

    public void testDescriptorClassesExist() throws Exception {
        final List<String> missing = new ArrayList<>();
        int found = 0;
        final List<Path> descriptors =
                new ArrayList<>(List.of(PLUGIN_XML, KOTLIN_XML, GIT_XML, VCS_XML, MCP_XML));
        for (final String module : CHARTS_MODULES) {
            descriptors.add(RESOURCES.resolve(module + ".xml"));
        }
        for (final Path descriptor : descriptors) {
            final Matcher matcher = DESCRIPTOR_CLASS.matcher(Files.readString(descriptor));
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

    private static Element parse(final Path descriptor) throws Exception {
        final Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(descriptor.toFile());
        return document.getDocumentElement();
    }

    private static List<Element> children(final Element parent, final String name) {
        final List<Element> children = new ArrayList<>();
        final NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i) instanceof Element child && child.getTagName().equals(name)) children.add(child);
        }
        return children;
    }

    private static boolean hasAttributeContaining(final Element element, final String text) {
        final NodeList nodes = element.getElementsByTagName("*");
        for (int i = 0; i < nodes.getLength(); i++) {
            final Node node = nodes.item(i);
            for (int a = 0; a < node.getAttributes().getLength(); a++) {
                if (node.getAttributes().item(a).getNodeValue().contains(text)) return true;
            }
        }
        return false;
    }

    private static List<Path> files(final Path base, final String extension) throws IOException {
        try (Stream<Path> paths = Files.walk(base)) {
            return paths.filter(p -> p.toString().endsWith(extension)).toList();
        }
    }
}
