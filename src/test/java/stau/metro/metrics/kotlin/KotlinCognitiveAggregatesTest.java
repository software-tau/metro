package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The total, the average and the highest cognitive complexity of the Kotlin methods of a class, a package, a module
/// and the project, twins of the Java ones ([stau.metro.metrics.aggregate.CognitiveComplexityAggregatesTest]): over
/// the method rows, with the value of each one (`method.cognitive-complexity`).
public class KotlinCognitiveAggregatesTest extends MetricTestCase {

    // cognitive complexity 1, 3 and 5: if +1; if +1 and nested if +2; if +1, nested if +2, else if +1 and else +1
    private static final String ONE_THREE_FIVE = """
            package p
            class K {
                fun one(a: Boolean) { if (a) { } }
                fun three(a: Boolean, b: Boolean) { if (a) { if (b) { } } }
                fun five(a: Boolean, b: Boolean, c: Boolean) { if (a) { if (b) { } else if (c) { } else { } } }
            }
            """;

    private int files;

    // the code goes in a file K.kt of package p, in a directory of its own for each call
    private PsiFile file(String code) {
        return myFixture.addFileToProject("d" + (++files) + "/p/K.kt", "package p\n" + code + "\n");
    }

    private Map<String, Double> calculate(Metric metric, String code) {
        return calculate(metric, List.of(file(code)));
    }

    private String module() {
        return getModule().getName();
    }

    private double sumOfTheMethodRows(List<PsiFile> files) {
        return calculate(MethodMetrics.COGNITIVE_COMPLEXITY, files).values().stream()
                .mapToDouble(Double::doubleValue).sum();
    }

    private double highestOfTheMethodRows(List<PsiFile> files) {
        return calculate(MethodMetrics.COGNITIVE_COMPLEXITY, files).values().stream()
                .mapToDouble(Double::doubleValue).max().orElseThrow();
    }

    private List<PsiFile> exampleFile() {
        return List.of(myFixture.addFileToProject("p/K.kt", ONE_THREE_FIVE));
    }

    public void testTheFunctionsOfTheExampleHaveOneThreeAndFive() {
        assertEquals(Map.of("p.K.one(Boolean)", 1.0, "p.K.three(Boolean, Boolean)", 3.0,
                        "p.K.five(Boolean, Boolean, Boolean)", 5.0),
                calculate(MethodMetrics.COGNITIVE_COMPLEXITY, exampleFile()));
    }

    public void testAClassWithFunctionsOfOneThreeAndFiveHasTotalNineAverageThreeAndMaximumFive() {
        final List<PsiFile> example = exampleFile();
        assertEquals(Map.of("p.K", 9.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, example));
        assertEquals(Map.of("p.K", 3.0), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, example));
        assertEquals(Map.of("p.K", 5.0), calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, example));
    }

    public void testThePackageTheModuleAndTheProjectHaveTheSameThreeValuesAsTheClass() {
        final List<PsiFile> example = exampleFile();
        assertEquals(Map.of("p", 9.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, example));
        assertEquals(Map.of("p", 3.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, example));
        assertEquals(Map.of("p", 5.0), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, example));
        assertEquals(9.0, calculate(ModuleMetrics.TOTAL_COGNITIVE_COMPLEXITY, example).get(module()));
        assertEquals(3.0, calculate(ModuleMetrics.AVERAGE_COGNITIVE_COMPLEXITY, example).get(module()));
        assertEquals(5.0, calculate(ModuleMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, example).get(module()));
        assertEquals(9.0, calculate(ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY, example).get("project"));
        assertEquals(3.0, calculate(ProjectMetrics.AVERAGE_COGNITIVE_COMPLEXITY, example).get("project"));
        assertEquals(5.0, calculate(ProjectMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, example).get("project"));
    }

    public void testTheTopLevelFunctionsOfAFileAddToThePackageAndToTheirFileClass() {
        final List<PsiFile> code = List.of(file("fun f(a: Boolean) { while (a) { if (a) { } } }"));
        // while +1 and nested if +2
        assertEquals(Map.of("p.KKt", 3.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 3.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 3.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 3.0), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, code));
    }

    public void testAMixedPackageHasOneRowWithTheJavaAndTheKotlinMethods() {
        final List<PsiFile> mixed = List.of(
                myFixture.addFileToProject("p/A.java",
                        "package p; class A { void m(boolean a) { if (a) { if (a) { } } } }"),
                myFixture.addFileToProject("p/K.kt", "package p\nclass C { fun f(a: Boolean) { if (a) { } } }"));
        // 3 and 1
        assertEquals(Map.of("p", 4.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, mixed));
        assertEquals(Map.of("p", 2.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, mixed));
        assertEquals(Map.of("p", 3.0), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, mixed));
        assertEquals(4.0, calculate(ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY, mixed).get("project"));
        assertEquals(3.0, calculate(ModuleMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, mixed).get(module()));
    }

    public void testTheMethodRowsAddUpToThePackage() {
        final List<PsiFile> code = List.of(file("""
                class A(val x: Int) {
                    init { for (i in 1..x) if (i > 2) println(i) }
                    fun f(a: Boolean) = if (a) 1 else 2
                    fun g() { }
                }
                fun top(a: Boolean) { if (a) { } }"""));
        assertEquals(sumOfTheMethodRows(code), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, code).get("p"));
        assertEquals(sumOfTheMethodRows(code),
                calculate(ModuleMetrics.TOTAL_COGNITIVE_COMPLEXITY, code).get(module()));
        assertEquals(sumOfTheMethodRows(code),
                calculate(ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY, code).get("project"));
        assertEquals(highestOfTheMethodRows(code),
                calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, code).get("p"));
        assertEquals(sumOfTheMethodRows(code) / calculate(MethodMetrics.COGNITIVE_COMPLEXITY, code).size(),
                calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, code).get("p"), 1e-9);
    }

    // The initialization of a class is a method (`<init>`), as it is for the cyclomatic complexity
    public void testTheInitializationOfAClassIsAMethodOfTheClassAndOfThePackage() {
        final List<PsiFile> code = List.of(file("""
                class A(val x: Int) {
                    init { for (i in 1..x) if (i > 2) println(i) }
                    fun f(a: Boolean) { if (a) { } }
                }"""));
        // `<init>`: for +1, nested if +2; f: if +1
        assertEquals(Map.of("p.A.<init>(Int)", 3.0, "p.A.f(Boolean)", 1.0),
                calculate(MethodMetrics.COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p.A", 4.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p.A", 2.0), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p.A", 3.0), calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 4.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 2.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 3.0), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, code));
    }

    // The members of an object expression written outside the functions have rows of their own, as the methods of an
    // anonymous class in a field initializer of Java do
    public void testTheMembersOfAnObjectOfAnInitializerAreMethodsOfTheClass() {
        final List<PsiFile> code = List.of(file(
                "class A { val r = object : Runnable { override fun run() { if (c()) go() } } }"));
        final double rows = sumOfTheMethodRows(code);
        assertEquals(Map.of("p.A", rows), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", rows), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(highestOfTheMethodRows(code), calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, code).get("p.A"));
        assertEquals(2, calculate(MethodMetrics.COGNITIVE_COMPLEXITY, code).size());
        assertEquals(rows / 2, calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, code).get("p.A"), 1e-9);
    }

    public void testAnObjectExpressionInAFunctionCountsInTheFunction() {
        final List<PsiFile> code = List.of(file("""
                class A {
                    fun m(x: Boolean) {
                        val r = object : Runnable { override fun run() { if (x) { } } }
                    }
                }"""));
        assertEquals(1, calculate(MethodMetrics.COGNITIVE_COMPLEXITY, code).size());
        final double m = calculate(MethodMetrics.COGNITIVE_COMPLEXITY, code).get("p.A.m(Boolean)");
        assertEquals(Map.of("p.A", m), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p.A", m), calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", m), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
    }

    public void testFunctionsWithoutABodyAddNothing() {
        final List<PsiFile> code = List.of(file("""
                interface I { fun i() }
                class A { fun m(a: Boolean) { if (a) { } } }"""));
        assertEquals(Map.of("p", 1.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 1.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 1.0), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, code));
    }

    // As a native method of Java: no body, so the class leaves it out of its average, while the package counts it as a
    // method that adds 0
    public void testAnExternalFunctionAddsZeroAndOnlyTheClassLeavesItOutOfTheAverage() {
        final List<PsiFile> code = List.of(file("class C { external fun n(): Int; fun m(a: Boolean) { if (a) { } } }"));
        assertEquals(Map.of("p.C", 1.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p.C", 1.0), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 1.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 0.5), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, code));
    }

    public void testAClassWithoutFunctionsWithABodyHasNoAverageNorMaximum() {
        assertEquals(Map.of(), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY,
                "enum class Kind { A { override fun w() = 1 }; abstract fun w(): Int }"));
        assertEquals(Map.of(), calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY,
                "enum class Kind { A { override fun w() = 1 }; abstract fun w(): Int }"));
    }

    public void testWithoutFunctionsWithABodyThereIsNoMaximumAtAnyLevel() {
        final List<PsiFile> none = List.of(file("interface I { fun m(a: Boolean) }"));
        assertEquals(Map.of(), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, none));
        assertEquals(Map.of(), calculate(ModuleMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, none));
        assertEquals(Map.of(), calculate(ProjectMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, none));
        assertEquals(Map.of("project", 0.0), calculate(ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY, none));
        // a function without any structure is a method: its complexity is 0
        assertEquals(Map.of("project", 0.0), calculate(ProjectMetrics.MAXIMUM_COGNITIVE_COMPLEXITY,
                List.of(file("fun simple() = 1"))));
    }

    public void testANestedClassHasItsOwnValuesAndLeavesThemOutOfTheOuterClass() {
        final List<PsiFile> code = List.of(file("""
                class Outer {
                    fun big(a: Boolean, b: Boolean) { if (a) { if (b) { } } }
                    class Inner { fun m(a: Boolean) { if (a) { } } }
                }"""));
        assertEquals(Map.of("p.Outer", 3.0, "p.Outer.Inner", 1.0),
                calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p.Outer", 3.0, "p.Outer.Inner", 1.0),
                calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p", 4.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, code));
    }
}
