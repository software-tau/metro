package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// The method counts and the class sizes of the Kotlin rows (`method.statements`, `method.executable-statements`,
/// `method.branch-statements`, `method.control-statements`, `method.loop-statements`, `method.exceptions-caught`,
/// `method.null-checks`, `method.parameters`, `method.return-points`, `method.type-casts`, `method.type-parameters`,
/// `class.statements`, `class.osavg`, `class.osmax`, `class.opavg`, `class.type-parameters`,
/// `interface.type-parameters`), twins of the Java ones: the cases of `MethodMetricValuesTest` and
/// `ClassMetricValuesTest` that have a Kotlin equivalent, translated, expect the same value. The ones built on
/// something Kotlin does not have (`switch` groups, `yield`, `for(;;)`, `synchronized`, records, `instanceof`) are
/// translated to the Kotlin form and their value is the one of the written rules; each says so. `method.expressions`
/// is not in batch 1 (batch 2: its Java twin needs resolve) and is not covered. The values are computed in a thread
/// of the pool, off the EDT as a run of the plugin is ([KotlinFixtures#inBackground]): for the return points, whether
/// a `when` without `else` is exhaustive is asked to the Analysis API, which refuses the EDT.
public class KotlinCountsTest extends MetricTestCase {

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

    private double returnPoints(String code) {
        return single(MethodMetrics.NUM_RETURN_POINTS, code);
    }

    // ---- the cases of the plan ----

    public void testTheReceiverOfAnExtensionIsAParameter() {
        assertEquals(3.0, single(MethodMetrics.NUM_PARAMETERS, "fun String.f(a: Int, b: Int) = a"));
        assertEquals(2.0, single(MethodMetrics.NUM_PARAMETERS, "fun String.pad(n: Int) = this"));
    }

    public void testEachContextParameterIsAParameter() {
        assertEquals(1.0, single(MethodMetrics.NUM_PARAMETERS, "context(log: String) fun run() {}"));
        assertEquals(4.0, single(MethodMetrics.NUM_PARAMETERS,
                "context(a: String, b: Int) fun Long.run(n: Int) {}"));
    }

    public void testAnUnnamedContextReceiverIsAParameterToo() {
        assertEquals(2.0, single(MethodMetrics.NUM_PARAMETERS, "context(String) fun f(n: Int) {}"));
    }

    public void testTypeParametersAreThoseOfTheWrittenList() {
        assertEquals(2.0, single(MethodMetrics.NUM_TYPE_PARAMETERS, "fun <T, U> f(t: T, u: U) {}"));
    }

    public void testOnlyComparisonsWithTheNullLiteralAreNullChecks() {
        assertEquals(1.0, single(MethodMetrics.NUM_NULL_CHECKS,
                "fun f(s: String?) = if (s == null) 0 else s?.length ?: s!!.length"));
    }

    public void testCastsAreAsAsSafeIsAndNotIs() {
        assertEquals(3.0, single(MethodMetrics.NUM_TYPE_CAST_EXPRESSIONS,
                "fun f(a: Any) = (a as String).length + ((a as? Int) ?: 0) + if (a is Long) 1 else 0"));
    }

    public void testAnExpressionBodyIsOneStatement() {
        assertEquals(1.0, single(MethodMetrics.NUM_STATEMENTS, "fun f() = 1"));
        assertEquals(2.0, single(MethodMetrics.NUM_STATEMENTS, "fun f() { val a = 1; println(a) }"));
    }

    public void testAnExpressionBodyIsAReturnPoint() {
        assertEquals(1.0, returnPoints("fun f() = 1"));
    }

    public void testALabelledReturnOfALambdaIsNotAReturnPoint() {
        assertEquals(2.0, returnPoints(
                "fun f(a: Int): Int { if (a > 0) return 1; listOf(1).forEach { return@forEach }; return 2 }"));
    }

    public void testEachCatchTypeCounts() {
        assertEquals(2.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT,
                "fun f() { try { } catch (e: Exception) { } catch (e: Error) { } }"));
    }

    public void testLoopsAreForAndWhile() {
        assertEquals(2.0, single(MethodMetrics.NUM_LOOPS, "fun f(l: List<Int>) { for (x in l) { }; while (false) { } }"));
    }

    public void testAverageOperationParameters() {
        assertEquals(Map.of("p.C", 1.0), calculate(ClassMetrics.AVERAGE_OPERATION_PARAMETERS,
                "class C { fun a(x: Int, y: Int) = x; fun b() {} }"));
    }

    // ---- statements, executable statements, control and branch statements ----

    public void testALambdaAndALocalObjectCountForTheFunction() {
        // the call that takes the lambda, and the println inside it
        assertEquals(2.0, single(MethodMetrics.NUM_STATEMENTS, "fun m() { listOf(1).forEach { println(it) } }"));
    }

    public void testIfStatementsAndTheirUnbracedBodies() {
        // the if and the call. Java: `if (p) x();` is 2 statements, 1 of them executable
        assertEquals(2.0, single(MethodMetrics.NUM_STATEMENTS, "fun f(p: Boolean) { if (p) x() }"));
        assertEquals(1.0, single(MethodMetrics.NUM_EXECUTABLE_STATEMENTS, "fun f(p: Boolean) { if (p) x() }"));
        assertEquals(1.0, single(MethodMetrics.NUM_CONTROL_STATEMENTS, "fun f(p: Boolean) { if (p) x() }"));
    }

    // From testControlStatementsRecogniseSwitchExpressionsRulesAndYield: `when` takes the place of `switch`
    public void testAWhenIsWhatAJavaSwitchWithRulesIs() {
        final String code = """
                class A {
                    fun modern(x: Int): Int { return when (x) { 1 -> 10; 2 -> 20; else -> 0 } }
                    fun rules(x: Int) { when (x) { 1 -> a(); else -> { a() } } }
                    fun a() {}
                }""";
        final Map<String, Double> control = calculate(MethodMetrics.NUM_CONTROL_STATEMENTS, code);
        assertEquals(4.0, control.get("p.A.modern(Int)"));
        assertEquals(3.0, control.get("p.A.rules(Int)"));
        assertEquals(0.0, control.get("p.A.a()"));
        final Map<String, Double> statements = calculate(MethodMetrics.NUM_STATEMENTS, code);
        // the return and the three entries and their bodies; the switch expression is not a statement
        assertEquals(7.0, statements.get("p.A.modern(Int)"));
        assertEquals(5.0, statements.get("p.A.rules(Int)"));
        final Map<String, Double> executable = calculate(MethodMetrics.NUM_EXECUTABLE_STATEMENTS, code);
        assertEquals(4.0, executable.get("p.A.modern(Int)"));
        assertEquals(2.0, executable.get("p.A.rules(Int)"));
        assertEquals(0.0, executable.get("p.A.a()"));
    }

    // From CONTROL_SOURCE (testControlStatementMetricsCharacterization), in Kotlin: no `switch` groups, `yield`,
    // `synchronized` or `for(;;)`; its values are those of the written rules
    private static final String CONTROL_SOURCE = """
            class Q {
                fun all(k: Int, xs: IntArray, a: Boolean, b: Boolean): Int {
                    var n = 0
                    n++
                    for (i in 0 until k) {
                        if (i == 2) continue
                        if (i == 5) break
                    }
                    for (x in xs) { n += x }
                    outer@ while (a) {
                        do {
                            if (b) break@outer
                        } while (b)
                    }
                    when (k) {
                        1, 2 -> { n++ }
                        3 -> n--
                        else -> n = 0
                    }
                    try { n = n / k } catch (e: ArithmeticException) { throw IllegalStateException(e) } finally { n = 1 }
                    if (a) { n = 1 } else if (b) { n = 2 } else { n = 3 }
                    return n
                }
                fun nested(a: Boolean, k: Int) {
                    while (a) {
                        if (k > 0) {
                            try {
                                when (k) { 1 -> { if (a) { x() } }; else -> x() }
                            } finally { x() }
                        }
                    }
                }
                fun x() {}
            }
            """;

    public void testControlStatementMetricsCharacterization() {
        final Map<String, Double> statements = calculate(MethodMetrics.NUM_STATEMENTS, CONTROL_SOURCE);
        assertEquals(30.0, statements.get("p.Q.all(Int, IntArray, Boolean, Boolean)"));
        assertEquals(10.0, statements.get("p.Q.nested(Boolean, Int)"));
        final Map<String, Double> control = calculate(MethodMetrics.NUM_CONTROL_STATEMENTS, CONTROL_SOURCE);
        assertEquals(17.0, control.get("p.Q.all(Int, IntArray, Boolean, Boolean)"));
        // while, if, try, when, its 2 entries, if
        assertEquals(7.0, control.get("p.Q.nested(Boolean, Int)"));
        final Map<String, Double> executable = calculate(MethodMetrics.NUM_EXECUTABLE_STATEMENTS, CONTROL_SOURCE);
        assertEquals(13.0, executable.get("p.Q.all(Int, IntArray, Boolean, Boolean)"));
        assertEquals(3.0, executable.get("p.Q.nested(Boolean, Int)"));
        final Map<String, Double> branch = calculate(MethodMetrics.NUM_BRANCH_STATEMENTS, CONTROL_SOURCE);
        assertEquals(3.0, branch.get("p.Q.all(Int, IntArray, Boolean, Boolean)"));
        assertEquals(0.0, branch.get("p.Q.nested(Boolean, Int)"));
        final Map<String, Double> loops = calculate(MethodMetrics.NUM_LOOPS, CONTROL_SOURCE);
        assertEquals(4.0, loops.get("p.Q.all(Int, IntArray, Boolean, Boolean)"));
        assertEquals(1.0, loops.get("p.Q.nested(Boolean, Int)"));
    }

    public void testABreakInAWhenLeavesTheLoopAndIsABranchStatement() {
        assertEquals(1.0, single(MethodMetrics.NUM_BRANCH_STATEMENTS,
                "fun f(k: Int) { while (true) { when (k) { 1 -> break; else -> { } } } }"));
    }

    // From testCodeOfAnAnonymousClassInsideAMethodCountsForTheMethod; the function of an object expression has no row
    public void testTheCodeOfAnObjectExpressionCountsForTheFunction() {
        assertEquals(1.0, single(MethodMetrics.NUM_LOOPS,
                "fun m() { object : Runnable { override fun run() { while (true) { } } } }"));
    }

    public void testAnExternalFunctionIsWorthWhatANativeMethodIs() {
        final String code = """
                abstract class A {
                    external fun n()
                    external fun e(x: Int): Int
                    fun m() {}
                    abstract fun a()
                }""";
        for (final Metric metric : List.of(MethodMetrics.NUM_STATEMENTS, MethodMetrics.NUM_EXECUTABLE_STATEMENTS,
                MethodMetrics.NUM_BRANCH_STATEMENTS, MethodMetrics.NUM_CONTROL_STATEMENTS, MethodMetrics.NUM_LOOPS,
                MethodMetrics.NUM_EXCEPTIONS_CAUGHT, MethodMetrics.NUM_NULL_CHECKS,
                MethodMetrics.NUM_TYPE_CAST_EXPRESSIONS)) {
            final Map<String, Double> values = calculate(metric, code);
            assertEquals(metric.getId(), 0.0, values.get("p.A.n()"));
            assertEquals(metric.getId(), 0.0, values.get("p.A.e(Int)"));
            assertEquals(metric.getId(), 0.0, values.get("p.A.m()"));
            assertFalse(metric.getId(), values.containsKey("p.A.a()"));
        }
        // as a native void method has its end reached, and a native method that returns something does not
        final Map<String, Double> points = calculate(MethodMetrics.NUM_RETURN_POINTS, code);
        assertEquals(1.0, points.get("p.A.n()"));
        assertEquals(0.0, points.get("p.A.e(Int)"));
        assertEquals(1.0, points.get("p.A.m()"));
        assertFalse(points.containsKey("p.A.a()"));
    }

    // From testComplexityMetricsHaveNoValueForAbstractMethodsButLinesDo: parameters and type parameters are the
    // ones that an abstract function has
    public void testAnAbstractFunctionHasParametersAndTypeParametersOnly() {
        final String code = "abstract class A { abstract fun <T> a(x: T); fun b(x: Boolean) { if (x) {} }; external fun n(y: Int) }";
        final Map<String, Double> parameters = calculate(MethodMetrics.NUM_PARAMETERS, code);
        assertEquals(1.0, parameters.get("p.A.a(T)"));
        assertEquals(1.0, parameters.get("p.A.b(Boolean)"));
        assertEquals(1.0, parameters.get("p.A.n(Int)"));
        final Map<String, Double> typeParameters = calculate(MethodMetrics.NUM_TYPE_PARAMETERS, code);
        assertEquals(1.0, typeParameters.get("p.A.a(T)"));
        assertEquals(0.0, typeParameters.get("p.A.b(Boolean)"));
        final Map<String, Double> statements = calculate(MethodMetrics.NUM_STATEMENTS, code);
        assertFalse(statements.containsKey("p.A.a(T)"));
        assertTrue(statements.containsKey("p.A.b(Boolean)"));
    }

    public void testASetterHasAParameterAndAGetterNone() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_PARAMETERS,
                """
                class C {
                    var w: Int = 0
                        get() = field
                        set(v) { field = v }
                }""");
        assertEquals(0.0, values.get("p.C.w.get()"));
        assertEquals(1.0, values.get("p.C.w.set()"));
    }

    // ---- null checks, casts, exceptions ----

    // From testOnlyNullLiteralsCountAsNullChecks, and the four operators of the design
    public void testOnlyNullLiteralsCountAsNullChecks() {
        assertEquals(1.0, single(MethodMetrics.NUM_NULL_CHECKS,
                "fun m(o: Any?, i: Long) = o == null || i == 99999999999L"));
        assertEquals(4.0, single(MethodMetrics.NUM_NULL_CHECKS,
                "fun f(a: Any?, b: Any?) = a == null || null != b || a === null || b !== null"));
        assertEquals(0.0, single(MethodMetrics.NUM_NULL_CHECKS, "fun f(a: Any?) = a?.hashCode() ?: a!!.hashCode()"));
    }

    // Java counts `instanceof` among the casts, and so does `is`; the `is T ->` of a `when` entry is no expression
    public void testAnIsCountsAndTheIsConditionOfAWhenEntryDoesNot() {
        assertEquals(2.0, single(MethodMetrics.NUM_TYPE_CAST_EXPRESSIONS,
                "fun f(a: List<Any>) = a.map { if (it is String) 0 else it as Int }"));
        assertEquals(1.0, single(MethodMetrics.NUM_TYPE_CAST_EXPRESSIONS,
                "fun f(a: Any) = if (a !is String) 0 else 1"));
        assertEquals(0.0, single(MethodMetrics.NUM_TYPE_CAST_EXPRESSIONS,
                "fun f(a: Any) = when (a) { is String -> 1; is Int -> 2; else -> 0 }"));
    }

    // ---- statements that are not statements, parameters and type parameters ----

    public void testAControlStatementThatIsNotAStatementAddsNoExecutableStatement() {
        // the `for`, and in its block the declaration and the call: 3 statements. The control statements are the `for`
        // and the `continue` inside the elvis, which is no statement: 2 control statements, 1 of them outside
        final String loop = "fun f(l: List<Int?>) { for (x in l) { val y = x ?: continue; g(y) } }";
        assertEquals(3.0, single(MethodMetrics.NUM_STATEMENTS, loop));
        assertEquals(2.0, single(MethodMetrics.NUM_CONTROL_STATEMENTS, loop));
        assertEquals(2.0, single(MethodMetrics.NUM_EXECUTABLE_STATEMENTS, loop));
        // an if used as a value is no statement, but its unbraced branches are: the declaration and the two branches
        final String value = "fun f(a: Boolean) { val y = if (a) 1 else 2 }";
        assertEquals(3.0, single(MethodMetrics.NUM_STATEMENTS, value));
        assertEquals(1.0, single(MethodMetrics.NUM_CONTROL_STATEMENTS, value));
        assertEquals(3.0, single(MethodMetrics.NUM_EXECUTABLE_STATEMENTS, value));
        // an expression body that is an if: the body and the two branches
        final String body = "fun f(a: Boolean) = if (a) 1 else 2";
        assertEquals(3.0, single(MethodMetrics.NUM_STATEMENTS, body));
        assertEquals(1.0, single(MethodMetrics.NUM_CONTROL_STATEMENTS, body));
        assertEquals(3.0, single(MethodMetrics.NUM_EXECUTABLE_STATEMENTS, body));
    }

    public void testLabelsAnnotationsParenthesesDefaultsAndDelegationAreNotStatements() {
        // each wraps the statement and is not another one: the labelled loop and its break are 2
        assertEquals(2.0, single(MethodMetrics.NUM_STATEMENTS, "fun f() { l@ while (true) { break@l } }"));
        assertEquals(1.0, single(MethodMetrics.NUM_STATEMENTS, "fun f() { (g()) }"));
        assertEquals(1.0, single(MethodMetrics.NUM_STATEMENTS, "fun f() { @Suppress(\"x\") g() }"));
        // default values and the `: this(...)` call are not statements
        assertEquals(1.0, single(MethodMetrics.NUM_STATEMENTS, "fun f(a: Int = g(), b: () -> Unit = { }) { g() }"));
        final Map<String, Double> constructors = calculate(MethodMetrics.NUM_STATEMENTS,
                "class C(val a: Int) { constructor() : this(g()) { h() } ; constructor(s: String) : this(1) }");
        assertEquals(1.0, constructors.get("p.C.constructor()"));
        assertEquals(0.0, constructors.get("p.C.constructor(String)"));
    }

    public void testParametersWithADefaultAVarargAndASecondaryConstructor() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_PARAMETERS, """
                class C(val a: Int) {
                    constructor(x: Int, y: Int = 1) : this(x)
                    fun f(a: Int = 1, vararg b: String, c: () -> Unit = {}) {}
                }""");
        assertEquals(2.0, values.get("p.C.constructor(Int, Int)"));
        assertEquals(3.0, values.get("p.C.f(Int, vararg String, () -> Unit)"));
    }

    public void testTypeParametersIgnoreTheWhereClause() {
        assertEquals(2.0, single(MethodMetrics.NUM_TYPE_PARAMETERS,
                "fun <T, U> f(t: T, u: U) where T : Comparable<T>, U : Any {}"));
    }

    public void testTheSameExceptionTypeCountsOnce() {
        assertEquals(1.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT,
                "fun f() { try { } catch (e: Exception) { }; try { } catch (x: Exception) { } }"));
        // as in Java, the same class written in two ways
        assertEquals(1.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT, "import java.io.IOException\n"
                + "fun f() { try { } catch (e: java.io.IOException) { }; try { } catch (x: IOException) { } }"));
        assertEquals(1.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT,
                "fun f() { run { try { } catch (e: Error) { } } }"));
    }

    public void testAnExceptionCaughtThroughAnAliasIsItsClass() {
        assertEquals(1.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT, "import java.io.IOException as Failure\n"
                + "fun f() { try { } catch (e: Failure) { }; try { } catch (x: java.io.IOException) { } }"));
        assertEquals(1.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT, """
                typealias Failure = java.io.IOException
                typealias Broken = Failure
                fun f() {
                    try { } catch (e: Broken) { }
                    try { } catch (e: Failure) { }
                    try { } catch (e: java.io.IOException) { }
                }"""));
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        // `kotlin.Exception` is an alias of the class of Java
        assertEquals(1.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT,
                "fun f() { try { } catch (e: Exception) { }; try { } catch (e: java.lang.Exception) { } }"));
    }

    public void testExceptionsWithTheSameSimpleNameAreTwoTypes() {
        myFixture.addFileToProject("a/Failure.kt", "package a\nclass Failure : java.lang.RuntimeException()\n");
        myFixture.addFileToProject("b/Failure.kt", "package b\nclass Failure : java.lang.RuntimeException()\n");
        assertEquals(2.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT,
                "fun f() { try { } catch (e: a.Failure) { } catch (e: b.Failure) { } }"));
        // two local classes, which have no qualified name
        assertEquals(2.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT, """
                fun f() {
                    class First : java.lang.RuntimeException()
                    class Second : java.lang.RuntimeException()
                    try { } catch (e: First) { } catch (e: Second) { }
                }"""));
    }

    // Nothing tells the class of a type that does not resolve but its text: here the second one has no import
    public void testExceptionsThatDoNotResolveAreComparedAsWritten() {
        assertEquals(2.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT,
                "fun f() { try { } catch (e: java.io.IOException) { }; try { } catch (x: IOException) { } }"));
        assertEquals(2.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT,
                "fun f() { try { } catch (e: Missing) { } catch (e: Lost) { } }"));
        assertEquals(1.0, single(MethodMetrics.NUM_EXCEPTIONS_CAUGHT,
                "fun f() { try { } catch (e: Missing) { }; try { } catch (e: Missing) { } }"));
    }

    // ---- return points ----

    // From testReturnPointsOfAnExhaustivePatternSwitch (twoReturns) and the end of a void method
    public void testTheEndOfAFunctionWithoutAValueIsAReturnPointIfReached() {
        assertEquals(1.0, returnPoints("fun f() {}"));
        assertEquals(1.0, returnPoints("fun f(): Unit {}"));
        assertEquals(1.0, returnPoints("fun f() { return }"));
        assertEquals(1.0, returnPoints("fun f(): Int { return 1 }"));
        assertEquals(2.0, returnPoints("fun f(x: Boolean) { if (x) { return }; return }"));
        assertEquals(2.0, returnPoints("fun f(x: Boolean) { if (x) return }"));
        assertEquals(0.0, returnPoints("fun f() { throw IllegalStateException() }"));
        assertEquals(1.0, returnPoints("fun f(a: Int) { if (a > 0) return else throw IllegalStateException() }"));
    }

    // `Nothing` is the type of a call that never returns. One through `?.` may not be made
    public void testTheEndAfterACallThatNeverReturnsIsNotReached() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertEquals(0.0, returnPoints("fun f() { error(\"x\") }"));
        assertEquals(0.0, returnPoints("fun f() { kotlin.error(\"x\"); println() }"));
        assertEquals(0.0, returnPoints("fun f(a: Int) { when { a > 0 -> TODO(); else -> { error(\"x\") } } }"));
        assertEquals(1.0, returnPoints("fun f(a: Int) { if (a > 0) return else error(\"x\") }"));
        assertEquals(1.0, returnPoints("fun f() { try { error(\"x\") } catch (e: Exception) { } }"));
        assertEquals(1.0, returnPoints("fun f() { println(\"x\") }"));
        assertEquals(1.0, returnPoints("fun f() { missing(\"x\") }"));
        assertEquals(Map.of("p.A.fail()", 1.0, "p.A.f(A?)", 1.0, "p.A.g()", 0.0), calculate(
                MethodMetrics.NUM_RETURN_POINTS, """
                        class A {
                            fun fail(): Nothing = throw IllegalStateException()
                            fun f(a: A?) { a?.fail() }
                            fun g() { this.fail() }
                        }"""));
    }

    // As `fun f(v: Int) = update(v)`: the end of the setter is the return point of its expression body
    public void testASetterWithAnExpressionBodyHasOneReturnPoint() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_RETURN_POINTS, """
                class A {
                    fun update(v: Int) {}
                    var x = 0
                        set(value) = update(value)
                    var y = 0
                        set(value) { update(value) }
                    var z = 0
                        set(value) { if (value < 0) return; update(value) }
                }""");
        assertEquals(1.0, values.get("p.A.x.set()"));
        assertEquals(1.0, values.get("p.A.y.set()"));
        assertEquals(2.0, values.get("p.A.z.set()"));
    }

    public void testTryAndFinally() {
        assertEquals(1.0, returnPoints("fun f() { try { return } finally { } }"));
        assertEquals(2.0, returnPoints("fun f() { try { return } catch (e: Exception) { } }"));
        assertEquals(0.0, returnPoints("fun f() { try { } finally { throw IllegalStateException() } }"));
    }

    // From testReturnPointsOfSwitchAsLastStatement
    public void testReturnPointsOfAWhenAsTheLastStatement() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_RETURN_POINTS, """
                class A {
                    fun empty(x: Int) { when (x) { } }
                    fun rules(x: Int) { when (x) { 1 -> return; else -> throw IllegalStateException() } }
                    fun rulesWithoutElse(x: Int) { when (x) { 1 -> return } }
                }""");
        assertEquals(1.0, values.get("p.A.empty(Int)"));
        assertEquals(1.0, values.get("p.A.rules(Int)"));
        assertEquals(2.0, values.get("p.A.rulesWithoutElse(Int)"));
    }

    // From testReturnPointsOfAnExhaustivePatternSwitch, where Java has 2: its switch over a sealed type is exhaustive.
    // A `when` without `else` over a sealed type, an enum or a `Boolean` with a branch for each is exhaustive too, so
    // when no entry completes the end of the function is not reached: 2. Over `Any`, over a type that does not resolve
    // (as a Java switch over one since MTR-136), without a subject, or with a value missing, it is not, and the end
    // counts: 3 (2 with a single return). The compiler and the rule of the cases give the same values.
    private static final String EXHAUSTIVE_WHEN = """
            sealed interface Shape
            class Square : Shape
            object Dot : Shape
            enum class E { A, B }
            class C {
                fun sealedWhen(s: Shape) { when (s) { is Square -> { return }; Dot -> { return } } }
                fun enumWhen(e: E) { when (e) { E.A -> return; E.B -> return } }
                fun booleanWhen(b: Boolean) { when (b) { true -> return; false -> return } }
                fun anyWhen(s: Any) { when (s) { is String -> { return }; is Int -> { return } } }
                fun withElse(s: Any) { when (s) { is String -> { return }; else -> { return } } }
                fun unresolvedWhen(u: Unknown) { when (u) { Unknown.A -> return; Unknown.B -> return } }
                fun subjectlessWhen(b: Boolean) { when { b -> return; !b -> return } }
                fun missingValue(e: E) { when (e) { E.A -> return } }
                fun completingEntry(e: E) { when (e) { E.A -> return; E.B -> { } } }
            }""";

    private static final Map<String, Double> EXHAUSTIVE_WHEN_RETURN_POINTS = new TreeMap<>(Map.of(
            "p.C.sealedWhen(Shape)", 2.0,
            "p.C.enumWhen(E)", 2.0,
            "p.C.booleanWhen(Boolean)", 2.0,
            "p.C.anyWhen(Any)", 3.0,
            "p.C.withElse(Any)", 2.0,
            "p.C.unresolvedWhen(Unknown)", 3.0,
            "p.C.subjectlessWhen(Boolean)", 3.0,
            "p.C.missingValue(E)", 2.0,
            "p.C.completingEntry(E)", 2.0));

    public void testAWhenWithoutElseOverASealedTypeOrAnEnumIsExhaustive() {
        assertWhenReturnPoints();
    }

    public void testTheRuleOfTheCasesGivesTheSameReturnPoints() {
        final Runnable restore = KotlinTypes.replaceCompilerRule(KotlinWhenCases::coverEveryValue);
        try {
            assertWhenReturnPoints();
        } finally {
            restore.run();
        }
    }

    private void assertWhenReturnPoints() {
        final Map<String, Double> values = new TreeMap<>();
        calculate(MethodMetrics.NUM_RETURN_POINTS, EXHAUSTIVE_WHEN).forEach((key, value) -> {
            if (key.startsWith("p.C.")) {
                values.put(key, value);
            }
        });
        assertEquals(EXHAUSTIVE_WHEN_RETURN_POINTS, values);
    }

    // From testReturnPointsOfADoWhileLeftByAContinue
    public void testReturnPointsOfADoWhileLeftByAContinue() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_RETURN_POINTS, """
                class A {
                    fun m(c: Boolean, x: Boolean) { do { if (c) continue; return } while (x) }
                    fun forever(c: Boolean) { do { if (c) continue; return } while (true) }
                }""");
        // the continue reaches the condition, which may be false: the return and the end
        assertEquals(2.0, values.get("p.A.m(Boolean, Boolean)"));
        // with a condition that is always true, the loop never completes: only the return
        assertEquals(1.0, values.get("p.A.forever(Boolean)"));
    }

    public void testALoopThatIsAlwaysTrueCompletesOnlyThroughABreakThatExitsIt() {
        assertEquals(0.0, returnPoints("fun f() { while (true) { } }"));
        assertEquals(0.0, returnPoints("fun f() { while ((true)) { } }"));
        assertEquals(1.0, returnPoints("fun f(x: Boolean) { while (true) { if (x) break } }"));
        assertEquals(0.0, returnPoints("fun f() { while (true) { while (true) { break } } }"));
        assertEquals(1.0, returnPoints("fun f() { outer@ while (true) { while (true) { break@outer } } }"));
        assertEquals(1.0, returnPoints("fun f() { while (true) { when (1) { 1 -> break; else -> { } } } }"));
        // a for, or a condition that is not the literal, may end
        assertEquals(1.0, returnPoints("fun f(l: List<Int>) { for (x in l) { } }"));
        assertEquals(1.0, returnPoints("fun f(c: Boolean) { while (c) { } }"));
    }

    // The rule of "Saltos y lambdas": a break or a continue inside a lambda leaves or repeats the loop outside it, so
    // it reaches the end of a loop that is always true (or the condition of a do-while)
    public void testABreakInsideALambdaExitsTheLoopOutsideIt() {
        assertEquals(1.0, returnPoints(
                "fun f(xs: List<Boolean>) { while (true) { xs.forEach { if (it) break } } }"));
        assertEquals(1.0, returnPoints(
                "fun f(xs: List<Boolean>) { outer@ while (true) { xs.forEach { if (it) break@outer } } }"));
        assertEquals(1.0, returnPoints(
                "fun f(xs: List<Boolean>) { outer@ while (true) { while (true) { xs.forEach { if (it) break@outer } } } }"));
        // the lambda of a lambda
        assertEquals(1.0, returnPoints(
                "fun f(xs: List<Boolean>) { while (true) { xs.forEach { ys -> run { if (ys) break } } } }"));
    }

    public void testAContinueInsideALambdaRepeatsTheLoopOutsideIt() {
        assertEquals(2.0, returnPoints(
                "fun f(xs: List<Boolean>, c: Boolean) { do { xs.forEach { if (it) continue }; return } while (c) }"));
        // the continue reaches the condition, which is always true: the loop does not complete
        assertEquals(1.0, returnPoints(
                "fun f(xs: List<Boolean>) { do { xs.forEach { if (it) continue }; return } while (true) }"));
        // without the continue, the body returns and the condition is not reached
        assertEquals(1.0, returnPoints(
                "fun f(xs: List<Boolean>, c: Boolean) { do { xs.forEach { println(it) }; return } while (c) }"));
    }

    public void testALoopInsideALambdaKeepsItsOwnBreaks() {
        // the break leaves the loop of the lambda, not the always-true loop outside it
        assertEquals(0.0, returnPoints(
                "fun f(xs: List<Boolean>) { while (true) { xs.forEach { while (true) { if (it) break } } } }"));
        assertEquals(0.0, returnPoints(
                "fun f(xs: List<Boolean>) { while (true) { xs.forEach { for (y in 1..2) { if (it) break } } } }"));
        // a labelled break to the loop of the lambda
        assertEquals(0.0, returnPoints(
                "fun f(xs: List<Boolean>) { while (true) { xs.forEach { inner@ while (true) { break@inner } } } }"));
        // a break inside a local function or an anonymous one belongs to it
        assertEquals(0.0, returnPoints(
                "fun f() { while (true) { fun g() { while (true) { break } }; g() } }"));
    }

    // From testReturnPointsIgnoreLambdasAndAnonymousClasses: no label, the return of a lambda leaves the function
    public void testReturnPointsOfLambdasAndObjectExpressions() {
        assertEquals(1.0, returnPoints("""
                fun m(list: List<Int>): Int {
                    list.map { x -> if (x > 0) return@map 1 else 2 }.size
                    val r = object : Runnable { override fun run() { return } }
                    return 0
                }"""));
        assertEquals(2.0, returnPoints(
                "fun f(xs: List<Int>): Int { xs.forEach { if (it > 0) return it }; return 0 }"));
    }

    // From testNumReturnPointsIgnoresReturnsOfNestedMethodsAndLambdas; `return@m` leaves the function from the lambda
    public void testReturnPointsIgnoreLocalFunctionsButNotALambdaReturnWithTheLabelOfTheFunction() {
        assertEquals(3.0, returnPoints("""
                fun m(b: Boolean): Int {
                    val r = object : Runnable { override fun run() { return } }
                    val s = { return@m 1 }
                    fun local(): Int { return 3 }
                    val t: () -> Int = fun(): Int { return 4 }
                    if (b) return 1
                    return 2
                }"""));
    }

    // It leaves the function, as a return without a label does
    public void testAReturnOfALambdaWithTheLabelOfTheFunctionCounts() {
        assertEquals(2.0, returnPoints(
                "fun f(xs: List<Int>): Int { xs.forEach { if (it > 0) return@f it }; return 0 }"));
        assertEquals(2.0, returnPoints(
                "fun f(xs: List<Int>): Int { xs.forEach { xs.map { return@f it } }; return 0 }"));
        // the name of the call is not the label of a lambda that has one written
        assertEquals(2.0, returnPoints("fun run(c: Boolean): Int { run own@{ if (c) return@run 1 }; return 0 }"));
    }

    public void testAReturnWithTheLabelOfALambdaAroundItDoesNotCount() {
        assertEquals(1.0, returnPoints("fun f(xs: List<Int>): Int { xs.forEach each@{ return@each }; return 0 }"));
        assertEquals(1.0, returnPoints("fun f(xs: List<Int>): Int { xs.forEach({ return@forEach }); return 0 }"));
        assertEquals(1.0, returnPoints("fun f(xs: List<Int>): Int { xs each { return@each }; return 0 }"));
        assertEquals(1.0, returnPoints(
                "fun f(xs: List<Int>): Int { xs.forEach { xs.map { return@forEach } }; return 0 }"));
        // the lambda is the nearest one with the name of the function
        assertEquals(1.0, returnPoints("fun run(c: Boolean): Int { run { if (c) return@run 1 else 2 }; return 0 }"));
    }

    // 500 links: the Kotlin parser is itself recursive and runs out of a default stack of x86 near 1000
    public void testALongElseIfChainDoesNotOverflowTheStack() {
        final StringBuilder code = new StringBuilder("fun f(x: Int) { if (x == 0) return");
        for (int i = 1; i < 500; i++) {
            code.append(" else if (x == ").append(i).append(") return");
        }
        code.append(" }");
        // 500 returns and the end, which a chain without a final else reaches
        assertEquals(501.0, returnPoints(code.toString()));
    }

    public void testALabelledReturnOutsideALambdaCounts() {
        assertEquals(1.0, returnPoints("fun f(): Int { return@f 1 }"));
    }

    public void testAnExpressionBodyWithAReturnInALambda() {
        assertEquals(2.0, returnPoints("fun f(a: Int): Int = a.let { if (it > 0) return 1; 2 }"));
    }

    public void testSecondaryConstructorsAndAccessors() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_RETURN_POINTS, """
                class C(val a: Int) {
                    constructor() : this(1)
                    constructor(s: Int, t: Int) : this(s) { if (s > 0) return }
                    var w = 0
                        set(v) { field = v }
                    val g: Int get() { return 1 }
                    val h: Int get() = 2
                }""");
        assertEquals(1.0, values.get("p.C.constructor()"));
        assertEquals(2.0, values.get("p.C.constructor(Int, Int)"));
        assertEquals(1.0, values.get("p.C.w.set()"));
        assertEquals(1.0, values.get("p.C.g.get()"));
        assertEquals(1.0, values.get("p.C.h.get()"));
    }

    // ---- class counts ----

    // From testAMemberOfAnAnonymousClassAddsItsStatementsToTheContainingClass
    public void testTheStatementsOfObjectExpressionsAndLocalClassesCountForTheClass() {
        assertEquals(Map.of("p.Host", 2.0), calculate(ClassMetrics.NUM_STATEMENTS,
                "class Host { fun m() { val o = object { fun h() { val a = 1 }; fun run() { } } } }"));
        assertEquals(Map.of("p.H", 3.0), calculate(ClassMetrics.NUM_STATEMENTS,
                "class H { fun m() { class Local { fun h() { val a = 1 } }; Local() } }"));
    }

    public void testTheStatementsOfAClassLeaveOutThoseOfItsNestedClasses() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_STATEMENTS, """
                class Outer {
                    fun a() { x() }
                    class Inner { fun b() { x(); x() } }
                    companion object { fun c() { x() } }
                    interface Hook { fun run() { x() } }
                    fun x() {}
                }""");
        assertEquals(Map.of("p.Outer", 1.0, "p.Outer.Inner", 2.0, "p.Outer.Companion", 1.0), values);
    }

    // In Java an unnamed class (anonymous, local) has no row and its code belongs to the class that contains it, for the
    // lines as for the statements; a class with a row keeps its own. A nested class without a name (half-written code)
    // is unnamed: it stays in the outer class everywhere, and a named one leaves it everywhere
    public void testANamelessNestedClassBelongsToTheOuterClassForLinesAndStatementsAlike() {
        final String code = """
                class C {
                    class {
                        fun f() {
                            a()
                        }
                    }
                    class N {
                        fun g() {
                            b()
                        }
                    }
                    fun h() {
                        c()
                    }
                }""";
        // all the lines of C but those of N; the statements of f and h
        assertEquals(Map.of("p.C", 10.0, "p.C.N", 5.0), calculate(ClassMetrics.LINES_OF_CODE, code));
        assertEquals(Map.of("p.C", 10.0, "p.C.N", 5.0), calculate(ClassMetrics.SOURCE_LINES_OF_CODE, code));
        assertEquals(Map.of("p.C", 2.0, "p.C.N", 1.0), calculate(ClassMetrics.NUM_STATEMENTS, code));
        // the functions of a nested class are never its outer class's operations, named or not
        assertEquals(Map.of("p.C", 1.0, "p.C.N", 1.0), calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, code));
        assertEquals(Map.of("p.C", 1.0, "p.C.N", 1.0), calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, code));
        assertEquals(Map.of("p.C", 0.0, "p.C.N", 0.0), calculate(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, code));
    }

    public void testANamelessNestedClassIsStillDeclaredInTheBodyForTheInnerClassCount() {
        assertEquals(Map.of("p.C", 2.0, "p.C.N", 0.0), calculate(ClassMetrics.NUM_INNER_CLASSES,
                "class C { class { fun f() { a() } }; class N }"));
    }

    public void testTheStatementsOfAClassAreThoseOfItsInitializersLambdasAccessorsAndEnumEntries() {
        final Map<String, Double> values = calculate(ClassMetrics.NUM_STATEMENTS, """
                class K { init { a(); b() }; val v get() = 1; val z = run { a(); b() }; fun a() {}; fun b() {} }
                enum class E { A { override fun w() { x() } }; abstract fun w(); fun x() {} }""");
        // the init block, the getter, and the lambda
        assertEquals(5.0, values.get("p.K"));
        assertEquals(1.0, values.get("p.E"));
    }

    // From testOperationSizeIgnoresNestedInterfaces
    public void testOperationSizeAndNestedInterfaces() {
        final String code = """
                class Outer {
                    fun m() { a() }
                    fun a() { }
                    interface Hook { fun run() { x(); x(); x() }; fun x() }
                }""";
        assertEquals(Map.of("p.Outer", 0.5), calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, code));
        assertEquals(Map.of("p.Outer", 1.0), calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, code));
    }

    // From testAverageOperationSizeDoesNotCountMethodsOfAnonymousClasses
    public void testOperationSizeCountsAnObjectExpressionInTheEnclosingFunction() {
        assertEquals(Map.of("p.A", 3.0), calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, """
                class A {
                    fun m() {
                        val r = object : Runnable { override fun run() { println() } }
                        r.run()
                    }
                }"""));
    }

    // From testMaximumOperationSizeKeepsMaximumAroundNestedClass
    public void testMaximumOperationSizeKeepsMaximumAroundNestedClass() {
        final Map<String, Double> values = calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, """
                class Outer {
                    fun big() { a(); a(); a() }
                    fun small() {}
                    class Inner { fun m() {} }
                    fun a() {}
                }""");
        assertEquals(3.0, values.get("p.Outer"));
        assertEquals(0.0, values.get("p.Outer.Inner"));
    }

    // From testOperationSizeCountsOnlyTheStatementsOfMethods: the static initializer is the companion's
    // The init block of the companion is the code of its <init>, not of R
    public void testOperationSizeCountsTheInitializationOfTheCompanionInTheCompanion() {
        final String code = """
                class R {
                    companion object {
                        val M = HashMap<String, Int>()
                        init { M.put("a", 1); M.put("b", 2); M.put("c", 3); M.put("d", 4) }
                    }
                    fun size(): Int { return M.size }
                }""";
        assertEquals(1.0, calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, code).get("p.R"));
        assertEquals(1.0, calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, code).get("p.R"));
        assertEquals(4.0, calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, code).get("p.R.Companion"));
    }

    // From testOperationSizeHasNoValueWithoutAMethodWithABody
    public void testOperationSizeHasNoValueWithoutAFunctionWithABody() {
        final String code = "abstract class N { abstract fun m(); external fun n() }";
        assertFalse(calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, code).containsKey("p.N"));
        assertFalse(calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, code).containsKey("p.N"));
    }

    // Unlike testOperationSizeLeavesOutTheMethodsOfAnonymousClassesOfFields: the functions of an object expression of
    // the initialization of a class are operations of the class, as <init> is; the initializer is no statement
    public void testOperationSizeTakesInTheFunctionsOfObjectExpressionsOfProperties() {
        final String code = """
                class F {
                    val r = object : Runnable { override fun run() { a(); b(); c() } }
                    fun m() { x() }
                    fun a() {}
                    fun b() {}
                    fun c() {}
                    fun x() {}
                }""";
        assertEquals(Map.of("p.F", 4.0 / 7.0), calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, code));
        assertEquals(Map.of("p.F", 3.0), calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, code));
    }

    // From testOperationSizeLeavesOutTheBodiesOfEnumConstants
    public void testOperationSizeLeavesOutTheBodiesOfEnumEntries() {
        final String code = "enum class Kind { A { override fun w() = 1 }; abstract fun w(): Int }";
        assertEquals(Map.of(), calculate(ClassMetrics.AVERAGE_OPERATION_SIZE, code));
        assertEquals(Map.of(), calculate(ClassMetrics.MAXIMUM_OPERATION_SIZE, code));
    }

    // From testClassMetricsIgnoreSyntheticEnumAndRecordMembers and testClassMetricsOfEnumWithoutOwnMethodsHaveNoValue
    public void testAverageOperationParametersOfAClassWithAbstractFunctionsAndOfOneWithout() {
        assertEquals(Map.of("p.A", 1.5), calculate(ClassMetrics.AVERAGE_OPERATION_PARAMETERS,
                "abstract class A { abstract fun a(x: Int); fun b(x: Int, y: Int) {} }"));
        final Double enumValue = calculate(ClassMetrics.AVERAGE_OPERATION_PARAMETERS, "enum class F { A }").get("p.F");
        assertTrue("OPavg " + enumValue, enumValue == null || enumValue.isNaN());
        assertEquals(Map.of("p.E", 0.0), calculate(ClassMetrics.AVERAGE_OPERATION_PARAMETERS,
                "enum class E { A, B; fun m(): Int { return 1 } }"));
    }

    public void testTypeParametersOfClassesAndInterfaces() {
        final String code = "class C<T, U>; class D; object O; interface I<T> { fun f() }";
        assertEquals(Map.of("p.C", 2.0, "p.D", 0.0, "p.O", 0.0), calculate(ClassMetrics.NUM_TYPE_PARAMETERS, code));
        assertEquals(Map.of("p.I", 1.0), calculate(InterfaceMetrics.NUM_TYPE_PARAMETERS, code));
    }

    // ---- `method.assert-statements` and `method.exceptions-thrown` (by hand) ----

    private Map<String, Double> asserts(String code) {
        return calculate(MethodMetrics.NUM_ASSERTS, code);
    }

    // The calls of `kotlin.assert`
    public void testAssertCallsOfTheStandardLibraryAreCounted() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertEquals(Map.of("p.KKt.m(Int)", 2.0),
                asserts("fun m(x: Int) { assert(x > 0); assert(x < 9) { \"big\" } }"));
        assertEquals(Map.of("p.KKt.m(Int)", 1.0), asserts("fun m(x: Int) { kotlin.assert(x > 0) }"));
        assertEquals(Map.of("p.KKt.m(Int)", 1.0),
                asserts("import kotlin.assert as holds\nfun m(x: Int) { holds(x > 0) }"));
    }

    // What is called is not that of the standard library, with it in the module and without it
    public void testCallsOfAnotherAssertAreNotCounted() {
        assertNoAssert();
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertNoAssert();
    }

    private void assertNoAssert() {
        assertEquals(Map.of("p.KKt.assert(Boolean)", 0.0, "p.KKt.m()", 0.0),
                asserts("fun assert(b: Boolean) {}\nfun m() { assert(true) }"));
        assertEquals(Map.of("p.T.assert(Boolean)", 0.0, "p.T.m()", 0.0),
                asserts("class T { fun assert(b: Boolean) {}; fun m() { assert(true) } }"));
        assertEquals(Map.of("p.KKt.m((Boolean) -> Unit)", 0.0),
                asserts("fun m(assert: (Boolean) -> Unit) { assert(true) }"));
    }

    // Without the standard library in the module nothing resolves: only a plain call with the one or two arguments that
    // `kotlin.assert` takes is taken as it
    public void testAnAssertThatDoesNotResolveCountsIfItIsWrittenAsThatOfTheStandardLibrary() {
        assertEquals(Map.of("p.KKt.m()", 2.0), asserts("fun m() { assert(true); assert(true, { \"message\" }) }"));
        assertEquals(Map.of("p.KKt.m()", 0.0), asserts("fun m() { assert(); assert(true, 1, 2) }"));
        assertEquals(Map.of("p.KKt.m()", 0.0), asserts("fun m() { missing.assert(true) }"));
    }

    // The compiler can overflow the stack on the function with the huge expression, which depends on the frames that the
    // JVM has compiled: a call and a type are then known there as those that do not resolve are (KotlinQuestionsTest).
    // The metric keeps the value of every function of the file
    public void testAHugeExpressionDoesNotTakeTheCountsOfItsFileAway() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final String big = "fun big(a: Int): Int { %s; return a" + " + a".repeat(1_999) + " }\n";
        // both functions of T call the assert of T: big counts it only if it is not resolved
        final Map<String, Double> asserts = new TreeMap<>(
                asserts("fun m(a: Int) { assert(a > 0) }\nclass T { fun assert(a: Int) {}; fun own() { assert(1) }\n"
                        + big.formatted("assert(1)") + "}"));
        assertContainsElements(List.of(0.0, 1.0), asserts.remove("p.T.big(Int)"));
        assertEquals(Map.of("p.KKt.m(Int)", 1.0, "p.T.assert(Int)", 0.0, "p.T.own()", 0.0), asserts);
        // the same class written in two ways, which are two types only if big is not resolved
        final String twice = "try { } catch (e: IOException) { }; try { } catch (e: java.io.IOException) { }";
        final Map<String, Double> caught = new TreeMap<>(
                calculate(MethodMetrics.NUM_EXCEPTIONS_CAUGHT, "import java.io.IOException\n"
                        + big.formatted(twice) + "fun m() { " + twice + " }"));
        assertContainsElements(List.of(1.0, 2.0), caught.remove("p.KKt.big(Int)"));
        assertEquals(Map.of("p.KKt.m()", 1.0), caught);
        // a call that never returns, which does if big is not resolved
        final Map<String, Double> points = new TreeMap<>(calculate(MethodMetrics.NUM_RETURN_POINTS,
                "fun big(a: Int) { error(a" + " + a".repeat(1_999) + ") }\nfun m() { error(1) }"));
        assertContainsElements(List.of(0.0, 1.0), points.remove("p.KKt.big(Int)"));
        assertEquals(Map.of("p.KKt.m()", 0.0), points);
    }

    public void testAssertCallsAreCountedWithOrWithoutAMessage() {
        assertEquals(Map.of("p.KKt.m(Int)", 2.0), asserts("fun m(x: Int) { assert(x > 0); assert(x < 9) { \"big\" } }"));
    }

    public void testAssertCallsOfALambdaCount() {
        assertEquals(Map.of("p.KKt.m(List<Int>)", 1.0), asserts("fun m(l: List<Int>) { l.forEach { assert(it > 0) } }"));
    }

    public void testOtherNamesAreNotAsserts() {
        assertEquals(Map.of("p.KKt.assertEquals(Int, Int)", 0.0, "p.KKt.m()", 0.0),
                asserts("fun assertEquals(a: Int, b: Int) {}\nfun m() { assertEquals(1, 1) }"));
        assertEquals(Map.of("p.KKt.m()", 0.0), asserts("fun m() { check(true); require(true) }"));
    }

    public void testAnAssertSelectedOnAnObjectIsNotACountedAssert() {
        final Map<String, Double> values = asserts("class T { fun assert(b: Boolean) {} }\nfun m(t: T) { t.assert(true) }");
        assertEquals(Double.valueOf(0.0), values.get("p.KKt.m(T)"));
    }

    public void testAssertCallsOfAnObjectExpressionCount() {
        final Map<String, Double> values = asserts(
                "fun m(): Runnable = object : Runnable { override fun run() { assert(true) } }");
        assertEquals(Double.valueOf(1.0), values.get("p.KKt.m()"));
    }

    public void testAnAbstractFunctionHasNoAssertCount() {
        assertEquals(Map.of(), asserts("interface I { fun m() }"));
    }

    private Map<String, Double> thrown(String code) {
        return calculate(MethodMetrics.NUM_EXCEPTIONS_THROWN, code);
    }

    public void testAThrowWithoutThrowsIsNotADeclaredException() {
        assertEquals(Map.of("p.KKt.m()", 0.0), thrown("fun m() { throw IllegalStateException() }"));
    }

    public void testEachClassOfThrowsCounts() {
        assertEquals(Map.of("p.KKt.m()", 1.0), thrown("@Throws(java.io.IOException::class) fun m() {}"));
        assertEquals(Map.of("p.KKt.m()", 2.0),
                thrown("@Throws(java.io.IOException::class, IllegalStateException::class) fun m() {}"));
    }

    public void testThrowsCountsWhateverTheWayItIsNamed() {
        assertEquals(Map.of("p.KKt.m()", 1.0),
                thrown("@kotlin.jvm.Throws(exceptionClasses = [java.io.IOException::class]) fun m() {}"));
        assertEquals(Map.of("p.KKt.m()", 1.0),
                thrown("import kotlin.jvm.Throws as Raises\n@Raises(java.io.IOException::class) fun m() {}"));
    }

    public void testThrowsOfConstructorsAccessorsAndAbstractFunctionsCounts() {
        assertEquals(1.0, thrown("class C { @Throws(Exception::class) constructor(x: Int) }")
                .get("p.C.constructor(Int)"));
        assertEquals(1.0, thrown("class C { val x: Int @Throws(Exception::class) get() = 1 }").get("p.C.x.get()"));
        assertEquals(Map.of("p.I.m()", 1.0), thrown("interface I { @Throws(Exception::class) fun m() }"));
    }
}
