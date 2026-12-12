package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The lambdas whose implicit `it` hides that of a lambda around them ([KotlinDesignIdioms#nestedItLambdas]), with
/// values computed by hand and the standard library, whose functions give the lambdas their parameters.
public class KotlinNestedItTest extends MetricTestCase {

    private int dirs;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
    }

    private Map<String, Double> values(String code) {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("d" + (++dirs) + "/p/K.kt", """
                package p
                class Order(val lines: List<Line>)
                class Line(val amount: Int)
                """ + code + "\n"));
        return KotlinFixtures.inBackground(() -> calculate(KotlinMetrics.METHOD_NESTED_IMPLICIT_IT, files));
    }

    public void testAnInnerItThatHidesAnOuterOneCounts() {
        final Map<String, Double> values = values("""
                fun nested(orders: List<Order>) = orders.map { it.lines.filter { it.amount > 0 } }
                fun twice(xs: List<List<List<Int>>>) = xs.map { it.map { it.map { it + 1 } } }
                fun through(orders: List<Order>) = orders.map { it.lines.map { line -> line.amount.let { it + 1 } } }
                fun after(orders: List<Order>) = orders.map { o -> o.lines.map { it.amount } }.forEach { it.size.let { println(it) } }
                """);
        // the lambda of filter; the two inner ones; the let inside a lambda with a named parameter inside one that
        // uses it; the let inside forEach
        assertEquals(1.0, values.get("p.KKt.nested(List<Order>)"));
        assertEquals(2.0, values.get("p.KKt.twice(List<List<List<Int>>>)"));
        assertEquals(1.0, values.get("p.KKt.through(List<Order>)"));
        assertEquals(1.0, values.get("p.KKt.after(List<Order>)"));
    }

    public void testLambdasThatHideNoItDoNotCount() {
        final Map<String, Double> values = values("""
                fun siblings(a: List<Int>, b: List<Int>) = a.map { it } + b.map { it }
                fun named(orders: List<Order>) = orders.map { order -> order.lines.filter { it.amount > 0 } }
                fun unused(orders: List<Order>) = orders.forEach { orders.forEach { println(it) } }
                fun noParameter(x: Int) = x.let { run { it + 1 } }
                fun explicit(orders: List<Order>) = orders.map { it.lines.filter { it -> it.amount > 0 } }
                fun member(lines: List<Line>, other: Map<String, Int>) = lines.map { it.amount.let { other.size } }
                """);
        assertEquals(0.0, values.get("p.KKt.siblings(List<Int>, List<Int>)"));
        assertEquals(0.0, values.get("p.KKt.named(List<Order>)"));
        assertEquals(0.0, values.get("p.KKt.unused(List<Order>)"));
        assertEquals(0.0, values.get("p.KKt.noParameter(Int)"));
        assertEquals(0.0, values.get("p.KKt.explicit(List<Order>)"));
        assertEquals(0.0, values.get("p.KKt.member(List<Line>, Map<String, Int>)"));
    }

    public void testEachMethodRowCountsItsCode() {
        final Map<String, Double> values = values("""
                class Report {
                    val totals = listOf(listOf(1)).map { it.map { it * 2 } }
                    fun lines(orders: List<Order>) = orders.flatMap { it.lines.filter { it.amount > 0 } }
                    abstract class Base { abstract fun f() }
                }
                """);
        assertEquals(1.0, values.get("p.Report.<init>()"));
        assertEquals(1.0, values.get("p.Report.lines(List<Order>)"));
        assertFalse(values.containsKey("p.Report.Base.f()"));
    }

    // The compiler can overflow the stack on a deep expression of a function where anything is resolved
    // (KotlinCohesionTest): the deep expression has no `it` and is never resolved, while the lambdas of the same file
    // are
    public void testAHugeExpressionDoesNotOverflowTheStack() {
        final Map<String, Double> values = values("fun huge(a: Boolean) = a" + " || a".repeat(1_999) + "\n"
                + "fun nested(orders: List<Order>) = orders.map { it.lines.filter { it.amount > 0 } }");
        assertEquals(0.0, values.get("p.KKt.huge(Boolean)"));
        assertEquals(1.0, values.get("p.KKt.nested(List<Order>)"));
    }
}
