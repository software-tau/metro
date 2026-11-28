package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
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
        assertEquals(2.0, calculate(InterfaceMetrics.LINES_OF_CODE, List.of(file)).get("p.A"));
        assertEquals(2.0, calculate(InterfaceMetrics.SOURCE_LINES_OF_CODE, List.of(file)).get("p.A"));
    }
}
