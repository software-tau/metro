package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.idea.base.platforms.KotlinPlatformUtils;
import org.jetbrains.kotlin.platform.js.JsPlatforms;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The factors of the project over the Kotlin classes (`project.mif`, `project.pf`, `project.mhf`, `project.ahf` and
/// `project.aif`): each class of the graph of each Kotlin file counts once in the run, as each Java class does
/// ("Factores del proyecto").
public class KotlinProjectFactorsTest extends MetricTestCase {

    private List<PsiFile> hierarchy() {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("h/JRoot.java", """
                package h;
                public class JRoot { public void jr() {} protected int jf; private int jp; public static int JS; public static void js() {} }
                """));
        files.add(myFixture.addFileToProject("h/JIface.java",
                "package h;\npublic interface JIface { void act(); default void dflt() {} int CONST = 1; }\n"));
        files.add(myFixture.addFileToProject("h/H.kt", KotlinHierarchyTest.H));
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

    /// The numerator and the denominator of the factor, as `n/d`.
    private String factor(Metric metric, List<PsiFile> files) {
        final String[] recorded = {null};
        final ResultSink sink = new ResultSink() {
            @Override
            public void record(@NotNull Metric m, @NotNull Object element, double value) {
                throw new AssertionError("a plain value for " + element);
            }

            @Override
            public void record(@NotNull Metric m, @NotNull Object element, double numerator, double denominator) {
                assertTrue(String.valueOf(element), element instanceof Project);
                recorded[0] = (long) numerator + "/" + (long) denominator;
            }

            @Override
            public void record(@NotNull Metric m, @NotNull String key, @NotNull PsiElement element,
                               double numerator, double denominator) {
                throw new AssertionError("a row for " + key);
            }
        };
        final MetricPass pass = MetricPass.of(metric);
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        pass.prepare(context);
        pass.begin(sink, context);
        for (final PsiFile file : files) {
            pass.processFile(file, FileElements.of(file));
        }
        pass.end();
        return recorded[0];
    }

    private void assertFactors(String mif, String pf, List<PsiFile> files) {
        assertEquals(mif, factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, files));
        assertEquals(pf, factor(ProjectMetrics.POLYMORPHISM_FACTOR, files));
    }

    private void assertHidingAndAttributeFactors(String mhf, String ahf, String aif, List<PsiFile> files) {
        assertEquals(mhf, factor(ProjectMetrics.METHOD_HIDING_FACTOR, files));
        assertEquals(ahf, factor(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, files));
        assertEquals(aif, factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, files));
    }

    private void assertTableValues() {
        final List<PsiFile> twin = KotlinHierarchyTest.twinFiles(myFixture);
        final List<PsiFile> kotlin = List.of(twin.getFirst());
        final List<PsiFile> java = twin.subList(1, twin.size());
        assertFactors("6/27", "6/10", kotlin);
        assertFactors("6/27", "6/10", java);
        assertHidingAndAttributeFactors("6/126", "6/42", "2/9", kotlin);
        assertHidingAndAttributeFactors("6/126", "6/42", "2/9", java);
        final List<PsiFile> hierarchy = hierarchy();
        assertFactors("63/122", "21/65", hierarchy);
        assertHidingAndAttributeFactors("70/1357", "46/782", "41/75", hierarchy);
    }

    public void testTheFactorsOfTheTwinAndTheHierarchy() {
        assertTableValues();
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertTableValues();
    }

    // The file class of a multifile class counts once; the private function of such a file has no method Java sees
    public void testAMultifileClassCountsOnce() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("mf/A.kt", "@file:JvmMultifileClass\n@file:JvmName(\"Multi\")\npackage mf\n"
                        + "fun a() {}\nval pa = 1\nprivate fun hidden() {}"),
                myFixture.addFileToProject("mf/B.kt", "@file:JvmMultifileClass\n@file:JvmName(\"Multi\")\npackage mf\n"
                        + "fun b() {}\nval pb = 2\nclass Real { fun r() {} }"));
        assertFactors("0/3", "0/0", files);
        // the top-level attributes of both files, once each
        assertHidingAndAttributeFactors("0/3", "0/2", "0/2", files);
    }

    // The parameters of an annotation class are methods, as the members of a Java annotation (I1 of the review)
    public void testTheParametersOfAnAnnotationClassAreMethods() {
        final List<PsiFile> kotlin = List.of(myFixture.addFileToProject("an/An.kt",
                "package an\nannotation class An(val x: Int, val y: String)\nclass P\n"));
        final List<PsiFile> java = List.of(
                myFixture.addFileToProject("aj/An.java", "package aj; public @interface An { int x(); String y(); }"),
                myFixture.addFileToProject("aj/P.java", "package aj; class P { }"));
        assertEquals("0/2", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, java));
        assertHidingAndAttributeFactors("0/2", "0/0", "0/0", java);
        assertEquals("0/2", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, kotlin));
        assertHidingAndAttributeFactors("0/2", "0/0", "0/0", kotlin);
    }

    // A Kotlin class of another platform is no subclass
    public void testAKotlinClassOfAnotherPlatformIsNoSubclass() {
        final PsiFile java = myFixture.addFileToProject("js/JA.java", "package js; public class JA { public void m() {} }");
        final PsiFile kotlin = myFixture.addFileToProject("js/K.kt", "package js\nclass KA : JA() { override fun m() {} }\n");
        final List<PsiFile> files = List.of(java, kotlin);
        assertEquals("1/1", factor(ProjectMetrics.POLYMORPHISM_FACTOR, files));
        assertEquals("0/2", factor(ProjectMetrics.METHOD_HIDING_FACTOR, files));
        KotlinPlatformUtils.setForcedTargetPlatform((KtFile) kotlin, JsPlatforms.INSTANCE.getDefaultJsPlatform());
        assertEquals("0/0", factor(ProjectMetrics.POLYMORPHISM_FACTOR, files));
        assertEquals("0/0", factor(ProjectMetrics.METHOD_HIDING_FACTOR, files));
    }

    // The 33 metrics of the batch, twice over the hierarchy fixture ("Foco" 12): the same values
    public void testTwoRunsGiveTheSameValues() {
        final List<PsiFile> files = hierarchy();
        final List<Metric> metrics = List.of(ClassMetrics.DEPTH_OF_INHERITANCE, ClassMetrics.NUM_CHILDREN,
                ClassMetrics.NUM_SUBCLASSES, ClassMetrics.NUM_INTERFACES_IMPLEMENTED, ClassMetrics.NUM_ATTRIBUTES_ADDED,
                ClassMetrics.NUM_ATTRIBUTES_INHERITED, ClassMetrics.CLASS_SIZE_ATTRIBUTES,
                ClassMetrics.CLASS_SIZE_OPERATIONS, ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES,
                ClassMetrics.NUM_OPERATIONS_ADDED, ClassMetrics.NUM_OPERATIONS_INHERITED,
                ClassMetrics.NUM_OPERATIONS_OVERRIDDEN, ClassMetrics.LACK_OF_COHESION_OF_METHODS,
                InterfaceMetrics.NUM_IMPLEMENTATIONS, InterfaceMetrics.NUM_SUBINTERFACES,
                InterfaceMetrics.INTERFACE_SIZE_ATTRIBUTES, InterfaceMetrics.INTERFACE_SIZE_OPERATIONS,
                InterfaceMetrics.INTERFACE_SIZE_OPERATIONS_ATTRIBUTES, MethodMetrics.NUM_OVERRIDES,
                MethodMetrics.NUM_IMPLEMENTATIONS,
                PackageMetrics.NUM_LEAF_CLASSES, PackageMetrics.NUM_LEAF_CLASSES_RECURSIVE,
                ModuleMetrics.NUM_LEAF_CLASSES, ProjectMetrics.NUM_LEAF_CLASSES,
                PackageMetrics.NUM_ROOT_CLASSES, PackageMetrics.NUM_ROOT_CLASSES_RECURSIVE,
                ModuleMetrics.NUM_ROOT_CLASSES, ProjectMetrics.NUM_ROOT_CLASSES,
                ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, ProjectMetrics.METHOD_HIDING_FACTOR,
                ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                ProjectMetrics.POLYMORPHISM_FACTOR);
        assertEquals(33, metrics.size());
        final Map<String, Map<String, Double>> first = new LinkedHashMap<>();
        final Map<String, Map<String, Double>> second = new LinkedHashMap<>();
        for (final Metric metric : metrics) {
            first.put(metric.getId(), calculate(metric, files));
        }
        for (final Metric metric : metrics) {
            second.put(metric.getId(), calculate(metric, files));
        }
        assertEquals(first, second);
    }

    public void testACompiledKotlinAncestorIsFromALibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final PsiFile kotlin = myFixture.addFileToProject("j/K.kt", """
                package j
                class KL : kotlin.collections.AbstractList<Int>() {
                    override val size: Int get() = 0
                    override fun get(index: Int): Int = 0
                }
                class Other
                """);
        final PsiFile java = myFixture.addFileToProject("j/JL.java", """
                package j;
                public class JL extends java.util.AbstractList<Integer> {
                    public int size() { return 0; }
                    public Integer get(int index) { return 0; }
                }
                """);
        final PsiFile javaOnKotlin = myFixture.addFileToProject("j/JK.java", """
                package j;
                public class JK extends kotlin.collections.AbstractList<Integer> {
                    public int getSize() { return 0; }
                    public Integer get(int index) { return 0; }
                    kotlin.Pair<Integer, Integer> p() { return null; }
                }
                """);
        assertEquals("0/2", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, List.of(kotlin)));
        assertEquals("0/0", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(kotlin)));
        assertEquals("0/2", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, List.of(java)));
        assertEquals("0/0", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(java)));
        assertEquals("0/3", factor(ProjectMetrics.METHOD_INHERITANCE_FACTOR, List.of(javaOnKotlin)));
        assertEquals("0/0", factor(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, List.of(javaOnKotlin)));
        assertEquals("0/0", factor(ProjectMetrics.POLYMORPHISM_FACTOR, List.of(kotlin, java, javaOnKotlin)));
    }

    public void testTheDependenciesOnACompiledKotlinClassAreNotCounted() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final PsiFile java = myFixture.addFileToProject("d/JU.java", """
                package d;
                public class JU { kotlin.Pair<Integer, Integer> p() { return null; } java.util.List<String> l() { return null; } }
                """);
        final PsiFile kotlin = myFixture.addFileToProject("d/KU.kt", """
                package d
                class KU { fun p(): Pair<Int, Int>? = null; fun l(): java.util.ArrayList<String>? = null }
                """);
        assertEquals(Map.of("d.JU", 0.0), calculate(ClassMetrics.NUM_DEPENDENCIES, List.of(java)));
        assertEquals(Map.of("d.KU", 0.0), calculate(ClassMetrics.NUM_DEPENDENCIES, List.of(kotlin)));
    }

    public void testAhfTakesTheVisibilityOfTheClassOfTheGraph() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final String[][] cases = {
                {"class O { companion object { const val C = 1 } }", "0/2"},
                {"class O { private companion object { const val C = 1 } }", "2/2"},
                {"class O { private companion object { @JvmField val C = 1 } }", "2/2"},
                {"class O { private companion object { val C = 1 } }", "2/2"},
                {"open class O { protected companion object { const val C = 1 } }", "0/2"},
                {"internal class O { companion object { const val C = 1 } }", "0/2"},
                {"private class O { companion object { const val C = 1 } }", "0/2"},
                {"class O { companion object { private const val C = 1 } }", "2/2"},
        };
        int i = 0;
        for (final String[] c : cases) {
            final String pkg = "ah" + i++;
            final PsiFile file = myFixture.addFileToProject(pkg + "/O.kt",
                    "package " + pkg + "\n" + c[0] + "\nclass Other\n");
            assertEquals(c[0], c[1], factor(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, List.of(file)));
        }
    }
}
