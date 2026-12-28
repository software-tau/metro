package stau.metro.metrics.psi;

import com.intellij.psi.*;
import com.intellij.psi.util.PsiTreeUtil;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    public void testEachLineCountsOnceInTheCommentLinesHoweverManyCommentsItHas() {
        final PsiFile file = myFixture.addClass("""
                class A { // of A
                    /* a

                       b */ /* c */ /** d
                     */ int x; /* e */ // f
                    static class B { /* of B */ } /* g */ int y; /* h */
                    int z; /*
                    */
                }
                """).getContainingFile();
        final PsiClass a = ((PsiJavaFile) file).getClasses()[0];

        // all but the blank line and the one of the closing brace
        assertEquals(7, LineCounts.countCommentLines(file));
        // the comments g and h share their line with the one of B
        assertEquals(7, LineCounts.countOwnCommentLines(a));
        assertEquals(2, LineCounts.countOwnJavadocLines(a));
        assertEquals(1, LineCounts.countOwnCommentLines(a.getInnerClasses()[0]));
    }

    public void testCommentBetweenCodeOnTheSameLineIsNotCommentOnly() {
        final PsiFile file = myFixture.addClass("class A {\n    int a; /* c */ int b;\n}\n").getContainingFile();

        assertEquals(0, LineCounts.countCommentOnlyLines(file));
        assertEquals(3.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("A"), 1e-9);
    }

    public void testLineCommentAfterTheClosingOfAnInnerClassIsNotCommentOnly() {
        final PsiFile file = myFixture.addClass("class Outer {\n    class Inner {\n    } // end Inner\n}\n")
                .getContainingFile();

        assertEquals(2.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("Outer"), 1e-9);
        assertEquals(0.0, calculate(ClassMetrics.TRUE_COMMENT_RATIO, List.of(file)).get("Outer"), 1e-9);
    }

    // A doc comment after the closing brace is not bound to the nested class by the parser, so it belongs to the
    // outer class even though it sits on the last line of the nested one.
    public void testDocCommentAfterTheClosingOfAnInnerClassIsNotCommentOnly() {
        final PsiFile file = myFixture.addClass("class Outer {\n    class Inner {\n    } /** end Inner */\n}\n")
                .getContainingFile();

        assertEquals(2.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("Outer"), 1e-9);
        assertEquals(0.0, calculate(ClassMetrics.TRUE_COMMENT_RATIO, List.of(file)).get("Outer"), 1e-9);
    }

    // A comment that starts after the code of the previous member ends on the opening line of the nested class.
    public void testCommentEndingOnTheOpeningLineOfAnInnerClassIsNotCommentOnly() {
        final PsiFile file = myFixture.addClass(
                "class Outer {\n    int a; /* x\n    y */ class Inner {\n    }\n}\n").getContainingFile();

        assertEquals(3.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("Outer"), 1e-9);
        assertEquals(0.0, calculate(ClassMetrics.TRUE_COMMENT_RATIO, List.of(file)).get("Outer"), 1e-9);
    }

    public void testCommentOnTheLineOfSeveralInnerClassesIsNotCommentOnly() {
        final PsiFile file = myFixture.addClass(
                "class Outer {\n    class A {} /** a */ class B {} /** b */\n    int x;\n}\n").getContainingFile();
        final PsiClass outer = ((PsiJavaFile) file).getClasses()[0];
        final Set<PsiClass> inner = Set.of(outer.getInnerClasses());

        assertEquals(2, inner.size());
        assertEquals(0, LineCounts.countCommentOnlyLines(outer, inner::contains));
        assertEquals(0.0, calculate(ClassMetrics.TRUE_COMMENT_RATIO, List.of(file)).get("Outer"), 1e-9);
    }

    public void testCommentOnItsOwnLineNextToAnInnerClassStaysCommentOnly() {
        final PsiFile file = myFixture.addClass(
                "class Outer {\n    class Inner {\n    } /** end Inner */\n    // note\n}\n").getContainingFile();

        assertEquals(2.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("Outer"), 1e-9);
        assertEquals(0.5, calculate(ClassMetrics.TRUE_COMMENT_RATIO, List.of(file)).get("Outer"), 1e-9);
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

    public void testSeveralNestedClassesOnTheLineOfTheirOuterClassLeaveItItsLine() {
        final PsiFile file = myFixture.addClass("class A { record P(int x) {} record Q(int y) {} }")
                .getContainingFile();

        assertEquals(1.0, calculate(ClassMetrics.LINES_OF_CODE, List.of(file)).get("A"), 1e-9);
        assertEquals(1.0, calculate(ClassMetrics.LINES_OF_CODE, List.of(file)).get("A.P"), 1e-9);
        assertEquals(1.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("A"), 1e-9);
    }

    public void testANestedClassOnALineWithCodeOfTheOuterClassDoesNotTakeTheLineAway() {
        final PsiFile file = myFixture.addClass("""
                class A {
                    int x; class B { int y; }
                    int z;
                    class C {
                        int w;
                    }
                }
                """).getContainingFile();

        // the lines of A are all but the three of C
        assertEquals(4.0, calculate(ClassMetrics.LINES_OF_CODE, List.of(file)).get("A"), 1e-9);
        assertEquals(1.0, calculate(ClassMetrics.LINES_OF_CODE, List.of(file)).get("A.B"), 1e-9);
        assertEquals(3.0, calculate(ClassMetrics.LINES_OF_CODE, List.of(file)).get("A.C"), 1e-9);
    }

    public void testNestedClassesThatTakeWholeLinesStillLeaveThemOut() {
        final PsiFile file = myFixture.addClass("""
                class A {
                    class B {
                        class C {
                        }
                    }
                    int x;
                }
                """).getContainingFile();

        assertEquals(3.0, calculate(ClassMetrics.LINES_OF_CODE, List.of(file)).get("A"), 1e-9);
        assertEquals(2.0, calculate(ClassMetrics.LINES_OF_CODE, List.of(file)).get("A.B"), 1e-9);
        assertEquals(2.0, calculate(ClassMetrics.LINES_OF_CODE, List.of(file)).get("A.B.C"), 1e-9);
    }

    public void testNoClassHasNegativeLines() {
        final PsiFile file = myFixture.addClass(
                "class A { class B { class C {} class D {} } class E {} enum F { X; class G {} class H {} } }")
                .getContainingFile();

        for (final Metric metric : List.of(ClassMetrics.LINES_OF_CODE, ClassMetrics.SOURCE_LINES_OF_CODE)) {
            for (final Map.Entry<String, Double> row : calculate(metric, List.of(file)).entrySet()) {
                assertTrue(row.getKey() + " has " + row.getValue(), row.getValue() > 0.0);
            }
        }
    }

    public void testRelativeLinesOfCodeOfAClassWithNestedClassesOnItsLine() {
        final PsiFile file = myFixture.addClass("class A { void m() {} record P(int x) {} record Q(int y) {} }")
                .getContainingFile();

        final Map<String, Double> values = calculate(MethodMetrics.RELATIVE_LINES_OF_CODE, List.of(file));
        assertEquals(1.0, values.get("A.m"), 1e-9);
    }

    public void testRelativeLinesOfCodeOfTheMethodsOfNestedClassesOnTheLineOfTheOuterClass() {
        final PsiFile file = myFixture.addClass("""
                class A { class B { void n() {} } class C { void p() {} }
                    void m() {}
                }
                """).getContainingFile();

        final Map<String, Double> values = calculate(MethodMetrics.RELATIVE_LINES_OF_CODE, List.of(file));
        // A has 3 lines, all of them its own: the first holds code of A
        assertEquals(1.0 / 3.0, values.get("A.m"), 1e-9);
        assertEquals(1.0, values.get("A.B.n"), 1e-9);
        assertEquals(1.0, values.get("A.C.p"), 1e-9);
    }

    public void testOwnLinesOfAnElementWithoutNestedElements() {
        final PsiFile file = myFixture.addClass("class A {\n\n    int x;\n}\n").getContainingFile();
        final PsiClass a = ((PsiJavaFile) file).getClasses()[0];

        assertEquals(3, LineCounts.countLinesWithoutInnerClasses(a));
        assertEquals(3, LineCounts.countLinesOutside(a, List.of()));
    }
}
