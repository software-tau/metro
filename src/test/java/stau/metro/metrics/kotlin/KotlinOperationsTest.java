package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/// The operations of the Kotlin classes and interfaces (`class.cso`, `class.noac`, `class.noic`, `class.nooc` and
/// `interface.iso`): the Java computation applied to the node of each row, which counts the methods that somebody
/// wrote (`ClassMembers` with [KotlinMembers#isWritten]).
public class KotlinOperationsTest extends MetricTestCase {

    private static final String BROKEN = "\nclass Broken : Base(, Missing { fun m() { missing(; K(\n";

    private static final List<Metric> METRICS = List.of(ClassMetrics.CLASS_SIZE_OPERATIONS,
            ClassMetrics.NUM_OPERATIONS_ADDED, ClassMetrics.NUM_OPERATIONS_INHERITED,
            ClassMetrics.NUM_OPERATIONS_OVERRIDDEN, InterfaceMetrics.INTERFACE_SIZE_OPERATIONS);

    private PsiFile hFile;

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
        hFile = myFixture.addFileToProject("h/H.kt", KotlinHierarchyTest.H + extraKotlin);
        files.add(hFile);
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
        assertEquals(metric.getId() + " " + values, new java.util.TreeMap<>(all), new java.util.TreeMap<>(values));
    }

    private static final String[] OTHER_CLASSES = {"h.Plain", "h.Sealed", "h.Sealed.One", "h.Sealed.Two"};

    // The values of Java are those after this task. Before, a Java class that inherits from a Kotlin one counted as
    // operations the accessors that nobody wrote: h.JSub had cso 25 and noic 22; o.JFar, 32 and 29. Java
    // does not see the constructor nor the function twice of the value class h.V: both count in its cso, and twice in
    // its noac (KotlinHiddenFunctionsTest). The
    // file class h.HKt has the top-level functions top and topPrivate as operations, all added, and nothing inherited
    private void assertHierarchyValues(List<PsiFile> files) {
        assertValues(ClassMetrics.CLASS_SIZE_OPERATIONS, files, of(
                "h.Base", 16, "h.Mid", 18, "h.Leaf", 17, "h.Base.Companion", 2, "h.Deleg", 1, "h.E", 2, "h.KImpl", 2,
                "h.KSubOfJava", 1, "h.Over", 2, "h.Single", 3, "h.V", 3,
                "h.JRoot", 2, "h.JShape", 6, "h.JSub", 14, "o.JFar", 18, "h.HKt", 2), OTHER_CLASSES);
        assertValues(ClassMetrics.NUM_OPERATIONS_ADDED, files, of(
                "h.Base", 12, "h.Base.Companion", 2, "h.Leaf", 2, "h.E", 1, "h.KImpl", 1, "h.Over", 1, "h.Single", 1,
                "h.V", 2, "h.Mid", 0, "h.Deleg", 0, "h.KSubOfJava", 0,
                "h.JRoot", 2, "h.JShape", 4, "h.JSub", 0, "o.JFar", 3, "h.HKt", 2), OTHER_CLASSES);
        assertValues(ClassMetrics.NUM_OPERATIONS_INHERITED, files, of(
                "h.Mid", 12, "h.Leaf", 13, "h.Single", 2, "h.Base", 1, "h.Base.Companion", 0, "h.Deleg", 0, "h.E", 0,
                "h.KImpl", 0, "h.KSubOfJava", 0, "h.Over", 0, "h.V", 0,
                "h.JShape", 2, "h.JSub", 11, "o.JFar", 15, "h.JRoot", 0), OTHER_CLASSES);
        assertValues(ClassMetrics.NUM_OPERATIONS_OVERRIDDEN, files, of(
                "h.Mid", 3, "h.Base", 1, "h.Leaf", 1, "h.KImpl", 1, "h.KSubOfJava", 1, "h.Base.Companion", 0,
                "h.Deleg", 0, "h.E", 0, "h.Over", 0, "h.Single", 0, "h.V", 0,
                "h.JSub", 2, "h.JRoot", 0, "h.JShape", 0, "o.JFar", 0), OTHER_CLASSES);
        assertValues(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS, files, of("h.Shape", 6, "h.Named", 1, "h.JIface", 2));
    }

    public void testTheOperationsOfAMixedProject() {
        final List<PsiFile> files = hierarchy("");
        assertHierarchyValues(files);

        // what h.Leaf inherits: not the abstract getSides, getTag and setTag of Shape, which Mid implements with
        // properties that nobody wrote accessors for
        final PsiClass leaf = node((KtFile) hFile, "Leaf");
        final TreeSet<String> inherited = new TreeSet<>();
        for (final PsiMethod method : ClassMembers.memberMethods(leaf)) {
            if (!leaf.equals(method.getContainingClass())) {
                inherited.add(method.getContainingClass().getName() + "." + method.getName());
            }
        }
        assertEquals(new TreeSet<>(List.of("Base.getName", "Shape.getLabel", "Base.ext", "Mid.getOpenComputed",
                "Mid.work", "Base.getCustom", "JRoot.jr", "Base.setCustom", "Base.getComputed", "Mid.hook",
                "Base.getExtProp", "Base.inside$light_idea_test_case", "Base.keep")), inherited);
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertHierarchyValues(hierarchy(""));
    }

    private static PsiClass node(KtFile file, String name) {
        for (final Map.Entry<PsiElement, PsiClass> entry : KotlinGraph.nodes(file).entrySet()) {
            if (entry.getKey() instanceof KtClassOrObject aClass && name.equals(aClass.getName())) {
                return entry.getValue();
            }
        }
        throw new AssertionError("no node for " + name);
    }

    private static Map<String, Double> withPrefix(Map<String, Double> values, String prefix) {
        final Map<String, Double> own = new java.util.TreeMap<>();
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
                ClassMetrics.CLASS_SIZE_OPERATIONS, of("Color", 2, "Figure", 8, "Hammer", 3, "Square", 8, "Tool", 3),
                ClassMetrics.NUM_OPERATIONS_ADDED, of("Color", 1, "Figure", 4, "Hammer", 1, "Square", 1, "Tool", 2),
                ClassMetrics.NUM_OPERATIONS_INHERITED, of("Color", 0, "Figure", 1, "Hammer", 2, "Square", 3, "Tool", 0),
                ClassMetrics.NUM_OPERATIONS_OVERRIDDEN, of("Color", 0, "Figure", 1, "Hammer", 0, "Square", 3, "Tool", 0),
                InterfaceMetrics.INTERFACE_SIZE_OPERATIONS, of("Named", 1, "Shape", 2));
        for (final Metric metric : METRICS) {
            final Map<String, Double> values = calculate(metric, files);
            final Map<String, Double> twin = new java.util.TreeMap<>(expected.get(metric));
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
        final Map<String, Double> cso = calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, files);
        assertEquals(cso.toString(), 17.0, cso.get("h.Leaf"));
        assertEquals(cso.toString(), 13.0, cso.get("h.Broken"));
        final Map<String, Double> noic = calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, files);
        assertEquals(noic.toString(), 13.0, noic.get("h.Broken"));
    }
}
