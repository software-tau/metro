package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiFile;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The total, the average and the highest cognitive complexity of the methods of a class, a package, a module and the
/// project, for Java: the twins of the cyclomatic ones, over the same methods and with the value of each method row
/// (`method.cognitive-complexity`).
public class CognitiveComplexityAggregatesTest extends MetricTestCase {

    // cognitive complexity 1, 3 and 5: if +1; if +1 and nested if +2; if +1, nested if +2, else if +1 and else +1
    private static final String ONE_THREE_FIVE = """
            package p;
            public class K {
                void one(boolean a) { if (a) { } }
                void three(boolean a, boolean b) { if (a) { if (b) { } } }
                void five(boolean a, boolean b, boolean c) { if (a) { if (b) { } else if (c) { } else { } } }
            }
            """;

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

    public void testTheMethodsOfTheExampleHaveOneThreeAndFive() {
        assertEquals(Map.of("p.K.one", 1.0, "p.K.three", 3.0, "p.K.five", 5.0),
                calculate(MethodMetrics.COGNITIVE_COMPLEXITY, ONE_THREE_FIVE));
    }

    public void testAClassWithMethodsOfOneThreeAndFiveHasTotalNineAverageThreeAndMaximumFive() {
        final List<PsiFile> files = addClasses(ONE_THREE_FIVE);
        assertEquals(Map.of("p.K", 9.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p.K", 3.0), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p.K", 5.0), calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
    }

    public void testTheAverageOfAClassIsTheTotalOverItsMethods() {
        final List<PsiFile> files = addClasses("""
                package p;
                public class K {
                    void one(boolean a) { if (a) { } }
                    void two() { }
                    void three() { }
                }
                """);
        assertEquals(1.0 / 3.0, calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files).get("p.K"), 1e-9);
    }

    public void testThePackageTheModuleAndTheProjectHaveTheSameThreeValuesAsTheClass() {
        final List<PsiFile> files = addClasses(ONE_THREE_FIVE);
        assertEquals(Map.of("p", 9.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 3.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 5.0), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
        assertEquals(9.0, calculate(ModuleMetrics.TOTAL_COGNITIVE_COMPLEXITY, files).get(module()));
        assertEquals(3.0, calculate(ModuleMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files).get(module()));
        assertEquals(5.0, calculate(ModuleMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files).get(module()));
        assertEquals(9.0, calculate(ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY, files).get("project"));
        assertEquals(3.0, calculate(ProjectMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files).get("project"));
        assertEquals(5.0, calculate(ProjectMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files).get("project"));
    }

    public void testEachPackageHasItsOwnValuesAndTheProjectHasThoseOfAll() {
        final List<PsiFile> files = addClasses(ONE_THREE_FIVE,
                // while +1 and nested if +2
                "package p; public class L { void m(boolean a) { while (a) { if (a) { } } } }",
                "package q; public class M { void m(boolean a) { if (a) { } } }");
        assertEquals(Map.of("p", 12.0, "q", 1.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 3.0, "q", 1.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 5.0, "q", 1.0), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
        assertEquals(13.0, calculate(ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY, files).get("project"));
        assertEquals(13.0 / 5.0, calculate(ProjectMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files).get("project"), 1e-9);
        assertEquals(5.0, calculate(ProjectMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files).get("project"));
    }

    public void testAConstructorIsAMethod() {
        final List<PsiFile> files = addClasses(
                "package p; public class C { C(boolean a) { if (a) { } } void m(boolean a) { if (a) { if (a) { } } } }");
        assertEquals(Map.of("p.C", 4.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p.C", 2.0), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p.C", 3.0), calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 4.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 2.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
    }

    public void testAbstractMethodsAddNothing() {
        final List<PsiFile> files = addClasses(
                "package p; public abstract class B { abstract void a(); void m(boolean x) { if (x) { } } }",
                "package p; public interface I { void a(); default void d(boolean x) { if (x) { } } }");
        assertEquals(Map.of("p.B", 1.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p.B", 1.0), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        // the default method of the interface is a method of the package, and its abstract one is not
        assertEquals(Map.of("p", 2.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 1.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
    }

    public void testAClassWithoutMethodsWithABodyHasATotalOfZeroAndNoAverageNorMaximum() {
        final List<PsiFile> files = addClasses("package p; public abstract class B { abstract void a(); }");
        assertEquals(Map.of("p.B", 0.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of(), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of(), calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
    }

    // As for the cyclomatic complexity: a native method has no body, so the class leaves it out of its average, while
    // the package counts it as a method that adds 0
    public void testANativeMethodAddsZeroAndOnlyTheClassLeavesItOutOfTheAverage() {
        final List<PsiFile> files = addClasses(
                "package p; public class N { native void n(); void m(boolean a) { if (a) { } } }");
        assertEquals(Map.of("p.N", 1.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p.N", 1.0), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 1.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 0.5), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 1.0), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
    }

    public void testANestedClassHasItsOwnValuesAndLeavesThemOutOfTheOuterClass() {
        final List<PsiFile> files = addClasses("""
                package p;
                public class Outer {
                    void big(boolean a, boolean b) { if (a) { if (b) { } } }
                    static class Inner { void m(boolean a) { if (a) { } } }
                }
                """);
        assertEquals(Map.of("p.Outer", 3.0, "p.Outer.Inner", 1.0),
                calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p.Outer", 3.0, "p.Outer.Inner", 1.0),
                calculate(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
        // the package adds up the methods of both
        assertEquals(Map.of("p", 4.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
    }

    public void testAnAnonymousClassInAMethodCountsInTheMethodThatHoldsItAndNotAsAMethodOfItsOwn() {
        final List<PsiFile> files = addClasses("""
                package p;
                public class A {
                    void m(boolean a) {
                        Runnable r = new Runnable() { public void run() { if (a) { } } };
                    }
                }
                """);
        // the method of the anonymous class is one level deeper: if +1 and nesting +1
        assertEquals(Map.of("p.A.m", 2.0), calculate(MethodMetrics.COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p.A", 2.0), calculate(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p.A", 2.0), calculate(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 2.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 2.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
    }

    // The methods are the method rows, as for the cyclomatic complexity: a method declared inside another one (in an
    // anonymous or a local class) is part of it, and the method of an anonymous class of a field is a row of its own
    public void testThePackageCountsTheMethodRows() {
        final List<PsiFile> files = addClasses("""
                package p;
                public class A {
                    Runnable field = new Runnable() { public void run() { if (field == null) { } } };
                    int m(int x) {
                        class Local { void local() { if (x > 0) { } } }
                        Runnable r = new Runnable() { public void run() { } };
                        return x > 0 ? 1 : 2;
                    }
                }
                """);
        // run: if +1; m: local() adds if +1 and nesting +1, and the conditional expression +1
        assertEquals(2, calculate(MethodMetrics.COGNITIVE_COMPLEXITY, files).size());
        assertEquals(Map.of("p", 4.0), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 2.0), calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of("p", 3.0), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
        assertEquals(sumOfTheMethodRows(files), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files).get("p"));
        assertEquals(sumOfTheMethodRows(files), calculate(ModuleMetrics.TOTAL_COGNITIVE_COMPLEXITY, files).get(module()));
        assertEquals(sumOfTheMethodRows(files),
                calculate(ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY, files).get("project"));
        assertEquals(highestOfTheMethodRows(files),
                calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files).get("p"));
    }

    public void testWithoutMethodsThereIsNoMaximumAtAnyLevelAndTheTotalOfTheProjectIsZero() {
        final List<PsiFile> files = addClasses("package p; public class E { }",
                "package p; public interface I { void a(); }");
        assertEquals(Map.of(), calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files));
        assertEquals(0.0, calculate(ProjectMetrics.TOTAL_COGNITIVE_COMPLEXITY, files).get("project"));
        assertEquals(Map.of(), calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of(), calculate(ModuleMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
        assertEquals(Map.of(), calculate(ProjectMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
    }

    public void testTheMaximumOfAProjectWhoseMethodsAreAllSimpleIsZero() {
        final List<PsiFile> files = addClasses("package p; public class E { void m() { } }");
        assertEquals(0.0, calculate(PackageMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files).get("p"));
        assertEquals(Map.of("project", 0.0), calculate(ProjectMetrics.MAXIMUM_COGNITIVE_COMPLEXITY, files));
    }

    public void testTheAggregatesTakeTheSameMethodsAsTheCyclomaticOnes() {
        final List<PsiFile> files = addClasses(ONE_THREE_FIVE,
                "package p; public abstract class B { abstract void a(); native void n(); B() { } }",
                "package p; public interface I { void a(); default void d(boolean x) { if (x) { } } }");
        final double cyclomaticMethods = calculate(PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, files).get("p")
                / calculate(PackageMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, files).get("p");
        final double cognitiveMethods = calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files).get("p")
                / calculate(PackageMetrics.AVERAGE_COGNITIVE_COMPLEXITY, files).get("p");
        // one, three, five, n, the constructor and d: the abstract methods are no method for either
        assertEquals(6.0, cyclomaticMethods, 1e-9);
        assertEquals(cyclomaticMethods, cognitiveMethods, 1e-9);
        assertEquals(10.0, calculate(PackageMetrics.TOTAL_COGNITIVE_COMPLEXITY, files).get("p"));
    }
}
