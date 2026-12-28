package stau.metro.metrics.methods;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.ScopeOptimizer;
import com.intellij.psi.search.SearchScope;
import com.intellij.testFramework.ExtensionTestUtil;
import stau.metro.metrics.kotlin.KotlinFixtures;
import stau.metro.metrics.kotlin.KotlinFixtures;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class NumTimesCalledTest extends MetricTestCase {

    public void testCountsCallsAcrossClasses() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                """
                class A {
                    void a() {}
                    void b() { a(); a(); }
                }
                """,
                """
                class B {
                    void c(A x) { x.a(); x.b(); }
                }
                """);
        assertEquals(3.0, values.get("A.a"));
        assertEquals(1.0, values.get("A.b"));
        assertEquals(0.0, values.get("B.c"));
    }

    public void testCyclicInheritanceStillGivesValues() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                """
                class A extends B {
                    void m() {}
                }
                """,
                """
                class B extends A {
                    void m() {}
                }
                """,
                """
                class C {
                    void use(A a, B b) { a.m(); b.m(); b.m(); }
                }
                """);
        assertNotNull(values.get("A.m"));
        assertNotNull(values.get("B.m"));
        assertEquals(0.0, values.get("C.use"));
    }

    public void testCyclicInterfacesAndLongerCyclesStillGiveValues() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                """
                interface I extends J {
                    void m();
                }
                """,
                """
                interface J extends I {
                    void m();
                }
                """,
                """
                class X extends Y implements I {
                    public void m() {}
                }
                """,
                """
                class Y extends Z {
                    public void m() {}
                }
                """,
                """
                class Z extends X {
                    public void m() {}
                    void use(X x, I i) { x.m(); i.m(); }
                }
                """);
        assertNotNull(values.get("X.m"));
        assertNotNull(values.get("Y.m"));
        assertNotNull(values.get("Z.m"));
        assertNotNull(values.get("I.m"));
    }

    public void testCountsCallsThroughProjectSupertypesButNotLibraryOnes() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                """
                interface I {
                    void f();
                }
                """,
                """
                class C implements I {
                    public void f() {}
                    public String toString() { return ""; }
                    void g(I i, Object o) { i.f(); o.toString(); }
                }
                """);
        assertEquals(1.0, values.get("C.f"));
        assertEquals(0.0, values.get("C.toString"));
    }

    public void testIgnoresJavadocReferences() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                """
                class A {
                    /**
                     * Uses {@link #helper()}.
                     * @see #helper()
                     */
                    void run() { helper(); }
                    void helper() {}
                }
                """);
        assertEquals(1.0, values.get("A.helper"));
        assertEquals(0.0, values.get("A.run"));
    }

    public void testADiamondCountsEachCallOnce() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "interface I0 { void m(); }",
                "interface I1 extends I0 { void m(); }",
                "interface I2 extends I0 { void m(); }",
                "class C implements I1, I2 { public void m() {} }",
                "class U { void u(I0 a, I1 b, I2 c, C d) { a.m(); b.m(); c.m(); d.m(); } }");
        assertEquals(4.0, values.get("C.m"));
    }

    // several levels of overriding, with a diamond and two branches below A: each method counts its own calls and
    // those of every ancestor in the project, a call reached through two paths once, split into test and production
    public void testCountsTheCallsOfEveryLevelOfAncestorsOnce() {
        final List<PsiFile> files = new ArrayList<>(addClasses(
                "public interface I0 { void m(); }",
                "public interface I1 extends I0 { void m(); }",
                "public interface J extends I0 { void m(); }",
                "public class A implements I1, J { public void m() {} }",
                "public class B extends A { public void m() {} }",
                "public class C extends B { public void m() {} }",
                "public class D extends A { public void m() {} }",
                """
                class P {
                    void p(I0 i0, I1 i1, J j, A a, B b, C c, D d) {
                        i0.m(); i1.m(); j.m(); a.m(); a.m(); b.m(); c.m(); d.m(); d.m();
                    }
                }
                """));
        underTestRoot(() -> {
            files.add(myFixture.addFileToProject("tests/T.java",
                    "class T { void t(I0 i0, B b, D d) { i0.m(); b.m(); d.m(); } }"));
            final Map<String, Double> all = calculate(MethodMetrics.NUM_TIMES_CALLED, files);
            final Map<String, Double> product = calculate(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, files);
            final Map<String, Double> test = calculate(MethodMetrics.NUM_TIMES_CALLED_TEST, files);
            // production: I0 1, I1 1, J 1, A 2, B 1, C 1, D 2; tests: I0 1, B 1, D 1
            final Map<String, double[]> expected = Map.of(
                    "I0.m", new double[]{2, 1, 1},
                    "I1.m", new double[]{3, 2, 1},
                    "J.m", new double[]{3, 2, 1},
                    "A.m", new double[]{6, 5, 1},
                    "B.m", new double[]{8, 6, 2},
                    "C.m", new double[]{9, 7, 2},
                    "D.m", new double[]{9, 7, 2});
            expected.forEach((method, counts) -> {
                assertEquals(method, counts[0], all.get(method));
                assertEquals(method, counts[1], product.get(method));
                assertEquals(method, counts[2], test.get(method));
            });
            assertEquals(0.0, all.get("P.p"));
        });
    }

    // a Kotlin file has no PsiClass around its calls
    public void testCountsCallsFromKotlin() {
        final List<PsiFile> files = new ArrayList<>(addClasses(
                "public class A { public void a() {} public static void s() {} }"));
        files.add(myFixture.addFileToProject("K.kt", "fun f(x: A) { x.a(); A.s() }\n"));

        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED, files);
        assertEquals(1.0, values.get("A.a"));
        assertEquals(1.0, values.get("A.s"));
        assertEquals(1.0, calculate(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, files).get("A.a"));
    }

    // a static import names the method, it does not call it
    public void testIgnoresStaticImports() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "package p; public class A { public static void s() {} }",
                "package q; import static p.A.s; class U { void u() { s(); } }");
        assertEquals(1.0, values.get("p.A.s"));
    }

    // nor does an import of Kotlin
    public void testIgnoresKotlinImports() {
        final List<PsiFile> files = new ArrayList<>(addClasses(
                "package p; public class S { public static void stat() {} }"));
        files.add(myFixture.addFileToProject("q/R2.kt",
                "package q\nimport p.S.stat\nfun r2() { stat(); p.S.stat() }\n"));
        assertEquals(2.0, calculate(MethodMetrics.NUM_TIMES_CALLED, files).get("p.S.stat"));
    }

    public void testCallsAtTheSameOffsetInTwoFilesAreTwoCalls() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "class C { void m() {} }",
                "class U1 { void u(C c) { c.m(); } }",
                "class U2 { void u(C c) { c.m(); } }");
        assertEquals(2.0, values.get("C.m"));
    }

    // the tests below pin what the by-name batching of MethodCallMap must keep (docs/plans/2026-11-23-times-called-una-pasada.md)

    // constructors are found by ConstructorReferencesSearcher, not by the word request of the method
    public void testCountsConstructorCalls() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "class X { X() {} }",
                "class W { W() { this(1); } W(int i) { } }",
                "class Y extends X { Y() { } }",
                "class Z extends X { Z() { super(); } }",
                "class U { void u() { new X(); new X() { }; java.util.function.Supplier<X> s = X::new; new W(1); } }");
        // X(): new X(), the anonymous class, X::new and the super() of Z; Y writes none
        assertEquals(4.0, values.get("X.X"));
        assertEquals(2.0, values.get("W.W"));   // W(int), the last of the two constructors: new W(1) and this(1)
    }

    public void testCountsEnumConstantConstructorCalls() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "enum E { A(1), B(2), C; E() {} E(int i) {} }");
        assertEquals(2.0, values.get("E.E"));
    }

    // K methods with the same name in different classes: each reference goes to its own target only
    public void testSameNameInSeveralClassesAndMethodReferences() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "class A { void m() {} }",
                "class B { void m() {} }",
                "class C extends A { }",
                "class U { void u(A a, B b, C c) { a.m(); b.m(); b.m(); c.m(); Runnable r = a::m; Runnable q = b::m; } }");
        assertEquals(3.0, values.get("A.m"));   // a.m(), c.m(), a::m
        assertEquals(3.0, values.get("B.m"));
    }

    // a class or a constructor that does not write super() does not call the constructor of its superclass
    public void testTheSuperCallThatNobodyWritesIsNoCall() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "class X { X() {} }",
                "class Y extends X { }",
                "class Z extends X { Z() { } Z(int i) { this(); } }");
        assertEquals(0.0, values.get("X.X"));
    }

    // the values of an annotation, with their name or without it, call no method of it, in Java or in Kotlin
    public void testTheValueOfAnAnnotationIsNoCall() {
        final List<PsiFile> files = new ArrayList<>(addClasses(
                "public @interface A { int value() default 0; int n() default 0; }",
                "@A(1) class U { @A(value = 2, n = 3) int f; int m(A a) { return a.value(); } }"));
        files.add(myFixture.addFileToProject("K.kt", "@A(1) class K { @A(value = 2, n = 3) fun f() {} }\n"));
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED, files);
        assertEquals(1.0, values.get("A.value"));
        assertEquals(0.0, values.get("A.n"));
    }

    // a string with the name of a method, which the reflection of the platform resolves
    public void testTheNameOfAMethodInAStringIsNoCall() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "public class A { public void byName() {} }",
                "class U { Object u() throws Exception { return A.class.getMethod(\"byName\"); } }");
        assertEquals(0.0, values.get("A.byName"));
    }

    // a private method (local scope) and a package-private one called from another package through a subclass
    public void testPrivateAndPackageVisibleMethods() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "package p; public class A { private void h() {} void pk() {} public void run() { h(); h(); pk(); } }",
                "package p; public class B extends A { void b() { pk(); } }",
                "package q; public class C extends p.A { void c() { run(); } }");
        assertEquals(2.0, values.get("p.A.h"));
        assertEquals(2.0, values.get("p.A.pk"));
        assertEquals(1.0, values.get("p.A.run"));
    }

    // the same name in a class of the project and a call inside another overload with the same name in an unrelated class
    public void testSameNameInUnrelatedClassesDoesNotMix() {
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "class A { void size() {} }",
                "class B { int size() { return 0; } }",
                "class U { void u(A a, B b, java.util.List<String> l) { a.size(); l.size(); b.size(); b.size(); } }");
        assertEquals(1.0, values.get("A.size"));
        assertEquals(2.0, values.get("B.size"));
    }

    public void testCountsCallsFromTestAndProductionRoots() {
        final List<PsiFile> files = new ArrayList<>(addClasses("public class A { public void a() {} }",
                "class P { void p(A x) { x.a(); x.a(); } }"));
        underTestRoot(() -> {
            files.add(myFixture.addFileToProject("tests/T.java", "class T { void t(A x) { x.a(); } }"));
            assertEquals(3.0, calculate(MethodMetrics.NUM_TIMES_CALLED, files).get("A.a"));
            assertEquals(1.0, calculate(MethodMetrics.NUM_TIMES_CALLED_TEST, files).get("A.a"));
            assertEquals(2.0, calculate(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, files).get("A.a"));
        });
    }

    // Kotlin reads `a.x` with the getter and writes it with the setter: a compound assignment does both
    public void testAPropertyAccessFromKotlinIsACallOfTheAccessor() {
        final List<PsiFile> files = new ArrayList<>(addClasses("""
                public class A {
                    public int getX() { return 1; }
                    public void setX(int x) { }
                }
                """));
        files.add(myFixture.addFileToProject("K.kt", """
                fun read(a: A) = a.x
                fun write(a: A) { a.x = 2 }
                fun compound(a: A) { a.x += 3 }
                fun increment(a: A) { a.x++ }
                fun called(a: A) { a.setX(a.getX()) }
                """));
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED, files);
        assertEquals(4.0, values.get("A.getX"));   // read, compound, increment and called
        assertEquals(4.0, values.get("A.setX"));   // write, compound, increment and called
    }

    // the names that Kotlin gives the accessors: isActive() and setActive() are isActive, getURL() is url
    public void testThePropertyOfAnAccessorHasTheNameThatKotlinGivesIt() {
        final List<PsiFile> files = new ArrayList<>(addClasses("""
                public class A {
                    public boolean isActive() { return true; }
                    public void setActive(boolean active) { }
                    public String getURL() { return ""; }
                    public String getURLPath() { return ""; }
                    public void setURLPath(String path) { }
                    public int getX2() { return 1; }
                    public int get_y() { return 1; }
                    public int getIn() { return 1; }
                }
                """));
        files.add(myFixture.addFileToProject("K.kt", """
                fun f(a: A) {
                    a.isActive = !a.isActive
                    a.urlPath = a.url + a.urlPath
                    val sum = a.x2 + a._y + a.`in`
                }
                """));
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED, files);
        for (final String accessor : List.of("isActive", "setActive", "getURL", "getURLPath", "setURLPath", "getX2",
                "get_y", "getIn")) {
            assertEquals(accessor + " in " + values, 1.0, values.get("A." + accessor));
        }
    }

    // the name alone does not make a call: only the reference that resolves to the accessor
    public void testAnotherPropertyOfTheSameNameIsNotACall() {
        final List<PsiFile> files = new ArrayList<>(addClasses("""
                public class A {
                    public int getX() { return 1; }
                    public static int getY() { return 1; }
                    public int getZ(int i) { return i; }
                    public int get() { return 1; }
                    public int getaway() { return 1; }
                    private int getHidden() { return 1; }
                }
                """, "public class F { public int x; public int getX() { return x; } }"));
        files.add(myFixture.addFileToProject("K.kt", """
                class Own(val x: Int, val y: Int, val z: Int, val away: Int, val hidden: Int)
                /** Like [A.x]. */
                fun own(o: Own) = o.x + o.y + o.z + o.away + o.hidden
                fun local(x: Int): Int { val y = x; return y }
                fun field(f: F) = f.x
                fun call(a: A) = a.getaway()
                """));
        // off the EDT: the search of the calls of a constructor of Kotlin asks the Analysis API
        final Map<String, Double> values =
                KotlinFixtures.inBackground(() -> calculate(MethodMetrics.NUM_TIMES_CALLED, files));
        assertEquals(values.toString(), 0.0, values.get("A.getX"));
        assertEquals(values.toString(), 0.0, values.get("A.getY"));
        assertEquals(values.toString(), 0.0, values.get("A.getZ"));
        assertEquals(values.toString(), 0.0, values.get("A.get"));
        assertEquals(values.toString(), 1.0, values.get("A.getaway"));
        assertEquals(values.toString(), 0.0, values.get("A.getHidden"));
        assertEquals(values.toString(), 0.0, values.get("F.getX"));   // f.x is the field
    }

    // an access through the interface counts for each implementation, as a call does, and each class of the name keeps
    // its own
    public void testAPropertyAccessCountsThroughTheOverriddenAccessorsAndByClass() {
        final List<PsiFile> files = new ArrayList<>(addClasses(
                "public interface I { int getX(); }",
                "public class C implements I { public int getX() { return 1; } }",
                "public class D extends C { }",
                "public class Other { public int getX() { return 1; } }",
                "class U { int u(C c) { return c.getX(); } }"));
        files.add(myFixture.addFileToProject("K.kt", """
                fun f(i: I, c: C, d: D, o: Other) = i.x + c.x + d.x + o.x + c.getX()
                class Sub : C() { fun g() = x }
                """));
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED, files);
        assertEquals(1.0, values.get("I.getX"));
        assertEquals(6.0, values.get("C.getX"));   // I's, c.x, d.x, the x of Sub, c.getX() and that of U
        assertEquals(1.0, values.get("Other.getX"));
    }

    public void testAPropertyAccessCountsAsTestOrProductionByItsFile() {
        final List<PsiFile> files = new ArrayList<>(addClasses("public class A { public int getX() { return 1; } }"));
        files.add(myFixture.addFileToProject("K.kt", "fun f(a: A) = a.x + a.x\n"));
        underTestRoot(() -> {
            files.add(myFixture.addFileToProject("tests/T.kt", "fun t(a: A) = a.x\n"));
            assertEquals(3.0, calculate(MethodMetrics.NUM_TIMES_CALLED, files).get("A.getX"));
            assertEquals(1.0, calculate(MethodMetrics.NUM_TIMES_CALLED_TEST, files).get("A.getX"));
            assertEquals(2.0, calculate(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, files).get("A.getX"));
        });
    }

    // `A::x` names the getter as `A::getX` does in Java, a property of a function type is read to be called, and the
    // accessor that a record writes for a component is read as a property too
    public void testTheOtherFormsOfAPropertyAccessAreCalls() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = new ArrayList<>(addClasses(
                """
                public class A {
                    public int getX() { return 1; }
                    public kotlin.jvm.functions.Function0<Integer> getAction() { return null; }
                }
                """,
                "public record R(int c, int d) { public int c() { return c; } public int d(int i) { return d; } }"));
        files.add(myFixture.addFileToProject("K.kt", """
                val reference = A::x
                fun inATemplate(a: A) = "$a ${a.x}"
                fun inALambda(a: A) = a.apply { println(x) }
                fun action(a: A) = a.action()
                fun component(r: R) = r.c + r.c() + r.d
                """));
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED, files);
        assertEquals(values.toString(), 3.0, values.get("A.getX"));
        assertEquals(values.toString(), 1.0, values.get("A.getAction"));
        assertEquals(values.toString(), 2.0, values.get("R.c"));
        assertEquals(values.toString(), 0.0, values.get("R.d"));
    }

    // resolving a name inside an expression of thousands of operands can overflow the stack: a property of the same
    // name there takes no call from the accessor, not even one of the same file
    public void testADeepExpressionThatNamesAPropertyKeepsTheValueOfTheAccessor() {
        final List<PsiFile> files = new ArrayList<>(addClasses(
                "public class A { public boolean getX() { return true; } }",
                "class U { boolean u(A a) { return a.getX(); } }"));
        files.add(myFixture.addFileToProject("H.kt", "class Own(val x: Boolean)\nfun huge(o: Own) = o.x"
                + " || o.x".repeat(1_999) + "\nfun same(a: A) = a.x\n"));
        files.add(myFixture.addFileToProject("K.kt", "fun f(a: A) = a.x\n"));
        final Map<String, Double> values =
                KotlinFixtures.inBackground(() -> calculate(MethodMetrics.NUM_TIMES_CALLED, files));
        assertEquals(3.0, values.get("A.getX"));
    }

    // a code usage scope optimizer (the compiler reference index of Java or Kotlin, in the IDE) restricts the search of
    // each method to the files that use it; the request merged for a name must not take the restriction of one method
    public void testScopeOptimizerOfOneMethodDoesNotRestrictTheOthersOfTheName() {
        final ScopeOptimizer byUserFile = new ScopeOptimizer() {
            @Override
            public SearchScope getRestrictedUseScope(PsiElement element) {
                if (element instanceof PsiMethod method && method.getName().equals("m")) {
                    final PsiFile file = method.getContainingFile();
                    final PsiFile user = file.getContainingDirectory().findFile("U" + file.getName());
                    return user == null ? null : GlobalSearchScope.fileScope(user);
                }
                return null;
            }
        };
        ExtensionTestUtil.maskExtensions(PsiSearchHelper.CODE_USAGE_SCOPE_OPTIMIZER_EP_NAME, List.of(byUserFile),
                getTestRootDisposable());
        final Map<String, Double> values = calculate(MethodMetrics.NUM_TIMES_CALLED,
                "class A { void m() {} }",
                "class B { void m() {} }",
                "class UA { void u(A a) { a.m(); } }",
                "class UB { void u(B b) { b.m(); b.m(); } }");
        assertEquals(1.0, values.get("A.m"));
        assertEquals(2.0, values.get("B.m"));
    }
}
