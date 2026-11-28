package stau.metro.metrics.dependency;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import stau.metro.testutil.MetricTestCase;

import java.util.Set;
import java.util.TreeSet;

/// Rules of [DependencyCollector] fixed against the benchmark corpus.
public class DependencyCollectorTest extends MetricTestCase {

    private DependencyMap mapOf(String... sources) {
        final DependencyMap map = new DependencyMap();
        for (final PsiFile file : addClasses(sources)) {
            map.collect(file);
        }
        return map;
    }

    private static Set<String> names(Set<PsiClass> classes) {
        final Set<String> names = new TreeSet<>();
        for (final PsiClass aClass : classes) {
            names.add(aClass.getName());
        }
        return names;
    }

    // as Range.<Cut<C>>all() in Guava's TreeRangeSet.SubRangeSet
    public void testExplicitTypeArgumentsOfACallAreDependencies() {
        final DependencyMap map = mapOf(
                "package p; public class A { Object m() { return q.F.<q.B>make(); } }",
                "package q; public class F { public static <T> T make() { return null; } }",
                "package q; public class B {}");
        final PsiClass a = myFixture.findClass("p.A");

        assertEquals(Set.of("F", "B"), names(map.calculateDependencies(a)));
    }

    public void testExplicitTypeArgumentsOfAMethodReferenceAreDependencies() {
        final DependencyMap map = mapOf(
                "package p; public class A { java.util.function.Supplier<Object> m() { return q.F::<q.B>make; } }",
                "package q; public class F { public static <T> T make() { return null; } }",
                "package q; public class B {}");
        final PsiClass a = myFixture.findClass("p.A");

        assertEquals(Set.of("F", "B"), names(map.calculateDependencies(a)));
    }

    // as HashBiMap.Inverse in Guava and CellExtractor in Commons Collections: a class declared in an anonymous class
    // is a class of its own; only the anonymous class is part of the class that holds it
    public void testAClassInsideAnAnonymousClassIsADependentOfItsOwn() {
        final DependencyMap map = mapOf("""
                package p;
                public class A {
                    Object o = new Object() {
                        class Member { q.B b; }
                        Member member = new Member();
                    };
                }
                """, "package q; public class B {}");
        final PsiClass a = myFixture.findClass("p.A");
        final PsiClass b = myFixture.findClass("q.B");
        final PsiClass member = PsiTreeUtil.findChildrenOfType(a, PsiClass.class).stream()
                .filter(c -> "Member".equals(c.getName())).findFirst().orElseThrow();

        assertEquals(Set.of("Member"), names(map.calculateDependencies(a)));
        assertEquals(Set.of("B"), names(map.calculateDependencies(member)));
        assertEquals(Set.of("Member"), names(map.calculateDependents(b)));
        assertTrue(map.isAnalysed(member));
    }

    // guard: an anonymous or local class stays part of the class that holds it
    public void testAnonymousAndLocalClassesArePartOfTheirClass() {
        final DependencyMap map = mapOf("""
                package p;
                public class A {
                    Object o = new Object() { q.B b; };
                    void m() { class Local { q.C c; } new Local(); }
                }
                """, "package q; public class B {}", "package q; public class C {}");
        final PsiClass a = myFixture.findClass("p.A");

        assertEquals(Set.of("B", "C"), names(map.calculateDependencies(a)));
    }
}
