package stau.metro.metrics.dependency;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/// `MethodCallMap#countCalls(PsiElement, Function)` with a `supers` that forms a cycle, as the declarations of broken
/// code (`class A : B()` and `class B : A()`) can. The classes of a Java project stand for the declarations that Java
/// does not see as a method, and the references to each one are its direct calls.
public class MethodCallMapCycleTest extends MetricTestCase {

    private PsiClass a;
    private PsiClass b;
    private PsiClass c;
    private PsiMethod method;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        a = myFixture.addClass("package p; public class A { }");
        b = myFixture.addClass("package p; public class B { }");
        c = myFixture.addClass("package p; public class C { }");
        myFixture.addClass("package p; public class M { public void m() { } }");
        myFixture.addClass("""
                package p;
                class U {
                    A a1; A a2;
                    B b1;
                    C c1; C c2; C c3;
                    void use(M m) { m.m(); m.m(); m.m(); m.m(); }
                }
                """);
        method = myFixture.findClass("p.M").getMethods()[0];
    }

    // a -> b -> a ends, with the direct calls of each: 2 of a and 1 of b
    public void testACycleOfTwoEnds() {
        final Function<PsiElement, List<? extends PsiElement>> supers = supers(Map.of(a, List.of(b), b, List.of(a)));
        assertEquals(3, new MethodCallMap().countCalls(a, supers));
        assertEquals(3, new MethodCallMap().countCalls(b, supers));
    }

    // a -> b -> c -> a, and a declaration that is its own super
    public void testALongerCycleAndASelfCycleEnd() {
        final Function<PsiElement, List<? extends PsiElement>> supers =
                supers(Map.of(a, List.of(b), b, List.of(c), c, List.of(a)));
        assertEquals(6, new MethodCallMap().countCalls(a, supers));
        assertEquals(6, new MethodCallMap().countCalls(c, supers));
        assertEquals(2, new MethodCallMap().countCalls(a, supers(Map.of(a, List.of(a)))));
    }

    // asking the same declaration again gives the same count, and so does the other one of a cycle of two
    public void testTheResultsOfACycleAreStable() {
        final MethodCallMap map = new MethodCallMap();
        final Function<PsiElement, List<? extends PsiElement>> supers = supers(Map.of(a, List.of(b), b, List.of(a)));
        final int first = map.countCalls(a, supers);
        assertEquals(first, map.countCalls(a, supers));
        assertEquals(3, map.countCalls(b, supers));
    }

    // in a -> b -> c -> a the declarations between the two meetings of the one asked first are kept without the cut
    // part: asking a first keeps c with 5 (its 3 and the 2 of a, not those of b), which the same map then gives, while
    // a fresh map gives c 6. The count depends on the order only in broken code, which is accepted
    public void testTheCountOfACycleDependsOnWhichDeclarationIsAskedFirst() {
        final Function<PsiElement, List<? extends PsiElement>> supers =
                supers(Map.of(a, List.of(b), b, List.of(c), c, List.of(a)));
        final MethodCallMap map = new MethodCallMap();
        assertEquals(6, map.countCalls(a, supers));
        assertEquals(5, map.countCalls(c, supers));
        assertEquals(6, new MethodCallMap().countCalls(c, supers));
    }

    // a declaration over a method (the calls of M.m() are 4) and over a cycle: the method adds its calls once
    public void testAMethodInTheHierarchyOfACycle() {
        final Function<PsiElement, List<? extends PsiElement>> supers =
                supers(Map.of(a, List.of(b, method), b, List.of(a)));
        assertEquals(7, new MethodCallMap().countCalls(a, supers));
        assertEquals(7, new MethodCallMap().countCalls(b, supers));
    }

    // an acyclic hierarchy keeps adding the calls of every ancestor, a diamond once
    public void testAnAcyclicHierarchyIsNotChanged() {
        final Function<PsiElement, List<? extends PsiElement>> supers =
                supers(Map.of(a, List.of(b, c), b, List.of(c)));
        assertEquals(2 + 1 + 3, new MethodCallMap().countCalls(a, supers));
        assertEquals(1 + 3, new MethodCallMap().countCalls(b, supers));
    }

    private static Function<PsiElement, List<? extends PsiElement>> supers(Map<PsiElement, List<PsiElement>> map) {
        return declaration -> map.getOrDefault(declaration, List.of());
    }
}
