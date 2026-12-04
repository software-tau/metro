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

    // as HashBiMap.Inverse in Guava and CellExtractor in Commons Collections: a class declared in an anonymous or a
    // local class has no row, so it is part of the class that holds them, as they are
    public void testAClassInsideAnAnonymousOrALocalClassIsPartOfTheClassThatHoldsThem() {
        final DependencyMap map = mapOf("""
                package p;
                public class A {
                    Object o = new Object() {
                        class Member { q.B b; }
                        Member member = new Member();
                    };
                    void m() { class Local { class Deep { q.C c; } } }
                }
                """, "package q; public class B {}", "package q; public class C {}");
        final PsiClass a = myFixture.findClass("p.A");
        final PsiClass b = myFixture.findClass("q.B");
        final PsiClass member = PsiTreeUtil.findChildrenOfType(a, PsiClass.class).stream()
                .filter(c -> "Member".equals(c.getName())).findFirst().orElseThrow();

        assertEquals(Set.of("B", "C"), names(map.calculateDependencies(a)));
        assertEquals(Set.of("A"), names(map.calculateDependents(b)));
        assertFalse(map.isAnalysed(member));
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

    // the permits list of a sealed class or interface is a dependency, like extends and implements
    public void testPermitsListIsADependencyAndFormsACycle() {
        final DependencyMap map = mapOf("""
                package p;
                public sealed interface Shape permits Circle, Square {}
                """, "package p; public final class Circle implements Shape {}",
                "package p; public final class Square implements Shape {}");
        final PsiClass shape = myFixture.findClass("p.Shape");
        final PsiClass circle = myFixture.findClass("p.Circle");

        assertEquals(Set.of("Circle", "Square"), names(map.calculateDependencies(shape)));
        assertEquals(Set.of("Shape"), names(map.calculateDependencies(circle)));
        assertTrue(names(map.calculateDependents(circle)).contains("Shape"));
    }
}
