package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;

import java.util.List;

/// [InheritorMap#hasDirectSubclass]: with and without subclasses, direct only, and within the traversed files.
public class InheritorMapDirectSubclassTest extends MetricTestCase {

    private InheritorMap mapOf(AnalysisScope scope) {
        final RunContext context = new SimpleRunContext(getProject(), scope);
        return context.get(InheritorMap.INPUT);
    }

    public void testAClassWithADirectSubclassHasOne() {
        final PsiClass base = myFixture.addClass("package p; public class Base {}");
        myFixture.addClass("package p; public class Sub extends Base {}");
        final InheritorMap map = mapOf(new AnalysisScope(getProject()));
        assertTrue(map.hasDirectSubclass(base));
        assertEquals("the early stop does no full search", 0, map.searches());
    }

    public void testAClassWithoutSubclassesHasNone() {
        final PsiClass leaf = myFixture.addClass("package p; public class Leaf {}");
        myFixture.addClass("package p; public class Other {}");
        assertFalse(mapOf(new AnalysisScope(getProject())).hasDirectSubclass(leaf));
    }

    public void testAnInterfaceIsImplementedDirectly() {
        final PsiClass iface = myFixture.addClass("package p; public interface I {}");
        myFixture.addClass("package p; public class A implements I {}");
        myFixture.addClass("package p; public class B implements I {}");
        assertTrue(mapOf(new AnalysisScope(getProject())).hasDirectSubclass(iface));
    }

    public void testAnonymousAndLocalSubclassesDoNotCount() {
        final PsiClass base = myFixture.addClass("package p; public class Base {}");
        myFixture.addClass(
                "package p; public class User { Object o = new Base() {}; void m() { class L extends Base {} } }");
        assertFalse(mapOf(new AnalysisScope(getProject())).hasDirectSubclass(base));
    }

    public void testASubclassOutsideTheTraversedFilesDoesNotCount() {
        final PsiClass base = myFixture.addClass("package p; public class Base {}");
        myFixture.addClass("package p; public class Sub extends Base {}");
        final List<PsiFile> only = List.of(base.getContainingFile());
        assertFalse(mapOf(scopeOf(only)).hasDirectSubclass(base));
    }

    public void testAnIndirectSubclassIsNotDirect() {
        final PsiClass base = myFixture.addClass("package p; public class Base {}");
        myFixture.addClass("package p; public class Mid extends Base {}");
        final PsiClass sub = myFixture.addClass("package p; public class Sub extends Mid {}");
        final InheritorMap map = mapOf(new AnalysisScope(getProject()));
        assertTrue(map.hasDirectSubclass(base));
        assertFalse(map.hasDirectSubclass(sub));
    }

    public void testTheAnswerIsTheSameWithTheInheritorsAlreadySearched() {
        final PsiClass base = myFixture.addClass("package p; public class Base {}");
        myFixture.addClass("package p; public class Sub extends Base {}");
        final PsiClass leaf = myFixture.addClass("package p; public class Leaf {}");
        final InheritorMap map = mapOf(new AnalysisScope(getProject()));
        map.getInheritors(base);
        map.getInheritors(leaf);
        assertTrue(map.hasDirectSubclass(base));
        assertFalse(map.hasDirectSubclass(leaf));
    }

    public void testASecondQuestionDoesNotSearchAgain() {
        final PsiClass base = myFixture.addClass("package p; public class Base {}");
        final PsiClass sub = myFixture.addClass("package p; public class Sub extends Base {}");
        final InheritorMap map = mapOf(new AnalysisScope(getProject()));
        for (int i = 0; i < 3; i++) {
            assertTrue(map.hasDirectSubclass(base));
        }
        assertEquals(1, map.directSearches());
        assertFalse(map.hasDirectSubclass(sub));
        assertFalse(map.hasDirectSubclass(sub));
        assertEquals(2, map.directSearches());
    }

    // A write action between two questions about the same file, as when it interrupts the read action of the run
    public void testAClassAddedSinceTheLastQuestionCounts() {
        final PsiClass searched = myFixture.addClass("package p; public class Searched {}");
        final PsiClass asked = myFixture.addClass("package p; public class Asked {}");
        final InheritorMap searchedMap = mapOf(new AnalysisScope(getProject()));
        final InheritorMap askedMap = mapOf(new AnalysisScope(getProject()));
        assertEquals(List.of(), searchedMap.getInheritors(searched));
        assertFalse(searchedMap.hasDirectSubclass(searched));
        assertFalse(askedMap.hasDirectSubclass(asked));

        myFixture.addClass("package p; public class One extends Searched {}");
        myFixture.addClass("package p; public class Two extends Asked {}");

        assertTrue(searchedMap.hasDirectSubclass(searched));
        assertTrue(askedMap.hasDirectSubclass(asked));
    }

    public void testTheAnonymousAndLocalInheritorsAreFoundInTheSameSearchAsTheOthers() {
        final PsiClass base = myFixture.addClass("package p; public class Base {}");
        final PsiClass sub = myFixture.addClass("package p; public class Sub extends Base {}");
        myFixture.addClass(
                "package p; public class User { Object o = new Base() {}; void m() { class L extends Sub {} } }");
        final InheritorMap map = mapOf(new AnalysisScope(getProject()));

        assertEquals(3, map.getInheritorsWithAnonymousAndLocal(base).size());
        assertEquals(List.of(sub), map.getInheritors(base));
        assertTrue(map.hasDirectSubclass(base));
        assertEquals(1, map.searches());
        // the first metric that asks about another class of the run does not matter
        assertEquals(List.of(), map.getInheritors(sub));
        assertEquals(1, map.getInheritorsWithAnonymousAndLocal(sub).size());
        assertFalse(map.hasDirectSubclass(sub));
        assertEquals(2, map.searches());
        assertEquals(0, map.directSearches());
    }
}
