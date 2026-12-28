package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The comment metrics of the Kotlin rows, twins of the Java ones: the lines of the comments of a declaration, KDoc
/// included, and the TODO items that start inside it.
public class KotlinCommentsTest extends MetricTestCase {

    /// The documentation fixture of the plan, in `p/K.kt`.
    static final String DOCUMENTATION = """
            package p
            /** Doc of C.
             * second */
            class C(/** ctor doc */ val a: Int, val b: Int, c: Int) {
                // line
                /* block */ val x = 1 // trailing
                /** Doc of f. */
                fun f() { /* in */ }
                /** Doc of y. */
                val y: Int get() = 2
                constructor() : this(1, 2, 3)
                fun undocumented() {}
                class N { /** n */ fun g() {} }
            }
            /**
             * Doc of D.
             * @property k the k
             */
            class D(val k: Int, val j: Int)
            /** Colors. */
            enum class E { /** red */ RED, GREEN; fun paint() {} }
            interface I { /** v */ val v: Int; fun m() }
            object O
            annotation class An
            /** top doc */
            fun top() {} // TODO later
            val topProperty = 1
            """;

    private static final String TWIN_KOTLIN = """
            package pk
            /** Doc of C.
             * second */
            class C {
                // line
                /* block */ val x = 1 // trailing
                /** Doc of f. */
                fun f() { /* in */ }
                class N { /** n */ fun g() {} }
            }
            """;

    private static final String TWIN_JAVA = """
            package pj;
            /** Doc of C.
             * second */
            class C {
                // line
                /* block */ int x = 1; // trailing
                /** Doc of f. */
                void f() { /* in */ }
                static class N { /** n */ void g() {} }
            }
            """;

    private List<PsiFile> documentation() {
        return List.of(myFixture.addFileToProject("p/K.kt", DOCUMENTATION));
    }

    public void testMethodCommentLines() {
        // the <init> of C has the KDoc of its primary constructor; the comments around the initializer of x are not
        // in it
        assertEquals(Map.of("p.C.<init>(Int, Int, Int)", 1.0, "p.C.f()", 2.0, "p.C.y.get()", 0.0,
                        "p.C.constructor()", 0.0, "p.C.undocumented()", 0.0, "p.C.N.g()", 1.0, "p.D.<init>(Int, Int)", 0.0,
                        "p.E.paint()", 0.0, "p.I.m()", 0.0, "p.KKt.top()", 2.0),
                calculate(MethodMetrics.COMMENT_LINES_OF_CODE, documentation()));
    }

    public void testMethodCommentRatio() {
        final Map<String, Double> values = calculate(MethodMetrics.COMMENT_RATIO, documentation());
        assertEquals(1.0, values.get("p.C.f()"));
        assertEquals(1.0, values.get("p.C.N.g()"));
        assertEquals(1.0, values.get("p.KKt.top()"));
        assertEquals(0.0, values.get("p.C.y.get()"));
        assertEquals(0.0, values.get("p.I.m()"));
    }

    public void testMethodTrueCommentRatio() {
        final Map<String, Double> values = calculate(MethodMetrics.TRUE_COMMENT_RATIO, documentation());
        assertEquals(1.0, values.get("p.C.f()"));
        assertEquals(0.0, values.get("p.C.N.g()"));
        assertEquals(1.0, values.get("p.KKt.top()"));
        assertEquals(0.0, values.get("p.C.y.get()"));
    }

    public void testMethodTodoComments() {
        final Map<String, Double> values = calculate(MethodMetrics.TODO_COMMENT_COUNT, documentation());
        assertEquals(1.0, values.get("p.KKt.top()"));
        assertEquals(10, values.size());
        values.remove("p.KKt.top()");
        values.values().forEach(value -> assertEquals(0.0, value));
    }

    public void testClassCommentLines() {
        // the line of x in C has two comments and counts once
        assertEquals(Map.of("p.C", 8.0, "p.C.N", 1.0, "p.D", 4.0, "p.E", 2.0, "p.O", 0.0),
                calculate(ClassMetrics.COMMENT_LINES_OF_CODE, documentation()));
    }

    public void testInterfaceCommentLines() {
        assertEquals(Map.of("p.I", 1.0), calculate(InterfaceMetrics.COMMENT_LINES_OF_CODE, documentation()));
    }

    public void testClassCommentRatio() {
        final Map<String, Double> values = calculate(ClassMetrics.COMMENT_RATIO, documentation());
        assertEquals(Map.of("p.C", 8.0 / 12.0, "p.C.N", 1.0, "p.D", 4.0 / 5.0, "p.E", 1.0, "p.O", 0.0), values);
    }

    public void testClassTrueCommentRatio() {
        final Map<String, Double> values = calculate(ClassMetrics.TRUE_COMMENT_RATIO, documentation());
        assertEquals(Map.of("p.C", 5.0 / 7.0, "p.C.N", 0.0, "p.D", 4.0, "p.E", 1.0, "p.O", 0.0), values);
    }

    public void testClassTodoComments() {
        assertEquals(Map.of("p.C", 0.0, "p.C.N", 0.0, "p.D", 0.0, "p.E", 0.0, "p.O", 0.0),
                calculate(ClassMetrics.TODO_COMMENT_COUNT, documentation()));
    }

    public void testInterfaceRatiosAndTodos() {
        final List<PsiFile> files = documentation();
        assertEquals(1.0, calculate(InterfaceMetrics.COMMENT_RATIO, files).get("p.I"), 1e-9);
        // the only line of I also holds code
        assertEquals(0.0, calculate(InterfaceMetrics.TRUE_COMMENT_RATIO, files).get("p.I"), 1e-9);
        assertEquals(Map.of("p.I", 0.0), calculate(InterfaceMetrics.TODO_COMMENT_COUNT, files));
    }

    public void testTheTwinInJavaGivesTheSameValues() {
        final PsiFile kotlin = myFixture.addFileToProject("pk/C.kt", TWIN_KOTLIN);
        final PsiFile java = myFixture.addFileToProject("pj/C.java", TWIN_JAVA);
        final List<PsiFile> files = List.of(kotlin, java);
        for (final Metric metric : List.of(MethodMetrics.COMMENT_LINES_OF_CODE, MethodMetrics.COMMENT_RATIO,
                MethodMetrics.TRUE_COMMENT_RATIO, MethodMetrics.TODO_COMMENT_COUNT)) {
            final Map<String, Double> values = calculate(metric, files);
            assertEquals(metric.getId(), values.get("pj.C.f"), values.get("pk.C.f()"));
            assertEquals(metric.getId(), values.get("pj.C.N.g"), values.get("pk.C.N.g()"));
        }
        for (final Metric metric : List.of(ClassMetrics.COMMENT_LINES_OF_CODE, ClassMetrics.COMMENT_RATIO,
                ClassMetrics.TRUE_COMMENT_RATIO, ClassMetrics.TODO_COMMENT_COUNT)) {
            final Map<String, Double> values = calculate(metric, files);
            assertEquals(metric.getId(), values.get("pj.C"), values.get("pk.C"));
            assertEquals(metric.getId(), values.get("pj.C.N"), values.get("pk.C.N"));
        }
        assertEquals(6.0, calculate(ClassMetrics.COMMENT_LINES_OF_CODE, files).get("pk.C"));
        assertEquals(1.0, calculate(ClassMetrics.COMMENT_LINES_OF_CODE, files).get("pk.C.N"));
        assertEquals(0.75, calculate(ClassMetrics.COMMENT_RATIO, files).get("pk.C"), 1e-9);
        assertEquals(1.0, calculate(ClassMetrics.COMMENT_RATIO, files).get("pk.C.N"), 1e-9);
        assertEquals(1.0, calculate(ClassMetrics.TRUE_COMMENT_RATIO, files).get("pk.C"), 1e-9);
        assertEquals(0.0, calculate(ClassMetrics.TRUE_COMMENT_RATIO, files).get("pk.C.N"), 1e-9);
        assertEquals(2.0, calculate(MethodMetrics.COMMENT_LINES_OF_CODE, files).get("pk.C.f()"));
        assertEquals(1.0, calculate(MethodMetrics.COMMENT_LINES_OF_CODE, files).get("pk.C.N.g()"));
    }

    // as for Java, a TODO counts in the innermost class with a row that holds it, not in the classes around it
    public void testATodoCountsOnlyInTheClassThatHoldsIt() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("p/K.kt", """
                package p
                class Outer {
                    fun g() {
                        val o = object { /* TODO in an object expression */ }
                    }
                    class In {
                        fun f() {
                            // TODO x
                        }
                        annotation class Note(val v: Int = 1 /* TODO in an annotation class, which has no value */)
                    }
                }
                """));
        final Map<String, Double> classes = calculate(ClassMetrics.TODO_COMMENT_COUNT, files);
        assertEquals(1.0, classes.get("p.Outer"));
        assertEquals(2.0, classes.get("p.Outer.In"));
        assertEquals(1.0, calculate(MethodMetrics.TODO_COMMENT_COUNT, files).get("p.Outer.In.f()"));
    }

    public void testAnEnumEntryBodyCountsOnceInTheEnum() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("p/K.kt", """
                package p
                enum class En(val x: Int) { A(1) { /* a */ override fun f() = 2 }; /* b */ open fun f() = 0 }
                """));
        // both comments are on the same line
        assertEquals(1.0, calculate(ClassMetrics.COMMENT_LINES_OF_CODE, files).get("p.En"));
    }

    public void testAnAbstractFunctionHasAValue() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("p/K.kt",
                "package p\ninterface J { /** d */ fun m() }\n"));
        assertEquals(1.0, calculate(MethodMetrics.COMMENT_LINES_OF_CODE, files).get("p.J.m()"));
    }
}
