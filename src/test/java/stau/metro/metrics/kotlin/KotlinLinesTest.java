package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.Set;

/// The line metrics of the Kotlin rows, twins of the Java ones: the lines of the declaration, its KDoc included,
/// without the blank ones; a class without those of its inner classes.
public class KotlinLinesTest extends MetricTestCase {

    public void testMethodLinesIncludeTheKDocAndSkipBlankLines() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt",
                "package p\n\n/** Doc. */\nfun f(): Int {\n\n    return 1\n}\n");
        assertEquals(Map.of("p.KKt.f()", 4.0), calculate(MethodMetrics.LINES_OF_CODE, List.of(file)));
    }

    public void testClassAndInterfaceLines() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt",
                "package p\nclass C {\n    fun m() = 1\n}\ninterface I {\n    fun i()\n}\nannotation class Ann\n");
        assertEquals(Map.of("p.C", 3.0), calculate(ClassMetrics.LINES_OF_CODE, List.of(file)));
        assertEquals(Map.of("p.I", 3.0), calculate(InterfaceMetrics.LINES_OF_CODE, List.of(file)));
    }

    public void testClassLinesLeaveOutThoseOfInnerClasses() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", """
                package p
                class C {
                    fun m() = 1
                    class Nested {
                        fun n() = 2
                    }
                    companion object {
                        fun make() = C()
                    }
                }
                """);
        assertEquals(Map.of("p.C.Nested", 3.0, "p.C.Companion", 3.0, "p.C", 3.0),
                calculate(ClassMetrics.LINES_OF_CODE, List.of(file)));
    }

    public void testSourceLinesLeaveOutCommentOnlyLines() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt",
                "package p\n\n/** Doc. */\nfun f(): Int {\n    // why\n    return 1 // one\n}\n");
        assertEquals(Map.of("p.KKt.f()", 3.0), calculate(MethodMetrics.SOURCE_LINES_OF_CODE, List.of(file)));
    }

    public void testRelativeLinesNeedAClass() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt",
                "package p\nfun top() = 1\nclass C {\n    fun m() = 1\n}\n");
        final Map<String, Double> values = calculate(MethodMetrics.RELATIVE_LINES_OF_CODE, List.of(file));
        assertEquals(Set.of("p.C.m()"), values.keySet());
        assertEquals(1.0 / 3.0, values.get("p.C.m()"), 1e-9);
    }

    public void testFileAggregatesAlreadyCountKotlin() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("p/K.kt", "package p\n// note\nfun f() = 1\n"),
                myFixture.addFileToProject("p/A.java", "package p;\nclass A {\n}\n"));
        assertEquals(6.0, calculate(PackageMetrics.LINES_OF_CODE, files).get("p"));
        assertEquals(5.0, calculate(PackageMetrics.SOURCE_LINES_OF_CODE, files).get("p"));
    }

    public void testClassAndInterfaceSourceLinesLeaveOutCommentsAndInnerClasses() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", """
                package p
                class C {
                    // note
                    fun m() = 1
                    class Nested {
                        // inner
                        fun n() = 2
                    }
                }
                interface I {
                    /** Doc. */
                    fun i()
                }
                """);
        assertEquals(Map.of("p.C", 3.0, "p.C.Nested", 3.0),
                calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)));
        assertEquals(Map.of("p.I", 3.0), calculate(InterfaceMetrics.SOURCE_LINES_OF_CODE, List.of(file)));
    }

    public void testRelativeLinesDivideByTheLinesOfTheClassWithoutItsNestedClasses() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", """
                package p
                class A {
                    fun m() {
                    }
                    class B {
                        fun n() {}
                    }
                }
                """);
        final Map<String, Double> values = calculate(MethodMetrics.RELATIVE_LINES_OF_CODE, List.of(file));
        // A has 7 lines, 3 of them in B: its LOC is 4 (the package line is not in A)
        assertEquals(2.0 / 4.0, values.get("p.A.m()"), 1e-9);
        assertEquals(1.0 / 3.0, values.get("p.A.B.n()"), 1e-9);
    }

    public void testLineMetricsOfAClassWithANestedClass() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", """
                package p
                class Outer {
                    // line comment
                    /* block
                       comment */
                    /** doc */
                    val a = 1

                    class Inner {
                        // inner line
                        /** inner
                          * doc */
                        val b = 2
                    }

                    /** outer doc */
                    val c = 3 // trailing
                }
                """);
        assertEquals(Map.of("p.Outer", 9.0, "p.Outer.Inner", 6.0),
                calculate(ClassMetrics.LINES_OF_CODE, List.of(file)));
        assertEquals(Map.of("p.Outer", 4.0, "p.Outer.Inner", 3.0),
                calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)));
    }

    public void testLineMetricsOfAnInterfaceWithANestedInterface() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", """
                package p
                interface Outer {
                    // line comment
                    /* block
                       comment */
                    /** doc */
                    val a: Int

                    interface Inner {
                        // inner line
                        /** inner
                          * doc */
                        val b: Int
                    }

                    /** outer doc */
                    val c: Int // trailing
                }
                """);
        assertEquals(Map.of("p.Outer", 9.0, "p.Outer.Inner", 6.0),
                calculate(InterfaceMetrics.LINES_OF_CODE, List.of(file)));
        assertEquals(Map.of("p.Outer", 4.0, "p.Outer.Inner", 3.0),
                calculate(InterfaceMetrics.SOURCE_LINES_OF_CODE, List.of(file)));
    }

    public void testDocAfterCodeOnTheSameLineIsNotSubtractedFromTheOuter() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt",
                "package p\ninterface A {\n    val x: Int /** d */\n    interface I {\n    }\n}\n");
        // the line of `val x` holds code of A, though the KDoc after it belongs to I: A has its three lines
        assertEquals(3.0, calculate(InterfaceMetrics.LINES_OF_CODE, List.of(file)).get("p.A"));
        assertEquals(3.0, calculate(InterfaceMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("p.A"));
    }

    public void testSeveralNestedObjectsOnTheLineOfTheirSealedInterfaceLeaveItItsLine() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt",
                "package p\nsealed interface Cmd { data object Start : Cmd; data object Stop : Cmd }\n");
        assertEquals(1.0, calculate(InterfaceMetrics.LINES_OF_CODE, List.of(file)).get("p.Cmd"), 1e-9);
        assertEquals(1.0, calculate(InterfaceMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("p.Cmd"), 1e-9);
        assertEquals(Map.of("p.Cmd.Start", 1.0, "p.Cmd.Stop", 1.0),
                calculate(ClassMetrics.LINES_OF_CODE, List.of(file)));
    }

    public void testACompanionObjectOnTheLineOfItsClassLeavesItItsLine() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt",
                "package p\nclass Foo { companion object { const val TAG = \"Foo\" } }\n");
        final Map<String, Double> lines = calculate(ClassMetrics.LINES_OF_CODE, List.of(file));
        assertEquals(1.0, lines.get("p.Foo"), 1e-9);
        assertEquals(1.0, lines.get("p.Foo.Companion"), 1e-9);
        assertEquals(1.0, calculate(ClassMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("p.Foo"), 1e-9);
    }

    public void testNestedClassesOnALineWithCodeOfTheOuterClassDoNotTakeTheLineAway() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", """
                package p
                class A {
                    val x = 1; class B { val y = 2 }; class C
                    val z = 3
                    class D {
                        val w = 4
                    }
                }
                """);
        final Map<String, Double> lines = calculate(ClassMetrics.LINES_OF_CODE, List.of(file));
        // A keeps its header, the line of x and the line of z: the three lines of D are not its own
        assertEquals(4.0, lines.get("p.A"), 1e-9);
        assertEquals(1.0, lines.get("p.A.B"), 1e-9);
        assertEquals(3.0, lines.get("p.A.D"), 1e-9);
    }

    public void testNoKotlinClassOrInterfaceHasZeroOrNegativeLines() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", """
                package p
                class A { class B { class C; class D }; class E; interface F { object G; object H } }
                sealed interface Cmd { data object Start : Cmd; data object Stop : Cmd }
                class Foo { companion object { const val TAG = "Foo" } }
                """);
        for (final Metric metric : List.of(ClassMetrics.LINES_OF_CODE, ClassMetrics.SOURCE_LINES_OF_CODE,
                InterfaceMetrics.LINES_OF_CODE, InterfaceMetrics.SOURCE_LINES_OF_CODE)) {
            for (final Map.Entry<String, Double> row : calculate(metric, List.of(file)).entrySet()) {
                assertTrue(row.getKey() + " has " + row.getValue(), row.getValue() > 0.0);
            }
        }
    }

    public void testRelativeLinesOfAClassWithNestedObjectsOnItsLine() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt",
                "package p\nclass Foo { fun m() = 1; companion object { fun make() = Foo() } }\n");
        final Map<String, Double> values = calculate(MethodMetrics.RELATIVE_LINES_OF_CODE, List.of(file));
        assertEquals(1.0, values.get("p.Foo.m()"), 1e-9);
        assertEquals(1.0, values.get("p.Foo.Companion.make()"), 1e-9);
    }

    public void testCommentRatiosOfAClassWithNestedObjectsOnItsLineDoNotDivideByZeroOrANegative() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", """
                package p
                sealed interface Cmd { data object Start : Cmd; data object Stop : Cmd }
                class Foo { companion object { const val TAG = "Foo" } }
                """);
        for (final Metric metric : List.of(ClassMetrics.COMMENT_RATIO, ClassMetrics.TRUE_COMMENT_RATIO,
                InterfaceMetrics.COMMENT_RATIO, InterfaceMetrics.TRUE_COMMENT_RATIO)) {
            final Map<String, Double> values = calculate(metric, List.of(file));
            for (final Map.Entry<String, Double> row : values.entrySet()) {
                assertTrue(row.getKey() + " has " + row.getValue(), row.getValue() >= 0.0);
            }
        }
        assertEquals(0.0, calculate(InterfaceMetrics.COMMENT_RATIO, List.of(file)).get("p.Cmd"), 1e-9);
        assertEquals(0.0, calculate(ClassMetrics.TRUE_COMMENT_RATIO, List.of(file)).get("p.Foo"), 1e-9);
    }
}
