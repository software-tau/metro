package stau.metro.run;

import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;

public class FileElementsTest extends LightJavaCodeInsightFixtureTestCase {

    // In this order: an anonymous class in a field, a field lambda that creates an anonymous class, an initializer
    // block with an anonymous class, an abstract nested class, a method with an anonymous and a local class, an enum
    // with a constant body, a constructor, a generic method, and a second top-level type
    private static final String SOURCE = """
            class A {
                Runnable r = new Runnable() { public void run() {} };
                java.util.function.Supplier<Object> s = () -> new Object() { public String toString() { return ""; } };
                { new Thread() { public void start() {} }; }
                abstract static class N { abstract void n(); }
                void m() {
                    new Object() { void inner() {} };
                    class L { void l() {} }
                }
                enum E { X { void x() {} } }
                A() {}
                <T> void g() {}
            }
            interface I { void i(); }
            """;

    public void testMethodsAreThoseWithoutAnEnclosingMethodInDocumentOrder() {
        final PsiFile file = myFixture.addFileToProject("A.java", SOURCE);
        final List<String> names = FileElements.of(file).methods().stream()
                .map(method -> method.isConstructor() ? "<constructor>" : method.getName())
                .toList();
        assertEquals(List.of("run", "toString", "start", "n", "m", "x", "<constructor>", "g", "i"), names);
    }

    public void testClassesAreThoseWithAQualifiedNameNestedFirst() {
        final PsiFile file = myFixture.addFileToProject("A.java", SOURCE);
        final List<String> names = FileElements.of(file).classes().stream().map(PsiClass::getQualifiedName).toList();
        assertEquals(List.of("A.N", "A.E", "A", "I"), names);
    }

    public void testAFileThatIsNotJavaHasNoElements() {
        for (PsiFile file : List.of(myFixture.addFileToProject("a.kt", "class K { fun k() {} }"),
                myFixture.addFileToProject("notes.xml", "<notes/>"))) {
            final FileElements elements = FileElements.of(file);
            assertEquals(file.getName(), List.<PsiMethod>of(), elements.methods());
            assertEquals(file.getName(), List.<PsiClass>of(), elements.classes());
        }
    }

    public void testAFailedEnumerationIsNotKept() {
        final PsiFile real = myFixture.addFileToProject("A.java", SOURCE);
        final int[] walks = {0};
        // The first walk of the file fails, as a cancelled run would; later walks go to the real file
        final PsiFile file = (PsiFile) Proxy.newProxyInstance(PsiJavaFile.class.getClassLoader(),
                new Class<?>[]{PsiJavaFile.class}, (proxy, method, args) -> {
                    if (method.getName().equals("accept") && walks[0]++ == 0) {
                        throw new ProcessCanceledException();
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        final FileElements elements = FileElements.of(file);
        assertThrows(ProcessCanceledException.class, elements::methods);
        // nothing was kept: the next call walks the file again, and that walk serves classes() too
        assertEquals(9, elements.methods().size());
        assertEquals(4, elements.classes().size());
        assertEquals(2, walks[0]);
    }
}
