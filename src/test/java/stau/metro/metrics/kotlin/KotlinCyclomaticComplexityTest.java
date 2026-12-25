package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The cyclomatic complexity of the Kotlin rows (`method.cc`, `ev`, `iv`, `class.wmc`, `ocavg`, `ocmax`), twins of
/// the Java ones: the cases of `MethodMetricValuesTest` and `ClassMetricValuesTest` that have a Kotlin equivalent,
/// translated, expect the same value. The values are computed in a thread of the pool, off the EDT as a run of the
/// plugin is ([KotlinFixtures#inBackground]): whether a `when` without `else` is exhaustive is asked to the Analysis
/// API, which refuses the EDT.
public class KotlinCyclomaticComplexityTest extends MetricTestCase {

    private int files;

    // the code goes in a file K.kt of package p, in a directory of its own for each call
    private Map<String, Double> calculate(Metric metric, String code) {
        final PsiFile file = myFixture.addFileToProject("d" + (++files) + "/p/K.kt", "package p\n" + code + "\n");
        return KotlinFixtures.inBackground(() -> calculate(metric, List.of(file)));
    }

    private double cc(String code) {
        final Map<String, Double> values = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, code);
        assertEquals(values.toString(), 1, values.size());
        return values.values().iterator().next();
    }

    public void testIf() {
        assertEquals(2.0, cc("fun f(a: Int) = if (a > 0) 1 else 2"));
    }

    public void testLoops() {
        assertEquals(4.0, cc("fun f(l: List<Int>) { for (x in l) { while (true) { do { } while (false) } } }"));
    }

    public void testWhenEntriesButElse() {
        assertEquals(3.0, cc("fun f(a: Int) = when (a) { 1, 2 -> \"x\"; 3 -> \"y\"; else -> \"z\" }"));
    }

    public void testAnExhaustiveWhenWithoutElseCountsAsTheChainOfIfItReplaces() {
        // the last entry is the else: 2 decisions, as the if and the else if of the chain
        final Map<String, Double> values = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, """
                enum class Color { RED, GREEN, BLUE }
                fun exhaustive(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2; Color.BLUE -> 3 }
                fun withElse(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2; else -> 3 }
                fun chain(c: Color) = if (c == Color.RED) 1 else if (c == Color.GREEN) 2 else 3
                fun statement(c: Color) { when (c) { Color.RED -> println(1); Color.GREEN -> println(2); Color.BLUE -> { } } }
                fun variable(c: () -> Color) = when (val v = c()) { Color.RED -> 1; Color.GREEN -> 2; Color.BLUE -> 3 }""");
        assertEquals(3.0, values.get("p.KKt.exhaustive(Color)"));
        assertEquals(3.0, values.get("p.KKt.withElse(Color)"));
        assertEquals(3.0, values.get("p.KKt.chain(Color)"));
        assertEquals(3.0, values.get("p.KKt.statement(Color)"));
        assertEquals(3.0, values.get("p.KKt.variable(() -> Color)"));
    }

    public void testAnExhaustiveWhenOverASealedTypeOrABoolean() {
        final Map<String, Double> values = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, """
                sealed interface Shape
                class Square : Shape
                class Circle : Shape
                fun sealed(s: Shape) = when (s) { is Square -> 1; is Circle -> 2 }
                fun sealedChain(s: Shape) = if (s is Square) 1 else 2
                fun bool(b: Boolean) { when (b) { true -> println(1); false -> println(2) } }
                fun boolChain(b: Boolean) { if (b) println(1) else println(2) }""");
        assertEquals(2.0, values.get("p.KKt.sealed(Shape)"));
        assertEquals(2.0, values.get("p.KKt.sealedChain(Shape)"));
        assertEquals(2.0, values.get("p.KKt.bool(Boolean)"));
        assertEquals(2.0, values.get("p.KKt.boolChain(Boolean)"));
    }

    public void testAnExhaustiveJavaSwitchCountsAsTheKotlinWhen() {
        // the same cases in both languages: the last group of the switch, like the last entry of the when, is the else
        final String directory = "d" + (++files) + "/p/";
        final PsiFile java = myFixture.addFileToProject(directory + "J.java", """
                package p;
                enum JColor { RED, GREEN, BLUE }
                sealed interface JShape permits JSquare, JCircle {}
                final class JSquare implements JShape {}
                final class JCircle implements JShape {}
                class J {
                    static int color(JColor c) { return switch (c) { case RED -> 1; case GREEN -> 2; case BLUE -> 3; }; }
                    static int shape(JShape s) { return switch (s) { case JSquare q -> 1; case JCircle r -> 2; }; }
                    static int any(Object o) { return switch (o) { case String s -> 1; case Object x -> 2; }; }
                }
                """);
        final PsiFile kotlin = myFixture.addFileToProject(directory + "K.kt", """
                package p
                enum class Color { RED, GREEN, BLUE }
                sealed interface Shape
                class Square : Shape
                class Circle : Shape
                fun color(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2; Color.BLUE -> 3 }
                fun shape(s: Shape) = when (s) { is Square -> 1; is Circle -> 2 }
                fun any(o: Any) = when (o) { is String -> 1; else -> 2 }
                """);
        final Map<String, Double> values = KotlinFixtures.inBackground(
                () -> calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, List.of(java, kotlin)));
        assertEquals(values.toString(), 3.0, values.get("p.KKt.color(Color)"));
        assertEquals(values.toString(), 3.0, values.get("p.J.color"));
        assertEquals(values.toString(), 2.0, values.get("p.KKt.shape(Shape)"));
        assertEquals(values.toString(), 2.0, values.get("p.J.shape"));
        assertEquals(values.toString(), 2.0, values.get("p.KKt.any(Any)"));
        assertEquals(values.toString(), 2.0, values.get("p.J.any"));
    }

    public void testAWhenThatIsNotExhaustiveDecidesEveryEntry() {
        // a statement over an Int, and a when without subject: their last entry may not run
        assertEquals(3.0, cc("fun f(a: Int) { when (a) { 1 -> println(1); 2 -> println(2) } }"));
        assertEquals(3.0, cc("fun f(a: Int) { when { a > 0 -> println(1); a < 0 -> println(2) } }"));
    }

    public void testTheLastEntryOfAnExhaustiveWhenIsNotADecisionOfEvOrIv() {
        final Map<String, Double> values = calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, """
                fun f(b: Boolean): Int { when (b) { true -> return 1; false -> return 2 } }""");
        assertEquals(2.0, values.get("p.KKt.f(Boolean)"));
        assertEquals(Map.of("p.KKt.f(Boolean)", 2.0), calculate(MethodMetrics.DESIGN_COMPLEXITY,
                "fun f(b: Boolean) { when (b) { true -> println(1); false -> println(2) } }"));
    }

    public void testWhenGuard() {
        assertEquals(3.0, cc("fun f(a: Any) = when (a) { is String if a.isEmpty() -> 1; else -> 2 }"));
    }

    public void testLogicalOperators() {
        assertEquals(3.0, cc("fun f(a: Boolean, b: Boolean, c: Boolean) = a && b || c"));
    }

    public void testElvis() {
        assertEquals(2.0, cc("fun f(s: String?) = s?.length ?: 0"));
    }

    public void testNotNullAssertion() {
        assertEquals(1.0, cc("fun f(s: String?) = s!!.length"));
    }

    public void testCatchesButNotFinally() {
        assertEquals(3.0, cc("fun f() { try { } catch (e: Exception) { } catch (e: Error) { } finally { } }"));
    }

    public void testLambdasCount() {
        assertEquals(2.0, cc("fun f(l: List<Int>) { l.forEach { if (it > 0) println(it) } }"));
    }

    public void testLocalFunctionsCountForTheirFunction() {
        assertEquals(Map.of("p.KKt.f()", 2.0), calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                "fun f() { fun g(a: Int) = if (a > 0) 1 else 2 }"));
    }

    public void testAccessor() {
        assertEquals(Map.of("p.C.<init>(Int)", 1.0, "p.C.pos.get()", 2.0), calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                "class C(val x: Int) { val pos: Boolean get() = if (x > 0) true else false }"));
    }

    public void testFunctionsWithoutBodyHaveNoValue() {
        assertEquals(Map.of(), calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                "abstract class A { abstract fun f() }\ninterface I { fun i() }"));
    }

    public void testAHugeExpressionDoesNotOverflowTheStack() {
        assertEquals(2001.0, cc("fun f(a: Boolean) = " + "a || ".repeat(2000) + "a"));
    }

    public void testWeightedMethodComplexityCountsBranchesOnly() {
        assertEquals(Map.of("p.C", 3.0), calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, """
                class C {
                    fun a(x: Boolean, y: Boolean) = if (x && y) 1 else 2
                    fun b() { try { } catch (e: Exception) { } }
                }"""));
    }

    // ---- ev, from MethodMetricValuesTest ----

    public void testEssentialComplexityLooksIntoEntriesLoopsAndCatchesInsideADecision() {
        final Map<String, Double> values = calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, """
                class A {
                    fun arrow(a: Boolean, k: Int): Int {
                        if (a) { when (k) { 1 -> { return 1 } else -> { } } }
                        return 0
                    }
                    fun labeled(a: Boolean): Int {
                        if (a) { out@ while (a) { return 1 } }
                        return 0
                    }
                    fun unlabeled(a: Boolean): Int {
                        if (a) { while (a) { return 1 } }
                        return 0
                    }
                    fun tryCatch(): Int { try { return f() } catch (e: RuntimeException) { return -1 } }
                    fun f(): Int { return 0 }
                }""");
        assertEquals(3.0, values.get("p.A.arrow(Boolean, Int)"));
        assertEquals(3.0, values.get("p.A.labeled(Boolean)"));
        assertEquals(3.0, values.get("p.A.unlabeled(Boolean)"));
        assertEquals(2.0, values.get("p.A.tryCatch()"));
        assertEquals(1.0, values.get("p.A.f()"));
    }

    public void testEssentialAndDesignComplexityOfWhenEntries() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", """
                package p
                class A {
                    fun f(k: Int): Int { when (k) { 1 -> { log(); return 1 } else -> { return 0 } } }
                    fun g(k: Int) { when (k) { 1 -> { foo() } else -> {} } }
                    fun log() {}
                    fun foo() {}
                }
                """);
        assertEquals(2.0, calculate(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, List.of(file)).get("p.A.f(Int)"));
        assertEquals(2.0, calculate(MethodMetrics.DESIGN_COMPLEXITY, List.of(file)).get("p.A.g(Int)"));
    }

    // ---- iv, from MethodMetricValuesTest ----

    public void testDesignComplexitySeparatesConditionFromBranchAndCountsCreationsAndReferences() {
        final Map<String, Double> design = calculate(MethodMetrics.DESIGN_COMPLEXITY, """
                class A {
                    var b = false
                    var x = 0
                    fun isA() = true
                    fun isB() = true
                    fun condition() { if (isA() && b) { x = 1 } }
                    fun operand() { if (b && isB()) { x = 1 } }
                    fun creation(p: Boolean) { if (p) { StringBuilder() } }
                    fun reference(p: Boolean) { var r: () -> Unit; if (p) { r = this::condition } }
                    fun constructorReference(p: Boolean) { var f: () -> A; if (p) { f = ::A } }
                    fun nested() { if (b && (b || isB())) { x = 1 } }
                    fun chain() { if (b && b && isB()) { x = 1 } }
                    fun negation() { if (b && !isB()) { x = 1 } }
                    fun anonymous(p: Boolean) { var r: Runnable; if (p) { r = object : Runnable { override fun run() { } } } }
                }""");
        assertEquals(1.0, design.get("p.A.condition()"));
        assertEquals(2.0, design.get("p.A.operand()"));
        assertEquals(2.0, design.get("p.A.creation(Boolean)"));
        assertEquals(2.0, design.get("p.A.reference(Boolean)"));
        assertEquals(2.0, design.get("p.A.constructorReference(Boolean)"));
        assertEquals(3.0, design.get("p.A.nested()"));
        assertEquals(3.0, design.get("p.A.chain()"));
        assertEquals(2.0, design.get("p.A.negation()"));
        assertEquals(2.0, design.get("p.A.anonymous(Boolean)"));
    }

    public void testDesignComplexityTreatsACallableReferenceAsACall() {
        final Map<String, Double> design = calculate(MethodMetrics.DESIGN_COMPLEXITY, """
                class A {
                    fun ok(s: String) = true
                    fun any(list: List<String>) { if (list.any(::ok)) { } }
                    fun passes(p: Boolean) { var f: (String) -> Boolean; if (p) { f = ::ok } }
                }""");
        assertEquals(1.0, design.get("p.A.any(List<String>)"));
        assertEquals(2.0, design.get("p.A.passes(Boolean)"));
    }

    public void testDesignComplexityCountsCallsInTheConditionsOfDecisionsInsideAnEntryAsInsideAnIf() {
        final Map<String, Double> design = calculate(MethodMetrics.DESIGN_COMPLEXITY, """
                fun p(x: Int) = true
                fun items() = intArrayOf(1)
                fun inIf(k: Int) {
                    var j = k
                    if (k == 1) { if (p(k)) { j++ } }
                }
                fun inEntry(k: Int) {
                    var j = k
                    when (k) { 1 -> { if (p(k)) { j++ } } else -> { } }
                }
                fun inRangeOfEntry(k: Int) {
                    var j = k
                    when (k) { 1 -> { for (i in items()) { j++ } } else -> { } }
                }""");
        // the condition of the inner if, or the range of the inner for, is part of the branch that holds it, in a
        // when as in an if: the entry counts, the inner decision does not, since its own branch calls nothing
        assertEquals(2.0, design.get("p.KKt.inIf(Int)"));
        assertEquals(2.0, design.get("p.KKt.inEntry(Int)"));
        assertEquals(2.0, design.get("p.KKt.inRangeOfEntry(Int)"));
    }

    private static final String MODERN = """
            class Modern {
                data class Point(val x: Int, val y: Int) { fun sum() = x + y }
                enum class Op {
                    TIMES { override fun apply(a: Int, b: Int): Int { if (a == 0) return 0; return a * b } };
                    abstract fun apply(a: Int, b: Int): Int
                }
                fun run() { if (ready()) for (i in 0 until 3) step() }
                fun ready() = true
                fun step() {}
                fun arrow(k: Int): Int {
                    when (k) {
                        1 -> { if (ready()) { step() } }
                        else -> step()
                    }
                    return 0
                }
                fun expression(k: Int) = when (k) {
                    1 -> 10
                    2 -> { step(); 20 }
                    else -> 0
                }
                fun unbraced(p: Boolean, q: Boolean) { if (p) while (true) while (q) step() }
                fun create(b: Boolean): Any? { if (b && ready()) { return StringBuilder() }; return null }
            }""";

    private static final Map<String, Double> MODERN_CYCLOMATIC = Map.of("p.Modern.Point.<init>(Int, Int)", 1.0,
            "p.Modern.Point.sum()", 1.0, "p.Modern.Op.TIMES.apply(Int, Int)", 2.0, "p.Modern.run()", 3.0,
            "p.Modern.ready()", 1.0, "p.Modern.step()", 1.0, "p.Modern.arrow(Int)", 3.0,
            "p.Modern.expression(Int)", 3.0, "p.Modern.unbraced(Boolean, Boolean)", 4.0,
            "p.Modern.create(Boolean)", 3.0);

    public void testModernCyclomaticComplexity() {
        assertEquals(MODERN_CYCLOMATIC, calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, MODERN));
    }

    public void testModernDesignComplexity() {
        assertEquals(Map.of("p.Modern.Point.<init>(Int, Int)", 1.0,
                "p.Modern.Point.sum()", 1.0, "p.Modern.Op.TIMES.apply(Int, Int)", 1.0, "p.Modern.run()", 3.0,
                "p.Modern.ready()", 1.0, "p.Modern.step()", 1.0, "p.Modern.arrow(Int)", 3.0,
                "p.Modern.expression(Int)", 2.0, "p.Modern.unbraced(Boolean, Boolean)", 4.0,
                "p.Modern.create(Boolean)", 3.0), calculate(MethodMetrics.DESIGN_COMPLEXITY, MODERN));
    }

    // ---- Rulings of the design: jumps and lambdas, calls, the branch of ?:, external ----

    private double single(Metric metric, String code) {
        final Map<String, Double> values = calculate(metric, code);
        assertEquals(values.toString(), 1, values.size());
        return values.values().iterator().next();
    }

    private double ev(String code) {
        return single(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, code);
    }

    public void testAnUnlabelledReturnInALambdaIsAJumpOfTheDecision() {
        assertEquals(2.0, ev("fun f(xs: List<Int>, c: Boolean) { if (c) { xs.forEach { return } } }"));
    }

    public void testALabelledReturnInALambdaIsNot() {
        assertEquals(1.0, ev("fun f(xs: List<Int>, c: Boolean) { if (c) { xs.forEach { return@forEach } } }"));
    }

    // The label of the function, or of a lambda around the decision, is not that of a lambda inside it: the return
    // leaves the decision
    public void testAReturnInALambdaWithALabelFromOutsideTheDecisionIsAJump() {
        assertEquals(2.0, ev("fun f(xs: List<Int>, c: Boolean) { if (c) { xs.forEach { return@f } } }"));
        assertEquals(2.0, ev(
                "fun f(xs: List<Int>, c: Boolean) { xs.forEach { if (c) { xs.map { return@forEach } } } }"));
    }

    // The label written before the lambda, or the name of the call that takes it, whatever the way it takes it; also
    // that of an outer lambda, if it is inside the decision too
    public void testAReturnWithTheLabelOfALambdaInsideTheDecisionIsNot() {
        assertEquals(1.0, ev("fun f(xs: List<Int>, c: Boolean) { if (c) { xs.forEach each@{ return@each } } }"));
        assertEquals(1.0, ev("fun f(xs: List<Int>, c: Boolean) { if (c) { xs.forEach({ return@forEach }) } }"));
        assertEquals(1.0, ev(
                "fun f(xs: List<Int>, c: Boolean) { if (c) { xs.forEach(action = { return@forEach }) } }"));
        assertEquals(1.0, ev("fun f(xs: List<Int>, c: Boolean) { if (c) { xs each { return@each } } }"));
        assertEquals(1.0, ev(
                "fun f(xs: List<Int>, c: Boolean) { if (c) { xs.forEach { xs.map { return@forEach } } } }"));
    }

    // With a label of its own, a lambda does not carry the name of the call
    public void testAWrittenLabelReplacesTheNameOfTheCall() {
        assertEquals(1.0, ev("fun run(c: Boolean) { if (c) { run { return@run } } }"));
        assertEquals(2.0, ev("fun run(c: Boolean) { if (c) { run own@{ return@run } } }"));
    }

    public void testAThrowInALambdaIsNot() {
        assertEquals(1.0, ev("fun f(xs: List<Int>, c: Boolean) { if (c) { xs.forEach { throw IllegalStateException() } } }"));
    }

    public void testABreakInALambdaIsAJumpOfTheLoop() {
        assertEquals(2.0, ev("fun f(xs: List<Int>) { for (x in xs) { xs.forEach { break } } }"));
    }

    public void testInsideALambdaIsMeasuredFromTheDecision() {
        assertEquals(2.0, ev("fun f(xs: List<Int>) { xs.forEach { if (it > 0) return@forEach } }"));
    }

    public void testAnAnonymousFunctionIsAnotherFunction() {
        assertEquals(1.0, ev("fun f(c: Boolean) { if (c) { val g = fun() { return } } }"));
    }

    private double iv(String statement) {
        return single(MethodMetrics.DESIGN_COMPLEXITY, "fun f(c: Boolean, a: Int, b: Int, k: String, map: Map<String, Int>, "
                + "xs: List<Int>) { if (c) { " + statement + " } }");
    }

    // unlike Java's new int[3]: in Kotlin an array is created with a call
    public void testCreatingAnArrayIsACall() {
        assertEquals(2.0, iv("val v = IntArray(3)"));
        assertEquals(2.0, iv("val v = arrayOf(1)"));
        assertEquals(2.0, iv("val v = ::IntArray"));
    }

    public void testANamedInfixCallIsACall() {
        assertEquals(2.0, iv("val p = a to b"));
        assertEquals(2.0, iv("val p = a shl 2"));
    }

    public void testOperatorsAndPropertiesAreNotCalls() {
        assertEquals(1.0, iv("val v = map[k]"));
        assertEquals(1.0, iv("val v = a + b"));
        assertEquals(1.0, iv("val v = a in xs"));
        assertEquals(1.0, iv("val v = a..b"));
        assertEquals(1.0, iv("val v = a == b"));
        assertEquals(1.0, iv("val n = xs.size"));
    }

    public void testTheConditionsOfIfExpressionsInsideAnEntryArePartOfItsBranch() {
        assertEquals(2.0, calculate(MethodMetrics.DESIGN_COMPLEXITY,
                "fun p(x: Int) = true\nfun f(k: Int) = when (k) { 1 -> if (p(k)) 1 else 2; else -> 0 }")
                .get("p.KKt.f(Int)"));
    }

    public void testTheBranchOfAnElvisIsItsRightOperand() {
        assertEquals(2.0, calculate(MethodMetrics.DESIGN_COMPLEXITY, "fun g() = 1\nfun f(a: Int?) = a ?: g()")
                .get("p.KKt.f(Int?)"));
        assertEquals(1.0, calculate(MethodMetrics.DESIGN_COMPLEXITY, "fun g(): Int? = 1\nfun f() = g() ?: 0")
                .get("p.KKt.f()"));
    }

    public void testAnExternalFunctionIsWorthWhatANativeMethodIs() {
        final String code = "class C { external fun n(): Int; fun m() {} }";
        for (final Metric metric : List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY, MethodMetrics.DESIGN_COMPLEXITY)) {
            assertEquals(metric.getId(), 1.0, calculate(metric, code).get("p.C.n()"));
        }
        assertEquals(Map.of("p.C", 2.0), calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, code));
        assertEquals(Map.of("p.C", 1.0), calculate(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY, code));
        assertEquals(Map.of("p.C", 1.0), calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY, code));
    }

    public void testASecondaryConstructorWithoutBody() {
        assertEquals(Map.of("p.C.<init>(Int)", 1.0, "p.C.constructor()", 1.0),
                calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, "class C(val x: Int) { constructor() : this(1) }"));
    }

    // ---- class.wmc, ocavg and ocmax, from ClassMetricValuesTest ----

    public void testMaximumOperationComplexityKeepsMaximumAroundNestedClass() {
        assertEquals(Map.of("p.Outer", 3.0, "p.Outer.Inner", 1.0),
                calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY, """
                        class Outer {
                            fun big(a: Boolean, b: Boolean) {
                                if (a) {}
                                if (b) {}
                            }
                            fun small() {}
                            class Inner {
                                fun m() {}
                            }
                        }"""));
    }

    public void testMaximumOperationComplexityCountsAnObjectExpressionInEnclosingFunction() {
        assertEquals(Map.of("p.A", 3.0), calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY, """
                class A {
                    fun m(x: Boolean, y: Boolean) {
                        if (x) {}
                        val r = object : Runnable {
                            override fun run() {}
                        }
                        if (y) {}
                    }
                }"""));
    }

    public void testClassComplexityOfEnumAndDataClasses() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("p/E.kt", "package p\nenum class E { A; fun m(b: Boolean) { if (b) {} } }\n"),
                myFixture.addFileToProject("p/R.kt",
                        "package p\ndata class R(val x: Int, val y: Int) { fun sum(b: Boolean) = if (b) x else y }\n"));
        // the written primary constructor of the data class is a method (<init>), which the record of Java leaves
        // implicit
        final Map<String, Double> wmc = calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, files);
        assertEquals(2.0, wmc.get("p.E"));
        assertEquals(3.0, wmc.get("p.R"));
        final Map<String, Double> average = calculate(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY, files);
        assertEquals(2.0, average.get("p.E"));
        assertEquals(1.5, average.get("p.R"));
        assertEquals(2.0, calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY, files).get("p.R"));
    }

    public void testClassComplexityDoesNotCountTheElseEntry() {
        assertEquals(Map.of("p.A", 2.0), calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, """
                class A {
                    fun m(x: Int): Int {
                        when (x) {
                            1 -> return 1
                            else -> return 0
                        }
                    }
                }"""));
    }

    private static final String WHENS = """
            class A {
                fun m(x: Int) = when (x) {
                    1 -> 10
                    2 -> 20
                    else -> 0
                }
                fun n(x: Int) {
                    when (x) {
                        1 -> a()
                        2 -> a()
                    }
                }
                fun a() {}
            }""";

    public void testWeightedMethodComplexityCountsWhens() {
        assertEquals(Map.of("p.A", 7.0), calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, WHENS));
    }

    public void testAverageOperationComplexityCountsWhens() {
        assertEquals(7.0 / 3.0, calculate(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY, WHENS).get("p.A"), 1.0e-9);
    }

    public void testMaximumOperationComplexityCountsWhens() {
        assertEquals(Map.of("p.A", 3.0), calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY, WHENS));
    }

    public void testOperationComplexityLeavesOutTheBodiesOfEnumEntries() {
        assertEquals(Map.of(), calculate(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY,
                "enum class Kind { A { override fun w() = 1 }; abstract fun w(): Int }"));
    }
}
