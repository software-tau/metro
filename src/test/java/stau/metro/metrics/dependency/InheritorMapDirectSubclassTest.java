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
}
