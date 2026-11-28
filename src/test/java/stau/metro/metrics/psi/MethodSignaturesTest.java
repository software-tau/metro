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
