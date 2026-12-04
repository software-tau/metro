package stau.metro.metrics.psi;

import com.intellij.openapi.application.ReadAction;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.SyntaxTraverser;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.util.containers.TreeTraversal;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class PsiTreeWalkTest extends LightJavaCodeInsightFixtureTestCase {

    private PsiExpression expression(String text) {
        return JavaPsiFacade.getElementFactory(getProject()).createExpressionFromText(text, null);
    }

    // a chain of calls, `new StringBuilder().append(0).append(1)...`, as deep in the PSI as three levels per link
    private PsiExpression chain(int links) {
        final StringBuilder text = new StringBuilder("new StringBuilder()");
        for (int i = 0; i < links; i++) {
            text.append(".append(").append(i).append(')');
        }
        return expression(text.toString());
    }

    public void testEntersInDocumentOrderAndLeavesAfterTheChildren() {
        final PsiExpression root = expression("f(a, g(b), c ? d : e)");
        final List<PsiElement> entered = new ArrayList<>();
        final List<PsiElement> left = new ArrayList<>();

        PsiTreeWalk.walk(root, new PsiTreeWalk.Walker() {
            @Override
            public boolean enter(@NotNull PsiElement element) {
                entered.add(element);
                return true;
            }

            @Override
            public void leave(@NotNull PsiElement element) {
                left.add(element);
            }
        });

        assertEquals(SyntaxTraverser.psiTraverser(root).toList(), entered);
        assertEquals(SyntaxTraverser.psiTraverser(root).traverse(TreeTraversal.POST_ORDER_DFS).toList(), left);
    }

    public void testDoesNotGoIntoNorLeaveAnElementWhoseEnterSaysNo() {
        final PsiExpression root = expression("f(a, g(b), c)");
        final List<String> entered = new ArrayList<>();
        final List<String> left = new ArrayList<>();

        PsiTreeWalk.walk(root, new PsiTreeWalk.Walker() {
            @Override
            public boolean enter(@NotNull PsiElement element) {
                if (element instanceof PsiExpression) {
                    entered.add(element.getText());
                }
                return !(element instanceof PsiMethodCallExpression) || element == root;
            }

            @Override
            public void leave(@NotNull PsiElement element) {
                if (element instanceof PsiExpression) {
                    left.add(element.getText());
                }
            }
        });

        // g(b) is entered but neither walked into (b is not entered) nor left; the root is left last
        assertEquals(List.of("f(a, g(b), c)", "f", "a", "g(b)", "c"), entered);
        assertEquals(List.of("f", "a", "c", "f(a, g(b), c)"), left);
    }

    public void testARootThatIsNotWalkedIntoIsOnlyEntered() {
        final PsiExpression root = expression("f(a)");
        final AtomicInteger calls = new AtomicInteger();

        PsiTreeWalk.walk(root, new PsiTreeWalk.Walker() {
            @Override
            public boolean enter(@NotNull PsiElement element) {
                calls.incrementAndGet();
                return false;
            }

            @Override
            public void leave(@NotNull PsiElement element) {
                calls.addAndGet(100);
            }
        });

        assertEquals(1, calls.get());
    }

    // 20,000 links on a thread with a small stack: a recursive walk would overflow it
    public void testWalksALongChainOfCallsWithoutOverflowingTheStack() throws InterruptedException {
        final PsiExpression root = chain(20_000);
        final int elements = SyntaxTraverser.psiTraverser(root).traverse().size();
        final AtomicInteger entered = new AtomicInteger();
        final AtomicInteger left = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final Thread thread = new Thread(null, () -> {
            try {
                ReadAction.runBlocking(() -> PsiTreeWalk.walk(root, new PsiTreeWalk.Walker() {
                    @Override
                    public boolean enter(@NotNull PsiElement element) {
                        entered.incrementAndGet();
                        return true;
                    }

                    @Override
                    public void leave(@NotNull PsiElement element) {
                        left.incrementAndGet();
                    }
                }));
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "PsiTreeWalkTest", 256 * 1024);
        thread.start();
        thread.join();

        assertNull(failure.get());
        assertTrue(elements > 100_000);
        assertEquals(elements, entered.get());
        assertEquals(elements, left.get());
    }
}
