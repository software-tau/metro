package stau.metro.metrics.kotlin;

import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.search.GlobalSearchScope;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.testutil.MetricTestCase;

/// [ClassTraits#isCompiled]: a class of a library, including a Kotlin one that Java sees as a light class.
public class ClassTraitsCompiledTest extends MetricTestCase {

    private PsiClass find(String name) {
        return JavaPsiFacade.getInstance(getProject()).findClass(name, GlobalSearchScope.allScope(getProject()));
    }

    public void testTheClassesOfALibraryAreCompiled() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertTrue(ClassTraits.isCompiled(find("kotlin.collections.AbstractList")));
        assertTrue(ClassTraits.isCompiled(find("kotlin.Pair")));
        assertTrue(ClassTraits.isCompiled(find("java.util.List")));
    }

    public void testTheClassesOfTheSourceAreNot() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        myFixture.addFileToProject("c/K.kt", "package c\nclass K\n");
        myFixture.addFileToProject("c/J.java", "package c;\npublic class J {}\n");
        assertFalse(ClassTraits.isCompiled(find("c.K")));
        assertFalse(ClassTraits.isCompiled(find("c.J")));
    }
}
