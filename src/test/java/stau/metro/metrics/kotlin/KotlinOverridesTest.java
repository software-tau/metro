package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.platform.js.JsPlatforms;
import org.jetbrains.kotlin.idea.base.platforms.KotlinPlatformUtils;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// `method.overrides` and `method.implementations` of the Kotlin functions and accessors: the Java computation
/// applied to the method that Java sees for each row ([KotlinGraph#rowMethodOf]).
public class KotlinOverridesTest extends MetricTestCase {

    private static final String BROKEN = "\nclass Broken : Base(, Missing { fun m() { missing(; K(\n";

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

    private void assertHierarchyValues(List<PsiFile> files) {
        // exactly these rows have a value: a function of a final class, a final or private one, an abstract one (for
        // overrides) and the rows without a method have none
        assertEquals(of(
                "h.Base.work()", 2, "h.Base.hook()", 2, "h.Base.openComputed.get()", 1, "h.Base.toString()", 1,
                "h.Shape.describe()", 1, "h.Base.name.get()", 0, "h.E.f()", 0, "h.Mid.hook()", 0,
                "h.Mid.openComputed.get()", 0, "h.Mid.work()", 0, "h.Shape.label.get()", 0,
                "h.JIface.dflt", 1, "h.JRoot.jr", 1, "h.JShape.area", 0, "h.JShape.getSides", 0,
                "h.JShape.getTag", 0, "h.JShape.setTag", 0, "h.JSub.hook", 0, "h.JSub.work", 0, "o.JFar.area", 0,
                "o.JFar.getPending", 0, "o.JFar.todo", 0), calculate(MethodMetrics.NUM_OVERRIDES, files));
        assertEquals(of("h.Shape.area()", 4, "h.Mid.todo()", 2, "h.JIface.act", 1),
                calculate(MethodMetrics.NUM_IMPLEMENTATIONS, files));
    }

    public void testTheOverridesAndImplementationsOfAMixedProject() {
        assertHierarchyValues(hierarchy(""));
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertHierarchyValues(hierarchy(""));
    }

    private static Map<String, Double> withPrefix(Map<String, Double> values, String prefix) {
        final Map<String, Double> own = new LinkedHashMap<>();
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

        final Map<String, Double> overrides = calculate(MethodMetrics.NUM_OVERRIDES, files);
        assertEquals(overrides.toString(), of("Figure.area()", 1, "Figure.name.get()", 0, "Figure.scale(Int)", 1,
                "Figure.toString()", 0, "Shape.describe()", 1, "Tool.clean()", 0), withPrefix(overrides, "tk."));
        assertEquals(overrides.toString(), of("Figure.area", 1, "Figure.getName", 0, "Figure.scale", 1,
                "Figure.toString", 0, "Shape.describe", 1, "Tool.clean", 0), withPrefix(overrides, "tj."));

        final Map<String, Double> implementations = calculate(MethodMetrics.NUM_IMPLEMENTATIONS, files);
        assertEquals(implementations.toString(), of("Shape.area()", 2, "Tool.use()", 1),
                withPrefix(implementations, "tk."));
        assertEquals(implementations.toString(), of("Shape.area", 2, "Tool.use", 1, "Named.getName", 1),
                withPrefix(implementations, "tj."));
    }

    // A Kotlin class of another platform is no overrider
    public void testAKotlinOverriderOfAnotherPlatformDoesNotCount() {
        final PsiFile java = myFixture.addFileToProject("js/JA.java", "package js; public class JA { public void m() {} }");
        final PsiFile kotlin = myFixture.addFileToProject("js/K.kt", "package js\nclass KA : JA() { override fun m() {} }\n");
        final List<PsiFile> files = List.of(java, kotlin);
        assertEquals(1.0, calculate(MethodMetrics.NUM_OVERRIDES, files).get("js.JA.m"));
        KotlinPlatformUtils.setForcedTargetPlatform((KtFile) kotlin, JsPlatforms.INSTANCE.getDefaultJsPlatform());
        assertEquals(0.0, calculate(MethodMetrics.NUM_OVERRIDES, files).get("js.JA.m"));
    }

    // A file half written: no measure throws and the other rows of the file keep their value
    public void testAFileHalfWrittenThrowsNothing() {
        final List<PsiFile> files = hierarchy(BROKEN);
        for (final Metric metric : List.of(MethodMetrics.NUM_OVERRIDES, MethodMetrics.NUM_IMPLEMENTATIONS)) {
            calculate(metric, files);
        }
        final Map<String, Double> overrides = calculate(MethodMetrics.NUM_OVERRIDES, files);
        assertEquals(overrides.toString(), 2.0, overrides.get("h.Base.hook()"));
        assertEquals(overrides.toString(), 2.0, overrides.get("h.Base.work()"));
    }
}
