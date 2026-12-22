package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.KeyedMeasurement;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

/// The cohesion of the Kotlin classes (`class.lcom`, [KotlinCohesion]), by "Cohesión" of the design: the Kotlin
/// cases and their Java twins, computed in the same test.
public class KotlinCohesionTest extends MetricTestCase {

    private static final String C = """
            package c
            class Two { var a = 0; var b = 0; fun f1() { a = 1 }; fun f2() { a = 2 }; fun g1() { b = 1 }; fun g2() { g1() } }
            class Person(val first: String, val last: String) {
                val full: String get() = first + last
                fun show() = full
                fun other() = last.length
                fun lonely() = 1
            }
            class Acc { var x: Int = 0
                    get() = field
                    set(v) { field = v }
                fun useX() = x
                fun setIt() { x = 3 } }
            class WithCompanion { fun a() = helper(); fun b() = helper(); companion object { fun helper() = 1 } }
            class Boiler { val v = 1; override fun toString() = "$v"; fun e() {}; fun u() = v; fun w() = this.v }
            abstract class Abs { abstract val p: Int; abstract fun q(); fun r1() = p; fun r2() = p; fun s1() { q() }; fun s2() { q() } }
            enum class En { A, B; fun isA() = this == A; fun isB() = this == B; fun any() = isA() || isB() }
            object Obj { val k = 1; fun m1() = k; fun m2() = k; fun m3() = 2 }
            class Lam { val list = listOf(1); var n = 0; fun viaLambda() { list.forEach { n += it } }; fun viaRef() = list.map(::twice); fun twice(i: Int) = i * 2; fun alone() = 0 }
            class Ctor(val v: Int) { constructor() : this(1); fun a() = v; fun b() = v }
            class Ext { val s = ""; fun String.len() = length + s.length; fun useLen() = "a".len(); fun z() = 0 }
            class Shadow(val v: Int) { fun a(v: Int) = v; fun b() = v; fun c(): Int { val v = 2; return v } }
            class Other(val o: Int) { fun a(x: Other) = x.o; fun b() = o }
            class Empty
            class OnlyProps(val a: Int) { val b = a }
            interface I { fun m() = 1 }
            """;

    private static final String CJ = """
            package cj;
            class Two { int a = 0; int b = 0; void f1() { a = 1; } void f2() { a = 2; } void g1() { b = 1; } void g2() { g1(); } }
            class Person { final String first; final String last; Person(String f, String l) { first = f; last = l; }
                String getFull() { return first + last; }
                String show() { return getFull(); }
                int other() { return last.length(); }
                int lonely() { return 1; } }
            class Acc { int x = 0; int getX() { return x; } void setX(int v) { x = v; } int useX() { return getX(); } void setIt() { setX(3); } }
            class WithCompanion { int a() { return helper(); } int b() { return helper(); } static int helper() { return 1; } }
            class Boiler { final int v = 1; public String toString() { return "" + v; } void e() {} int u() { return v; } int w() { return this.v; } }
            abstract class Abs { abstract int getP(); abstract void q(); int r1() { return getP(); } int r2() { return getP(); } void s1() { q(); } void s2() { q(); } }
            enum En { A, B; boolean isA() { return this == A; } boolean isB() { return this == B; } boolean any() { return isA() || isB(); } }
            class Obj { static final int k = 1; int m1() { return k; } int m2() { return k; } int m3() { return 2; } }
            class Lam { java.util.List<Integer> list = java.util.List.of(1); int n = 0; void viaLambda() { list.forEach(i -> n += i); }
                Object viaRef() { return list.stream().map(this::twice); } int twice(int i) { return i * 2; } int alone() { return 0; } }
            class Ctor { final int v; Ctor(int v) { this.v = v; } Ctor() { this(1); } int a() { return v; } int b() { return v; } }
            class Shadow { final int v; Shadow(int v) { this.v = v; } int a(int v) { return v; } int b() { return v; } int c() { int v = 2; return v; } }
            class Other { final int o; Other(int o) { this.o = o; } int a(Other x) { return x.o; } int b() { return o; } }
            class Empty { }
            class OnlyProps { final int a; final int b; OnlyProps(int a) { this.a = a; b = a; } }
            """;

    private static final String BROKEN = "\nclass Broken : Base(, Missing { fun m() { missing(; K(\n";

    private static Map<String, Double> of(Object... keysAndValues) {
        final Map<String, Double> map = new TreeMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], ((Number) keysAndValues[i + 1]).doubleValue());
        }
        return map;
    }

    private static Map<String, Double> withPrefix(Map<String, Double> values, String prefix) {
        final Map<String, Double> own = new TreeMap<>();
        for (final Map.Entry<String, Double> entry : values.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                own.put(entry.getKey().substring(prefix.length()), entry.getValue());
            }
        }
        return own;
    }

    private Map<String, Double> lcom(List<PsiFile> files) {
        return calculate(ClassMetrics.LACK_OF_COHESION_OF_METHODS, files);
    }

    private void assertCasesAndTheirTwins() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("c/C.kt", C),
                myFixture.addFileToProject("cj/Twins.java", CJ));
        final Map<String, Double> values = lcom(files);
        final Map<String, Double> java = of("Two", 2, "Person", 2, "Acc", 1, "WithCompanion", 1, "Boiler", 1,
                "Abs", 4, "En", 1, "Obj", 2, "Lam", 2, "Ctor", 1, "Shadow", 3, "Other", 1, "Empty", 0,
                "OnlyProps", 0);
        final Map<String, Double> kotlin = new TreeMap<>(java);
        // `helper` is of the companion object, which is part of its class as a static method is: its row takes the
        // value of the class
        kotlin.put("WithCompanion.Companion", 1.0);
        kotlin.put("Ext", 2.0);
        assertEquals(values.toString(), kotlin, withPrefix(values, "c."));
        assertEquals(values.toString(), java, withPrefix(values, "cj."));
    }

    public void testTheKotlinCasesAndTheirJavaTwins() {
        assertCasesAndTheirTwins();
    }

    // A function of the class and one of its companion share the constant of the companion, as two methods of a Java
    // class share a static field; the companion of an interface has no value, as the interface has none
    public void testACompanionObjectIsPartOfTheCohesionOfItsClass() {
        final Map<String, Double> values = lcom(List.of(myFixture.addFileToProject("f/Foo.kt", """
                package f
                class Foo private constructor(val tag: String) {
                    fun log() = TAG.length
                    fun alone() = 0
                    companion object {
                        const val TAG = "Foo"
                        fun create() = Foo(TAG)
                        fun other() = 1
                    }
                }
                interface Api { companion object { fun a() = 1 } }
                """)));
        assertEquals(values.toString(), of("f.Foo", 3, "f.Foo.Companion", 3), new TreeMap<>(values));
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertCasesAndTheirTwins();
    }

    private List<PsiFile> hierarchy() {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("h/JRoot.java", """
                package h;
                public class JRoot { public void jr() {} protected int jf; private int jp; public static int JS; public static void js() {} }
                """));
        files.add(myFixture.addFileToProject("h/JIface.java",
                "package h;\npublic interface JIface { void act(); default void dflt() {} int CONST = 1; }\n"));
        files.add(myFixture.addFileToProject("h/H.kt", KotlinHierarchyTest.H));
        files.add(myFixture.addFileToProject("h/JSub.java", """
                package h;
                public class JSub extends Base { public JSub() { super(1, 2, 3); } @Override public void work() {} @Override protected void hook() {} }
                """));
        files.add(myFixture.addFileToProject("h/JShape.java", """
                package h;
                public class JShape implements Shape { public double area() { return 1; } public int getSides() { return 1; }
                    public String getTag() { return ""; } public void setTag(String t) {} }
                """));
        files.add(myFixture.addFileToProject("o/JFar.java", """
                package o;
                public class JFar extends h.Mid { public double area() { return 1; } public int getPending() { return 1; } public void todo() {} }
                """));
        return files;
    }

    // `h.V` counts `twice`, which is no operation in `cso`: the cohesion is read from the tree. `make` of the
    // companion of `h.Base` is a group of `h.Base`, whose value the companion takes
    public void testTheClassesOfTheMixedHierarchy() {
        final Map<String, Double> expected = of("h.Base", 7, "h.Leaf", 2, "h.V", 2, "h.Mid", 1, "h.Single", 1,
                "h.Base.Companion", 7, "h.E", 0, "h.Deleg", 0, "h.Over", 0, "h.Sealed", 0, "h.Sealed.One", 0,
                "h.Sealed.Two", 0, "h.KImpl", 0, "h.KSubOfJava", 0, "h.Plain", 0,
                "h.JShape", 3, "o.JFar", 2, "h.JRoot", 0, "h.JSub", 0);
        final Map<String, Double> values = lcom(hierarchy());
        assertEquals(values.toString(), expected, new TreeMap<>(values));
    }

    // The values of the table of the twin fixture: the same in Kotlin (tk) and in Java (tj)
    public void testTwinClassesGiveTheSameValuesInKotlinAndInJava() {
        final Map<String, Double> values = lcom(KotlinHierarchyTest.twinFiles(myFixture));
        final Map<String, Double> twin = of("Color", 1, "Figure", 4, "Hammer", 0, "Square", 2, "Tool", 0);
        assertEquals(values.toString(), twin, withPrefix(values, "tk."));
        assertEquals(values.toString(), twin, withPrefix(values, "tj."));
    }

    // Focus 10: the operands are a parameter, which is not resolved, so the compiler does not overflow the stack
    public void testAHugeExpressionDoesNotOverflowTheStack() {
        final String sum = "a" + " + a".repeat(1_999);
        final PsiFile file = myFixture.addFileToProject("c/Huge.kt", "package c\nclass Huge(val v: Int) { fun big(a: Int): Int = "
                + sum + "; fun small() = v; fun other() = v }\n");
        final Map<String, Double> values = lcom(List.of(file));
        assertEquals(values.toString(), Map.of("c.Huge", 2.0), values);
    }

    // Focus 8: a file half written: the measure throws nothing, and the other rows of the file keep their value
    public void testAFileHalfWrittenThrowsNothing() {
        final PsiFile file = myFixture.addFileToProject("c/C.kt", C + BROKEN);
        final Map<String, Double> values = lcom(List.of(file));
        assertEquals(values.toString(), 2.0, values.get("c.Two"));
    }

    public void testTheMeasureStopsWhenTheRunIsCancelled() {
        final PsiFile file = myFixture.addFileToProject("c/Calls.kt",
                "package c\nclass Calls { fun m() {}\nfun n() {\n" + "m()\n".repeat(2_000) + "} }\n");
        final LanguageMeasure measure = KotlinComputations.measure(ClassMetrics.LACK_OF_COHESION_OF_METHODS.getId());
        assertNotNull(measure);
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final AtomicInteger values = new AtomicInteger();
        final KeyedMeasurement out = new KeyedMeasurement() {
            @Override
            public void value(@NotNull String key, @NotNull PsiElement element, double value) {
                values.incrementAndGet();
            }

            @Override
            public void ratio(@NotNull String key, @NotNull PsiElement element, double numerator,
                              double denominator) {
                values.incrementAndGet();
            }
        };
        try {
            ProgressManager.getInstance().runProcess(() -> {
                indicator.cancel();
                measure.measure(file, new SimpleRunContext(getProject(), new AnalysisScope(getProject())), out);
            }, indicator);
            fail("The measure must stop when the run is cancelled");
        } catch (ProcessCanceledException expected) {
            assertEquals(0, values.get());
        }
    }

    // The function that is called or referred to is not the parameter of its name
    public void testACallOfAFunctionNamedAsAParameterLinks() {
        final Map<String, Double> values = lcom(List.of(myFixture.addFileToProject("n/N.kt", """
                package n
                class Call { fun total() = 1; fun report(total: Int) { if (total < 0) total() } }
                class Reference { fun total() = 1; fun report(total: Int) { listOf(::total, total) } }
                class Lambda { fun total() = 1; fun report(total: () -> Int) { total() } }
                """)));
        assertEquals(of("n.Call", 1, "n.Reference", 1, "n.Lambda", 2), new TreeMap<>(values));
    }

    public void testAnInfixCallLinks() {
        final Map<String, Double> values = lcom(List.of(myFixture.addFileToProject("i/I.kt", """
                package i
                class Infix { infix fun add(k: Int) = k; fun twice() = this add 2 }
                class Dot { infix fun add(k: Int) = k; fun twice() = this.add(2) }
                """)));
        assertEquals(of("i.Infix", 1, "i.Dot", 1), new TreeMap<>(values));
    }
}
