package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.KeyedMeasurement;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.Metric;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/// The Halstead metrics of the Kotlin rows (`method.halstead-*` and `class.halstead-*`), by the tables of "Halstead"
/// of the design ([KotlinHalstead]). The values are those of the prototype of the rule, run in 262 and 263, except
/// those marked "by hand" and those of the cases with a qualified name (`a.v`, `s?.length`), worked out by hand when a
/// qualified name became a single operand; the twin test computes the Java code of the same cases in the same test.
public class KotlinHalsteadTest extends MetricTestCase {

    private static final String PRELUDE = """
            package h
            class A(val v: Int) { var w = 0; fun twice(x: Int): Int { return x * 2 } }
            const val MAX = 3
            enum class Color { RED }
            fun each(f: () -> Unit) {}
            """;

    private static final String JT = """
            package h;
            public class JT { public String getName() { return ""; } public int f; public static final int K = 1; }
            """;

    private static final String JAVA_TWIN = """
            package hj;
            class A { int v; int w = 0; int twice(int x) { return x * 2; } }
            class M {
                boolean m5(Object o, String s) { return o instanceof A && s != null; }
                void m8(java.util.List<Integer> xs) { for (int x : xs) { if (x == 1) continue; } }
                int m9(A a) { a.w = 1; a.w += 2; return a.w++; }
                int m10(A a) { return a.v; }
            }
            """;

    private static final List<Metric> METHOD_METRICS = List.of(MethodMetrics.HALSTEAD_LENGTH,
            MethodMetrics.HALSTEAD_VOCABULARY, MethodMetrics.HALSTEAD_DIFFICULTY, MethodMetrics.HALSTEAD_VOLUME,
            MethodMetrics.HALSTEAD_EFFORT, MethodMetrics.HALSTEAD_BUGS);

    private static final List<Metric> CLASS_METRICS = List.of(ClassMetrics.HALSTEAD_LENGTH,
            ClassMetrics.HALSTEAD_VOCABULARY, ClassMetrics.HALSTEAD_DIFFICULTY, ClassMetrics.HALSTEAD_VOLUME,
            ClassMetrics.HALSTEAD_EFFORT, ClassMetrics.HALSTEAD_BUGS);

    // the prelude and the code in h/H.kt, next to h/JT.java; only the Kotlin file is measured
    private PsiFile add(String code) {
        myFixture.addFileToProject("h/JT.java", JT);
        return myFixture.addFileToProject("h/H.kt", PRELUDE + code + "\n");
    }

    private double value(Metric metric, PsiFile file, String key) {
        final Map<String, Double> values = KotlinFixtures.inBackground(() -> calculate(metric, List.of(file)));
        final Double value = values.get(key);
        assertNotNull(metric.getId() + ": no row " + key + " in " + values, value);
        return value;
    }

    private void assertMethod(String code, String key, double length, double vocabulary, double difficulty) {
        final PsiFile file = add(code);
        assertEquals("length", length, value(MethodMetrics.HALSTEAD_LENGTH, file, key), 1e-9);
        assertEquals("vocabulary", vocabulary, value(MethodMetrics.HALSTEAD_VOCABULARY, file, key), 1e-9);
        assertEquals("difficulty", difficulty, value(MethodMetrics.HALSTEAD_DIFFICULTY, file, key), 1e-9);
    }

    private void assertMethod(String code, String key, double length, double vocabulary) {
        final PsiFile file = add(code);
        assertEquals("length", length, value(MethodMetrics.HALSTEAD_LENGTH, file, key), 1e-9);
        assertEquals("vocabulary", vocabulary, value(MethodMetrics.HALSTEAD_VOCABULARY, file, key), 1e-9);
    }

    private void assertClass(PsiFile file, String key, double length, double vocabulary, double difficulty) {
        assertEquals("length", length, value(ClassMetrics.HALSTEAD_LENGTH, file, key), 1e-9);
        assertEquals("vocabulary", vocabulary, value(ClassMetrics.HALSTEAD_VOCABULARY, file, key), 1e-9);
        assertEquals("difficulty", difficulty, value(ClassMetrics.HALSTEAD_DIFFICULTY, file, key), 1e-9);
    }

    // ---- method rows: the table of the plan ----

    public void testAVariableWithAValueAndAQualifiedProperty() {
        assertMethod("fun m(a: A): Int { val y = a.v + 1; return y }", "h.HKt.m(A)", 9, 8, 10.0 / 3);
    }

    public void testACallIsToldApartByWhatItCalls() {
        assertMethod("fun m(a: A, y: Int): Int { return a.twice(y) + a.twice(y) }", "h.HKt.m(A, Int)", 9, 6, 4.0);
    }

    public void testAnIfAPrefixAndAConstVal() {
        assertMethod("fun m(x: Int): Int { if (x > MAX) { return 1 }; return -x }", "h.HKt.m(Int)", 10, 8, 10.0 / 3);
    }

    public void testACreationIsOneOperator() {
        assertMethod("fun m(): Any { return A(1) }", "h.HKt.m()", 4, 4, 1.5);
    }

    public void testIsCountsOnce() {
        assertMethod("fun m(o: Any, s: String?): Boolean { return o is A && s != null }", "h.HKt.m(Any, String?)",
                8, 8, 2.5);
    }

    public void testAnIfUsedAsAValueAndAConstantOperation() {
        assertMethod("fun m(x: Int): Int { return if (x > 0) x else 1 + 2 }", "h.HKt.m(Int)", 9, 8, 10.0 / 3);
    }

    public void testATemplateAndWhatItInterpolates() {
        assertMethod("fun m(y: Int): String { return \"a $y\" }", "h.HKt.m(Int)", 4, 4, 1.0);
    }

    public void testAForLoop() {
        assertMethod("fun m(xs: List<Int>) { for (x in xs) { if (x == 1) continue } }", "h.HKt.m(List<Int>)",
                9, 9, 3.0);
    }

    public void testAssignmentsAndAPostfix() {
        assertMethod("fun m(a: A): Int { a.w = 1; a.w += 2; return a.w++ }", "h.HKt.m(A)", 10, 8, 25.0 / 6);
    }

    public void testAPropertyOfAString() {
        assertMethod("fun m(s: String): Int { return s.length }", "h.HKt.m(String)", 3, 3, 1.0);
    }

    // by hand: in `o.f(1)` f is a property of o, and so is k in `o.k(o, 1)`; in `o.g(1)` g is a parameter
    public void testACalledVariableIsAnOperandNextToItsCall() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final PsiFile file = add("""
                class O { val f: (Int) -> Int = { it }; val k: O.(Int) -> Int = { it } }
                fun m1(o: O): Int { return o.f(1) }
                fun m2(o: O): Int { return o.k(o, 1) }
                fun m3(o: O): Int { val k = o.k; return k(o, 1) }
                fun m4(o: O, g: O.(Int) -> Int): Int { return o.g(1) }
                fun m5(o: O): Int { return o.run { f(1) } }
                """);
        assertEquals(Map.of("h.HKt.m1(O)", 5.0, "h.HKt.m2(O)", 6.0, "h.HKt.m3(O)", 10.0,
                "h.HKt.m4(O, O.(Int) -> Int)", 6.0, "h.HKt.m5(O)", 7.0),
                methodsOfTheFile(MethodMetrics.HALSTEAD_LENGTH, file));
        assertEquals(Map.of("h.HKt.m1(O)", 5.0, "h.HKt.m2(O)", 6.0, "h.HKt.m3(O)", 9.0,
                "h.HKt.m4(O, O.(Int) -> Int)", 6.0, "h.HKt.m5(O)", 7.0),
                methodsOfTheFile(MethodMetrics.HALSTEAD_VOCABULARY, file));
    }

    // the rows of the functions m1, m2... of the file
    private Map<String, Double> methodsOfTheFile(Metric metric, PsiFile file) {
        final Map<String, Double> values =
                new HashMap<>(KotlinFixtures.inBackground(() -> calculate(metric, List.of(file))));
        values.keySet().removeIf(key -> !key.startsWith("h.HKt.m"));
        return values;
    }

    // by hand: a class that takes a property from two supertypes has no declaration of it
    public void testAPropertyOfTwoSupertypesIsAnOperand() {
        final PsiFile file = add("""
                interface P1 { val size: Int }
                interface P2 { val size: Int }
                interface Both : P1, P2
                fun m1(b: Both): Int { return b.size + b.size }
                """);
        // fun, return, +; b.size twice
        assertEquals(Map.of("h.HKt.m1(Both)", 5.0), methodsOfTheFile(MethodMetrics.HALSTEAD_LENGTH, file));
        assertEquals(Map.of("h.HKt.m1(Both)", 4.0), methodsOfTheFile(MethodMetrics.HALSTEAD_VOCABULARY, file));
    }

    public void testAnExpressionBody() {
        assertMethod("fun m(a: A) = a.v", "h.HKt.m(A)", 3, 3, 1.0);
    }

    public void testAJavaGetterAFieldAndAConstant() {
        assertMethod("fun m(j: JT) = j.name + j.f + JT.K", "h.HKt.m(JT)", 7, 6, 1.5);
    }

    public void testAnEnumEntry() {
        assertMethod("fun m() = Color.RED", "h.HKt.m()", 3, 3, 1.0);
    }

    public void testDefaultValuesASafeCallAndAnElvis() {
        // the receiver s of s?.length is part of that operand
        assertMethod("fun m(k: Int = 2, s: String? = null) = s?.length ?: k", "h.HKt.m(Int, String?)", 12, 9, 2.4);
    }

    public void testADestructuring() {
        assertMethod("fun m(p: Pair<Int, Int>): Int { val (a, b) = p; return a + b }", "h.HKt.m(Pair<Int, Int>)",
                10, 8, 25.0 / 6);
    }

    public void testAnnotationsAndAnUnresolvedCallCountNothing() {
        assertMethod("@Suppress(\"x\") private fun m() { missing() }", "h.HKt.m()", 2, 2, 0.0);
    }

    public void testAStringLiteral() {
        assertMethod("fun m() = \"lit\"", "h.HKt.m()", 3, 3, 1.0);
    }

    public void testAWhen() {
        assertMethod("fun m(x: Int) = when (x) { 1 -> \"a\"; else -> \"b\" }", "h.HKt.m(Int)", 8, 8, 2.0);
    }

    public void testThisIsAnOperator() {
        assertMethod("class M { fun n(): Any { return A(1) }; fun m() = this.n() }", "h.M.m()", 4, 4, 0.0);
    }

    public void testAnObjectExpressionAddsNoCreation() {
        assertMethod("fun m(a: A): Runnable = object : Runnable { override fun run() { a.twice(1) } }", "h.HKt.m(A)",
                8, 7, 2.5);
    }

    public void testLambdas() {
        assertMethod("fun m(a: Int) { each { if (a > 0) { each { } } } }", "h.HKt.m(Int)", 7, 6, 2.0);
    }

    public void testAnAccessor() {
        assertMethod("class P(val v: Int) { val d: Int get() = v * 2 }", "h.P.d.get()", 5, 5, 1.5);
    }

    public void testAnAbstractFunctionHasNoValue() {
        final PsiFile file = add("interface I { fun m() }");
        for (final Metric metric : METHOD_METRICS) {
            final Map<String, Double> values = calculate(metric, List.of(file));
            assertFalse(metric.getId() + ": " + values, values.containsKey("h.I.m()"));
        }
    }

    // ---- method rows: the focus of the review (by hand) ----

    public void testTheNameOfAnArgumentDoesNotCount() {
        assertMethod("fun g(x: Int) {}\nfun m() { g(x = 1) }", "h.HKt.m()", 3, 3);
    }

    public void testNotInCountsOnce() {
        assertMethod("fun m(x: Int, xs: List<Int>) = x !in xs", "h.HKt.m(Int, List<Int>)", 5, 5);
    }

    // `fun`, `=` and `Color.entries`, which resolves to the enum but is a value
    public void testTheEntriesOfAnEnumAreAnOperand() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertMethod("fun m() = Color.entries", "h.HKt.m()", 3, 3);
    }

    public void testAHugeExpressionDoesNotOverflowTheStack() {
        assertMethod("fun m(a: Int) = a" + " + a".repeat(1999), "h.HKt.m(Int)", 4001, 4);
    }

    public void testAnInfixCallWithoutTheStandardLibrary() {
        assertMethod("fun m() = 1 to 2", "h.HKt.m()", 4, 4);
    }

    public void testAnInfixCallWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertMethod("fun m() = 1 to 2", "h.HKt.m()", 5, 5);
    }

    // fun, b and, if it resolves, the call
    public void testTheInvokeOfAVariableWithoutTheStandardLibrary() {
        assertMethod("fun m(b: () -> Unit) { b() }", "h.HKt.m(() -> Unit)", 2, 2);
    }

    public void testTheInvokeOfAVariableWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertMethod("fun m(b: () -> Unit) { b() }", "h.HKt.m(() -> Unit)", 3, 3);
    }

    // ---- the safe call and the spread operator, and the operand of a qualified expression (MTR-29; by hand) ----

    public void testASafeCallIsAnOperator() {
        // fun, =, ?.; s?.length
        assertMethod("fun m(s: String?) = s?.length", "h.HKt.m(String?)", 4, 4);
    }

    public void testASafeCallAndAPlainCallAreTwoOperators() {
        // fun, =, ?. and the call of twice; a and 1
        assertMethod("fun m(a: A?) = a?.twice(1)", "h.HKt.m(A?)", 6, 6);
    }

    public void testTheSpreadOfAnArgumentIsAnOperator() {
        // fun, the call of g and the spread; xs
        assertMethod("fun g(vararg x: Int) {}\nfun m(xs: IntArray) { g(*xs) }", "h.HKt.m(IntArray)", 4, 4);
    }

    public void testTheSpreadIsNotTheMultiplication() {
        // fun, =, +, the call of g, the spread and the multiplication; xs, a, 2
        assertMethod("fun g(vararg x: Int) = 0\nfun m(xs: IntArray, a: Int) = g(*xs) + a * 2", "h.HKt.m(IntArray, Int)",
                9, 9);
    }

    public void testAChainDoesNotDependOnItsLayout() {
        // fun, = and +; c.n.n twice, the same chain in a line and in three
        final PsiFile file = add("class N(val n: N)\n"
                + "fun oneLine(c: N) = c.n.n + c.n.n\n"
                + "fun split(c: N) = c.n.n + c\n    .n\n    .n\n");
        for (final String key : List.of("h.HKt.oneLine(N)", "h.HKt.split(N)")) {
            assertEquals(key, 5, value(MethodMetrics.HALSTEAD_LENGTH, file, key), 1e-9);
            assertEquals(key, 4, value(MethodMetrics.HALSTEAD_VOCABULARY, file, key), 1e-9);
        }
    }

    public void testAChainDoesNotDependOnItsComments() {
        assertMethod("class N(val n: N)\nfun m(c: N) = c.n.n + c /* a */ . /* b */ n // c\n    .n", "h.HKt.m(N)", 5, 4);
    }

    public void testTheSameCodeInTwoLayoutsHasTheSameValues() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final PsiFile file = add("""
                class Item(val ok: Boolean, val id: Int)
                fun oneLine(items: List<Item>) = items.filter { it.ok }.map { it.id }
                fun threeLines(items: List<Item>) = items
                    .filter { it.ok }
                    .map { it.id }
                fun safeOneLine(a: A?) = a?.v ?: a?.v
                fun safeSplit(a: A?) = a
                    ?.v
                    ?: a
                        ?.v
                """);
        final List<Metric> metrics = List.of(MethodMetrics.HALSTEAD_LENGTH, MethodMetrics.HALSTEAD_VOCABULARY,
                MethodMetrics.HALSTEAD_DIFFICULTY, MethodMetrics.HALSTEAD_VOLUME, MethodMetrics.HALSTEAD_EFFORT,
                MethodMetrics.HALSTEAD_BUGS);
        final Map<String, String> twins = Map.of("h.HKt.threeLines(List<Item>)", "h.HKt.oneLine(List<Item>)",
                "h.HKt.safeSplit(A?)", "h.HKt.safeOneLine(A?)");
        for (final Metric metric : metrics) {
            for (final Map.Entry<String, String> twin : twins.entrySet()) {
                assertEquals(metric.getId() + " of " + twin.getKey(), value(metric, file, twin.getValue()),
                        value(metric, file, twin.getKey()), 1e-9);
            }
        }
    }

    // ---- the constructor calls that create nothing (M1 of the review of batch 3; by hand) ----

    public void testThisOfASecondaryConstructorIsACall() {
        // constructor, this and the constructor it calls; x and 0
        assertMethod("class S { constructor(x: Int) : this(x, 0); constructor(x: Int, y: Int) }",
                "h.S.constructor(Int)", 5, 5, 1.5);
    }

    public void testSuperOfASecondaryConstructorIsACall() {
        // constructor, super and the constructor it calls; x
        assertMethod("open class B(x: Int)\nclass S : B { constructor(x: Int) : super(x) }",
                "h.S.constructor(Int)", 4, 4, 1.5);
    }

    public void testAnImplicitDelegationAddsNothing() {
        // constructor and each: the super() that is not written is no call, as in Java
        assertMethod("open class B\nclass S : B { constructor(x: Int) { each { } } }", "h.S.constructor(Int)",
                2, 2, 0.0);
    }

    public void testASupertypeCallWithArgumentsIsACall() {
        // class and the constructor it calls; x
        assertClass(add("open class B(x: Int)\nclass S(x: Int) : B(x)"), "h.S", 3, 3, 1.0);
    }

    public void testASupertypeCallWithoutArgumentsAddsNothing() {
        // as the super() that Java does not write
        assertClass(add("open class B\nclass S : B()"), "h.S", 1, 1, 0.0);
    }

    public void testTheSupertypeCallOfAnObjectExpressionAddsNothing() {
        // fun, = and object; 1: the `new B(1) { }` of Java adds no call either
        assertMethod("open class B(x: Int)\nfun m(): Any = object : B(1) { }", "h.HKt.m()", 4, 4, 1.5);
    }

    public void testTheConstructorCallsGiveWhatJavaGives() {
        final PsiFile kotlin = add("""
                open class B(x: Int)
                class S1 { constructor(x: Int, y: Int); constructor(x: Int) : this(x, 0) }
                class S2 : B { constructor(x: Int) : super(x) }
                """);
        // the two constructors of S1 share the key hj.S1.S1: the one measured is the last
        final PsiFile java = myFixture.addFileToProject("hj/S.java", """
                package hj;
                class B { B(int x) { } }
                class S1 { S1(int x, int y) { } S1(int x) { this(x, 0); } }
                class S2 extends B { S2(int x) { super(x); } }
                """);
        final Map<String, String> twins = Map.of("hj.S1.S1", "h.S1.constructor(Int)",
                "hj.S2.S2", "h.S2.constructor(Int)");
        final Map<String, double[]> expected = Map.of("hj.S1.S1", new double[]{5, 5}, "hj.S2.S2", new double[]{4, 4});
        final List<Metric> metrics = List.of(MethodMetrics.HALSTEAD_LENGTH, MethodMetrics.HALSTEAD_VOCABULARY);
        for (int i = 0; i < metrics.size(); i++) {
            for (final Map.Entry<String, String> twin : twins.entrySet()) {
                final double javaValue = value(metrics.get(i), java, twin.getKey());
                final double kotlinValue = value(metrics.get(i), kotlin, twin.getValue());
                assertEquals(metrics.get(i).getId() + " of " + twin.getKey(), expected.get(twin.getKey())[i],
                        javaValue, 1e-9);
                assertEquals(metrics.get(i).getId() + " of " + twin.getValue(), javaValue, kotlinValue, 1e-9);
            }
        }
    }

    // ---- the other three measures ----

    public void testVolumeEffortAndBugsComeFromTheFormulas() {
        final PsiFile file = add("fun m(a: A): Int { val y = a.v + 1; return y }");
        final double volume = 9 * Math.log(8) / Math.log(2);
        final double effort = 10.0 / 3 * volume;
        assertEquals(volume, value(MethodMetrics.HALSTEAD_VOLUME, file, "h.HKt.m(A)"), 1e-9);
        assertEquals(effort, value(MethodMetrics.HALSTEAD_EFFORT, file, "h.HKt.m(A)"), 1e-9);
        assertEquals(Math.pow(effort, 2.0 / 3.0) / 3000, value(MethodMetrics.HALSTEAD_BUGS, file, "h.HKt.m(A)"),
                1e-9);
    }

    // ---- the twin of Java, in the same test ----

    // m9 and m10: a qualified name is one operand in both languages. (Kotlin's `s.length`, a property and so one
    // operand, is no twin of Java's `s.length()`, a call of an operator on the operand `s`.)

    public void testTheTwinCasesGiveWhatJavaGives() {
        final PsiFile kotlin = add("""
                fun m5(o: Any, s: String?): Boolean { return o is A && s != null }
                fun m8(xs: List<Int>) { for (x in xs) { if (x == 1) continue } }
                fun m9(a: A): Int { a.w = 1; a.w += 2; return a.w++ }
                fun m10(a: A): Int { return a.v }
                """);
        final PsiFile java = myFixture.addFileToProject("hj/M.java", JAVA_TWIN);
        final Map<String, String> twins = Map.of("hj.M.m5", "h.HKt.m5(Any, String?)",
                "hj.M.m8", "h.HKt.m8(List<Int>)", "hj.M.m9", "h.HKt.m9(A)", "hj.M.m10", "h.HKt.m10(A)");
        final Map<String, double[]> expected = Map.of("hj.M.m5", new double[]{8, 8}, "hj.M.m8", new double[]{9, 9},
                "hj.M.m9", new double[]{10, 8}, "hj.M.m10", new double[]{3, 3});
        final List<Metric> metrics = List.of(MethodMetrics.HALSTEAD_LENGTH, MethodMetrics.HALSTEAD_VOCABULARY);
        for (int i = 0; i < metrics.size(); i++) {
            for (final Map.Entry<String, String> twin : twins.entrySet()) {
                final double javaValue = value(metrics.get(i), java, twin.getKey());
                final double kotlinValue = value(metrics.get(i), kotlin, twin.getValue());
                assertEquals(metrics.get(i).getId() + " of " + twin.getKey(), expected.get(twin.getKey())[i],
                        javaValue, 1e-9);
                assertEquals(metrics.get(i).getId() + " of " + twin.getValue(), javaValue, kotlinValue, 1e-9);
            }
        }
    }

    // ---- class rows ----

    public void testTheClassOfThePrelude() {
        assertClass(add(""), "h.A", 11, 11, 3.5);
    }

    public void testANestedClassIsMeasuredOnItsOwn() {
        final PsiFile file = add("class Outer { val a = 1; class In { val b = 2 } }");
        assertClass(file, "h.Outer", 5, 5, 1.5);
        assertClass(file, "h.Outer.In", 5, 5, 1.5);
    }

    public void testAnEnumEntryWithArgumentsAndABodyCountsOnce() {
        assertClass(add("enum class En(val x: Int) { A(1) { override fun f() = 2 }; open fun f() = 0 }"), "h.En",
                12, 10, 3.5);
    }

    public void testAnInitializerAnAccessorAndACompanion() {
        final PsiFile file = add("class P(val v: Int) { init { each { } }; val d: Int get() = v * 2; var e = v; "
                + "companion object { const val K = 1 } }");
        assertClass(file, "h.P", 14, 11, 16.0 / 3);
        assertClass(file, "h.P.Companion", 7, 7, 2.5);
    }

    public void testAnInterfaceHasNoClassValue() {
        final PsiFile file = add("interface I { fun m() }");
        for (final Metric metric : CLASS_METRICS) {
            final Map<String, Double> values = calculate(metric, List.of(file));
            assertFalse(metric.getId() + ": " + values, values.containsKey("h.I"));
        }
    }

    // ---- half-written code and cancellation (the focus of the review) ----

    public void testAHalfWrittenFileThrowsNothing() {
        final PsiFile file = add("class Broken { fun m() { missing(; K(");
        for (final Metric metric : METHOD_METRICS) {
            calculate(metric, List.of(file));
        }
        for (final Metric metric : CLASS_METRICS) {
            calculate(metric, List.of(file));
        }
        assertEquals(11.0, value(ClassMetrics.HALSTEAD_LENGTH, file, "h.A"));
    }

    public void testTheMeasureStopsWhenTheRunIsCancelled() {
        final PsiFile file = add("fun m() {\n" + "each { }\n".repeat(2_000) + "}");
        final LanguageMeasure measure = KotlinComputations.measure(MethodMetrics.HALSTEAD_LENGTH.getId());
        assertNotNull(measure);
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final AtomicInteger values = new AtomicInteger();
        final KeyedMeasurement out = new KeyedMeasurement() {
            @Override
            public void value(@NotNull String key, @NotNull PsiElement element, double value) {
                values.incrementAndGet();
            }

            @Override
            public void ratio(@NotNull String key, @NotNull PsiElement element, double numerator,
                              double denominator) {
                values.incrementAndGet();
            }
        };
        try {
            ProgressManager.getInstance().runProcess(() -> {
                indicator.cancel();
                measure.measure(file, new SimpleRunContext(getProject(), new AnalysisScope(getProject())), out);
            }, indicator);
            fail("The measure must stop when the run is cancelled");
        } catch (ProcessCanceledException expected) {
            assertEquals(0, values.get());
        }
    }

    // The creation is an operator, as by the name of the class
    public void testCreatingAnObjectThroughATypeAlias() {
        final PsiFile file = add("typealias B = A\nfun direct() { A(1) }\nfun alias() { B(1) }");
        for (Metric metric : METHOD_METRICS) {
            assertEquals(metric.getId(), value(metric, file, "h.HKt.direct()"), value(metric, file, "h.HKt.alias()"));
        }
        assertEquals(3.0, value(MethodMetrics.HALSTEAD_LENGTH, file, "h.HKt.alias()"));
    }
}
