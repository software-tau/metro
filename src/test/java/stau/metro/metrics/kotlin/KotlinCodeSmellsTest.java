package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.RecordingResultSink;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The type dispatch, `catch` block and mutable field metrics of the Kotlin rows ([KotlinCodeSmells]), with values
/// computed by hand.
public class KotlinCodeSmellsTest extends MetricTestCase {

    private int dirs;

    // each Kotlin source goes in a file of package p, in a directory of its own for each call
    private List<PsiFile> kotlin(String... sources) {
        final List<PsiFile> added = new ArrayList<>();
        dirs++;
        for (int i = 0; i < sources.length; i++) {
            added.add(myFixture.addFileToProject("d" + dirs + "/p/K" + i + ".kt", "package p\n" + sources[i] + "\n"));
        }
        return added;
    }

    private void assertValue(double expected, Metric metric, String key, List<PsiFile> files) {
        final Map<String, Double> values = calculate(metric, files);
        assertNotNull(metric.getId() + ": " + key + " has no value in " + values, values.get(key));
        assertEquals(metric.getId() + ": " + values, expected, values.get(key), 1e-9);
    }

    private void assertNoValue(Metric metric, String key, List<PsiFile> files) {
        final Map<String, Double> values = calculate(metric, files);
        assertFalse(metric.getId() + ": " + values, values.containsKey(key));
    }

    // ---------------------------------------------------------------- type dispatch

    public void testEachIsTestCounts() {
        final List<PsiFile> files = kotlin("""
                open class Shape
                class Circle : Shape()
                class Square : Shape()
                fun name(s: Any): String = when (s) {
                    is Circle -> "c"
                    is Square, is Missing -> "s"
                    else -> if (s !is Shape) "?" else "x"
                }
                fun cast(s: Any) = s as Circle
                class Painter {
                    fun paint(s: Any) = s is Circle
                }
                """);
        // Circle, Square, Missing (that does not resolve) and !is Shape; a cast is no type test
        assertValue(4, MethodMetrics.TYPE_DISPATCH, "p.K0Kt.name(Any)", files);
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "p.K0Kt.cast(Any)", files);
        // the file class row has the code of the top-level functions; the class, its own
        assertValue(4, ClassMetrics.TYPE_DISPATCH, "p.K0Kt", files);
        assertValue(1, ClassMetrics.TYPE_DISPATCH, "p.Painter", files);
    }

    public void testATypeOfASealedHierarchyOfTheProjectDoesNotCount() {
        final List<PsiFile> files = kotlin("""
                sealed interface Expr
                class Num(val v: Int) : Expr
                """, """
                class Add(val l: Expr, val r: Expr) : Expr
                sealed class Vehicle
                open class Car : Vehicle()
                class SportsCar : Car()
                fun eval(e: Expr): Int = when (e) {
                    is Num -> e.v
                    is Add -> eval(e.l) + eval(e.r)
                }
                fun fast(o: Any) = o is SportsCar || o is Expr || o is Runnable || o is JCircle || o is JPlain
                """);
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JShape.java",
                "package p; public sealed interface JShape permits JCircle { }"));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JCircle.java",
                "package p; public final class JCircle implements JShape { }"));
        files.add(myFixture.addFileToProject("d" + dirs + "/p/JPlain.java", "package p; public class JPlain { }"));
        // Add is in another file; SportsCar is a subtype of a sealed class at depth 2; JCircle, of a sealed Java
        // interface; Runnable and JPlain are in no sealed hierarchy
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "p.K1Kt.eval(Expr)", files);
        assertValue(2, MethodMetrics.TYPE_DISPATCH, "p.K1Kt.fast(Any)", files);
    }

    public void testTheTypeIsFoundByItsNameItsImportsAndItsPackage() {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("n/a/Result.kt", """
                package a
                sealed class Result {
                    class Ok : Result()
                    class Err : Result()
                    fun ok(x: Any) = x is Ok
                }
                """));
        files.add(myFixture.addFileToProject("n/b/Result.kt",
                "package b\nopen class Result { class Ok : Result() }\n"));
        files.add(myFixture.addFileToProject("n/c/Uses.kt", """
                package c
                import a.Result
                fun imported(x: Any) = x is Result.Ok || x is Result
                fun qualified(x: Any) = x is a.Result.Err || x is b.Result.Ok
                """));
        files.add(myFixture.addFileToProject("n/d/Star.kt", """
                package d
                import b.*
                fun star(x: Any) = x is Result.Ok
                """));
        // a.Result.Ok and a.Result by the explicit import; Ok, nested in the class around the test
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "c.UsesKt.imported(Any)", files);
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "a.Result.ok(Any)", files);
        // a.Result.Err by its qualified name, and b.Result.Ok, which is in no sealed hierarchy
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "c.UsesKt.qualified(Any)", files);
        // b.Result.Ok by the import of b with a star
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "d.StarKt.star(Any)", files);
        files.add(myFixture.addFileToProject("n/e/Alias.kt", """
                package e
                import a.Result.Ok as Success
                import b.Result as Plain
                fun alias(x: Any) = x is Success || x is Plain
                """));
        // Success is a.Result.Ok by the alias of its import; Plain is b.Result
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "e.AliasKt.alias(Any)", files);
    }

    public void testIsInEqualsDoesNotCount() {
        final List<PsiFile> files = kotlin("""
                class Money(val cents: Int) {
                    override fun equals(other: Any?): Boolean {
                        val same = { x: Any? -> x is Money }
                        return other is Money && other.cents == cents && same(other)
                    }
                    override fun hashCode() = cents
                    fun same(o: Any) = o is Money
                    fun equals(o: Any?, p: Any?) = o is Money
                    fun matcher() = object {
                        override fun equals(other: Any?) = other is Money
                        fun match(o: Any) = o is Money
                    }
                }
                data class Pair(val a: Int, val b: Int)
                class Local {
                    override fun equals(other: Any?): Boolean {
                        fun same(x: Any?) = x is Local
                        return same(other)
                    }
                    override fun hashCode() = 0
                }
                """);
        assertValue(0, MethodMetrics.TYPE_DISPATCH, "p.Money.equals(Any?)", files);
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "p.Money.same(Any)", files);
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "p.Money.equals(Any?, Any?)", files);
        // the equals of the object expression does not count, its other function does
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "p.Money.matcher()", files);
        assertValue(3, ClassMetrics.TYPE_DISPATCH, "p.Money", files);
        assertValue(0, ClassMetrics.TYPE_DISPATCH, "p.Pair", files);
        // a local function in equals is a function of its own
        assertValue(1, MethodMetrics.TYPE_DISPATCH, "p.Local.equals(Any?)", files);
    }

    public void testAHugeExpressionDoesNotOverflowTheStack() {
        final String tests = "x is A" + " || x is A".repeat(1_999);
        final String sum = "e" + " + e".repeat(1_999);
        final List<PsiFile> files = kotlin("open class A", "class Huge { fun big(x: Any): Boolean = " + tests + " }",
                "class Thrower { fun f() { try { } catch (e: Exception) { throw IllegalStateException(\"\" + "
                        + sum + ") } } }");
        assertValue(2_000, MethodMetrics.TYPE_DISPATCH, "p.Huge.big(Any)", files);
        // the caught exception is in the message, not passed as the cause
        assertValue(1, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "p.Thrower.f()", files);
    }

    // the <init> row of a class is the class itself: the counts of the method rows and those of the class rows of
    // one run must not be mixed, whichever metric comes first
    public void testTheMethodAndTheClassMetricsOfOneRunKeepTheirCounts() {
        final List<PsiFile> files = kotlin("""
                class A(val x: Int) {
                    init { try { check() } catch (e: Exception) { } }
                    fun check() { }
                    fun m(o: Any): Boolean {
                        try { check() } catch (e: Exception) { }
                        return o is String
                    }
                }
                """);
        final List<Metric> methodsFirst = List.of(MethodMetrics.TYPE_DISPATCH, MethodMetrics.EMPTY_CATCHES,
                ClassMetrics.TYPE_DISPATCH, ClassMetrics.EMPTY_CATCHES);
        for (final List<Metric> order : List.of(methodsFirst, methodsFirst.reversed())) {
            final Map<Metric, Map<String, Double>> values = calculateInOneRun(order, files);
            final String init = initKey(values.get(MethodMetrics.EMPTY_CATCHES));
            // the class: the init block and m
            assertEquals(order + ": " + values, 1.0, values.get(ClassMetrics.TYPE_DISPATCH).get("p.A"));
            assertEquals(order + ": " + values, 2.0, values.get(ClassMetrics.EMPTY_CATCHES).get("p.A"));
            // the <init> row: the init block only
            assertEquals(order + ": " + values, 0.0, values.get(MethodMetrics.TYPE_DISPATCH).get(init));
            assertEquals(order + ": " + values, 1.0, values.get(MethodMetrics.EMPTY_CATCHES).get(init));
            assertEquals(order + ": " + values, 1.0, values.get(MethodMetrics.TYPE_DISPATCH).get("p.A.m(Any)"));
        }
    }

    // the key of the <init> row of p.A among the values of a method metric
    private static String initKey(Map<String, Double> values) {
        return values.keySet().stream().filter(key -> key.startsWith("p.A") && key.contains("init")).findFirst()
                .orElseThrow(() -> new AssertionError("no <init> row in " + values));
    }

    // the metrics in one run, as the runner does: one context, and each file measured by every metric in order
    private Map<Metric, Map<String, Double>> calculateInOneRun(List<Metric> metrics, List<PsiFile> files) {
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final Map<Metric, RecordingResultSink> sinks = new LinkedHashMap<>();
        final Map<Metric, MetricPass> passes = new LinkedHashMap<>();
        for (final Metric metric : metrics) {
            final MetricPass pass = MetricPass.of(metric);
            final RecordingResultSink sink = new RecordingResultSink();
            pass.prepare(context);
            pass.begin(sink, context);
            passes.put(metric, pass);
            sinks.put(metric, sink);
        }
        for (final PsiFile file : files) {
            for (final MetricPass pass : passes.values()) {
                pass.processFile(file, FileElements.of(file));
            }
        }
        final Map<Metric, Map<String, Double>> values = new LinkedHashMap<>();
        for (final Metric metric : metrics) {
            passes.get(metric).end();
            values.put(metric, sinks.get(metric).getValues());
        }
        return values;
    }

    // ---------------------------------------------------------------- catch blocks

    public void testEmptyAndLogOnlyCatchBlocks() {
        final List<PsiFile> files = kotlin("""
                class Logger {
                    fun warn(message: String, t: Throwable) { }
                    fun error(message: String) { }
                    fun isDebugEnabled() = false
                }
                class Catches {
                    private val logger = Logger()
                    private val audit = Logger()
                    fun run() { }
                    fun m() {
                        try { run() } catch (e: Exception) { }
                        try { run() } catch (ignored: Exception) { /* nothing to do */ }
                        try { run() } catch (e: Exception) { logger.warn("failed", e) }
                        try { run() } catch (e: Exception) {
                            // reported
                            this.logger.error("failed")
                        }
                        try { run() } catch (e: Exception) { e.printStackTrace() }
                        try { run() } catch (e: Exception) { LOG.error("failed"); return }
                        try { run() } catch (e: Exception) { audit.warn("failed", e) }
                        try { run() } catch (e: Exception) { LOG.isDebugEnabled() }
                        try { run() } finally { }
                    }
                    companion object { val LOG = Logger() }
                }
                """);
        assertValue(2, MethodMetrics.EMPTY_CATCHES, "p.Catches.m()", files);
        // logger.warn, this.logger.error and e.printStackTrace()
        assertValue(3, MethodMetrics.LOG_ONLY_CATCHES, "p.Catches.m()", files);
        assertValue(2, ClassMetrics.EMPTY_CATCHES, "p.Catches", files);
        assertValue(3, ClassMetrics.LOG_ONLY_CATCHES, "p.Catches", files);
    }

    public void testARethrowThatKeepsOrLosesTheCause() {
        final List<PsiFile> files = kotlin("""
                fun run() { }
                fun wrap(t: Throwable) = IllegalStateException(t)
                fun r() {
                    try { run() } catch (e: Exception) { throw IllegalStateException("failed", e) }
                    try { run() } catch (e: Exception) { throw IllegalStateException(e.message) }
                    try { run() } catch (e: Exception) { throw IllegalStateException("failed") }
                    try { run() } catch (e: Exception) { throw wrap(e) }
                    try { run() } catch (e: Exception) { throw IllegalStateException(e.cause) }
                    try { run() } catch (e: Exception) { throw e }
                    try { run() } catch (e: Exception) { throw IllegalStateException("failed").initCause(e) }
                    try { run() } catch (e: Exception) {
                        try { run() } catch (inner: Error) { throw IllegalStateException(e) }
                    }
                    try { run() } catch (e: Exception) { listOf(1).forEach { throw IllegalStateException("lambda") } }
                    try { run() } catch (e: Exception) {
                        object : Runnable { override fun run() { throw IllegalStateException("object") } }
                    }
                    throw IllegalStateException("outside")
                }
                """);
        // e.message, "failed" and the lambda
        assertValue(3, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "p.K0Kt.r()", files);
        assertValue(3, ClassMetrics.RETHROWS_WITHOUT_CAUSE, "p.K0Kt", files);
    }

    public void testACauseIsPassedByAnyReferenceThatIsNotOnlyItsMessage() {
        final List<PsiFile> files = kotlin("""
                fun run() { }
                object Errors { fun format(t: Throwable?) = RuntimeException(t) }
                fun r() {
                    try { run() } catch (e: Exception) { throw IllegalStateException("failed", e.cause ?: e) }
                    try { run() } catch (e: Exception) {
                        val cause = e.cause
                        throw IllegalStateException(cause)
                    }
                    try { run() } catch (e: Exception) {
                        throw IllegalStateException(if (e.cause != null) e.cause else e)
                    }
                    try { run() } catch (e: Exception) { throw IllegalStateException(e.toString(), e) }
                    try { run() } catch (e: Exception) { e.cause?.let { throw IllegalStateException(it) } }
                    try { run() } catch (e: Exception) { e.cause?.also { c -> throw IllegalStateException(c) } }
                    try { run() } catch (e: Exception) { throw Errors.format(e) }
                    try { run() } catch (e: Exception) { "other".let { throw IllegalStateException(it) } }
                    try { run() } catch (e: Exception) { e.cause?.let { throw IllegalStateException(it.message) } }
                    try { run() } catch (e: Exception) { throw IllegalStateException("failed: $e") }
                    try { run() } catch (e: Exception) { throw IllegalStateException("failed: " + e) }
                    try { run() } catch (e: Exception) { throw IllegalStateException(e.localizedMessage) }
                    try { run() } catch (e: Exception) {
                        val text = e.message
                        throw IllegalStateException(text)
                    }
                }
                """);
        // kept: an elvis, a local initialized with the cause, an if, e as the second argument, it of let and c of
        // also on the cause, and a thrown call named format; lost: it of let on something else, the message of it, a
        // template, a concatenation, localizedMessage and a local with the message
        assertValue(6, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "p.K0Kt.r()", files);
    }

    public void testErrorOfTheStandardLibraryInACatchLosesTheCause() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = kotlin("""
                fun run() { }
                fun failing() {
                    try { run() } catch (e: Exception) { error("failed") }
                    try { run() } catch (e: Exception) { error("failed: $e") }
                    try { run() } catch (e: Exception) { throw error("thrown") }
                    error("outside a catch")
                }
                class Logger { fun error(message: String) { } }
                class Own {
                    private val logger = Logger()
                    fun error(message: String): Nothing = throw IllegalStateException(message)
                    fun f() {
                        try { run() } catch (e: Exception) { error("own") }
                        try { run() } catch (e: Exception) { logger.error("logged") }
                    }
                }
                """);
        // kotlin.error in the three catch blocks, the thrown one once; not outside a catch
        assertValue(3, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "p.K0Kt.failing()", files);
        // a function of the project named error, and a call of error on a logger
        assertValue(0, MethodMetrics.RETHROWS_WITHOUT_CAUSE, "p.Own.f()", files);
    }

    public void testAnAbstractFunctionHasNoValue() {
        final List<PsiFile> files = kotlin("abstract class A { abstract fun m() }");
        for (final Metric metric : List.of(MethodMetrics.TYPE_DISPATCH, MethodMetrics.EMPTY_CATCHES,
                MethodMetrics.LOG_ONLY_CATCHES, MethodMetrics.RETHROWS_WITHOUT_CAUSE)) {
            assertNoValue(metric, "p.A.m()", files);
        }
    }

    // ---------------------------------------------------------------- mutable fields

    public void testTheInstanceAttributesThatAreVar() {
        final List<PsiFile> files = kotlin("""
                class Account(val id: String, var balance: Int, size: Int) {
                    var owner: String = ""
                    lateinit var note: String
                    val doubled: Int get() = balance * 2
                    val tags = ArrayList<String>()
                    companion object {
                        var created = 0
                        const val LIMIT = 3
                        val names = 1
                    }
                }
                object Registry { var count = 0; val fixed = 1 }
                enum class Color(val code: Int) { RED(1), GREEN(2); var hits = 0 }
                data class Point(val x: Int, val y: Int)
                class Empty
                var counter = 0
                val fixed = 1
                var computed: Int
                    get() = 1
                    set(value) { }
                """);
        // id, balance, owner, note and tags; balance, owner and note are var (a computed property and a plain
        // constructor parameter are no fields)
        assertValue(0.6, ClassMetrics.MUTABLE_FIELD_RATIO, "p.Account", files);
        assertValue(0.5, ClassMetrics.MUTABLE_FIELD_RATIO, "p.Color", files);
        assertValue(0, ClassMetrics.MUTABLE_FIELD_RATIO, "p.Point", files);
        assertNoValue(ClassMetrics.MUTABLE_FIELD_RATIO, "p.Empty", files);
        // an object and a companion object have no instance fields
        assertNoValue(ClassMetrics.MUTABLE_FIELD_RATIO, "p.Account.Companion", files);
        assertNoValue(ClassMetrics.MUTABLE_FIELD_RATIO, "p.Registry", files);
        // their var properties are static; the top-level counter is, on the file class row (computed has no field)
        assertValue(1, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Account.Companion", files);
        assertValue(1, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Registry", files);
        assertValue(0, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.Account", files);
        assertValue(1, ClassMetrics.MUTABLE_STATIC_FIELDS, "p.K0Kt", files);
        // Account 3 of 5, Color 1 of 2, Point 0 of 2
        assertValue(4.0 / 9, PackageMetrics.MUTABLE_FIELD_RATIO, "p", files);
        assertValue(4.0 / 9, ModuleMetrics.MUTABLE_FIELD_RATIO, getModule().getName(), files);
    }
}
