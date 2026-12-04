package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The package, module and project metrics add up the Kotlin rows with the Java ones: a mixed package has one row.
public class KotlinRowsAgainstAggregatesTest extends MetricTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return KotlinPlatforms.WITH_JS_MODULE;
    }

    private List<PsiFile> files;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        files = List.of(
                myFixture.addFileToProject("p/A.java", "package p; class A { int m(int a) { return a > 0 ? 1 : 2; } }"),
                myFixture.addFileToProject("p/K.kt",
                        "package p\nfun f(a: Int) = if (a > 0) 1 else 2\nclass C { fun m() {} }"));
    }

    @Override
    protected void tearDown() throws Exception {
        files = null;
        super.tearDown();
    }

    public void testAMixedPackageHasOneRowWithTheSum() {
        assertEquals(Map.of("p", 5.0), calculate(PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, files));
        assertEquals(5.0 / 3.0, calculate(PackageMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, files).get("p"), 1e-9);
        assertEquals(5.0, calculate(ProjectMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, files).get("project"));
        assertEquals(5.0, calculate(ModuleMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, files).get(getModule().getName()));
    }

    public void testTheAveragesOfModuleAndProjectCountKotlin() {
        assertEquals(5.0 / 3.0, calculate(ProjectMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, files).get("project"), 1e-9);
        assertEquals(5.0 / 3.0,
                calculate(ModuleMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, files).get(getModule().getName()), 1e-9);
    }

    public void testMethodRowsAddUpToThePackage() {
        final double rows = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, files).values().stream()
                .mapToDouble(Double::doubleValue).sum();
        assertEquals(rows, calculate(PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, files).get("p"));
    }

    public void testFunctionsWithoutBodyAddNothing() {
        final List<PsiFile> all = new ArrayList<>(files);
        all.add(myFixture.addFileToProject("p/I.kt", "package p\ninterface I { fun i() }\n"));
        assertEquals(5.0 / 3.0, calculate(PackageMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, all).get("p"), 1e-9);
    }

    public void testAnExternalFunctionAddsOneLikeANativeMethod() {
        final List<PsiFile> all = new ArrayList<>(files);
        all.add(myFixture.addFileToProject("p/D.kt", "package p\nclass D { external fun n(): Int }\n"));
        assertEquals(Map.of("p", 6.0), calculate(PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, all));
        assertEquals(6.0 / 4.0, calculate(PackageMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, all).get("p"), 1e-9);
    }

    public void testKotlinOfAnotherPlatformAddsNothing() {
        final PsiFile js = KotlinPlatforms.addJsFile(myFixture, "p/J.kt", "package p\nfun j(a: Int) = if (a > 0) 1 else 2\n");
        final List<PsiFile> all = new ArrayList<>(files);
        all.add(js);
        assertEquals(Map.of("p", 5.0), calculate(PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, all));
    }

    public void testClassAndInterfaceRowsAreTheClassesThatAreNeitherAnonymousNorAnnotations() {
        final List<PsiFile> file = List.of(myFixture.addFileToProject("q/K.kt", KotlinRowsTest.SOURCE.replace("package p", "package q")));
        // the file class has a row, but the package does not count it as a class
        final int rows = calculate(ClassMetrics.LINES_OF_CODE, file).size() - 1
                + calculate(InterfaceMetrics.LINES_OF_CODE, file).size();
        assertTrue(calculate(ClassMetrics.LINES_OF_CODE, file).containsKey("q.KKt"));
        final double classes = calculate(PackageMetrics.NUM_CLASSES, file).get("q");
        final double anonymous = calculate(PackageMetrics.NUM_ANONYMOUS_CLASSES, file).get("q");
        final double annotations = calculate(PackageMetrics.NUM_ANNOTATION_CLASSES, file).get("q");
        assertEquals(classes - anonymous - annotations, (double) rows);
    }

    // as for Java, the methods are the method rows: run() of the object expression in m() is part of m()
    public void testTheMethodsAreTheMethodRows() {
        final List<PsiFile> file = List.of(myFixture.addFileToProject("q/K.kt", KotlinRowsTest.SOURCE.replace("package p", "package q")));
        assertEquals((double) calculate(MethodMetrics.LINES_OF_CODE, file).size(),
                calculate(PackageMetrics.NUM_METHODS, file).get("q"));
    }

    // The kind of declaration that is a method (named function, secondary constructor, accessor with a body) is the same
    // for the rows and for the count; the members of local classes and object expressions declared in a function are
    // part of it for both
    public void testTheRowsAndTheMethodCountAgreeOnWhatIsAMethod() {
        final List<PsiFile> file = List.of(myFixture.addFileToProject("q/M.kt", """
                package q
                class C(val a: Int) {
                    constructor() : this(1)
                    val d: Int get() = 1
                    var e = 0
                        get() = field
                        set(v) { field = v }
                    var f: Int = 0
                        private set
                    val g: Int by lazy { 1 }
                    fun m() {
                        fun local() {}
                        val anonymous = fun() {}
                        val o = object { fun inObject() {} }
                        class L { fun inLocal() {}; val x: Int get() = 1 }
                    }
                    enum class E { A { fun inEntry() {} }, B }
                    companion object { fun c() = 1 }
                }
                fun top() {}
                val topProperty: Int get() = 2
                """));
        final Map<String, Double> rows = calculate(MethodMetrics.LINES_OF_CODE, file);
        assertEquals(rows.toString(), java.util.Set.of("q.C.<init>(Int)", "q.C.constructor()", "q.C.d.get()",
                "q.C.e.get()", "q.C.e.set()", "q.C.m()", "q.C.E.A.inEntry()", "q.C.Companion.c()", "q.MKt.top()",
                "q.MKt.topProperty.get()"), rows.keySet());
        // the rows, without inObject, inLocal and the accessor of x
        assertEquals((double) rows.size(), calculate(PackageMetrics.NUM_METHODS, file).get("q"));
    }

    public void testTheTestMethodsAndAssertionsOfTheClassesAddUpToThePackage() {
        underTestRoot(() -> {
            myFixture.addFileToProject("tests/org/junit/Test.java", "package org.junit;\npublic @interface Test { }\n");
            myFixture.addFileToProject("tests/junit/framework/TestCase.java",
                    "package junit.framework;\npublic class TestCase { }\n");
            // without the top-level test, which belongs to no class
            final List<PsiFile> tests = List.of(
                    myFixture.addFileToProject("tests/t/K.kt",
                            KotlinTestMetricsTest.KOTLIN.replace("@Test fun topLevel() { fail() }\n", "")),
                    myFixture.addFileToProject("tests/t/JBase.java", KotlinTestMetricsTest.JAVA_BASE));
            assertEquals(calculate(ClassMetrics.NUM_TEST_METHODS, tests).values().stream()
                    .mapToDouble(Double::doubleValue).sum(), calculate(PackageMetrics.NUM_TEST_METHODS, tests).get("t"));
            assertEquals(calculate(ClassMetrics.NUM_TEST_ASSERTS, tests).values().stream()
                    .mapToDouble(Double::doubleValue).sum(), calculate(PackageMetrics.NUM_TEST_ASSERTS, tests).get("t"));
            assertEquals(5.0, calculate(PackageMetrics.NUM_TEST_METHODS, tests).get("t"));
            assertEquals(4.0, calculate(PackageMetrics.NUM_TEST_ASSERTS, tests).get("t"));
        });
    }
}
