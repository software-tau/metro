package stau.metro.metrics.psi;

import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiComment;
import org.jetbrains.annotations.NotNull;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;

public class OwnCodeVisitorTest extends MetricTestCase {

    private static final String SOURCE = """
            class A {
                // a
                Object field = new Object() {
                    // anonymous
                };
                void m() {
                    class Local {
                        // local
                    }
                }
                class Inner {
                    int y;
                    class Deeper {
                        int z;
                        // deeper
                    }
                    // inner
                }
            }
            """;

    private static List<String> commentsSeenFrom(PsiClass start) {
        final List<String> seen = new ArrayList<>();
        start.accept(new OwnCodeVisitor() {
            @Override
            public void visitComment(@NotNull PsiComment comment) {
                super.visitComment(comment);
                seen.add(comment.getText().substring(3));
            }
        });
        return seen;
    }

    public void testEntersAnonymousAndLocalClassesButNotNamedNestedOnes() {
        final PsiClass a = myFixture.addClass(SOURCE);

        assertEquals(List.of("a", "anonymous", "local"), commentsSeenFrom(a));
        assertEquals(List.of("inner"), commentsSeenFrom(a.findInnerClassByName("Inner", false)));
        assertEquals(List.of("deeper"),
                commentsSeenFrom(a.findInnerClassByName("Inner", false).findInnerClassByName("Deeper", false)));
    }
}
