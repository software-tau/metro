package stau.metro.ui.charts;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CodeSpansTest extends BasePlatformTestCase {

    private static final String JAVA = """
            package p;

            class A {
                /** Doc. */
                void m() {
                    int x = 1;
                }

                static class B {
                    void n() {}
                }
            }
            """;

    private static final String KOTLIN = """
            package p

            fun top(): Int {
                return 1
            }

            class C {
                fun f() = 2
            }
            """;

    private PsiClass classA() {
        final PsiJavaFile file = (PsiJavaFile) myFixture.addFileToProject("p/A.java", JAVA);
        return file.getClasses()[0];
    }

    private SmartPsiElementPointer<?> pointer(PsiElement element) {
        return SmartPointerManager.getInstance(getProject()).createSmartPsiElementPointer(element);
    }

    private static CodeSpan span(SmartPsiElementPointer<?> pointer) {
        return ReadAction.computeBlocking(() -> CodeSpans.of(pointer));
    }

    private static CodeSpan span(String pkg, String path, int start, int end, int lines) {
        return new CodeSpan(pkg, path, start, end, lines);
    }

    public void testPhysicalLines() {
        assertEquals(3, CodeSpans.physicalLines("a\nb\nc", 0, 5));
        assertEquals(1, CodeSpans.physicalLines("a\nb\nc", 2, 3));
        assertEquals(2, CodeSpans.physicalLines("a\r\nb", 0, 4));
        assertEquals(1, CodeSpans.physicalLines("abc", 1, 1));
    }

    public void testAJavaClassAndMethodCountTheirWholeTextNotTheirName() {
        final PsiClass aClass = classA();
        final PsiMethod method = aClass.getMethods()[0];
        final PsiClass inner = aClass.getInnerClasses()[0];
        final CodeSpan a = span(pointer(aClass));
        final CodeSpan m = span(pointer(method));
        final CodeSpan b = span(pointer(inner));
        final CodeSpan n = span(pointer(inner.getMethods()[0]));
        assertEquals(10, a.lines());
        assertEquals(4, m.lines());      // with its doc comment
        assertEquals(3, b.lines());
        assertEquals(1, n.lines());
        assertEquals("p", m.packageName());
        assertEquals("A.java", m.fileName());
        assertEquals(method.getTextRange().getStartOffset(), m.start());
        assertEquals(method.getTextRange().getEndOffset(), m.end());
        assertFalse(m.start() == method.getNameIdentifier().getTextRange().getStartOffset());
    }

    public void testKotlinTopLevelFunctionsAndClasses() {
        final KtFile file = (KtFile) myFixture.addFileToProject("p/K.kt", KOTLIN);
        final List<KtNamedFunction> functions = List.copyOf(
                PsiTreeUtil.findChildrenOfType(file, KtNamedFunction.class));
        final KtNamedFunction topFunction = functions.stream()
                .filter(function -> "top".equals(function.getName())).findFirst().orElseThrow();
        final KtNamedFunction fFunction = functions.stream()
                .filter(function -> "f".equals(function.getName())).findFirst().orElseThrow();
        final KtClass cClass = PsiTreeUtil.findChildrenOfType(file, KtClass.class).iterator().next();
        final CodeSpan top = span(pointer(topFunction));
        final CodeSpan c = span(pointer(cClass));
        final CodeSpan f = span(pointer(fFunction));
        assertEquals(3, top.lines());
        assertEquals(3, c.lines());
        assertEquals(1, f.lines());
        assertEquals("p", top.packageName());
        assertEquals("K.kt", top.fileName());
    }

    public void testThePackageIsTheOneTheFileDeclares() {
        final KtFile file = (KtFile) myFixture.addFileToProject("q/Other.kt", "package p\n\nfun other() = 1\n");
        final KtNamedFunction other = PsiTreeUtil.findChildrenOfType(file, KtNamedFunction.class).iterator().next();
        assertEquals("p", span(pointer(other)).packageName());
    }

    public void testAPointerThatNoLongerFindsItsElementHasNoSpan() {
        final PsiMethod method = classA().getMethods()[0];
        final SmartPsiElementPointer<?> pointer = pointer(method);
        WriteCommandAction.runWriteCommandAction(getProject(), () -> method.delete());
        assertNull(span(pointer));
    }

    public void testReadKeepsOnlyTheElementsWithCode() {
        final PsiClass aClass = classA();
        final SmartPsiElementPointer<?> m = pointer(aClass.getMethods()[0]);
        final PsiMethod n = aClass.getInnerClasses()[0].getMethods()[0];
        final SmartPsiElementPointer<?> gone = pointer(n);
        WriteCommandAction.runWriteCommandAction(getProject(), () -> n.delete());
        final Map<String, CodeSpan> spans = ReadAction.computeBlocking(() -> CodeSpans.read(
                List.of(Map.entry("p.A.m()", m), Map.entry("p.A.gone()", gone))));
        assertEquals(java.util.Set.of("p.A.m()"), spans.keySet());
    }

    public void testOwnLinesLeaveOutTheNestedElements() {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("A", span("p", "/src/p/A.java", 0, 100, 20));
        spans.put("B", span("p", "/src/p/A.java", 10, 50, 8));
        spans.put("D", span("p", "/src/p/A.java", 20, 30, 2));
        spans.put("C", span("p", "/src/p/C.java", 0, 10, 2));
        assertEquals(Map.of("A", 12, "B", 6, "D", 2, "C", 2), CodeSpans.ownLines(spans));
    }

    public void testOwnLinesOfTwoFilesDoNotMix() {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("A", span("p", "/src/p/A.java", 0, 100, 20));
        spans.put("B", span("p", "/src/p/B.java", 10, 50, 8));
        assertEquals(Map.of("A", 20, "B", 8), CodeSpans.ownLines(spans));
    }

    public void testOwnLinesAreAtLeastOne() {
        final Map<String, CodeSpan> spans = new HashMap<>();
        spans.put("A", span("p", "/src/p/A.java", 0, 30, 1));
        spans.put("B", span("p", "/src/p/A.java", 10, 20, 1));
        assertEquals(Map.of("A", 1, "B", 1), CodeSpans.ownLines(spans));
    }
}
