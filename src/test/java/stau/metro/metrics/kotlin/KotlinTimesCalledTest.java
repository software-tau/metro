package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/// `method.times-called`, `-product` and `-test` of the Kotlin method rows: what `MethodCallMap` gives for the method
/// that Java sees, by the rules of the design ("Reglas de cada métrica", decisions 4 to 6).
public class KotlinTimesCalledTest extends MetricTestCase {

    private static final String K = """
            package p
            interface J { fun act() }
            class Impl : J { override fun act() {} }
            class T(val v: Int) {
                constructor() : this(0)
                operator fun plus(o: T) = T(v + o.v)
                var w: Int = 0
                    get() = field
            }
            value class V(val x: Int) { fun vf() = x }
            enum class E { A { override fun f() {} }; open fun f() {} }
            fun top() {}
            fun user(j: J, t: T) { j.act(); Impl().act(); top(); ::top; t + t; T(); V(1).vf(); t.w; E.A.f() }
            """;

    private List<PsiFile> files() {
        return new ArrayList<>(List.of(
                myFixture.addFileToProject("p/K.kt", K),
                myFixture.addFileToProject("q/R.kt", "package q\nimport p.top\nfun r() = top()\n"),
                myFixture.addFileToProject("p/JavaUser.java",
                        "package p;\nclass JavaUser { void m() { KKt.top(); new Impl().act(); } }\n")));
    }

    public void testTheCallsOfEachFunctionAndConstructor() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED, files());
        assertEquals(values.toString(), 1.0, values.get("p.J.act()"));
        assertEquals(values.toString(), 3.0, values.get("p.Impl.act()"));     // 2 direct and that of the interface
        assertEquals(values.toString(), 4.0, values.get("p.KKt.top()"));      // the import does not count
        assertEquals(values.toString(), 1.0, values.get("p.T.plus(T)"));
        assertEquals(values.toString(), 1.0, values.get("p.T.constructor()"));
        assertEquals(values.toString(), 1.0, values.get("p.E.f()"));
        assertEquals(values.toString(), 0.0, values.get("p.KKt.user(J, T)"));
        assertEquals(values.toString(), 1.0, values.get("p.V.vf()"));        // Java does not see it: from Kotlin
        assertNull(values.toString(), values.get("p.T.w.get()"));            // an accessor
        assertNull(values.toString(), values.get("p.E.A.f()"));              // no method that Java sees
    }

    // The help lists them. The initialization of S has a row, but no constructor that a call can name
    public void testTheMethodRowsWithoutAValue() {
        final List<PsiFile> all = List.of(myFixture.addFileToProject("p/N.kt", """
                package p
                val r = object : Runnable { override fun run() {} }
                class C {
                    val o = object { fun g() {} }
                    init { class L(val a: Int) { constructor() : this(1); fun f() {}; init { println() } } }
                    val x: Int get() = 1
                    fun own() {}
                }
                class S { val y = "".length; constructor(a: Int) }
                object O { init { println() } }
                enum class E { A { override fun f() {} }; open fun f() {} }
                """));
        final Set<String> without = new TreeSet<>(calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, all).keySet());
        without.removeAll(calculate(MethodMetrics.NUM_TIMES_CALLED, all).keySet());
        assertEquals(new TreeSet<>(Set.of("p.C.x.get()", "p.NKt$1.run()", "p.C$1.g()", "p.C$2L.f()",
                "p.C$2L.constructor()", "p.E.A.f()", "p.S.<init>()")), without);
    }

    public void testAnAliasedImportDoesNotCount() {
        final List<PsiFile> all = files();
        all.add(myFixture.addFileToProject("s/S.kt", "package s\nimport p.top as t\nfun r() = t()\n"));
        // the 4 calls of the other files and that through the alias, not the import
        assertEquals(5.0, calculate(MethodMetrics.NUM_TIMES_CALLED, all).get("p.KKt.top()"));
    }

    // Java sees a @JvmStatic function twice, in the companion and as a static method of the outer class, which a Java
    // call `H.make()` resolves to; the search of the first finds the calls to both. Without the standard library the
    // annotation does not resolve and `H.make()` is no call from Java, as in Java a call that does not compile
    public void testAJvmStaticFunctionCountsTheCallsThroughTheOuterClass() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());   // the annotation resolves
        final List<PsiFile> all = List.of(
                myFixture.addFileToProject("p/H.kt",
                        "package p\nclass H { companion object { @JvmStatic fun make() = 1 } }\nfun k() = H.make()\n"),
                myFixture.addFileToProject("p/U.java",
                        "package p;\nclass U { void m() { H.make(); } void n() { H.Companion.make(); } }\n"));
        assertEquals(3.0, calculate(MethodMetrics.NUM_TIMES_CALLED, all).get("p.H.Companion.make()"));
        assertEquals(3.0, calculate(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, all).get("p.H.Companion.make()"));
    }

    // Java sees one method per overload of a @JvmOverloads function; the search of the first finds the calls to all
    public void testAJvmOverloadsFunctionCountsTheCallsOfEveryOverload() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());   // the annotation resolves
        final List<PsiFile> all = List.of(
                myFixture.addFileToProject("p/O.kt",
                        "package p\n@JvmOverloads fun over(a: Int, b: Int = 2) {}\nfun k() = over(1)\n"),
                myFixture.addFileToProject("p/V.java",
                        "package p;\nclass V { void m() { OKt.over(1); } void n() { OKt.over(1, 2); } }\n"));
        assertEquals(3.0, calculate(MethodMetrics.NUM_TIMES_CALLED, all).get("p.OKt.over(Int, Int)"));
    }

    // a Kotlin function that overrides an accessor of Java is read as a property too; one that overrides nothing is not
    public void testThePropertyAccessesOfAnOverriddenAccessorOfJava() {
        final List<PsiFile> all = List.of(
                myFixture.addFileToProject("p/Base.java", """
                        package p;
                        public class Base { public int getX() { return 1; } public void setX(int x) { } }
                        """),
                myFixture.addFileToProject("p/A.kt", """
                        package p
                        class Sub : Base() { override fun getX() = 2 }
                        class Alone { fun getX() = 1 }
                        class Own(val x: Int)
                        fun base(b: Base) = b.x
                        fun sub(s: Sub) { s.x = s.x + s.getX() }
                        fun others(a: Alone, o: Own) = a.getX() + o.x
                        """));
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED, all);
        assertEquals(values.toString(), 1.0, values.get("p.Base.getX"));
        assertEquals(values.toString(), 1.0, values.get("p.Base.setX"));
        assertEquals(values.toString(), 3.0, values.get("p.Sub.getX()"));   // s.x, s.getX() and that of Base
        assertEquals(values.toString(), 1.0, values.get("p.Alone.getX()"));
    }

    // a method of Java that overrides the getter of a Kotlin property counts the reads of both
    public void testThePropertyAccessesOfAKotlinPropertyThatJavaOverrides() {
        final List<PsiFile> all = List.of(
                myFixture.addFileToProject("p/Shape.kt", """
                        package p
                        interface Shape { val sides: Int }
                        class Round : Shape { override val sides = 0 }
                        fun f(s: Shape, q: Square, r: Round) = s.sides + q.sides + r.sides
                        """),
                myFixture.addFileToProject("p/Square.java",
                        "package p;\npublic class Square implements Shape { public int getSides() { return 4; } }\n"),
                myFixture.addFileToProject("p/Other.java",
                        "package p;\npublic class Other { public int getSides() { return 4; } }\n"));
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED, all);
        assertEquals(values.toString(), 2.0, values.get("p.Square.getSides"));   // s.sides and q.sides
        assertEquals(values.toString(), 0.0, values.get("p.Other.getSides"));
    }

    public void testTheCallsFromTestAndProductionRoots() {
        underTestRoot(() -> {
            final List<PsiFile> all = files();
            all.add(myFixture.addFileToProject("tests/p/KTest.kt", "package p\nfun t() = top()\n"));
            assertEquals(5.0, calculate(MethodMetrics.NUM_TIMES_CALLED, all).get("p.KKt.top()"));
            assertEquals(4.0, calculate(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, all).get("p.KKt.top()"));
            assertEquals(1.0, calculate(MethodMetrics.NUM_TIMES_CALLED_TEST, all).get("p.KKt.top()"));
        });
    }
}
