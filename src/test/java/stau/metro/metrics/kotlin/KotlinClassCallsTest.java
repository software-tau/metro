package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// `class.mpc` and `class.rfc` of the Kotlin class rows, by the rules of the design ("Reglas de cada métrica").
public class KotlinClassCallsTest extends MetricTestCase {

    private int files;

    // the code goes in a file K.kt of package p, in a directory of its own for each call; off the EDT, where the
    // Analysis API, which tells the constructor of a type alias and an inherited invoke, refuses to answer
    private Map<String, Double> values(Metric metric, String code) {
        final PsiFile file = myFixture.addFileToProject("d" + (++files) + "/p/K.kt", "package p\n" + code + "\n");
        return KotlinFixtures.inBackground(() -> calculate(metric, List.of(file)));
    }

    private void assertMessages(double expected, String key, String code) {
        final Map<String, Double> values = values(ClassMetrics.MESSAGE_PASSING_COUPLING, code);
        assertEquals(values.toString(), Double.valueOf(expected), values.get(key));
    }

    private void assertResponse(double expected, String key, String code) {
        final Map<String, Double> values = values(ClassMetrics.RESPONSE_FOR_CLASS, code);
        assertEquals(values.toString(), Double.valueOf(expected), values.get(key));
    }

    // ---------------------------------------------------------------- class.mpc

    public void testTheCallsOfANestedClassAreItsOwn() {
        final Map<String, Double> values = values(ClassMetrics.MESSAGE_PASSING_COUPLING,
                "class Outer { fun before() { a(); b() }; class Inner { fun inner() { c() }; fun c() {} }; "
                        + "fun after() { d() }; fun a() {}; fun b() {}; fun d() {} }");
        assertEquals(values.toString(), 3.0, values.get("p.Outer"));
        assertEquals(values.toString(), 1.0, values.get("p.Outer.Inner"));
    }

    public void testTheCallsOfAnObjectExpressionAreOfTheClass() {
        assertMessages(1, "p.Outer",
                "class Outer { fun task(): Runnable = object : Runnable { override fun run() { a() } }; fun a() {} }");
    }

    public void testCreatingAnObjectIsNotAMessage() {
        assertMessages(1, "p.Q", "class P\nclass Q { fun m() { P(); n() }; fun n() {} }");
    }

    // Also through another alias, and that of a generic class
    public void testCreatingAnObjectThroughATypeAliasIsNotAMessage() {
        assertMessages(1, "p.Q", "class P(val x: Int)\ntypealias R = P\ntypealias S = R\nclass G<T>\n"
                + "typealias H<T> = G<T>\nclass Q { fun m() { R(1); S(2); H<Int>(); n() }; fun n() {} }");
    }

    // `IllegalStateException` and `ArrayList` are aliases of the standard library for the classes of Java
    public void testCreatingAJavaObjectThroughAnAliasOfTheStandardLibraryIsNotAMessage() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertMessages(0, "p.Q", "class Q { fun m() { ArrayList<Int>(); throw IllegalStateException() } }");
        assertResponse(3, "p.Q", "class Q { fun m() { ArrayList<Int>(); throw IllegalStateException() } }");
    }

    // The same constructor, so it is once in the response
    public void testATypeAliasAddsTheConstructorOfItsClassToTheResponse() {
        assertResponse(2, "p.Q", "class P(val x: Int)\ntypealias R = P\nclass Q { fun m() { R(1); P(2) } }");
        assertResponse(2, "p.Q", "class P\ntypealias R = P\nclass Q { fun m() { R(); P() } }");
    }

    // An alias of a function type is no class: calling a value of it is a message, and so is the alias of an object
    public void testATypeAliasOfWhatIsNotCreatedIsAMessage() {
        assertMessages(1, "p.Q", "typealias F = () -> Unit\nclass Q { fun m(f: F) { f() } }");
        assertMessages(1, "p.Q", "object O { operator fun invoke() {} }\ntypealias A = O\n"
                + "class Q { fun m() { A() } }");
    }

    public void testASupertypeCallWithArgumentsIsAMessage() {
        assertMessages(1, "p.B", "open class A(x: Int)\nclass B(x: Int) : A(x)");
    }

    public void testASupertypeCallWithoutArgumentsIsNot() {
        assertMessages(0, "p.B3", "open class E0\nclass B3 : E0()");
    }

    public void testThisOfASecondaryConstructorIsAMessage() {
        assertMessages(1, "p.C", "class C { constructor(x: Int) : this(x, 0); constructor(x: Int, y: Int) }");
    }

    public void testACallThatDoesNotResolveIsAMessage() {
        assertMessages(1, "p.U", "class U { fun m() { missing() } }");
    }

    public void testTheCallOfAVariableIsAMessage() {
        assertMessages(1, "p.F", "class F { fun m(block: () -> Unit) { block() } }");
    }

    public void testTheCallsOfAnEnumEntryAreOfTheEnum() {
        assertMessages(1, "p.E", "enum class E { A { override fun f() { g() } }; open fun f() {}; fun g() {} }");
    }

    public void testTheArgumentsOfAnEnumEntryAreNotAMessage() {
        assertMessages(0, "p.E", "enum class E(val x: Int) { A(1); fun f() {} }");
    }

    public void testTheCallOfAnObjectIsAMessage() {
        assertMessages(1, "p.C", "object Obj { operator fun invoke() = 1 }\nclass C { fun m() { Obj() } }");
    }

    public void testAnInterfaceHasNoMessages() {
        assertNull(values(ClassMetrics.MESSAGE_PASSING_COUPLING, "interface I { fun f() { g() }; fun g() {} }")
                .get("p.I"));
    }

    public void testCreatingAnArrayWithAFunctionIsAMessageAndWithAConstructorIsNot() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertMessages(1, "p.Z", "class Z { fun m() { arrayOf(1); IntArray(3) } }");
    }

    // ---------------------------------------------------------------- class.rfc

    public void testTheMethodsAndWhatTheyCall() {
        assertResponse(2, "p.Real", "class Real { fun a() { b() }; fun b() {} }");
    }

    public void testAnInterfaceAndAnAnnotationHaveNoResponse() {
        assertTrue(values(ClassMetrics.RESPONSE_FOR_CLASS, "interface Contract { fun sign() }\nannotation class Marker")
                .isEmpty());
    }

    public void testAClassWithoutAConstructorIsCalledThroughItself() {
        assertResponse(2, "p.Creates", "class Plain\nclass Creates { fun a() = Plain() }");
    }

    public void testAWrittenPrimaryConstructorIsAMethod() {
        assertResponse(2, "p.W", "class W(val x: Int) { fun a() {} }");
    }

    public void testEachTargetCountsOnce() {
        assertResponse(2, "p.D", "class D { fun m() { n(); n() }; fun n() {} }");
    }

    public void testACallThatDoesNotResolveAddsNothing() {
        assertResponse(1, "p.U", "class U { fun m() { missing() } }");
    }

    public void testTheCallsOfAnObjectExpressionAreLeftOut() {
        assertResponse(1, "p.O",
                "fun ext() {}\nclass O { fun a(): Runnable = object : Runnable { override fun run() { ext() } } }");
    }

    public void testAnObjectExpressionAddsTheConstructorOfItsBase() {
        assertResponse(2, "p.C", "open class A(x: Int)\nclass C { fun m(): Any = object : A(1) {} }");
    }

    public void testTheArgumentsOfAnObjectExpressionAreCallsOfTheClass() {
        // as Java does with new A(F.foo()) { }: C is m, the constructor of A and foo; not the calls of its body
        assertResponse(3, "p.C", "open class A(x: Int)\nfun foo() = 1\nfun bar() = 1\n"
                + "class C { fun m(): Any = object : A(foo()) { val b = bar() } }");
    }

    public void testAnObjectExpressionOfABaseWithoutAConstructorAddsTheBase() {
        // as Java does with new A0() { }: the same element as A0(), so C1 is m and A0
        assertResponse(2, "p.C0", "open class A0\nclass C0 { fun m(): Any = object : A0() {} }");
        assertResponse(2, "p.C1", "open class A0\nclass C1 { fun m(): Any { val o = object : A0() {}; return A0() } }");
    }

    public void testTheCallsOfALambdaCount() {
        assertResponse(3, "p.L", "fun ext() {}\nfun run2(f: () -> Unit) {}\nclass L { fun a() { run2 { ext() } } }");
    }

    public void testTheCallsOfAnEnumEntryAreLeftOut() {
        assertResponse(1, "p.E", "fun ext() {}\nenum class E { A { override fun f() { ext() } }; open fun f() {} }");
    }

    public void testTheArgumentsOfAnEnumEntryAddNothing() {
        assertResponse(2, "p.E", "enum class E(val x: Int) { A(1); fun f() {} }");
    }

    public void testTheCallsInTheArgumentsOfAnEnumEntryCount() {
        // as Java does with enum E2 { A(U.g()); E2(int x) {} }: the constructor and g
        assertResponse(2, "p.E", "fun g() = 1\nenum class E(val x: Int) { A(g()) }");
    }

    public void testTheBodyOfAnEnumEntryWithArgumentsIsLeftOut() {
        final Map<String, Double> values = values(ClassMetrics.RESPONSE_FOR_CLASS, """
                fun g() = 1
                fun ext() {}
                fun other() {}
                enum class B1(val x: Int) { A(1) { override fun f() { ext() } }; open fun f() {} }
                enum class B2(val x: Int) { A(g()) { override fun f() { ext() } }; open fun f() {} }
                enum class B3(val x: Int) { A(1) { override fun f() { ext() } }, Z(2) { override fun f() { other() } };
                    open fun f() {} }
                """);
        // the primary constructor and f; with g() in the arguments, g too
        assertEquals(values.toString(), 2.0, values.get("p.B1"));
        assertEquals(values.toString(), 3.0, values.get("p.B2"));
        assertEquals(values.toString(), 2.0, values.get("p.B3"));
    }

    public void testASamConstructorAddsNoInterface() {
        // as Java does with a lambda or new Runnable() { }: an interface is never in the response
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertResponse(1, "p.S",
                "fun interface FI { fun f() }\nclass S { fun m() { val r = Runnable { }; val q = FI { } } }");
    }

    public void testTheSupertypeCallIsACall() {
        // the constructor of A, called from the initialization of B, which is a method of B (`<init>`)
        assertResponse(2, "p.B", "open class A(x: Int)\nclass B : A(1)");
    }

    public void testJavaTargets() {
        myFixture.addFileToProject("d" + (files + 1) + "/p/J.java",
                "package p; public class J { public static void s() {} }");
        assertResponse(3, "p.K", "class K { fun m() { J.s(); J() } }");
    }

    public void testTheInvokeOfAVariableAndALibraryFunctionCount() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertResponse(3, "p.F", "class F { fun m(block: () -> Unit) { block(); listOf(1) } }");
    }

    public void testWithoutTheStandardLibraryNothingThrows() {
        assertNotNull(values(ClassMetrics.RESPONSE_FOR_CLASS,
                "class F { fun m(block: () -> Unit) { block(); listOf(1) } }").get("p.F"));
    }
}
