package stau.metro.metrics.complexity;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;

public class FileHalsteadTest extends MetricTestCase {

    private static final String SOURCE = """
            class A {
                int field = 3;
                int sum(int[] values) {
                    int total = 0;
                    for (int v : values) {
                        total += v * 2;
                    }
                    return total > 10 ? total : -total;
                }
                Runnable task() {
                    return new Runnable() {
                        public void run() {
                            System.out.println(field + 1);
                        }
                    };
                }
                class Nested {
                    String name() {
                        return "n" + field;
                    }
                }
            }
            """;

    private RunContext newContext() {
        return new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
    }

    private static void assertSameCounts(HalsteadVisitor expected, HalsteadVisitor actual) {
        assertEquals(expected.getLength(), actual.getLength());
        assertEquals(expected.getVocabulary(), actual.getVocabulary());
        assertEquals(expected.getDifficulty(), actual.getDifficulty(), 0.0);
        assertEquals(expected.getVolume(), actual.getVolume(), 0.0);
        assertEquals(expected.getEffort(), actual.getEffort(), 0.0);
        assertEquals(expected.getBugs(), actual.getBugs(), 0.0);
    }

    public void testMethodCountsAreTheSameAsADirectTraversalAndComputedOnce() {
        final PsiFile file = myFixture.addClass(SOURCE).getContainingFile();
        final PsiClass aClass = ((PsiJavaFile) file).getClasses()[0];
        final RunContext context = newContext();

        for (PsiMethod method : aClass.getMethods()) {
            final HalsteadVisitor direct = new HalsteadVisitor();
            method.accept(direct);
            final HalsteadVisitor shared = FileHalstead.ofMethod(method, context);
            assertSameCounts(direct, shared);
            assertSame(shared, FileHalstead.ofMethod(method, context));
        }
        assertTrue(FileHalstead.ofMethod(aClass.getMethods()[0], context).getLength() > 0);
    }

    public void testClassCountsLeaveOutNamedNestedClassesAndKeepAnonymousOnes() {
        final PsiFile file = myFixture.addClass(SOURCE).getContainingFile();
        final PsiClass aClass = ((PsiJavaFile) file).getClasses()[0];
        final PsiClass nested = aClass.getInnerClasses()[0];
        final RunContext context = newContext();

        final HalsteadVisitor outer = FileHalstead.ofClass(aClass, context);
        final HalsteadVisitor inner = FileHalstead.ofClass(nested, context);
        assertSame(outer, FileHalstead.ofClass(aClass, context));
        assertNotSame(outer, inner);

        final HalsteadVisitor wholeClass = new HalsteadVisitor();
        aClass.accept(wholeClass);
        // a plain visitor counts the named nested class too; the shared counts of the outer class do not
        assertTrue(outer.getLength() < wholeClass.getLength());
        assertEquals(wholeClass.getLength() - inner.getLength(), outer.getLength());
    }

    public void testMethodAndClassCountsDoNotClash() {
        final PsiFile file = myFixture.addClass(
                "class B {\n    int f() { return 1 + 2 * g(); }\n    int g() { return 7; }\n}\n").getContainingFile();
        final PsiClass aClass = ((PsiJavaFile) file).getClasses()[0];
        final RunContext context = newContext();

        final HalsteadVisitor method = FileHalstead.ofMethod(aClass.getMethods()[0], context);
        final HalsteadVisitor whole = FileHalstead.ofClass(aClass, context);
        assertNotSame(method, whole);
        assertTrue(whole.getLength() > method.getLength());
    }
}
