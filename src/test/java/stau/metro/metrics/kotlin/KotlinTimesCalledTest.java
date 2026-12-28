package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/// `method.times-called`, `-product` and `-test` of the Kotlin method rows: what `MethodCallMap` gives for the method
/// that Java sees, by the rules of the design ("Reglas de cada métrica", decisions 4 to 6). The search of the calls of
/// a constructor asks the Analysis API, which refuses the EDT: the values are computed in a thread of the pool
/// ([KotlinFixtures#inBackground]).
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

    private Map<String, Double> values(Metric metric, List<PsiFile> files) {
        return KotlinFixtures.inBackground(() -> calculate(metric, files));
    }

    private List<PsiFile> files() {
        return new ArrayList<>(List.of(
                myFixture.addFileToProject("p/K.kt", K),
                myFixture.addFileToProject("q/R.kt", "package q\nimport p.top\nfun r() = top()\n"),
                myFixture.addFileToProject("p/JavaUser.java",
                        "package p;\nclass JavaUser { void m() { KKt.top(); new Impl().act(); } }\n")));
    }

    public void testTheCallsOfEachFunctionAndConstructor() {
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED, files());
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

    // The help lists them. The initialization of S has a row, but no constructor that a call can name, and nobody can
    // call that of an object or a companion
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
                class D { companion object { init { println() } } }
                enum class E { A { override fun f() {} }; open fun f() {} }
                """));
        final Set<String> without = new TreeSet<>(values(MethodMetrics.CYCLOMATIC_COMPLEXITY, all).keySet());
        without.removeAll(values(MethodMetrics.NUM_TIMES_CALLED, all).keySet());
        assertEquals(new TreeSet<>(Set.of("p.C.x.get()", "p.NKt$1.run()", "p.C$1.g()", "p.C$2L.f()",
                "p.C$2L.constructor()", "p.E.A.f()", "p.S.<init>()", "p.O.<init>()",
                "p.D.Companion.<init>()")), without);
    }

    // Every way of calling a constructor from Kotlin is a call, the ones that a class makes in its header or in its own
    // constructors too, of a class of Java or of Kotlin; a name that is only a type, or in the KDoc, is none
    public void testTheCallsOfAConstructorFromKotlin() {
        final List<PsiFile> all = new ArrayList<>();
        all.add(myFixture.addFileToProject("p/InJava.java",
                "package p;\npublic class InJava { public InJava(int a) { } }\n"));
        all.add(myFixture.addFileToProject("p/InKotlin.kt", "package p\nopen class InKotlin(a: Int)\n"));
        for (final String name : List.of("InJava", "InKotlin")) {
            all.add(myFixture.addFileToProject("q/Uses" + name + ".kt", """
                    package q
                    import p.@
                    class Header@ : @(1)
                    class Body@ : @ { constructor() : super(2) }
                    val anonymous@ = object : @(3) { }
                    fun call@() { class Local : @(4); @(5) }
                    val reference@: (Int) -> @ = ::@
                    /** Like [@]. */
                    fun none@(o: Any, p: @?): Boolean { println(@::class); return o is @ }
                    """.replace("@", name)));
        }
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED, all);
        assertEquals(values.toString(), 6.0, values.get("p.InJava.InJava"));
        assertEquals(values.toString(), 6.0, values.get("p.InKotlin.<init>(Int)"));
    }

    // A type alias, one of another alias and the alias of an import are names of the class: each call is one of the
    // constructor that it calls. A name that is only a type is none
    public void testTheCallsOfAConstructorWithAnotherNameOfItsClass() {
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED, List.of(
                myFixture.addFileToProject("p/InJava.java",
                        "package p;\npublic class InJava { public InJava(int a) { } }\n"),
                myFixture.addFileToProject("p/Bare.java", "package p;\npublic class Bare { public Bare() { } }\n"),
                myFixture.addFileToProject("p/InKotlin.kt",
                        "package p\nopen class InKotlin(a: Int) { constructor() : this(1) }\n"),
                myFixture.addFileToProject("q/Aliases.kt", """
                        package q
                        import p.Bare
                        import p.InJava
                        import p.InKotlin as Imported
                        typealias Java = InJava
                        typealias JavaAgain = Java
                        typealias Empty = Bare
                        typealias Kotlin = Imported
                        class Header : Kotlin(2)
                        fun java(): Java { Empty(); Java(1); return JavaAgain(2) }
                        val reference: (Int) -> Java = ::JavaAgain
                        fun kotlin(a: Kotlin) { Imported(3); Kotlin(4); Kotlin() }
                        """)));
        assertEquals(values.toString(), 1.0, values.get("p.Bare.Bare"));
        assertEquals(values.toString(), 3.0, values.get("p.InJava.InJava"));
        assertEquals(values.toString(), 4.0, values.get("p.InKotlin.<init>(Int)"));    // and this(1)
        assertEquals(values.toString(), 1.0, values.get("p.InKotlin.constructor()"));
    }

    // `x[1] += 2` and `x[1]++` read the element and write it: a call of `get` and one of `set`, of Java or of Kotlin
    public void testACompoundAssignmentOfAnElementCallsGetAndSet() {
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED, List.of(
                myFixture.addFileToProject("p/InJava.java", "package p;\npublic class InJava {\n"
                        + "public int get(int i) { return i; }\npublic void set(int i, int v) { }\n}\n"),
                myFixture.addFileToProject("p/InKotlin.kt", """
                        package p
                        open class InKotlin {
                            open operator fun get(i: Int) = i
                            open operator fun set(i: Int, v: Int) { }
                        }
                        class Sub : InKotlin() { override operator fun set(i: Int, v: Int) { } }
                        class Read { operator fun get(i: String) = i }
                        operator fun Read.set(i: String, v: String) { }
                        fun uses(j: InJava, k: InKotlin, r: Read, a: IntArray) {
                            j[1] = 2; j[1] += 2; j[1]++
                            k[1] = 2; k[1] -= 2; --k[1]; (k[1])++; k[2]
                            r["a"] += "b"
                            a[1] += 1
                        }
                        """)));
        assertEquals(values.toString(), 2.0, values.get("p.InJava.get"));
        assertEquals(values.toString(), 3.0, values.get("p.InJava.set"));
        assertEquals(values.toString(), 4.0, values.get("p.InKotlin.get(Int)"));
        assertEquals(values.toString(), 4.0, values.get("p.InKotlin.set(Int, Int)"));
        assertEquals(values.toString(), 4.0, values.get("p.Sub.set(Int, Int)"));       // those of the one it overrides
        assertEquals(values.toString(), 1.0, values.get("p.InKotlinKt.Read.set(String, String)"));
    }

    public void testTheCallsOfTheConstructorsOfTheClassItself() {
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED,
                List.of(myFixture.addFileToProject("p/Own.kt", """
                        package p
                        class Own(a: Int) {
                            constructor() : this(1)
                            constructor(a: String) : this()
                            constructor(a: Long) : this(2)
                        }
                        """)));
        assertEquals(values.toString(), 2.0, values.get("p.Own.<init>(Int)"));
        assertEquals(values.toString(), 1.0, values.get("p.Own.constructor()"));
        assertEquals(values.toString(), 0.0, values.get("p.Own.constructor(String)"));
        assertEquals(values.toString(), 0.0, values.get("p.Own.constructor(Long)"));
    }

    // The super() that a constructor does not write is no call, in Kotlin or in Java
    public void testTheSuperThatNobodyWrote() {
        final List<PsiFile> all = List.of(
                myFixture.addFileToProject("p/InJava.java",
                        "package p;\npublic class InJava { public InJava() { } }\n"),
                myFixture.addFileToProject("p/K.kt", """
                        package p
                        open class InKotlin()
                        class A : InJava { constructor() }
                        class B : InJava { constructor() : super() }
                        class C : InKotlin { constructor() }
                        class D : InKotlin { constructor() : super() }
                        """),
                myFixture.addFileToProject("p/Heir.java", "package p;\nclass Heir extends InKotlin { Heir() { } }\n"));
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED, all);
        assertEquals(values.toString(), 1.0, values.get("p.InJava.InJava"));       // that of B
        assertEquals(values.toString(), 1.0, values.get("p.InKotlin.<init>()"));   // that of D
    }

    // Each entry of an enum calls its constructor, whatever it writes, as each constant of Java
    public void testTheEntriesOfAnEnumCallItsConstructor() {
        final List<PsiFile> all = List.of(
                myFixture.addFileToProject("p/J.java", """
                        package p;
                        enum PlainJ { ONE, TWO(), THREE { }, FOUR() { }; PlainJ() { } }
                        enum IntJ { ONE(1), TWO(2) { }; IntJ(int a) { } }
                        """),
                myFixture.addFileToProject("p/K.kt", """
                        package p
                        enum class PlainK() { ONE, TWO(), THREE { }, FOUR() { } }
                        enum class IntK(a: Int) { ONE(1), TWO(2) { } }
                        enum class TwoK(a: Int) { ONE(1), TWO, THREE(); constructor() : this(3) }
                        enum class DefaultK(a: Int = 1, vararg b: Int) { ONE(1), TWO, THREE() }
                        enum class SecondaryK { ONE(1), TWO; constructor(a: Int); constructor(a: String = "") }
                        """));
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED, all);
        assertEquals(values.toString(), 4.0, values.get("p.PlainJ.PlainJ"));
        assertEquals(values.toString(), 4.0, values.get("p.PlainK.<init>()"));
        assertEquals(values.toString(), 2.0, values.get("p.IntJ.IntJ"));
        assertEquals(values.toString(), 2.0, values.get("p.IntK.<init>(Int)"));
        assertEquals(values.toString(), 2.0, values.get("p.TwoK.<init>(Int)"));    // ONE and this(3)
        assertEquals(values.toString(), 2.0, values.get("p.TwoK.constructor()"));
        assertEquals(values.toString(), 3.0, values.get("p.DefaultK.<init>(Int, vararg Int)"));
        assertEquals(values.toString(), 1.0, values.get("p.SecondaryK.constructor(Int)"));
        assertEquals(values.toString(), 1.0, values.get("p.SecondaryK.constructor(String)"));
    }

    public void testTheCallsOfAConstructorFromTestAndProductionRoots() {
        underTestRoot(() -> {
            final List<PsiFile> all = List.of(
                    myFixture.addFileToProject("p/B.java", "package p;\npublic class B { public B(int a) { } }\n"),
                    myFixture.addFileToProject("p/K.kt", "package p\nclass K : B(1)\nenum class E() { ONE, TWO }\n"),
                    myFixture.addFileToProject("tests/p/T.kt", """
                            package p
                            class T : B(2)
                            class U : B { constructor() : super(3) }
                            enum class F() { ONE }
                            """));
            final Map<String, Double> every = values(MethodMetrics.NUM_TIMES_CALLED, all);
            final Map<String, Double> product = values(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, all);
            final Map<String, Double> test = values(MethodMetrics.NUM_TIMES_CALLED_TEST, all);
            assertEquals(List.of(3.0, 1.0, 2.0),
                    List.of(every.get("p.B.B"), product.get("p.B.B"), test.get("p.B.B")));
            assertEquals(List.of(2.0, 2.0, 0.0),
                    List.of(every.get("p.E.<init>()"), product.get("p.E.<init>()"), test.get("p.E.<init>()")));
            assertEquals(List.of(1.0, 0.0, 1.0),
                    List.of(every.get("p.F.<init>()"), product.get("p.F.<init>()"), test.get("p.F.<init>()")));
        });
    }

    public void testAnAliasedImportDoesNotCount() {
        final List<PsiFile> all = files();
        all.add(myFixture.addFileToProject("s/S.kt", "package s\nimport p.top as t\nfun r() = t()\n"));
        // the 4 calls of the other files and that through the alias, not the import
        assertEquals(5.0, values(MethodMetrics.NUM_TIMES_CALLED, all).get("p.KKt.top()"));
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
        assertEquals(3.0, values(MethodMetrics.NUM_TIMES_CALLED, all).get("p.H.Companion.make()"));
        assertEquals(3.0, values(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, all).get("p.H.Companion.make()"));
    }

    // Java sees one method per overload of a @JvmOverloads function; the search of the first finds the calls to all
    public void testAJvmOverloadsFunctionCountsTheCallsOfEveryOverload() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());   // the annotation resolves
        final List<PsiFile> all = List.of(
                myFixture.addFileToProject("p/O.kt",
                        "package p\n@JvmOverloads fun over(a: Int, b: Int = 2) {}\nfun k() = over(1)\n"),
                myFixture.addFileToProject("p/V.java",
                        "package p;\nclass V { void m() { OKt.over(1); } void n() { OKt.over(1, 2); } }\n"));
        assertEquals(3.0, values(MethodMetrics.NUM_TIMES_CALLED, all).get("p.OKt.over(Int, Int)"));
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
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED, all);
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
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED, all);
        assertEquals(values.toString(), 2.0, values.get("p.Square.getSides"));   // s.sides and q.sides
        assertEquals(values.toString(), 0.0, values.get("p.Other.getSides"));
    }

    public void testTheCallsFromTestAndProductionRoots() {
        underTestRoot(() -> {
            final List<PsiFile> all = files();
            all.add(myFixture.addFileToProject("tests/p/KTest.kt", "package p\nfun t() = top()\n"));
            assertEquals(5.0, values(MethodMetrics.NUM_TIMES_CALLED, all).get("p.KKt.top()"));
            assertEquals(4.0, values(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, all).get("p.KKt.top()"));
            assertEquals(1.0, values(MethodMetrics.NUM_TIMES_CALLED_TEST, all).get("p.KKt.top()"));
        });
    }
}
