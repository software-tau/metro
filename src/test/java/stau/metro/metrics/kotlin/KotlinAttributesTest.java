package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// The attributes of the Kotlin classes and interfaces (`class.naac`, `class.naic`, `class.csa`, `class.csoa`,
/// `interface.isa` and `interface.isoa`): the attributes of the tree plus what the node of the class inherits.
public class KotlinAttributesTest extends MetricTestCase {

    private static final List<Metric> METRICS = List.of(ClassMetrics.NUM_ATTRIBUTES_ADDED,
            ClassMetrics.NUM_ATTRIBUTES_INHERITED, ClassMetrics.CLASS_SIZE_ATTRIBUTES,
            ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES, InterfaceMetrics.INTERFACE_SIZE_ATTRIBUTES,
            InterfaceMetrics.INTERFACE_SIZE_OPERATIONS_ATTRIBUTES);

    private static final String BROKEN = "\nclass Broken : Base(, Missing { fun m() { missing(; K(\n";

    // Off the EDT, where the compiler can be asked what a member overrides
    @Override
    protected Map<String, Double> calculate(Metric metric, List<PsiFile> files) {
        return KotlinFixtures.inBackground(() -> super.calculate(metric, files));
    }

    private List<PsiFile> hierarchy(String extraKotlin) {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("h/JRoot.java", """
                package h;
                public class JRoot { public void jr() {} protected int jf; private int jp; public static int JS; public static void js() {} }
                """));
        files.add(myFixture.addFileToProject("h/JIface.java",
                "package h;\npublic interface JIface { void act(); default void dflt() {} int CONST = 1; }\n"));
        files.add(myFixture.addFileToProject("h/H.kt", KotlinHierarchyTest.H + extraKotlin));
        files.add(myFixture.addFileToProject("h/JSub.java", """
                package h;
                public class JSub extends Base { public JSub() { super(1, 2, 3); } @Override public void work() {} @Override protected void hook() {} }
                """));
        files.add(myFixture.addFileToProject("h/JShape.java", """
                package h;
                public class JShape implements Shape { public double area() { return 1; } public int getSides() { return 1; }
                    public String getTag() { return ""; } public void setTag(String t) {} }
                """));
        files.add(myFixture.addFileToProject("o/JFar.java", """
                package o;
                public class JFar extends h.Mid { public double area() { return 1; } public int getPending() { return 1; } public void todo() {} }
                """));
        return files;
    }

    private static Map<String, Double> of(Object... keysAndValues) {
        final Map<String, Double> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], ((Number) keysAndValues[i + 1]).doubleValue());
        }
        return map;
    }

    /// The values of the metric: exactly the listed rows, and 0 for each of `zero`.
    private void assertValues(Metric metric, List<PsiFile> files, Map<String, Double> expected, String... zero) {
        final Map<String, Double> all = new LinkedHashMap<>(expected);
        for (final String key : zero) {
            all.put(key, 0.0);
        }
        final Map<String, Double> values = calculate(metric, files);
        assertEquals(metric.getId() + " " + values, new TreeMap<>(all), new TreeMap<>(values));
    }

    private void assertHierarchyValues(List<PsiFile> files) {
        assertValues(ClassMetrics.NUM_ATTRIBUTES_ADDED, files, of(
                "h.Base", 10, "h.Mid", 4, "h.Single", 4, "h.E", 3, "h.Leaf", 3, "h.Base.Companion", 2, "h.Over", 2,
                "h.V", 1, "h.JRoot", 3),
                "h.Deleg", "h.KImpl", "h.KSubOfJava", "h.Plain", "h.Sealed", "h.Sealed.One", "h.Sealed.Two",
                "h.JShape", "h.JSub", "o.JFar");
        assertValues(ClassMetrics.NUM_ATTRIBUTES_INHERITED, files, of(
                "h.Leaf", 16, "h.Mid", 12, "h.Base", 2, "h.KSubOfJava", 2, "h.JSub", 12, "o.JFar", 16),
                "h.Base.Companion", "h.Deleg", "h.E", "h.KImpl", "h.Over", "h.Plain", "h.Sealed", "h.Sealed.One",
                "h.Sealed.Two", "h.Single", "h.V", "h.JRoot", "h.JShape");
        assertValues(ClassMetrics.CLASS_SIZE_ATTRIBUTES, files, of(
                "h.Leaf", 19, "h.Mid", 16, "h.Base", 12, "h.Single", 4, "h.E", 3, "h.Base.Companion", 2,
                "h.KSubOfJava", 2, "h.Over", 2, "h.V", 1, "h.JRoot", 3, "h.JSub", 12, "o.JFar", 16),
                "h.Deleg", "h.KImpl", "h.Plain", "h.Sealed", "h.Sealed.One", "h.Sealed.Two", "h.JShape");
        // h.V: its attribute and three operations, getName, and its constructor and twice, which Java does not see
        assertValues(ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES, files, of(
                "h.Leaf", 36, "h.Mid", 34, "h.Base", 28, "h.Single", 7, "h.E", 5, "h.Base.Companion", 4,
                "h.Over", 4, "h.KSubOfJava", 3, "h.KImpl", 2, "h.V", 4, "h.Deleg", 1, "h.JRoot", 5, "h.JShape", 6,
                "h.JSub", 26, "o.JFar", 34),
                "h.Plain", "h.Sealed", "h.Sealed.One", "h.Sealed.Two");
        assertValues(InterfaceMetrics.INTERFACE_SIZE_ATTRIBUTES, files, of("h.JIface", 1), "h.Shape", "h.Named");
        assertValues(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS_ATTRIBUTES, files,
                of("h.Shape", 6, "h.Named", 1, "h.JIface", 3));
    }

    public void testTheAttributesOfAMixedProject() {
        assertHierarchyValues(hierarchy(""));
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertHierarchyValues(hierarchy(""));
    }

    private static Map<String, Double> withPrefix(Map<String, Double> values, String prefix) {
        final Map<String, Double> own = new TreeMap<>();
        for (final Map.Entry<String, Double> entry : values.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                own.put(entry.getKey().substring(prefix.length()), entry.getValue());
            }
        }
        return own;
    }

    // The values of the table of the twin fixture: the same in Kotlin (tk) and in Java (tj)
    public void testTwinClassesGiveTheSameValuesInKotlinAndInJava() {
        final List<PsiFile> files = KotlinHierarchyTest.twinFiles(myFixture);
        final Map<Metric, Map<String, Double>> expected = Map.of(
                ClassMetrics.NUM_ATTRIBUTES_ADDED, of("Color", 3, "Figure", 3, "Square", 1, "Hammer", 0, "Tool", 0),
                ClassMetrics.NUM_ATTRIBUTES_INHERITED,
                of("Color", 0, "Figure", 0, "Square", 3, "Hammer", 0, "Tool", 0),
                ClassMetrics.CLASS_SIZE_ATTRIBUTES, of("Color", 3, "Figure", 3, "Square", 4, "Hammer", 0, "Tool", 0),
                ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES,
                of("Color", 5, "Figure", 11, "Hammer", 3, "Square", 12, "Tool", 3),
                InterfaceMetrics.INTERFACE_SIZE_ATTRIBUTES, of("Named", 0, "Shape", 0),
                InterfaceMetrics.INTERFACE_SIZE_OPERATIONS_ATTRIBUTES, of("Named", 1, "Shape", 2));
        for (final Metric metric : METRICS) {
            final Map<String, Double> values = calculate(metric, files);
            final Map<String, Double> twin = new TreeMap<>(expected.get(metric));
            assertEquals(metric.getId() + " " + values, twin, withPrefix(values, "tk."));
            assertEquals(metric.getId() + " " + values, twin, withPrefix(values, "tj."));
        }
    }

    // A file half written: no measure throws, and the other rows of the file keep their value
    public void testAFileHalfWrittenThrowsNothing() {
        final List<PsiFile> files = hierarchy(BROKEN);
        for (final Metric metric : METRICS) {
            calculate(metric, files);
        }
        final Map<String, Double> naac = calculate(ClassMetrics.NUM_ATTRIBUTES_ADDED, files);
        assertEquals(naac.toString(), 3.0, naac.get("h.Leaf"));
        final Map<String, Double> csa = calculate(ClassMetrics.CLASS_SIZE_ATTRIBUTES, files);
        assertEquals(csa.toString(), 19.0, csa.get("h.Leaf"));
    }
}
