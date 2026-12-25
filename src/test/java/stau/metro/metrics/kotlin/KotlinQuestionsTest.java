package stau.metro.metrics.kotlin;

import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.testutil.MetricTestCase;

import java.util.concurrent.atomic.AtomicInteger;

/// What the questions about a declaration answer when the compiler overflows the stack ([KotlinQuestions]).
public class KotlinQuestionsTest extends MetricTestCase {

    private int files;

    private KotlinQuestions questions() {
        final PsiFile file = myFixture.addFileToProject("p/K" + files++ + ".kt", "package p\nfun f() {}\n");
        return new KotlinQuestions(((KtFile) file).getDeclarations().getFirst());
    }

    public void testAnAnswerOfTheCompilerIsGivenAsItIs() {
        assertEquals("yes", questions().ask(() -> "yes", "unresolved"));
        assertNull(questions().ask(() -> null, "unresolved"));
    }

    public void testAfterAnOverflowNothingMoreIsAskedAboutTheDeclaration() {
        final KotlinQuestions questions = questions();
        final AtomicInteger asked = new AtomicInteger();
        for (int i = 0; i < 3; i++) {
            assertEquals("unresolved", questions.ask(() -> {
                asked.incrementAndGet();
                // the compiler may wrap the overflow in an exception of its own
                throw new IllegalStateException(new StackOverflowError());
            }, "unresolved"));
        }
        assertEquals(1, asked.get());
        assertEquals("unresolved", questions().ask(() -> {
            throw new StackOverflowError();
        }, "unresolved"));
    }

    public void testAnyOtherFailureIsThrown() {
        final KotlinQuestions questions = questions();
        assertThrows(IllegalStateException.class, () -> questions.ask(() -> {
            throw new IllegalStateException("probe");
        }, "unresolved"));
        assertThrows(ProcessCanceledException.class, () -> questions.ask(() -> {
            throw new ProcessCanceledException();
        }, "unresolved"));
        assertEquals("yes", questions.ask(() -> "yes", "unresolved"));
    }
}
