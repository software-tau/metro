package stau.metro.metrics.psi;

import com.intellij.psi.*;
import com.intellij.psi.util.PsiTreeUtil;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.Arrays;
import java.util.List;

public class LineCountsTest extends MetricTestCase {

    private static final String TWO_COMMENTS_ON_A_LINE = "class A {\n    /* a */ /* b */\n    int x;\n}\n";

    public void testTwoCommentsOnOneLineCountOnce() {
        final PsiFile file = myFixture.addClass(TWO_COMMENTS_ON_A_LINE).getContainingFile();

        assertEquals(1, LineCounts.countCommentOnlyLines(file));
        assertEquals(3.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("A"), 1e-9);
    }

    public void testMultilineCommentFollowedByAnotherOnItsLastLine() {
        final PsiFile file = myFixture.addClass("class A {\n    /* a\n       b */ /* c */\n    int x;\n}\n")
                .getContainingFile();

        assertEquals(2, LineCounts.countCommentOnlyLines(file));
        assertEquals(3.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("A"), 1e-9);
    }

    public void testCommentBetweenCodeOnTheSameLineIsNotCommentOnly() {
        final PsiFile file = myFixture.addClass("class A {\n    int a; /* c */ int b;\n}\n").getContainingFile();

        assertEquals(0, LineCounts.countCommentOnlyLines(file));
        assertEquals(3.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("A"), 1e-9);
    }

    public void testProjectLevelUsesTheSamePhysicalLines() {
        final List<PsiFile> files = List.of(myFixture.addClass(TWO_COMMENTS_ON_A_LINE).getContainingFile());

        assertEquals(3.0, calculate(ProjectMetrics.SOURCE_LINES_OF_CODE, files).get("project"), 1e-9);
        assertEquals(1.0 / 3.0, calculate(ProjectMetrics.TRUE_COMMENT_RATIO, files).get("project"), 1e-9);
    }

    public void testCountLinesOfAFileMatchesItsText() {
        final PsiFile file = myFixture.addClass("package p;\n\n\npublic class A {\n\n    int x;\n   \n}\n")
                .getContainingFile();

        assertEquals(4, LineCounts.countLines(file));
        assertEquals(LineCounts.countLines(file.getText()), LineCounts.countLines(file));
    }

    public void testTextOfAnElementIsAViewOverItsFileContents() {
        final PsiFile file = myFixture.addFileToProject("p/Outer.java", """
                package p;
                /** Outer. */
                public class Outer {
                    // a comment
                    int x;

                    static class Inner {
                        /* inner */
                        int y;
                    }
                    void m() {
                        class Local {
                            int z;
                        }
                    }
                }
                """);
        final PsiElement[] elements = PsiTreeUtil.collectElements(file,
                e -> e instanceof PsiClass || e instanceof PsiMethod || e instanceof PsiComment
                        || e instanceof PsiCodeBlock);
        assertEquals(8, elements.length);
        for (PsiElement e : elements) {
            assertEquals(e.getText(), LineCounts.textOf(e).toString());
        }
        assertEquals(3, Arrays.stream(elements).filter(e -> e instanceof PsiClass).count());
        for (PsiElement e : elements) {
            if (e instanceof PsiClass) {
                assertFalse(LineCounts.textOf(e) instanceof String);
            }
        }
    }
}
