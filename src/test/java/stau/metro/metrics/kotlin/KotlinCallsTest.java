package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// `method.method-calls` of the Kotlin rows, by the table "Qué es una llamada" of the design.
public class KotlinCallsTest extends MetricTestCase {

    private int files;

    // the code goes in a file K.kt of package p, in a directory of its own for each call
    private Map<String, Double> calls(String code) {
        final PsiFile file = myFixture.addFileToProject("d" + (++files) + "/p/K.kt", "package p\n" + code + "\n");
        return calculate(MethodMetrics.NUM_METHOD_CALLS, List.of(file));
    }

    private void assertCalls(double expected, String key, String code) {
        final Map<String, Double> values = calls(code);
        assertEquals(values.toString(), Double.valueOf(expected), values.get(key));
    }

    public void testCallsOfTheFunction() {
        final Map<String, Double> values = calls("fun a() { b(); b() }\nfun b() {}");
        assertEquals(2.0, values.get("p.KKt.a()"));
        assertEquals(0.0, values.get("p.KKt.b()"));
    }

    public void testTheCallsOfALambdaCount() {
        assertCalls(2, "p.KKt.a(List<Int>)", "fun a(l: List<Int>) { l.forEach { b() } }\nfun b() {}");
    }

    public void testAConstructorCallCounts() {
        assertCalls(1, "p.KKt.a()", "class C(x: Int)\nfun a() = C(1)");
    }

    public void testANamedInfixCallCounts() {
        assertCalls(1, "p.KKt.a()", "fun a() = 1 to 2");
    }

    public void testOperatorsAreNotCalls() {
        assertCalls(0, "p.KKt.a(Int, List<Int>)", "fun a(x: Int, l: List<Int>) = x + l[0]");
    }

    public void testAPropertyAccessIsNotACall() {
        assertCalls(0, "p.KKt.a(String)", "fun a(s: String) = s.length");
    }

    public void testACallableReferenceIsNotACall() {
        assertCalls(0, "p.KKt.a()", "fun b() {}\nfun a() = ::b");
    }

    public void testCreatingAnArrayIsACall() {
        assertCalls(1, "p.KKt.a()", "fun a() = IntArray(3)");
        assertCalls(1, "p.KKt.a()", "fun a() = arrayOf(1)");
    }

    public void testAnObjectExpressionIsOneCallAndItsCodeCounts() {
        assertCalls(2, "p.KKt.a()",
                "fun b() {}\nfun a(): Runnable = object : Runnable { override fun run() { b() } }");
    }

    public void testTheSupertypeCallOfAnObjectExpressionIsNotAnotherCall() {
        assertCalls(1, "p.KKt.a()", "open class A(x: Int)\nfun a() = object : A(1) {}");
    }

    public void testThisAndSuperOfASecondaryConstructorAreCalls() {
        final Map<String, Double> values = calls(
                "class C { constructor(x: Int) : this(x, 0); constructor(x: Int, y: Int) }");
        assertEquals(1.0, values.get("p.C.constructor(Int)"));
        assertEquals(0.0, values.get("p.C.constructor(Int, Int)"));
        assertCalls(1, "p.B.constructor()", "open class A(x: Int)\nclass B : A { constructor() : super(1) }");
    }

    public void testTheArgumentsOfAnEnumEntryAreNotACall() {
        // a local enum is not valid Kotlin, but it parses: the only way an entry can be inside a method row
        assertCalls(0, "p.KKt.a()", "fun a() { enum class L(val x: Int) { A(1) } }");
    }

    public void testAnAnnotationIsNotACall() {
        assertCalls(0, "p.KKt.a()", "@Suppress(\"x\") fun a() {}");
    }

    public void testLocalFunctionsCount() {
        assertCalls(2, "p.KKt.a()", "fun a() { fun local() { b() }; local() }\nfun b() {}");
    }

    public void testTheCallsOfAnAccessorCount() {
        assertCalls(1, "p.C.x.get()", "class C { val x: Int get() = b() }\nfun b() = 1");
    }

    public void testTheCaseOfTheJavaTest() {
        assertCalls(2, "p.A.any(java.util.List<String>)",
                "class A { fun ok(s: String) = true; "
                        + "fun any(l: java.util.List<String>) { if (l.stream().anyMatch(this::ok)) { } } }");
    }

    public void testAnAbstractFunctionHasNoValue() {
        assertTrue(calls("interface I { fun f() }").isEmpty());
    }
}
