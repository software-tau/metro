package stau.metro.metrics.psi;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import stau.metro.core.MetricLevel;
import stau.metro.testutil.TestMetric;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MethodSignaturesTest extends MetricTestCase {

    private List<PsiMethod> methodsOfOp() {
        final PsiClass op = myFixture.addClass("""
                package p;
                enum Op {
                    PLUS { int apply(int a, int b) { return a + b; } },
                    TIMES { int apply(int a, int b) { if (a == 0) return 0; return a * b; } };
                    abstract int apply(int a, int b);
                    Runnable r = new Runnable() { public void run() {} };
                }""");
        return new ArrayList<>(PsiTreeUtil.findChildrenOfType(op.getContainingFile(), PsiMethod.class));
    }

    public void testMethodsOfAnonymousClassesHaveDistinctKeys() {
        final List<PsiMethod> methods = methodsOfOp();
        final Set<String> keys = new HashSet<>();
        for (PsiMethod method : methods) {
            keys.add(MethodSignatures.of(method));
        }
        assertEquals(keys.toString(), 4, keys.size());
        assertTrue(keys.toString(), keys.contains("p.Op.apply(int, int)"));
        assertEquals(keys.toString(), 3, keys.stream().filter(k -> k.startsWith("p.Op$")).count());
    }

    public void testMethodsOfLocalClassesHaveDistinctKeys() {
        final PsiClass a = myFixture.addClass("""
                package p;
                class A {
                    { class Local { void m() {} } }
                    { class Other { void m() {} } }
                }""");
        final Set<String> keys = new HashSet<>();
        for (PsiMethod method : PsiTreeUtil.findChildrenOfType(a.getContainingFile(), PsiMethod.class)) {
            keys.add(MethodSignatures.of(method));
        }
        assertEquals(keys.toString(), Set.of("p.A$1Local.m()", "p.A$2Other.m()"), keys);
    }

    public void testMethodsOfNamedClassesInsideAnonymousAndLocalClassesHaveDistinctKeys() {
        final PsiClass a = myFixture.addClass("""
                package p;
                class A {
                    Object o = new Object() { class Step { void go() {} } };
                    { class Local { class Deep { void go() {} } } }
                }""");
        final Set<String> keys = new HashSet<>();
        for (PsiMethod method : PsiTreeUtil.findChildrenOfType(a.getContainingFile(), PsiMethod.class)) {
            keys.add(MethodSignatures.of(method));
        }
        // the platform numbers the unnamed classes of the outermost class together (it is not javac's numbering), and
        // a named class inside one of them is nested in its binary name
        assertEquals(keys.toString(), Set.of("p.A$2$1Step.go()", "p.A$4Local$1Deep.go()"), keys);
    }

    public void testOverloadsWithHomonymousParameterTypesHaveDistinctKeys() {
        myFixture.addClass("package a; public class X {}");
        myFixture.addClass("package b; public class X {}");
        final PsiClass conv = myFixture.addClass("""
                package p;
                public class Conv {
                    int to(a.X x) { return 1; }
                    int to(b.X x) { return 2; }
                    int to(String s) { return 3; }
                    int other(a.X x) { return 4; }
                }""");
        final Set<String> keys = new HashSet<>();
        for (PsiMethod method : conv.getMethods()) {
            keys.add(MethodSignatures.of(method));
        }
        // only the two overloads whose short signatures collide are qualified; every other key keeps short types
        assertEquals(keys.toString(),
                Set.of("p.Conv.to(a.X)", "p.Conv.to(b.X)", "p.Conv.to(String)", "p.Conv.other(X)"), keys);
    }

    // The keys of the methods written in the class, in the order of the file
    private static List<String> keysOf(PsiClass aClass) {
        final List<String> keys = new ArrayList<>();
        for (PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            keys.add(MethodSignatures.of(method));
        }
        return keys;
    }

    public void testOverloadsThatDifferAfterTheSeventhParameterHaveDistinctKeys() {
        final String eight = "R(String a, String b, String c, String d, String e, String f, String g, int h) { }";
        final String nine = "R(String a, String b, String c, String d, String e, String f, String g, int h, int i) { }";
        final String keyOfEight = "p.R.R(String, String, String, String, String, String, String, int)";
        final String keyOfNine = "p.R.R(String, String, String, String, String, String, String, int, int)";
        final PsiClass r = myFixture.addClass("package p; public class R { " + eight + nine + " R(int a) { } }");
        // the one that clashes with none keeps the key that it has without them
        assertEquals(List.of(keyOfEight, keyOfNine, "p.R.R(int)"), keysOf(r));
        // the same keys whichever comes first
        final PsiClass reversed = myFixture.addClass("package q; public class R { " + nine + eight + " }");
        assertEquals(List.of(keyOfNine.replace("p.R", "q.R"), keyOfEight.replace("p.R", "q.R")), keysOf(reversed));
    }

    public void testOverloadsThatDifferAfterTheSeventhParameterInThePackageOfATypeHaveDistinctKeys() {
        myFixture.addClass("package a; public class X {}");
        myFixture.addClass("package b; public class X {}");
        final String seven = "int a, int b, int c, int d, int e, int f, String g, ";
        final PsiClass conv = myFixture.addClass("package p; public class Conv { void to(" + seven + "a.X x) { }"
                + " void to(" + seven + "b.X x) { } void to(" + seven + "int x) { } }");
        // only the two whose short signatures are the same to the end are qualified
        assertEquals(List.of("p.Conv.to(int, int, int, int, int, int, java.lang.String, a.X)",
                "p.Conv.to(int, int, int, int, int, int, java.lang.String, b.X)",
                "p.Conv.to(int, int, int, int, int, int, String, int)"), keysOf(conv));
    }

    public void testOverloadsOfAnAnonymousClassThatDifferAfterTheSeventhParameterHaveDistinctKeys() {
        final PsiClass a = myFixture.addClass("""
                package p;
                class A {
                    Object o = new Object() {
                        void m(int a, int b, int c, int d, int e, int f, int g, int h) { }
                        void m(int a, int b, int c, int d, int e, int f, int g, long h) { }
                    };
                }""");
        final List<String> keys = PsiTreeUtil.findChildrenOfType(a.getContainingFile(), PsiMethod.class).stream()
                .map(MethodSignatures::of).toList();
        assertEquals(List.of("p.A$1.m(int, int, int, int, int, int, int, int)",
                "p.A$1.m(int, int, int, int, int, int, int, long)"), keys);
    }

    // The bound that does not resolve is told by its name, as in a project without its JDK
    public void testOverloadsThatDifferInTheBoundOfATypeParameterHaveDistinctKeys() {
        myFixture.addClass("package p; public interface A {}");
        myFixture.addClass("package p; public interface B {}");
        final PsiClass bounds = myFixture.addClass("package p; public class Bounds {"
                + " <T extends A> void m(T t, int a) { } <T extends B> void m(T t, int a) { }"
                + " <T extends Missing> void m(T t, int a) { } <T> void m(T t, int a) { }"
                + " <T extends A> void alone(T t) { } }");
        assertEquals(List.of("p.Bounds.m(T extends p.A, int)", "p.Bounds.m(T extends p.B, int)",
                "p.Bounds.m(T extends Missing, int)", "p.Bounds.m(T extends java.lang.Object, int)",
                "p.Bounds.alone(T)"), keysOf(bounds));
    }

    // The bound is that of the last type parameter of the chain, also inside another type
    public void testOverloadsThatDifferInTheBoundOfTheBoundHaveDistinctKeys() {
        myFixture.addClass("package p; public interface A {}");
        myFixture.addClass("package p; public interface B {}");
        final PsiClass chain = myFixture.addClass("package p; public class Chain {"
                + " <T extends A, U extends T> void m(U[] u, p.A a) { }"
                + " <T extends B, U extends T> void m(U[] u, p.A a) { }"
                + " <T extends Comparable<T>> void sort(java.util.List<T> l, T... t) { }"
                + " <T extends A> void sort(java.util.List<T> l, T... t) { } }");
        assertEquals(List.of("p.Chain.m(U extends p.A[], p.A)", "p.Chain.m(U extends p.B[], p.A)",
                "p.Chain.sort(java.util.List<T extends java.lang.Comparable>, T extends java.lang.Comparable...)",
                "p.Chain.sort(java.util.List<T extends p.A>, T extends p.A...)"), keysOf(chain));
    }

    public void testATypeParameterOfTheMethodIsNotTakenForTheOneOfTheClass() {
        myFixture.addClass("package p; public interface A {}");
        final PsiClass box = myFixture.addClass("package p; public class Box<T extends A> {"
                + " void put(T t) { } <T> void put(T t) { } }");
        assertEquals(List.of("p.Box.put(T)", "p.Box.put(T extends java.lang.Object)"), keysOf(box));
    }

    // In the default package the qualified name of a class is its short one, which the key of another overload has
    public void testTheBoundIsNotTakenForTheTypeOfAnotherOverload() {
        myFixture.addClass("public interface A {}");
        myFixture.addClass("public interface B {}");
        myFixture.addClass("package q; public interface A {}");
        final PsiClass x = myFixture.addClass("public class X { <T extends A> void n(T t) { }"
                + " <T extends B> void n(T t) { } void n(q.A a) { } }");
        assertEquals(List.of("X.n(T extends A)", "X.n(T extends B)", "X.n(A)"), keysOf(x));
    }

    // The baselines, snapshots and reports written before match the rows by these keys
    public void testAKeyIsCutAfterTheSeventhParameterWhenThatIsEnoughToTellItApart() {
        myFixture.addClass("package a; public class X {}");
        myFixture.addClass("package b; public class X {}");
        final String six = "int b, int c, int d, int e, int f, int g, ";
        final PsiClass wide = myFixture.addClass("package p; public class Wide {"
                + " void alone(String a, " + six + "int h) { }"
                + " void told(a.X a, " + six + "String h) { }"
                + " void told(b.X a, " + six + "String h) { }"
                + " void told(int a, " + six + "String h) { }"
                + " void seven(String a, " + six.replaceAll(", $", "") + ") { }"
                + " void seven(String a, " + six + "int h) { } }");
        assertEquals(List.of("p.Wide.alone(String, int, int, int, int, int, int, ...)",
                "p.Wide.told(a.X, int, int, int, int, int, int, ...)",
                "p.Wide.told(b.X, int, int, int, int, int, int, ...)",
                "p.Wide.told(int, int, int, int, int, int, int, ...)",
                "p.Wide.seven(String, int, int, int, int, int, int)",
                "p.Wide.seven(String, int, int, int, int, int, int, ...)"), keysOf(wide));
        // the canonical constructor of the record, which nobody wrote, has no row
        final PsiClass row = myFixture.addClass("package p; public record Row(String a, " + six + "int h) {"
                + " Row(String a, " + six + "int h, int i) { this(a, b, c, d, e, f, g, h); } }");
        assertEquals(List.of("p.Row.Row(java.lang.String, int, int, int, int, int, int, ...)"), keysOf(row));
    }

    public void testRunKeepsOneRowPerMethod() {
        final List<PsiMethod> methods = methodsOfOp();
        final List<PsiMethod> applies = methods.stream()
                .filter(m -> m.getName().equals("apply") && m.getContainingClass().getQualifiedName() == null)
                .toList();
        assertEquals(2, applies.size());
        final MetricsRun run = new MetricsRun();
        final TestMetric metric = TestMetric.outsideCatalog(MetricLevel.METHOD);
        run.record(metric, applies.get(0), 1);
        run.record(metric, applies.get(1), 2);
        assertEquals(2, run.getResults(MetricLevel.METHOD).getMeasuredObjects().length);
    }
}
