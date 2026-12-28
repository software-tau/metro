package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.psi.KtWhenExpression;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/// The cognitive complexity, the nesting depths and the control density of the Kotlin rows (`method.cognitive-complexity`,
/// `method.nbd`, `method.conditional-nesting-depth`, `method.loop-nesting-depth`, `method.control-density`), twins of
/// the Java ones: the cases of `CognitiveComplexityMetricTest` and `MethodMetricValuesTest` that have a Kotlin
/// equivalent, translated, expect the same value. The cases built on something Kotlin does not have (the ternary
/// operator, `case:` groups, `yield`, `for(;;)`, `synchronized`) are translated to the Kotlin form, and their value
/// is the one the rules of the design give; each says so. The values are computed off the EDT
/// ([KotlinFixtures#inBackground]), as a run of the plugin is: the control density counts with the cyclomatic
/// complexity, which asks the Analysis API whether a `when` without `else` is exhaustive.
public class KotlinComplexityTest extends MetricTestCase {

    private int files;

    // the code goes in a file K.kt of package p, in a directory of its own for each call
    private Map<String, Double> calculate(Metric metric, String code) {
        final PsiFile file = myFixture.addFileToProject("d" + (++files) + "/p/K.kt", "package p\n" + code + "\n");
        return KotlinFixtures.inBackground(() -> calculate(metric, List.of(file)));
    }

    private double single(Metric metric, String code) {
        final Map<String, Double> values = calculate(metric, code);
        assertEquals(values.toString(), 1, values.size());
        return values.values().iterator().next();
    }

    private double cognitive(String code) {
        return single(MethodMetrics.COGNITIVE_COMPLEXITY, code);
    }

    private double density(String code) {
        return single(MethodMetrics.CONTROL_DENSITY, code);
    }

    // ---- cognitive complexity, from CognitiveComplexityMetricTest ----

    public void testNestedIf() {
        assertEquals(3.0, cognitive("""
                fun m(a: Boolean, b: Boolean) {
                    if (a) {
                        if (b) {
                            doSomething()
                        }
                    }
                }
                """));
    }

    public void testIfInsideLoop() {
        // for +1, for +2, if +3, continue@outer +1
        assertEquals(7.0, cognitive("""
                fun sumOfPrimes(max: Int): Int {
                    var total = 0
                    outer@ for (i in 1..max) {
                        for (j in 2 until i) {
                            if (i % j == 0) {
                                continue@outer
                            }
                        }
                        total += i
                    }
                    return total
                }
                """));
    }

    public void testLoopInsideIf() {
        // if +1, for +2, while +3, catch +1, if +2
        assertEquals(9.0, cognitive("""
                fun myMethod(condition1: Boolean, condition2: Boolean) {
                    try {
                        if (condition1) {
                            for (i in 0 until 10) {
                                while (condition2) { }
                            }
                        }
                    } catch (e: IllegalStateException) {
                        if (condition2) { }
                    }
                }
                """));
    }

    public void testRecursionCountsOncePerMethodAlsoFromALambda() {
        // Java: ?: +1 and the recursion +1 = 2. The Kotlin if has an else, which adds 1: if +1, else +1, recursion +1
        assertEquals(Map.of("p.C.fib(Int)", 3.0), calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                class C {
                    fun fib(n: Int): Int = if (n < 2) n else fib(n - 1) + fib(n - 2)
                }"""));
        // with a when, which has no else of its own: when +1, recursion +1, as the Java ?: and recursion
        assertEquals(Map.of("p.C.fib(Int)", 2.0), calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                class C {
                    fun fib(n: Int): Int = when { n < 2 -> n; else -> fib(n - 1) + fib(n - 2) }
                }"""));
        assertEquals(Map.of("p.C.walk(List<List<*>>)", 1.0), calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                class C {
                    fun walk(n: List<List<*>>) { n.forEach { c -> walk(emptyList()) } }
                }"""));
    }

    public void testEachNewSequenceOfLikeOperatorsCountsInReadingOrder() {
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                class C {
                    fun like(a: Boolean, b: Boolean, c: Boolean, d: Boolean) = a && b && c && d
                    fun mixed(a: Boolean, b: Boolean, c: Boolean, d: Boolean) = a || b && c || d
                    fun paper(a: Boolean, b: Boolean, c: Boolean, d: Boolean, e: Boolean, f: Boolean) =
                        a && b && c || d || e && f
                    fun paren(a: Boolean, b: Boolean, c: Boolean) = a && (b && c)
                }""");
        assertEquals(1.0, values.get("p.C.like(Boolean, Boolean, Boolean, Boolean)"));
        assertEquals(3.0, values.get("p.C.mixed(Boolean, Boolean, Boolean, Boolean)"));
        assertEquals(3.0, values.get("p.C.paper(Boolean, Boolean, Boolean, Boolean, Boolean, Boolean)"));
        assertEquals(2.0, values.get("p.C.paren(Boolean, Boolean, Boolean)"));
    }

    public void testElseIfChainHasNoNestingIncrement() {
        // toRegexp of SonarQube's WildcardPattern. Java gives 20: its first line is a ternary (1) with a || (1). In
        // Kotlin that line is an if with an else: 1 more, 21
        assertEquals(21.0, calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                object WildcardPattern {
                    private const val SPECIAL_CHARS = "()[]^${'$'}.{}+|"

                    fun toRegexp(antPattern: String, directorySeparator: String): String {
                        val escapedDirectorySeparator = "x" + directorySeparator
                        val sb = StringBuilder(antPattern.length)
                        sb.append('^')
                        var i = if (antPattern.startsWith("/") || antPattern.startsWith("y")) 1 else 0
                        while (i < antPattern.length) {
                            val ch = antPattern[i]
                            if (SPECIAL_CHARS.indexOf(ch) != -1) {
                                sb.append('z').append(ch)
                            } else if (ch == '*') {
                                if (i + 1 < antPattern.length && antPattern[i + 1] == '*') {
                                    if (i + 2 < antPattern.length && isSlash(antPattern[i + 2])) {
                                        sb.append("(?:.*").append(escapedDirectorySeparator).append("|)")
                                        i += 2
                                    } else {
                                        sb.append(".*")
                                        i += 1
                                    }
                                } else {
                                    sb.append("[^").append(escapedDirectorySeparator).append("]*?")
                                }
                            } else if (ch == '?') {
                                sb.append("[^").append(escapedDirectorySeparator).append("]")
                            } else if (isSlash(ch)) {
                                sb.append(escapedDirectorySeparator)
                            } else {
                                sb.append(ch)
                            }
                            i++
                        }
                        sb.append('$')
                        return sb.toString()
                    }

                    private fun isSlash(ch: Char) = ch == '/' || ch == '|'
                }
                """).get("p.WildcardPattern.toRegexp(String, String)"));
    }

    public void testConditionsAndHeadersAreNestedInTheirStructure() {
        // Java uses the ternary operator here, which adds 1; the Kotlin if expression also has an else, +1 more
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                class C {
                    fun cond(a: Boolean, x: Int, y: Int): Int { if (if (a) x < y else x > y) { return 1 }; return 0 }
                    fun header(n: Int, s: Boolean) { for (i in 0 until n step (if (s) 1 else 2)) { } }
                    fun chain(a: Boolean, x0: Int) {
                        var x = x0
                        while (x > 0) {
                            if (if (a) x < 2 else x > 3) { x-- } else if (if (a) x < 1 else x > 4) { x++ }
                        }
                    }
                    fun selector(a: Boolean): Int { when (if (a) 1 else 2) { else -> return 0 } }
                }""");
        // if +1, inner if +2, its else +1 (Java 3)
        assertEquals(4.0, values.get("p.C.cond(Boolean, Int, Int)"));
        // for +1, if +2, else +1 (Java 3)
        assertEquals(4.0, values.get("p.C.header(Int, Boolean)"));
        // while +1, if +2, inner if +3, else +1, else if +1, inner if +3, else +1 (Java 10)
        assertEquals(12.0, values.get("p.C.chain(Boolean, Int)"));
        // when +1, if +2, else +1 (Java 3)
        assertEquals(4.0, values.get("p.C.selector(Boolean)"));
    }

    public void testACallFromAFunctionOfAnObjectExpressionIsNotRecursion() {
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                class R {
                    fun anonymous(n: Int): Runnable = object : Runnable { override fun run() { anonymous(n - 1) } }
                    fun lambda(n: Int): () -> Unit = { lambda(n - 1) }
                }""");
        assertEquals(0.0, values.get("p.R.anonymous(Int)"));
        assertEquals(1.0, values.get("p.R.lambda(Int)"));
    }

    public void testFunctionsOfObjectExpressionsHaveNoRow() {
        assertEquals(Set.of("p.A.m(Boolean)"), calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                class A {
                    fun m(b: Boolean) {
                        val r = object : Runnable { override fun run() { if (b) {} } }
                    }
                }""").keySet());
    }

    // ---- cognitive complexity of Kotlin ----

    public void testAWhenIsWhatAJavaSwitchIs() {
        assertEquals(1.0, cognitive("fun f(a: Int) = when (a) { 1 -> 1; 2 -> 2; else -> 3 }"));
    }

    public void testElvisAndSafeCallsAddNothingAndDoNotNest() {
        assertEquals(0.0, cognitive("fun f(s: String?) = s?.length ?: 0"));
        // the if inside the right operand of ?: is at the level of the elvis
        // if +1, else +1; the elvis adds nothing and nests nothing
        assertEquals(2.0, cognitive("fun f(s: String?, a: Boolean): Int = s?.length ?: if (a) 1 else 2"));
    }

    public void testALambdaNestsLikeAJavaLambda() {
        assertEquals(2.0, cognitive("fun f(l: List<Int>) { l.forEach { if (it > 0) println(it) } }"));
    }

    public void testALocalFunctionNestsLikeALambda() {
        assertEquals(2.0, cognitive("fun f(a: Boolean) { fun g() { if (a) println() } }"));
    }

    public void testALabelledBreak() {
        // for +1, for +2, if +3, break@outer +1
        assertEquals(7.0, cognitive(
                "fun f() { outer@ for (i in 1..3) { for (j in 1..3) { if (j == 2) break@outer } } }"));
    }

    public void testAnUnlabelledJumpNeverAdds() {
        // for +1, if +2, else +1: the break and the continue add nothing
        assertEquals(4.0, cognitive("fun f(xs: List<Int>) { for (x in xs) { if (x > 0) break else continue } }"));
        assertEquals(0.0, cognitive("fun f(xs: List<Int>) { xs.forEach { return } }"));
    }

    public void testALabelledBreakOrContinueAddsEvenInALambda() {
        // while +1, break@outer +1
        assertEquals(2.0, cognitive("fun f(xs: List<Int>) { outer@ while (true) { xs.forEach { break@outer } } }"));
        assertEquals(2.0, cognitive(
                "fun f(xs: List<Int>) { outer@ while (true) { xs.forEach { continue@outer } } }"));
    }

    public void testALabelledReturnNeverAdds() {
        assertEquals(0.0, cognitive("fun f(xs: List<Int>) { xs.forEach { return@forEach } }"));
        assertEquals(0.0, cognitive("fun f(xs: List<Int>) { xs.forEach lit@{ return@lit } }"));
        assertEquals(0.0, cognitive("fun f(): Int { return@f 1 }"));
        assertEquals(0.0, cognitive("fun f(xs: List<Int>) = xs.map { x -> xs.forEach { return@map x }; x }"));
    }

    public void testReturnAtForEachCountsAsTheIfItReplaces() {
        // the lambda nests: if +2, and nothing for the return@forEach that takes the place of a continue
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                fun skip(xs: List<Int>) = xs.forEach { if (it < 0) return@forEach; println(it) }
                fun guard(xs: List<Int>) = xs.forEach { if (it >= 0) println(it) }
                fun loop(xs: List<Int>) { for (x in xs) { if (x < 0) continue; println(x) } }""");
        assertEquals(2.0, values.get("p.KKt.skip(List<Int>)"));
        assertEquals(2.0, values.get("p.KKt.guard(List<Int>)"));
        // for +1, if +2: the loop of Java, its continue adds nothing either
        assertEquals(3.0, values.get("p.KKt.loop(List<Int>)"));
    }

    public void testAnExhaustiveWhenWithoutElseCountsAsOneWithElse() {
        // a when is a switch: +1 once, with or without else; the chain of if is if +1, else if +1, else +1
        final Map<String, Double> values = calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                enum class Color { RED, GREEN, BLUE }
                fun exhaustive(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2; Color.BLUE -> 3 }
                fun withElse(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2; else -> 3 }
                fun chain(c: Color) = if (c == Color.RED) 1 else if (c == Color.GREEN) 2 else 3""");
        assertEquals(1.0, values.get("p.KKt.exhaustive(Color)"));
        assertEquals(1.0, values.get("p.KKt.withElse(Color)"));
        assertEquals(3.0, values.get("p.KKt.chain(Color)"));
    }

    public void testRecursionIsACallThatResolvesToTheFunction() {
        // the overload is another function, also when it takes the same number of arguments
        assertEquals(Map.of("p.KKt.f(Int)", 0.0, "p.KKt.f(Int, Int)", 0.0),
                calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                        "fun f(a: Int): Int = f(a, 0)\nfun f(a: Int, b: Int) = a"));
        assertEquals(Map.of("p.KKt.f(Long)", 0.0, "p.KKt.f(String)", 0.0),
                calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                        "fun f(a: Long): String = f(\"\")\nfun f(a: String) = a"));
        // a default value: if +1, else +1, recursion +1
        assertEquals(3.0, cognitive("fun g(a: Int, b: Int = 0): Int = if (a > 0) g(a - 1) else b"));
        // whatever the receiver, a function of the superclass aside
        final Map<String, Double> receivers = calculate(MethodMetrics.COGNITIVE_COMPLEXITY, """
                open class Base { open fun up() {} }
                class A(val next: A?) : Base() {
                    fun own() { this.own() }
                    fun safe() { next?.safe() }
                    fun parameter(a: A) { a.parameter(this) }
                    override fun up() { super.up() }
                    infix fun infix(a: A): Boolean = a infix this
                    fun other(b: B) { b.other() }
                }
                class B { fun other() {} }""");
        assertEquals(1.0, receivers.get("p.A.own()"));
        assertEquals(1.0, receivers.get("p.A.safe()"));
        assertEquals(1.0, receivers.get("p.A.parameter(A)"));
        assertEquals(0.0, receivers.get("p.A.up()"));
        assertEquals(1.0, receivers.get("p.A.infix(A)"));
        assertEquals(0.0, receivers.get("p.A.other(B)"));
        // a call that does not resolve is not recursion
        assertEquals(0.0, cognitive("fun h(a: Int): Int = other.h(a)"));
    }

    public void testRecursionCountsOnceAndAcceptsVarargsAndATrailingLambda() {
        assertEquals(1.0, cognitive("fun f(vararg a: Int): Int = f(1, 2, 3) + f()"));
        assertEquals(1.0, cognitive("fun f(vararg xs: Int, level: Int) { f(1, 2, 3, level = 4) }"));
        assertEquals(1.0, cognitive("fun f(a: Int, g: () -> Int): Int = f(a) { 1 }"));
        assertEquals(1.0, cognitive("fun f(a: Int) { fun g() { f(a) } }"));
        // log() is the other function, not the one with a parameter that has to be named
        assertEquals(Map.of("p.KKt.log(vararg Any, Int)", 0.0, "p.KKt.log()", 0.0),
                calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                        "fun log(vararg xs: Any, level: Int) { log() }\nfun log() {}"));
    }

    public void testAnExternalFunctionIsWorthWhatANativeMethodIs() {
        final String code = "abstract class A { external fun n(); fun m() {}; abstract fun a() }";
        for (final Metric metric : List.of(MethodMetrics.COGNITIVE_COMPLEXITY, MethodMetrics.NESTING_DEPTH,
                MethodMetrics.CONDITIONAL_NESTING_DEPTH, MethodMetrics.LOOP_NESTING_DEPTH,
                MethodMetrics.CONTROL_DENSITY)) {
            final Map<String, Double> values = calculate(metric, code);
            assertEquals(metric.getId(), 0.0, values.get("p.A.n()"));
            assertEquals(metric.getId(), 0.0, values.get("p.A.m()"));
            assertFalse(metric.getId(), values.containsKey("p.A.a()"));
        }
    }

    // ---- nesting depth, from MethodMetricValuesTest ----

    public void testNestingDepthIgnoresTypeParameters() {
        final Map<String, Double> values = calculate(MethodMetrics.NESTING_DEPTH,
                "class A { fun <T> generic(t: T) = t; fun plain(t: Any) = t }");
        assertEquals(0.0, values.get("p.A.generic(T)"));
        assertEquals(0.0, values.get("p.A.plain(Any)"));
    }

    public void testNestingDepthCountsBodiesWithOrWithoutBraces() {
        final Map<String, Double> values = calculate(MethodMetrics.NESTING_DEPTH, """
                class A {
                    var p = false
                    var q = false
                    fun x() {}
                    fun unbraced() { if (p) while (true) while (q) x() }
                    fun braced() { if (p) { while (true) { while (q) { x() } } } }
                    fun rule(k: Int) { when (k) { 1 -> { if (p) { x() } } else -> {} } }
                    fun label(k: Int) { when (k) { 1 -> if (p) { x() } } }
                    fun elseIf() { if (p) { x() } else if (q) { x() } }
                    fun lambda() { val r = { x() } }
                    fun anonymous() { val r = object : Runnable { override fun run() { x() } } }
                }""");
        assertEquals(3.0, values.get("p.A.unbraced()"));
        assertEquals(3.0, values.get("p.A.braced()"));
        assertEquals(2.0, values.get("p.A.rule(Int)"));
        // the case group of Java, here an entry without braces: when +1, if +1
        assertEquals(2.0, values.get("p.A.label(Int)"));
        assertEquals(1.0, values.get("p.A.elseIf()"));
        assertEquals(1.0, values.get("p.A.lambda()"));
        assertEquals(1.0, values.get("p.A.anonymous()"));
    }

    public void testNestingDepthCountsTryCatchFinallyAndLocalFunctions() {
        final Map<String, Double> values = calculate(MethodMetrics.NESTING_DEPTH, """
                fun t() { try { if (true) { } } catch (e: Exception) { } finally { } }
                fun u() { fun g() { if (true) { } } }
                fun v() { val h = fun() { if (true) { } } }
                fun w(a: Boolean) { val x = if (a) 1 else 2 }""");
        assertEquals(2.0, values.get("p.KKt.t()"));
        assertEquals(2.0, values.get("p.KKt.u()"));
        assertEquals(2.0, values.get("p.KKt.v()"));
        // an if used as a value adds a level like any other (Java's ternary would add none)
        assertEquals(1.0, values.get("p.KKt.w(Boolean)"));
    }

    public void testNestingDepthCountsTheInitializerBlockOfAnObjectExpression() {
        assertEquals(2.0, single(MethodMetrics.NESTING_DEPTH, "fun m(): Any = object { var f = 0; init { f = 1 } }"));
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

    public void testModernNestingDepth() {
        assertEquals(Map.of("p.Modern.Point.<init>(Int, Int)", 0.0,
                "p.Modern.Point.sum()", 0.0, "p.Modern.Op.TIMES.apply(Int, Int)", 1.0, "p.Modern.run()", 2.0,
                "p.Modern.ready()", 0.0, "p.Modern.step()", 0.0, "p.Modern.arrow(Int)", 2.0,
                "p.Modern.expression(Int)", 1.0, "p.Modern.unbraced(Boolean, Boolean)", 3.0,
                "p.Modern.create(Boolean)", 1.0), calculate(MethodMetrics.NESTING_DEPTH, MODERN));
    }

    // ---- conditional and loop nesting depth ----

    public void testConditionalNestingDepthIgnoresElseIfAndCountsNestedIfs() {
        final Map<String, Double> values = calculate(MethodMetrics.CONDITIONAL_NESTING_DEPTH, """
                class A {
                    fun nested(a: Boolean, b: Boolean) {
                        if (a) {
                            if (b) {
                            } else if (a) {
                            }
                        }
                        if (b) {
                        }
                    }
                    fun chain(a: Boolean) {
                        if (a) {
                        } else if (!a) {
                        } else {
                        }
                    }
                    fun none() {}
                    fun value(a: Boolean) = if (a) (if (a) 1 else 2) else 3
                }""");
        assertEquals(2.0, values.get("p.A.nested(Boolean, Boolean)"));
        assertEquals(1.0, values.get("p.A.chain(Boolean)"));
        assertEquals(0.0, values.get("p.A.none()"));
        assertEquals(2.0, values.get("p.A.value(Boolean)"));
    }

    public void testLoopNestingDepthCountsEveryKindOfLoop() {
        final Map<String, Double> values = calculate(MethodMetrics.LOOP_NESTING_DEPTH, """
                class A {
                    fun m(xs: IntArray) {
                        for (x0 in xs) {
                            var x = x0
                            while (x > 0) {
                                do {
                                    x--
                                } while (x > 5)
                            }
                        }
                        while (true) {
                        }
                    }
                    fun none() {}
                }""");
        assertEquals(3.0, values.get("p.A.m(IntArray)"));
        assertEquals(0.0, values.get("p.A.none()"));
    }

    // ---- control density, from MethodMetricValuesTest ----

    public void testControlStatementsRecogniseWhenEntries() {
        final Map<String, Double> cd = calculate(MethodMetrics.CONTROL_DENSITY, """
                class A {
                    fun classic(x: Int): Int { when (x) { 1 -> return 10; 2 -> return 20; else -> return 0 } }
                    fun modern(x: Int) = when (x) { 1 -> 10; 2 -> 20; else -> 0 }
                    fun rules(x: Int) { when (x) { 1 -> a(); else -> { a() } } }
                    fun a() {}
                }""");
        assertEquals(4.0 / 7, cd.get("p.A.classic(Int)"), 1.0e-9);
        assertEquals(4.0 / 8, cd.get("p.A.modern(Int)"), 1.0e-9);
        assertEquals(3.0 / 5, cd.get("p.A.rules(Int)"), 1.0e-9);
        assertEquals(0.0, cd.get("p.A.a()"), 1.0e-9);
    }

    public void testControlDensityNeverExceedsOneWithNestedWhenExpressions() {
        // Java: 6/7 and 4/4, with the yields; here the entries and the when expressions
        final Map<String, Double> cd = calculate(MethodMetrics.CONTROL_DENSITY, """
                class A {
                    fun nested(a: Int, b: Int) = when (a) { else -> when (b) { else -> 0 } }
                    fun inCondition(a: Int) { if (when (a) { else -> true }) {} }
                }""");
        // statements: the body, 2 entries, the inner when, 0 = 5, and the outer when, an expression body: 6; control: 4
        assertEquals(4.0 / 6, cd.get("p.A.nested(Int, Int)"), 1.0e-9);
        // statements: if, the entry, true = 3, and the when, in a condition: 4; control: if, when, entry
        assertEquals(3.0 / 4, cd.get("p.A.inCondition(Int)"), 1.0e-9);
    }

    public void testModernControlDensity() {
        final Map<String, Double> cd = calculate(MethodMetrics.CONTROL_DENSITY, MODERN);
        assertEquals(0.0, cd.get("p.Modern.Point.sum()"), 1.0e-9);
        assertEquals(1.0 / 3, cd.get("p.Modern.Op.TIMES.apply(Int, Int)"), 1.0e-9);
        // Java 2/5, with the initializer and the update of its for(;;)
        assertEquals(2.0 / 3, cd.get("p.Modern.run()"), 1.0e-9);
        assertEquals(0.0, cd.get("p.Modern.ready()"), 1.0e-9);
        assertEquals(0.0, cd.get("p.Modern.step()"), 1.0e-9);
        assertEquals(4.0 / 7, cd.get("p.Modern.arrow(Int)"), 1.0e-9);
        // Java 5/9, where the yield is a control statement
        assertEquals(4.0 / 9, cd.get("p.Modern.expression(Int)"), 1.0e-9);
        assertEquals(3.0 / 4, cd.get("p.Modern.unbraced(Boolean, Boolean)"), 1.0e-9);
        assertEquals(1.0 / 3, cd.get("p.Modern.create(Boolean)"), 1.0e-9);
    }

    // ---- statements and control statements of Kotlin ----

    public void testUnbracedBodiesAreStatementsAsInJava() {
        assertEquals(1.0 / 2, density("fun f(p: Boolean) { if (p) x() }"), 1.0e-9);
        // if, x(), the else if, y(): 4 statements, 2 control
        assertEquals(2.0 / 4, density("fun f(a: Boolean, b: Boolean) { if (a) x() else if (b) y() }"), 1.0e-9);
        assertEquals(3.0 / 4, density("fun f(p: Boolean, q: Boolean) { if (p) while (true) while (q) step() }"), 1.0e-9);
    }

    public void testAnExpressionBodyIsOneStatement() {
        assertEquals(0.0, density("fun f() = 1"));
        assertEquals(0.0, density("class C { val p: Int get() = 1 }"));
        // the expression body, 1; the if is not a statement of its own, +1; its branches, 2
        assertEquals(1.0 / 4, density("fun f(a: Boolean) = if (a) 1 else 2"), 1.0e-9);
    }

    public void testAControlStatementInsideAnExpressionAddsOneToTheDenominator() {
        assertEquals(1.0 / 4, density("fun f(a: Boolean) { val x = if (a) 1 else 2 }"), 1.0e-9);
        assertEquals(2.0 / 3, density("fun f(xs: List<Int?>) { for (x in xs) { val y = x ?: continue } }"), 1.0e-9);
    }

    public void testALabelAndParenthesesWrapTheStatement() {
        assertEquals(1.0, density("fun f(xs: List<Int>) { outer@ for (x in xs) { } }"), 1.0e-9);
    }

    public void testNoStatementsGiveZero() {
        assertEquals(0.0, density("fun f() {}"));
    }

    public void testCatchReturnAndThrowAreNotControlStatements() {
        // statements: the try, the throw and the return = 3; control: the try
        assertEquals(1.0 / 3, density("fun f(): Int { try { throw Exception() } catch (e: Exception) { return 1 } }"),
                1.0e-9);
    }

    public void testAHugeExpressionDoesNotOverflowTheStack() {
        final String code = "fun f(a: Boolean) = " + "a || ".repeat(2000) + "a";
        assertEquals(1.0, cognitive(code));
        assertEquals(0.0, density(code));
        // a call written with the name of the function is resolved; if the compiler overflows, the name is enough
        assertEquals(Map.of("p.KKt.f(Boolean)", 2.0, "p.KKt.g(Int)", 1.0),
                calculate(MethodMetrics.COGNITIVE_COMPLEXITY,
                        "fun f(a: Boolean): Boolean = f(" + "a || ".repeat(2000) + "a)\nfun g(n: Int) { g(n - 1) }"));
    }

    public void testAWhileTrueLoopIsAControlStatementAndAStatement() {
        assertEquals(1.0, density("fun f(a: Boolean) { while (true) { } }"));
    }

    public void testHalfWrittenCodeGivesValues() {
        for (final Metric metric : List.of(MethodMetrics.COGNITIVE_COMPLEXITY, MethodMetrics.NESTING_DEPTH,
                MethodMetrics.CONDITIONAL_NESTING_DEPTH, MethodMetrics.LOOP_NESTING_DEPTH,
                MethodMetrics.CONTROL_DENSITY)) {
            final Map<String, Double> values = calculate(metric,
                    "fun ok() { if (true) { } }\nfun broken(x: Int) { when (x) {\nfun g() { if ( }");
            assertTrue(metric.getId(), values.containsKey("p.KKt.ok()"));
        }
    }

    // testHalfWrittenCodeGivesValues leaves out the metrics that ask the compiler whether a when is exhaustive. Here
    // the when of broken has entries over an enum and no else, so the cyclomatic and the NPath complexity ask it while
    // the when is half written, and they still give a value to every function. broken has three entries, the last one
    // half written (Color.), and is not exhaustive: 1 + 3 for the cyclomatic complexity, 3 + 1 (no entry matches)
    // for the NPath; the file class adds up ok and broken, 3 + 4. A compiler that throws, rather than answering,
    // drops the metric for the file, by design (see KotlinTypes)
    public void testAHalfWrittenWhenThatAsksTheCompilerGivesValues() {
        final AtomicInteger asked = new AtomicInteger();
        final Runnable restore = KotlinTypes.replaceCompilerRule((KtWhenExpression expression) -> {
            asked.incrementAndGet();
            return AnalyzeKt.analyze(expression, session -> session.computeMissingCases(expression).isEmpty());
        });
        try {
            final String code = "enum class Color { RED, GREEN, BLUE }\n"
                    + "fun ok(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2; Color.BLUE -> 3 }\n"
                    + "fun broken(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2; Color.";
            assertEquals(Map.of("p.KKt.ok(Color)", 3.0, "p.KKt.broken(Color)", 4.0),
                    calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, code));
            assertTrue(asked.get() > 0);
            assertEquals(Map.of("p.KKt.ok(Color)", 3.0, "p.KKt.broken(Color)", 4.0),
                    calculate(MethodMetrics.NPATH_COMPLEXITY, code));
            assertEquals(7.0, calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, code).get("p.KKt"));
        } finally {
            restore.run();
        }
    }
}
