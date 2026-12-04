package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
