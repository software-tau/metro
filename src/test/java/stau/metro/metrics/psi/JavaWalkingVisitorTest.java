package stau.metro.metrics.psi;

import com.intellij.openapi.application.ReadAction;
import com.intellij.psi.JavaElementVisitor;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/// The walking visitors of this package visit, walk into and finish the same elements, in the same order, as the
/// walking visitors of the platform.
public class JavaWalkingVisitorTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String CODE = """
            package p;

            /** A class. */
            public class Sample {
                private int count = Math.max(1, 2);

                int run(int[] values) {
                    for (int value : values) {
                        if (value > count && value < 10) {
                            count += helper(value).length();
                        } else {
                            Runnable r = () -> System.out.println(value);
                            r.run();
                        }
                    }
                    return new Object() {
                        int size() { return count; }
                    }.size();
                }

                // a comment
                String helper(int value) {
                    return String.valueOf(value);
                }

                void skipped() {
                    helper(1);
                }

                static class Nested {
                    int x = new Sample().count;
                }
            }
            """;

    private static String describe(PsiElement element) {
        return element.getClass().getSimpleName() + "@" + element.getTextRange();
    }

    // What a visitor saw: every visitElement, every reference element and every finished element, with the method
    // `skipped` left out (its visit does not call super)
    private static List<String> record(Consumer<List<String>> walk) {
        final List<String> seen = new ArrayList<>();
        walk.accept(seen);
        return seen;
    }

    private static JavaElementVisitor platform(List<String> seen) {
        return new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                seen.add("visit " + describe(element));
                super.visitElement(element);
                seen.add("after super " + describe(element));
            }

            @Override
            public void visitMethod(@NotNull PsiMethod method) {
                if (!"skipped".equals(method.getName())) {
                    super.visitMethod(method);
                }
            }

            @Override
            public void visitReferenceElement(@NotNull PsiJavaCodeReferenceElement reference) {
                seen.add("reference " + describe(reference));
                super.visitReferenceElement(reference);
            }

            @Override
            protected void elementFinished(@NotNull PsiElement element) {
                seen.add("finished " + describe(element));
            }
        };
    }

    private static JavaElementVisitor ours(List<String> seen) {
        return new JavaWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                seen.add("visit " + describe(element));
                super.visitElement(element);
                seen.add("after super " + describe(element));
            }

            @Override
            public void visitMethod(@NotNull PsiMethod method) {
                if (!"skipped".equals(method.getName())) {
                    super.visitMethod(method);
                }
            }

            @Override
            public void visitReferenceElement(@NotNull PsiJavaCodeReferenceElement reference) {
                seen.add("reference " + describe(reference));
                super.visitReferenceElement(reference);
            }

            @Override
            protected void elementFinished(@NotNull PsiElement element) {
                seen.add("finished " + describe(element));
            }
        };
    }

    public void testVisitsAFileAsThePlatformWalkingVisitorDoes() {
        final PsiFile file = myFixture.configureByText("Sample.java", CODE);

        final List<String> expected = record(seen -> file.accept(platform(seen)));
        final List<String> actual = record(seen -> file.accept(ours(seen)));

        assertTrue(expected.size() > 500);
        assertEquals(expected, actual);
    }

    // the walk recurses down to a fixed depth and goes on with a stack of its own below it: the same visits either way
    public void testVisitsATreeDeeperThanItsRecursionAsThePlatformWalkingVisitorDoes() {
        final StringBuilder chain = new StringBuilder("new StringBuilder()");
        for (int i = 0; i < 300; i++) {
            chain.append(".append(").append(i % 2 == 0 ? "i" : "(i > 0 ? helper(i) : \"\")").append(')');
        }
        final PsiFile file = myFixture.configureByText("Deep.java", "class Deep {\n    String build(int i) {\n"
                + "        Runnable r = () -> { if (i > 0) { System.out.println(" + chain + "); } };\n"
                + "        return " + chain + ".toString();\n    }\n    String helper(int i) { return null; }\n"
                + "    void skipped() { helper(1); }\n}\n");

        final List<String> expected = record(seen -> file.accept(platform(seen)));
        final List<String> actual = record(seen -> file.accept(ours(seen)));

        assertTrue(expected.size() > 10_000);
        assertEquals(expected, actual);
    }

    public void testVisitsFromAClassAMethodAndAReferenceExpressionAsThePlatformWalkingVisitorDoes() {
        final PsiFile file = myFixture.configureByText("Sample.java", CODE);
        final PsiClass sample = myFixture.findClass("p.Sample");
        final PsiMethod run = sample.findMethodsByName("run", false)[0];
        final PsiReferenceExpression reference = (PsiReferenceExpression) JavaPsiFacade.getElementFactory(getProject())
                .createExpressionFromText("a.b(c).d", file);

        for (PsiElement root : List.of(sample, run, reference, sample.findMethodsByName("skipped", false)[0])) {
            assertEquals(root.getText(), record(seen -> root.accept(platform(seen))),
                    record(seen -> root.accept(ours(seen))));
        }
    }

    public void testWalksAnyLanguageAsThePlatformWalkingVisitorDoes() {
        final PsiFile java = myFixture.configureByText("Sample.java", CODE);
        final PsiFile text = myFixture.configureByText("notes.txt", "some\nplain text\n");

        for (PsiFile file : List.of(java, text)) {
            final List<String> expected = record(seen -> file.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    seen.add("visit " + describe(element));
                    if (!(element instanceof PsiMethod)) {
                        super.visitElement(element);
                    }
                    seen.add("after super " + describe(element));
                }
            }));
            final List<String> actual = record(seen -> file.accept(new PsiWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    seen.add("visit " + describe(element));
                    if (!(element instanceof PsiMethod)) {
                        super.visitElement(element);
                    }
                    seen.add("after super " + describe(element));
                }
            }));
            assertEquals(file.getName(), expected, actual);
        }
    }

    public void testCanBeAcceptedAgainAfterAWalk() {
        final PsiMethod run = myFixture.addClass(CODE).findMethodsByName("run", false)[0];
        final AtomicInteger expressions = new AtomicInteger();
        final JavaWalkingVisitor visitor = new JavaWalkingVisitor() {
            @Override
            public void visitExpression(@NotNull PsiExpression expression) {
                expressions.incrementAndGet();
                super.visitExpression(expression);
            }
        };

        run.accept(visitor);
        final int once = expressions.get();
        run.accept(visitor);

        assertTrue(once > 10);
        assertEquals(2 * once, expressions.get());
    }

    // 20,000 links on a thread with a small stack: a recursive walk would overflow it
    public void testWalksALongChainOfCallsWithoutOverflowingTheStack() throws InterruptedException {
        final StringBuilder text = new StringBuilder("new StringBuilder()");
        for (int i = 0; i < 20_000; i++) {
            text.append(".append(").append(i).append(')');
        }
        final PsiExpression chain = JavaPsiFacade.getElementFactory(getProject())
                .createExpressionFromText(text.toString(), null);
        final AtomicInteger references = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();

        final Thread thread = new Thread(null, () -> {
            try {
                ReadAction.runBlocking(() -> chain.accept(new JavaWalkingVisitor() {
                    @Override
                    public void visitReferenceExpression(@NotNull PsiReferenceExpression expression) {
                        references.incrementAndGet();
                        super.visitReferenceExpression(expression);
                    }
                }));
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "JavaWalkingVisitorTest", 256 * 1024);
        thread.start();
        thread.join();

        assertNull(failure.get());
        assertEquals(20_000, references.get());
    }
}
