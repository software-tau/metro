package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The quality criteria profiles of the Kotlin rows (`method.qcp-correctness`, `method.qcp-maintainability` and
/// `method.qcp-reliability`), the formulas of the Java calculators over the counts of the same row: the Halstead
/// length and difficulty ([KotlinHalstead]), the branches of the cyclomatic complexity, the control, executable and
/// branch statements, and the nesting depth without the level of nested code. The values are those of the prototype
/// of the rule, run in 262 and 263, except those marked "by hand" and those of the cases with a qualified name
/// (`a.v`, `a.w`), worked out by hand when a qualified name became a single Halstead operand.
public class KotlinQualityProfilesTest extends MetricTestCase {

    private static final String PRELUDE = """
            package h
            class A(val v: Int) { var w = 0; fun twice(x: Int): Int { return x * 2 } }
            const val MAX = 3
            enum class Color { RED }
            fun each(f: () -> Unit) {}
            """;

    private static final String JAVA_TWIN = """
            package hj;
            class A { int v; int w = 0; int twice(int x) { return x * 2; } }
            class M {
                void m8(java.util.List<Integer> xs) { for (int x : xs) { if (x == 1) continue; } }
                int m9(A a) { a.w = 1; a.w += 2; return a.w++; }
            }
            """;

    private static final List<Metric> PROFILES = List.of(MethodMetrics.QCP_CORRECTNESS,
            MethodMetrics.QCP_MAINTAINABILITY, MethodMetrics.QCP_RELIABILITY);

    private PsiFile add(String code) {
        return myFixture.addFileToProject("h/H.kt", PRELUDE + code + "\n");
    }

    private double value(Metric metric, PsiFile file, String key) {
        final Map<String, Double> values = calculate(metric, List.of(file));
        final Double value = values.get(key);
        assertNotNull(metric.getId() + ": no row " + key + " in " + values, value);
        return value;
    }

    private void assertProfiles(String code, String key, double correctness, double maintainability,
                                double reliability) {
        final PsiFile file = add(code);
        assertEquals("correctness", correctness, value(MethodMetrics.QCP_CORRECTNESS, file, key), 1e-9);
        assertEquals("maintainability", maintainability, value(MethodMetrics.QCP_MAINTAINABILITY, file, key), 1e-9);
        assertEquals("reliability", reliability, value(MethodMetrics.QCP_RELIABILITY, file, key), 1e-9);
    }

    private KtNamedFunction function(PsiFile file, String name) {
        return PsiTreeUtil.findChildrenOfType(file, KtNamedFunction.class).stream()
                .filter(function -> name.equals(function.getName())).findFirst().orElseThrow();
    }

    public void testAVariableAndAQualifiedProperty() {
        assertProfiles("fun m(a: A): Int { val y = a.v + 1; return y }", "h.HKt.m(A)", 22.0 / 3, 31, 14);
    }

    public void testAnIfAndAPrefix() {
        assertProfiles("fun m(x: Int): Int { if (x > MAX) { return 1 }; return -x }", "h.HKt.m(Int)", 31.0 / 3, 38, 21);
    }

    public void testALoopAnIfAndAContinue() {
        assertProfiles("fun m(xs: List<Int>) { for (x in xs) { if (x == 1) continue } }", "h.HKt.m(List<Int>)",
                12.0, 39, 26);
    }

    public void testAssignments() {
        assertProfiles("fun m(a: A): Int { a.w = 1; a.w += 2; return a.w++ }", "h.HKt.m(A)", 55.0 / 6, 35, 16);
    }

    // by hand: the lambdas add no level, so the depth is 1 (the `if`) and not 3
    public void testLambdasAddNoLevel() {
        assertProfiles("fun m(a: Int) { each { if (a > 0) { each { } } } }", "h.HKt.m(Int)", 9.0, 29, 18);
    }

    // by hand: the object expression adds no level, so the depth is 0 and not 1
    public void testAnObjectExpressionAddsNoLevel() {
        assertProfiles("fun m(a: A): Runnable = object : Runnable { override fun run() { a.twice(1) } }",
                "h.HKt.m(A)", 6.5, 28, 13);
    }

    public void testAnAbstractFunctionHasNoValue() {
        final PsiFile file = add("interface I { fun m() }");
        for (final Metric metric : PROFILES) {
            final Map<String, Double> values = calculate(metric, List.of(file));
            assertFalse(metric.getId() + " " + values, values.containsKey("h.I.m()"));
        }
    }

    // ---- the twin of Java, in the same test ----

    public void testTheTwinCasesGiveWhatJavaGives() {
        final PsiFile kotlin = add("""
                fun m8(xs: List<Int>) { for (x in xs) { if (x == 1) continue } }
                fun m9(a: A): Int { a.w = 1; a.w += 2; return a.w++ }
                """);
        final PsiFile java = myFixture.addFileToProject("hj/M.java", JAVA_TWIN);
        final Map<String, String> twins = Map.of("hj.M.m8", "h.HKt.m8(List<Int>)", "hj.M.m9", "h.HKt.m9(A)");
        final Map<String, double[]> expected = Map.of("hj.M.m8", new double[]{12, 39, 26},
                "hj.M.m9", new double[]{55.0 / 6, 35, 16});
        for (int i = 0; i < PROFILES.size(); i++) {
            for (final Map.Entry<String, String> twin : twins.entrySet()) {
                final double javaValue = value(PROFILES.get(i), java, twin.getKey());
                final double kotlinValue = value(PROFILES.get(i), kotlin, twin.getValue());
                assertEquals(PROFILES.get(i).getId() + " of " + twin.getKey(), expected.get(twin.getKey())[i],
                        javaValue, 1e-9);
                assertEquals(PROFILES.get(i).getId() + " of " + twin.getValue(), javaValue, kotlinValue, 1e-9);
            }
        }
    }

    // ---- the two depths ----

    public void testTheDepthWithoutNestedCodeAgainstTheDepthWithIt() {
        final PsiFile file = add("""
                fun m5(a: Int) { each { if (a > 0) { each { } } } }
                fun m6(a: A): Runnable = object : Runnable { override fun run() { a.twice(1) } }
                """);
        assertEquals(1, KotlinControlFlow.nestingDepthWithoutNestedCode(function(file, "m5")));
        assertEquals(0, KotlinControlFlow.nestingDepthWithoutNestedCode(function(file, "m6")));
        assertEquals(3, KotlinControlFlow.nestingDepth(function(file, "m5")));
        assertEquals(1, KotlinControlFlow.nestingDepth(function(file, "m6")));
    }
}
