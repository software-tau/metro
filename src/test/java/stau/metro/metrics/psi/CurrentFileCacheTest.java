package stau.metro.metrics.psi;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.PsiTodoSearchHelper;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;

import java.util.Set;

public class CurrentFileCacheTest extends MetricTestCase {

    private static final String WITH_TODO_AND_COMMENTS = """
            class A {
                // TODO outer
                // plain comment
                int x;
                /** TODO in javadoc */
                void m() {
                    // inside
                }
                class Inner {
                    // TODO inner
                    int y;
                }
            }
            """;

    private CurrentFileCache newCache() {
        return new SimpleRunContext(getProject(), new AnalysisScope(getProject())).get(CurrentFileCache.INPUT);
    }

    public void testGivesTheSameValuesAsTheDirectCalculation() {
        final PsiFile file = myFixture.addClass(WITH_TODO_AND_COMMENTS).getContainingFile();
        final PsiClass aClass = ((PsiJavaFile) file).getClasses()[0];
        final PsiMethod method = aClass.getMethods()[0];
        final CurrentFileCache cache = newCache();
        final PsiTodoSearchHelper helper = PsiTodoSearchHelper.getInstance(getProject());

        assertTrue(cache.hasTodoItems(file));
        assertEquals(helper.findTodoItems(file).length, cache.todoItemsCount(file));
        assertEquals(3, cache.todoItemsCount(file));
        assertEquals(count(helper, file, aClass), cache.todoItemsCount(aClass));
        assertEquals(count(helper, file, method), cache.todoItemsCount(method));
        assertEquals(1, cache.todoItemsCount(method));
        assertEquals(LineCounts.countCommentOnlyLines(file), cache.commentOnlyLines(file));
        assertEquals(LineCounts.countCommentOnlyLines(method), cache.commentOnlyLines(method));
        final Set<PsiClass> inner = Set.of(aClass.getInnerClasses());
        assertEquals(LineCounts.countCommentOnlyLines(aClass, inner::contains),
                cache.commentOnlyLinesWithoutInnerClasses(aClass));
        // a second ask gives the same answer
        assertEquals(LineCounts.countCommentOnlyLines(file), cache.commentOnlyLines(file));
        assertEquals(LineCounts.countCommentOnlyLines(method), cache.commentOnlyLines(method));
    }

    public void testFileWithoutTodoGivesZero() {
        final PsiFile file = myFixture.addClass("class B {\n    // just a comment\n    int x;\n}\n").getContainingFile();
        final PsiClass aClass = ((PsiJavaFile) file).getClasses()[0];
        final CurrentFileCache cache = newCache();

        assertFalse(cache.hasTodoItems(file));
        assertEquals(0, cache.todoItemsCount(file));
        assertEquals(0, cache.todoItemsCount(aClass));
        assertEquals(1, cache.commentOnlyLines(file));
    }

    public void testChangingFileDropsTheDataOfThePreviousOne() {
        final PsiFile first = myFixture.addClass(WITH_TODO_AND_COMMENTS).getContainingFile();
        final PsiFile second = myFixture.addClass(
                "class B {\n    // one\n    // two\n    // three\n    void n() {\n        // c\n        // d\n    }\n    // tail\n    int f;\n}\n")
                .getContainingFile();
        final PsiClass firstClass = ((PsiJavaFile) first).getClasses()[0];
        final PsiClass secondClass = ((PsiJavaFile) second).getClasses()[0];
        final PsiMethod firstMethod = firstClass.getMethods()[0];
        final PsiMethod secondMethod = secondClass.getMethods()[0];
        final CurrentFileCache cache = newCache();

        assertTrue(cache.hasTodoItems(first));
        assertEquals(3, cache.todoItemsCount(first));
        assertTrue(cache.commentOnlyLines(first) > 0);
        final int firstMethodLines = cache.commentOnlyLines(firstMethod);
        final int firstClassLines = cache.commentOnlyLinesWithoutInnerClasses(firstClass);

        assertFalse(cache.hasTodoItems(second));
        assertEquals(0, cache.todoItemsCount(second));
        assertEquals(6, cache.commentOnlyLines(second));
        assertEquals(5, cache.commentOnlyLines(secondMethod));
        assertEquals(6, cache.commentOnlyLinesWithoutInnerClasses(secondClass));

        // back to the first file: its values are computed again, not taken from the second
        assertTrue(cache.hasTodoItems(first));
        assertEquals(3, cache.todoItemsCount(first));
        assertEquals(LineCounts.countCommentOnlyLines(first), cache.commentOnlyLines(first));
        assertEquals(firstMethodLines, cache.commentOnlyLines(firstMethod));
        assertEquals(firstClassLines, cache.commentOnlyLinesWithoutInnerClasses(firstClass));
        assertEquals(LineCounts.countCommentOnlyLines(firstMethod), cache.commentOnlyLines(firstMethod));
    }

    public void testTodoCrossingTheBoundaryOfAMethodCountsLikeThePlatform() {
        // a block comment with a TODO that starts before the method and one that ends inside it, plus a TODO right at the edges
        final PsiFile file = myFixture.addClass("""
                class C {
                    /* head
                       TODO crosses */ void m() { // TODO first line
                        int a; /* TODO
                        spans */ int b;
                    } // TODO after
                    void n() { /* x */ }
                    // TODO between
                    void o() {}
                }
                """).getContainingFile();
        final PsiClass aClass = ((PsiJavaFile) file).getClasses()[0];
        final PsiTodoSearchHelper helper = PsiTodoSearchHelper.getInstance(getProject());
        final CurrentFileCache cache = newCache();

        for (PsiMethod method : aClass.getMethods()) {
            assertEquals(method.getName(), count(helper, file, method), cache.todoItemsCount(method));
        }
        assertEquals(count(helper, file, aClass), cache.todoItemsCount(aClass));
        assertEquals(helper.findTodoItems(file).length, cache.todoItemsCount(file));
    }

    public void testMethodValueIsComputedOncePerMethodAndFileVisit() {
        final PsiFile first = myFixture.addClass("class D {\n    void a() {}\n    void b() {}\n}\n").getContainingFile();
        final PsiFile second = myFixture.addClass("class E {\n    void c() {}\n}\n").getContainingFile();
        final PsiMethod[] methods = ((PsiJavaFile) first).getClasses()[0].getMethods();
        final PsiMethod other = ((PsiJavaFile) second).getClasses()[0].getMethods()[0];
        final CurrentFileCache cache = newCache();
        final java.util.List<String> calls = new java.util.ArrayList<>();
        final java.util.function.Function<PsiMethod, Object[]> compute = m -> {
            calls.add(m.getName());
            return new Object[0];
        };

        final Object[] a = cache.methodValue(methods[0], Object[].class, compute);
        assertSame(a, cache.methodValue(methods[0], Object[].class, compute));
        cache.methodValue(methods[1], Object[].class, compute);
        assertEquals(java.util.List.of("a", "b"), calls);
        // another type is another value of the same method
        assertEquals("x", cache.methodValue(methods[0], String.class, m -> "x"));
        // a different file drops them; coming back computes again
        cache.methodValue(other, Object[].class, compute);
        assertNotSame(a, cache.methodValue(methods[0], Object[].class, compute));
        assertEquals(java.util.List.of("a", "b", "c", "a"), calls);
    }

    public void testClassValueIsComputedOncePerClassAndFileVisit() {
        final PsiFile first = myFixture.addClass("class F {\n    class G {}\n}\n").getContainingFile();
        final PsiFile second = myFixture.addClass("class H {}\n").getContainingFile();
        final PsiClass outer = ((PsiJavaFile) first).getClasses()[0];
        final PsiClass inner = outer.getInnerClasses()[0];
        final PsiClass other = ((PsiJavaFile) second).getClasses()[0];
        final CurrentFileCache cache = newCache();
        final java.util.List<String> calls = new java.util.ArrayList<>();
        final java.util.function.Function<PsiClass, Object[]> compute = c -> {
            calls.add(c.getName());
            return new Object[0];
        };

        final Object[] f = cache.classValue(outer, Object[].class, compute);
        assertSame(f, cache.classValue(outer, Object[].class, compute));
        cache.classValue(inner, Object[].class, compute);
        assertEquals(java.util.List.of("F", "G"), calls);
        // another type is another value of the same class
        assertEquals("x", cache.classValue(outer, String.class, c -> "x"));
        // a different file drops them; coming back computes again
        cache.classValue(other, Object[].class, compute);
        assertNotSame(f, cache.classValue(outer, Object[].class, compute));
        assertEquals(java.util.List.of("F", "G", "H", "F"), calls);
    }

    // A write action that interrupts the read action of a file changes it under the same PsiFile: the run then asks
    // about the same file again, and the cache must not answer with what it kept before the change
    public void testAChangeOfTheFileInProgressDropsItsData() {
        final PsiFile file = myFixture.addClass("class F {\n    // one\n    int x;\n    void m() {\n    }\n}\n").getContainingFile();
        final PsiMethod method = ((PsiJavaFile) file).getClasses()[0].getMethods()[0];
        final CurrentFileCache cache = newCache();
        assertEquals(1, cache.commentOnlyLines(file));
        assertEquals(0, cache.commentOnlyLines(method));
        assertFalse(cache.hasTodoItems(file));
        assertEquals("first", cache.methodValue(method, String.class, m -> "first"));

        final Document document = PsiDocumentManager.getInstance(getProject()).getDocument(file);
        WriteCommandAction.runWriteCommandAction(getProject(), () -> {
            document.insertString(document.getText().indexOf("    }"), "        // TODO two\n");
            PsiDocumentManager.getInstance(getProject()).commitDocument(document);
        });

        assertSame(file, PsiDocumentManager.getInstance(getProject()).getPsiFile(document));
        assertTrue(method.isValid());
        assertEquals(2, cache.commentOnlyLines(file));
        assertEquals(1, cache.commentOnlyLines(method));
        assertTrue(cache.hasTodoItems(file));
        assertEquals(1, cache.todoItemsCount(method));
        assertEquals("again", cache.methodValue(method, String.class, m -> "again"));
    }

    public void testOneInstancePerContext() {
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));

        assertSame(context.get(CurrentFileCache.INPUT), context.get(CurrentFileCache.INPUT));
        assertNotSame(context.get(CurrentFileCache.INPUT), newCache());
    }

    private static int count(PsiTodoSearchHelper helper, PsiFile file, PsiElement element) {
        final TextRange range = element.getTextRange();
        return helper.findTodoItems(file, range.getStartOffset(), range.getEndOffset()).length;
    }
}
