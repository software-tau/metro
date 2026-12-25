package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The documentation coverage of the Kotlin rows, twins of the Javadoc coverage of Java: a KDoc, or an `@property` of
/// the KDoc of the class, documents.
public class KotlinDocCoverageTest extends MetricTestCase {

    private static final String MODULE = "light_idea_test_case";

    private List<PsiFile> documentation() {
        return List.of(myFixture.addFileToProject("p/K.kt", KotlinCommentsTest.DOCUMENTATION));
    }

    public void testClassMethodCoverage() {
        assertEquals(Map.of("p.C", 1.0 / 3, "p.C.N", 1.0, "p.E", 0.0, "p.D", Double.NaN, "p.O", Double.NaN),
                calculate(ClassMetrics.PERCENT_METHODS_JAVADOCED, documentation()));
    }

    public void testInterfaceMethodCoverage() {
        assertEquals(Map.of("p.I", 0.0), calculate(InterfaceMetrics.PERCENT_METHODS_JAVADOCED, documentation()));
    }

    public void testClassFieldCoverage() {
        assertEquals(Map.of("p.C", 0.5, "p.D", 0.5, "p.E", 0.5, "p.C.N", Double.NaN, "p.O", Double.NaN),
                calculate(ClassMetrics.PERCENT_FIELDS_JAVADOCED, documentation()));
    }

    public void testParamAndPropertyDocumentAConstructorPropertyAlike() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("pp/K.kt", """
                package pp
                /** @param name the name */
                class User(val name: String, val age: Int)
                /**
                 * @param a the a
                 * @property b the b
                 */
                class Both(val a: Int, var b: Int, c: Int)
                /** @param x not a property */
                class Body(p: Int) { val x = 1 }
                """));
        assertEquals(Map.of("pp.User", 0.5, "pp.Both", 1.0, "pp.Body", 0.0),
                calculate(ClassMetrics.PERCENT_FIELDS_JAVADOCED, files));
    }

    // unlike the metrics of mutable state, which count them on the class that declares it
    public void testThePropertiesOfACompanionObjectCountOnItsRow() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("pc/K.kt", """
                package pc
                class C(val a: Int) { companion object { /** Doc. */ val s = 1; const val K = 2 } }
                interface I { val v: Int; companion object { /** Doc. */ const val K = 1 } }
                """));
        assertEquals(Map.of("pc.C", 0.0, "pc.C.Companion", 0.5, "pc.I.Companion", 1.0),
                calculate(ClassMetrics.PERCENT_FIELDS_JAVADOCED, files));
        assertEquals(Map.of("pc.I", 0.0), calculate(InterfaceMetrics.PERCENT_FIELDS_JAVADOCED, files));
    }

    public void testInterfaceFieldCoverage() {
        assertEquals(Map.of("p.I", 1.0), calculate(InterfaceMetrics.PERCENT_FIELDS_JAVADOCED, documentation()));
    }

    public void testEveryLevelOfTheAggregates() {
        final List<PsiFile> files = documentation();
        assertAllLevels(3.0 / 7, files, PackageMetrics.PERCENT_CLASSES_JAVADOCED,
                PackageMetrics.PERCENT_CLASSES_JAVADOCED_RECURSIVE, ModuleMetrics.PERCENT_CLASSES_JAVADOCED,
                ProjectMetrics.PERCENT_CLASSES_JAVADOCED);
        assertAllLevels(3.0 / 7, files, PackageMetrics.PERCENT_METHODS_JAVADOCED,
                PackageMetrics.PERCENT_METHODS_JAVADOCED_RECURSIVE, ModuleMetrics.PERCENT_METHODS_JAVADOCED,
                ProjectMetrics.PERCENT_METHODS_JAVADOCED);
        assertAllLevels(0.5, files, PackageMetrics.PERCENT_FIELDS_JAVADOCED,
                PackageMetrics.PERCENT_FIELDS_JAVADOCED_RECURSIVE, ModuleMetrics.PERCENT_FIELDS_JAVADOCED,
                ProjectMetrics.PERCENT_FIELDS_JAVADOCED);
    }

    private void assertAllLevels(double expected, List<PsiFile> files, MetricDefinition pkg,
                                 MetricDefinition recursive, MetricDefinition module, MetricDefinition project) {
        assertEquals(Map.of("p", expected), calculate(pkg, files));
        assertEquals(Map.of("p", expected), calculate(recursive, files));
        assertEquals(Map.of(MODULE, expected), calculate(module, files));
        assertEquals(Map.of("project", expected), calculate(project, files));
    }

    public void testTheTwinInJavaGivesTheSameValues() {
        final PsiFile kotlin = myFixture.addFileToProject("pk/C.kt", """
                package pk
                /** Doc of C.
                 * second */
                class C {
                    // line
                    /* block */ val x = 1 // trailing
                    /** Doc of f. */
                    fun f() { /* in */ }
                    class N { /** n */ fun g() {} }
                }
                """);
        final PsiFile java = myFixture.addFileToProject("pj/C.java", """
                package pj;
                /** Doc of C.
                 * second */
                class C {
                    // line
                    /* block */ int x = 1; // trailing
                    /** Doc of f. */
                    void f() { /* in */ }
                    static class N { /** n */ void g() {} }
                }
                """);
        final List<PsiFile> files = List.of(kotlin, java);
        assertEquals(Map.of("pk.C", 1.0, "pj.C", 1.0, "pk.C.N", 1.0, "pj.C.N", 1.0),
                calculate(ClassMetrics.PERCENT_METHODS_JAVADOCED, files));
        assertEquals(Map.of("pk.C", 0.0, "pj.C", 0.0, "pk.C.N", Double.NaN, "pj.C.N", Double.NaN),
                calculate(ClassMetrics.PERCENT_FIELDS_JAVADOCED, files));
        assertEquals(Map.of("pk", 0.5, "pj", 0.5), calculate(PackageMetrics.PERCENT_CLASSES_JAVADOCED, files));
        assertEquals(Map.of("pk", 1.0, "pj", 1.0), calculate(PackageMetrics.PERCENT_METHODS_JAVADOCED, files));
        assertEquals(Map.of("pk", 0.0, "pj", 0.0), calculate(PackageMetrics.PERCENT_FIELDS_JAVADOCED, files));
    }

    public void testACompanionObjectCounts() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("p/H.kt", "package p\nclass H { companion object }\n"));
        assertEquals(Map.of("p", 0.0), calculate(PackageMetrics.PERCENT_CLASSES_JAVADOCED, files));
    }

    public void testAPackageOfFunctionsOnly() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("p/F.kt", "package p\nfun a() {}\n/** d */ fun b() {}\n"));
        assertEquals(Map.of("p", 0.5), calculate(PackageMetrics.PERCENT_METHODS_JAVADOCED, files));
        assertNull(calculate(PackageMetrics.PERCENT_CLASSES_JAVADOCED, files).get("p"));
        final Map<String, Double> module = calculate(ModuleMetrics.PERCENT_CLASSES_JAVADOCED, files);
        assertTrue(module.containsKey(MODULE));
        assertTrue(Double.isNaN(module.get(MODULE)));
    }

    public void testTheFunctionOfAnEnumEntryBodyDoesNotCount() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("p/En.kt",
                "package p\nenum class En { A { override fun f() {} }; open fun f() {} }\n"));
        assertEquals(Map.of("p.En", 0.0), calculate(ClassMetrics.PERCENT_METHODS_JAVADOCED, files));
    }

    public void testKotlinOfAnotherPlatformGivesNoRow() {
        final List<PsiFile> files = documentation();
        KotlinPlatforms.declareJs(getModule());
        assertNull(calculate(PackageMetrics.PERCENT_CLASSES_JAVADOCED, files).get("p"));
        assertNull(calculate(PackageMetrics.PERCENT_METHODS_JAVADOCED, files).get("p"));
        assertNull(calculate(PackageMetrics.PERCENT_FIELDS_JAVADOCED, files).get("p"));
    }
}
