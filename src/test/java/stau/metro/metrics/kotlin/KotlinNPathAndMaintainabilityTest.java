package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.complexity.MaintainabilityIndex;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// `method.npath`, `class.npath-max`, `method.mi`, `class.mi-avg` and `class.mi-min` of the Kotlin rows, with the
/// paths computed by hand (`P(x)` is the paths of `x`) and, where it helps, the Java twin computed in the same test.
/// The values are computed in a thread of the pool ([KotlinFixtures#inBackground]).
public class KotlinNPathAndMaintainabilityTest extends MetricTestCase {

    private static final String PRELUDE = """
            enum class Color { RED, GREEN }
            sealed interface Shape
            class Square : Shape
            class Circle : Shape
            fun x() {}
            fun y() {}
            """;

    private int files;

    private List<PsiFile> add(String kotlin) {
        files++;
        return List.of(myFixture.addFileToProject("d" + files + "/p/K.kt", "package p\n" + PRELUDE + kotlin + "\n"));
    }

    // the values over the files, computed off the EDT as a run of the plugin is: whether a `when` without `else` is
    // exhaustive is asked to the Analysis API, which refuses the EDT
    private Map<String, Double> values(Metric metric, List<PsiFile> added) {
        return KotlinFixtures.inBackground(() -> calculate(metric, added));
    }

    // the value of the only row of the function m of class C
    private double method(Metric metric, List<PsiFile> added) {
        final Map<String, Double> values = values(metric, added);
        for (final Map.Entry<String, Double> entry : values.entrySet()) {
            if (entry.getKey().startsWith("p.C.m(")) {
                return entry.getValue();
            }
        }
        throw new AssertionError("no row p.C.m in " + values);
    }

    private double npath(String function) {
        return method(MethodMetrics.NPATH_COMPLEXITY, add("class C { var a = 0; var b = 0; " + function + " }"));
    }

    // ---------------------------------------------------------------- the rules of Java

    public void testAFunctionWithoutBranchesHasOnePath() {
        assertEquals(1.0, npath("fun m() { x(); y() }"));
        assertEquals(1.0, npath("fun m(s: String?) = s!!.length"));
    }

    // the case of the card: 2 × 2
    public void testTwoIfsInARowHaveFourPaths() {
        assertEquals(4.0, npath("fun m() { if (a > 0) x(); if (b > 0) y() }"));
    }

    public void testAnElseIfChainAndANestedIfAdd() {
        assertEquals(3.0, npath("fun m(n: Int) = if (n > 0) 1 else if (n < 0) 2 else 3"));
        assertEquals(3.0, npath("fun m() { if (a > 0) { if (b > 0) x() } }"));
    }

    // 1 + 1 + P(a > 0 && b > 0) - 1
    public void testEachOperatorOfTheConditionAddsAPath() {
        assertEquals(3.0, npath("fun m() { if (a > 0 && b > 0) x() }"));
        assertEquals(4.0, npath("fun m() { if (a > 0 && b > 0 || a < b) x() }"));
    }

    public void testALoopHasItsBodyPlusTheSkippedPath() {
        assertEquals(3.0, npath("fun m(xs: List<Int>) { for (i in xs) { if (i > 0) x() } }"));
        assertEquals(2.0, npath("fun m() { while (a > 0) a-- }"));
        assertEquals(2.0, npath("fun m() { do { a-- } while (a > 0) }"));
    }

    // (1 + 1 + 1) × 2
    public void testCatchesAddAndFinallyMultiplies() {
        assertEquals(6.0, npath("""
                fun m() {
                    try { x() } catch (e: IllegalStateException) { y() } catch (e: RuntimeException) { x() }
                    finally { if (a > 0) y() }
                }"""));
    }

    // ---------------------------------------------------------------- when

    // two entries, plus the path where no entry matches
    public void testAWhenOverAnIntWithoutElseHasTheNoMatchPath() {
        assertEquals(3.0, npath("fun m(n: Int) { when (n) { 1 -> x(); 2 -> y() } }"));
        assertEquals(3.0, npath("fun m(n: Int) { when (n) { 1, 2 -> x(); 3 -> y(); else -> {} } }"));
    }

    // exhaustive without else: no extra path
    public void testAnExhaustiveWhenHasNoExtraPath() {
        assertEquals(2.0, npath("fun m(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2 }"));
        assertEquals(2.0, npath("fun m(s: Shape) = when (s) { is Square -> 1; is Circle -> 2 }"));
        assertEquals(2.0, npath("fun m(t: Boolean) { when (t) { true -> x(); false -> y() } }"));
    }

    // a when without subject is the chain of if and else if: 1 + (1 + 1 - 1) + 1 + 1
    public void testAWhenWithoutSubjectIsAnIfChain() {
        assertEquals(3.0, npath("fun m() { when { a > 0 -> x(); b > 0 -> y(); else -> x() } }"));
        assertEquals(3.0, npath("fun m() { when { a > 0 && b > 0 -> x() } }"));
    }

    // the branches of an entry multiply inside it and add in the when: 2 + 1 + 1
    public void testTheBranchesOfAnEntryAdd() {
        assertEquals(4.0, npath("""
                fun m(n: Int) {
                    when (n) {
                        1 -> if (a > 0) x()
                        2 -> y()
                        else -> x()
                    }
                }"""));
    }

    // the paths of the subject count when it is the initializer of a variable too: P(n ?: k) - 1 + 1 + 1
    public void testTheInitializerOfTheSubjectVariableAddsItsPaths() {
        assertEquals(3.0, npath("fun m(n: Int?, k: Int) = when (val v = n ?: k) { 1 -> v; else -> 0 }"));
        assertEquals(3.0, npath("fun m(n: Int?, k: Int) = when (n ?: k) { 1 -> 1; else -> 0 }"));
    }

    // ---------------------------------------------------------------- ?:, ?. and the scope functions

    public void testAnElvisHasTwoPaths() {
        assertEquals(2.0, npath("fun m(s: String?) = s ?: \"\""));
        assertEquals(4.0, npath("fun m(s: String?, t: String?) { val u = s ?: \"\"; val v = t ?: return }"));
    }

    // each ?. adds the path where the receiver is null
    public void testASafeCallAddsAPath() {
        assertEquals(2.0, npath("fun m(s: String?) = s?.length"));
        assertEquals(3.0, npath("fun m(s: String?) = s?.trim()?.length"));
        assertEquals(4.0, npath("fun m(s: String?) = s?.trim()?.length ?: 0"));
    }

    // the lambda runs in place: 1 + P(lambda) for ?.let, P(lambda) for also
    public void testTheLambdaOfAScopeFunctionCountsInPlace() {
        assertEquals(3.0, npath("fun m(s: String?) { s?.let { if (it.isEmpty()) x() } }"));
        assertEquals(2.0, npath("fun m(s: String) { s.also { if (it.isEmpty()) x() } }"));
        assertEquals(4.0, npath("fun m(s: String?) { s?.let { if (it.isEmpty()) x() else if (a > 0) y() } }"));
    }

    // ---------------------------------------------------------------- the twin of Java

    public void testTheSameCodeHasTheSamePathsInJava() {
        final String java = """
                class J {
                    int a, b;
                    void x() {} void y() {}
                    int m(int n) {
                        if (a > 0 && b > 0) x(); else y();
                        for (int i = 0; i < n; i++) { if (i > a) x(); }
                        int t = a > b ? a : b;
                        try { x(); } catch (RuntimeException e) { y(); }
                        return t;
                    }
                }
                """;
        final String kotlin = """
                fun m(n: Int): Int {
                    if (a > 0 && b > 0) x() else y()
                    for (i in 0 until n) { if (i > a) x() }
                    val t = if (a > b) a else b
                    try { x() } catch (e: RuntimeException) { y() }
                    return t
                }""";
        final double javaPaths = calculate(MethodMetrics.NPATH_COMPLEXITY, java).get("J.m");
        // (3) × (2 + 1) × 2 × (1 + 1)
        assertEquals(36.0, javaPaths);
        assertEquals(javaPaths, npath(kotlin));
    }

    // ---------------------------------------------------------------- the rows and the class

    public void testTheInitializationIsARowAndTheClassHasTheHighest() {
        final List<PsiFile> added = add("""
                class D(val n: Int) {
                    val sign = if (n > 0) 1 else if (n < 0) -1 else 0
                    fun two() { if (n > 0) x(); if (n > 1) y() }
                    fun one() = n
                }
                abstract class E { abstract fun none() }
                """);
        final Map<String, Double> methods = values(MethodMetrics.NPATH_COMPLEXITY, added);
        assertEquals(methods.toString(), 3.0, methods.get("p.D.<init>(Int)"));
        assertEquals(methods.toString(), 4.0, methods.get("p.D.two()"));
        assertFalse(methods.toString(), methods.containsKey("p.E.none()"));
        final Map<String, Double> classes = values(ClassMetrics.MAXIMUM_NPATH_COMPLEXITY, added);
        assertEquals(classes.toString(), 4.0, classes.get("p.D"));
        assertFalse(classes.toString(), classes.containsKey("p.E"));
    }

    public void testThePathsSaturateAtTenToTheNinth() {
        assertEquals(1e9, npath("fun m() { " + "if (a > 0) x(); ".repeat(40) + "}"));
    }

    // ---------------------------------------------------------------- maintainability index

    // the index of each row is the formula over its Halstead volume, its cyclomatic complexity and its lines
    public void testTheIndexOfARowIsTheFormulaOverItsMeasures() {
        final List<PsiFile> added = add("""
                class C(val n: Int) {
                    val half = n / 2
                    fun m(xs: List<Int>): Int {
                        var total = 0
                        for (i in xs) {
                            total += when {
                                i > n -> i * 2
                                i < half -> i - half
                                else -> 0
                            }
                        }
                        return total
                    }
                    fun one() = n
                }
                """);
        final Map<String, Double> index = values(MethodMetrics.MAINTAINABILITY_INDEX, added);
        final Map<String, Double> volume = values(MethodMetrics.HALSTEAD_VOLUME, added);
        final Map<String, Double> complexity = values(MethodMetrics.CYCLOMATIC_COMPLEXITY, added);
        final Map<String, Double> lines = values(MethodMetrics.LINES_OF_CODE, added);
        assertEquals(Map.of(), mismatches(index, volume, complexity, lines));
        assertEquals(index.toString(), 3, index.keySet().stream().filter(key -> key.startsWith("p.C.")).count());
        final double init = row(index, "p.C.<init>(");
        final double m = row(index, "p.C.m(");
        final double one = row(index, "p.C.one(");
        assertTrue(index.toString(), one > m);
        assertEquals((init + m + one) / 3, values(ClassMetrics.AVERAGE_MAINTAINABILITY_INDEX, added).get("p.C"),
                1e-9);
        assertEquals(Math.min(init, Math.min(m, one)),
                values(ClassMetrics.MINIMUM_MAINTAINABILITY_INDEX, added).get("p.C"), 1e-9);
    }

    private static double row(Map<String, Double> values, String prefix) {
        return values.entrySet().stream().filter(entry -> entry.getKey().startsWith(prefix)).findFirst()
                .orElseThrow(() -> new AssertionError("no row " + prefix + " in " + values)).getValue();
    }

    // the rows whose index is not the formula over their measures
    private static Map<String, String> mismatches(Map<String, Double> index, Map<String, Double> volume,
                                                  Map<String, Double> complexity, Map<String, Double> lines) {
        final Map<String, String> wrong = new java.util.TreeMap<>();
        index.forEach((key, value) -> {
            final double expected = MaintainabilityIndex.of(volume.get(key), complexity.get(key).intValue(),
                    lines.get(key).intValue());
            if (Math.abs(expected - value) > 1e-9) {
                wrong.put(key, value + " instead of " + expected);
            }
        });
        return wrong;
    }
}
