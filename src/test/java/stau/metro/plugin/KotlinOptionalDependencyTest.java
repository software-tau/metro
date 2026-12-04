package stau.metro.plugin;

import junit.framework.TestCase;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The plugin loads with the Kotlin plugin disabled: no class that the main descriptor registers, nor any class of the
 * plugin those reach, refers to a class of the Kotlin plugin ({@code org.jetbrains.kotlin.*}). Only the optional
 * descriptor {@code stau.metro-kotlin.xml}, loaded when Kotlin is enabled, may lead to them.
 * <p>
 * The check reads the compiled classes: it starts from every {@code stau.metro} class named in {@code plugin.xml} (and in
 * the descriptors it includes), follows every class of the plugin that their constant pools name (class constants, field
 * and method descriptors, generic signatures, annotations), and looks for Kotlin plugin classes among the names. It
 * covers every method, whether or not a test runs it, which loading the classes would not: the JVM resolves a reference
 * only when the code that holds it runs, and the test classpath always has the Kotlin plugin. Classes reached only
 * through reflection (a name in a string) are not followed.
 */
public class KotlinOptionalDependencyTest extends TestCase {

    private static final Path MAIN_DESCRIPTOR = Path.of("src/main/resources/META-INF/plugin.xml");
    private static final String XINCLUDE = "http://www.w3.org/2001/XInclude";
    private static final String KOTLIN_PLUGIN_ID = "org.jetbrains.kotlin";
    private static final String KOTLIN_PREFIX = "org/jetbrains/kotlin/";
    private static final String PLUGIN_PREFIX = "stau/metro/";
    private static final Pattern PLUGIN_CLASS_NAME = Pattern.compile("stau\\.metro\\.[\\w.$]+");
    /** Object types in descriptors and signatures: Lpkg/Name; or Lpkg/Name&lt;...&gt;; */
    private static final Pattern OBJECT_TYPE = Pattern.compile("L([^;<>()\\[\\s]+)[;<]");

    public void testMainDescriptorDoesNotReachKotlinPluginClasses() throws Exception {
        final Set<String> roots = new TreeSet<>();
        final Set<String> optionalKotlinDescriptors = new TreeSet<>();
        collectRoots("/META-INF/plugin.xml", Files.readAllBytes(MAIN_DESCRIPTOR), roots, optionalKotlinDescriptors);
        assertFalse("No stau.metro class found in plugin.xml", roots.isEmpty());
        assertEquals("plugin.xml should have one optional descriptor for Kotlin",
                Set.of("/META-INF/stau.metro-kotlin.xml"), optionalKotlinDescriptors);

        final Reach reach = reach(roots);
        assertTrue("Only " + reach.parents.size() + " plugin classes reached from plugin.xml: " + reach.parents.keySet(),
                reach.parents.size() > roots.size());
        assertTrue("Classes reached from plugin.xml that refer to Kotlin plugin classes, which fail to load when the "
                + "Kotlin plugin is disabled; move them behind stau.metro-kotlin.xml:\n" + reach.report(),
                reach.kotlinReferences.isEmpty());
    }

    /** The scan finds Kotlin plugin classes where there are some: in what the optional Kotlin descriptor registers. */
    public void testKotlinDescriptorReachesKotlinPluginClasses() throws Exception {
        final Set<String> roots = new TreeSet<>();
        collectRoots("/META-INF/stau.metro-kotlin.xml", resource("/META-INF/stau.metro-kotlin.xml"), roots,
                new TreeSet<>());
        assertFalse("No stau.metro class found in stau.metro-kotlin.xml", roots.isEmpty());
        assertFalse("The scan found no Kotlin plugin class behind stau.metro-kotlin.xml",
                reach(roots).kotlinReferences.isEmpty());
    }

    /**
     * Adds to {@code roots} the existing {@code stau.metro} classes named by an attribute or text of the descriptor and
     * of the descriptors it includes (xi:include, depends config-file), except the optional descriptors of the Kotlin
     * dependency, which go to {@code kotlinDescriptors}.
     */
    private static void collectRoots(final String path, final byte[] descriptor, final Set<String> roots,
                                     final Set<String> kotlinDescriptors) throws Exception {
        assertNotNull("Descriptor not found: " + path, descriptor);
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        final Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(descriptor));
        final NodeList elements = document.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            final Element element = (Element) elements.item(i);
            final String name = element.getLocalName();
            if (XINCLUDE.equals(element.getNamespaceURI()) && "include".equals(name)) {
                final String href = absolute(element.getAttribute("href"));
                collectRoots(href, resource(href), roots, kotlinDescriptors);
                continue;
            }
            if ("depends".equals(name) && !element.getAttribute("config-file").isEmpty()) {
                final String config = absolute(element.getAttribute("config-file"));
                if (KOTLIN_PLUGIN_ID.equals(element.getTextContent().trim())) {
                    kotlinDescriptors.add(config);
                } else {
                    collectRoots(config, resource(config), roots, kotlinDescriptors);
                }
                continue;
            }
            final NamedNodeMap attributes = element.getAttributes();
            for (int a = 0; a < attributes.getLength(); a++) {
                addClassNames(attributes.item(a).getNodeValue(), roots);
            }
            for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child.getNodeType() == Node.TEXT_NODE) addClassNames(child.getNodeValue(), roots);
            }
        }
    }

    private static void addClassNames(final String text, final Set<String> roots) throws IOException {
        final Matcher matcher = PLUGIN_CLASS_NAME.matcher(text);
        while (matcher.find()) {
            final String internalName = matcher.group().replace('.', '/');
            if (classFile(internalName) != null) roots.add(internalName);
        }
    }

    private static String absolute(final String descriptorPath) {
        return descriptorPath.startsWith("/") ? descriptorPath : "/META-INF/" + descriptorPath;
    }

    /** Breadth first from the roots, over the plugin's own classes. */
    private static Reach reach(final Set<String> roots) throws IOException {
        final Reach reach = new Reach();
        final Deque<String> queue = new ArrayDeque<>();
        for (final String root : roots) {
            reach.parents.put(root, null);
            queue.add(root);
        }
        while (!queue.isEmpty()) {
            final String current = queue.remove();
            final byte[] bytes = classFile(current);
            assertNotNull("Class file not found: " + current, bytes);
            for (final String referenced : referencedClasses(bytes)) {
                if (referenced.startsWith(KOTLIN_PREFIX)) {
                    reach.kotlinReferences.computeIfAbsent(current, k -> new TreeSet<>()).add(referenced);
                } else if (referenced.startsWith(PLUGIN_PREFIX) && !reach.parents.containsKey(referenced)
                        && classFile(referenced) != null) {
                    reach.parents.put(referenced, current);
                    queue.add(referenced);
                }
            }
        }
        return reach;
    }

    /**
     * The internal names of the classes a class file refers to: its class constants and the object types in its other
     * UTF-8 constants (descriptors, signatures, annotation types), leaving out the text of string literals.
     */
    private static Set<String> referencedClasses(final byte[] classFile) throws IOException {
        final DataInputStream in = new DataInputStream(new ByteArrayInputStream(classFile));
        assertEquals("Not a class file", 0xCAFEBABE, in.readInt());
        in.readUnsignedShort();
        in.readUnsignedShort();
        final int count = in.readUnsignedShort();
        final String[] utf8 = new String[count];
        final List<Integer> classIndices = new ArrayList<>();
        final Set<Integer> stringIndices = new LinkedHashSet<>();
        for (int i = 1; i < count; i++) {
            final int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> utf8[i] = in.readUTF();
                case 7 -> classIndices.add(in.readUnsignedShort());
                case 8 -> stringIndices.add(in.readUnsignedShort());
                case 16, 19, 20 -> in.readUnsignedShort();
                case 15 -> in.skipNBytes(3);
                case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipNBytes(4);
                case 5, 6 -> {
                    in.skipNBytes(8);
                    i++;
                }
                default -> throw new IOException("Unknown constant pool tag " + tag + " at " + i);
            }
        }
        final Set<String> names = new LinkedHashSet<>();
        for (final int index : classIndices) {
            final String name = utf8[index];
            if (name.startsWith("[")) {
                addObjectTypes(name, names);
            } else {
                names.add(name);
            }
        }
        for (int i = 1; i < count; i++) {
            if (utf8[i] != null && !stringIndices.contains(i)) addObjectTypes(utf8[i], names);
        }
        return names;
    }

    private static void addObjectTypes(final String descriptor, final Set<String> names) {
        final Matcher matcher = OBJECT_TYPE.matcher(descriptor);
        while (matcher.find()) names.add(matcher.group(1));
    }

    private static byte[] classFile(final String internalName) throws IOException {
        return resource("/" + internalName + ".class");
    }

    private static byte[] resource(final String path) throws IOException {
        try (InputStream in = KotlinOptionalDependencyTest.class.getResourceAsStream(path)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    private static final class Reach {
        /** Each plugin class reached, with the class it was reached from (null for a root). */
        final Map<String, String> parents = new LinkedHashMap<>();
        /** The Kotlin plugin classes named by each reached class. */
        final Map<String, Set<String>> kotlinReferences = new LinkedHashMap<>();

        String report() {
            final StringBuilder report = new StringBuilder();
            kotlinReferences.forEach((owner, kotlin) -> {
                final List<String> chain = new ArrayList<>();
                for (String c = owner; c != null; c = parents.get(c)) chain.addFirst(c.replace('/', '.'));
                report.append("  ").append(String.join(" -> ", chain)).append(" refers to ")
                        .append(kotlin.stream().map(k -> k.replace('/', '.')).toList()).append('\n');
            });
            return report.toString();
        }
    }
}
