package stau.metro.breakdown;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiNameIdentifierOwner;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.util.PsiTreeUtil;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.ModernFixture;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/// What adds up to a value ([MetricBreakdown]): the parts of each kind of code, with why they count, in Java and in
/// Kotlin. That the parts add up to the value is checked by every test of a metric
/// ([stau.metro.testutil.RecordingResultSink]).
public class MetricBreakdownTest extends MetricTestCase {

    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric COGNITIVE = MethodMetrics.COGNITIVE_COMPLEXITY;
    private static final Metric NESTING = MethodMetrics.NESTING_DEPTH;

    // The parts of the element of that name, "+3 if (a) | if, 2 for nesting | 4"
    private String parts(String fileName, String code, Metric metric, String name) {
        return shown(breakdown(fileName, code, metric, name));
    }

    private MetricBreakdown breakdown(String fileName, String code, Metric metric, String name) {
        final PsiFile file = myFixture.configureByText(fileName, code);
        return Languages.english(() -> BreakdownTestSupport.inBackground(
                () -> MetricBreakdown.of(metric, named(file, name))));
    }

    static PsiElement named(PsiFile file, String name) {
        return PsiTreeUtil.findChildrenOfType(file, PsiNameIdentifierOwner.class).stream()
                .filter(each -> name.equals(((PsiNamedElement) each).getName())).findFirst().orElseThrow();
    }

    private static String shown(MetricBreakdown breakdown) {
        return Objects.requireNonNull(breakdown).parts().stream().map(part -> "+" + part.amount() + " " + part.code()
                + " | " + part.reason() + " | " + part.line() + "\n").collect(Collectors.joining());
    }

    private static final String JAVA = """
            class A {
                int f(int a, boolean b, java.util.List<String> l) {
                    if (a > 0 && b || a < -5) {
                        for (String s : l) {
                            while (a > 1 ? b : !b) {
                                a--;
                            }
                        }
                    } else if (b) {
                        a++;
                    } else {
                        a = f(a, b, l) + f(a, !b, l);
                    }
                    out:
                    for (;;) {
                        try {
                            Runnable r = () -> { if (b) { l.clear(); } };
                            break out;
                        } catch (RuntimeException e) {
                            continue out;
                        }
                    }
                    switch (a) {
                        case 1: return 1;
                        case 2: case 3: return 2;
                        default: return 3;
                    }
                }
            }
            """;

    public void testCognitiveInJava() {
        assertEquals("""
                +1 if (a > 0 && b || a < -5) | if | 3
                +1 a > 0 && b | series of && | 3
                +1 a > 0 && b || a < -5 | series of || | 3
                +2 for (String s : l) | loop, 1 for nesting | 4
                +3 while (a > 1 ? b : !b) | loop, 2 for nesting | 5
                +4 a > 1 ? b : !b | ?: operator, 3 for nesting | 5
                +1 if (b) | else if | 9
                +1 else | else | 11
                +1 f(a, b, l) | the method calls itself | 12
                +1 for (;;) | loop | 15
                +3 if (b) | if, 2 for nesting | 17
                +1 break out; | jump to a label | 18
                +2 catch (RuntimeException e) | catch, 1 for nesting | 19
                +1 continue out; | jump to a label | 20
                +1 switch (a) | switch | 23
                """, parts("A.java", JAVA, COGNITIVE, "f"));
    }

    public void testCyclomaticInJava() {
        assertEquals("""
                +1 f(int a, boolean b, java.util.List<String> l) | every method starts at 1 | 2
                +1 if (a > 0 && b || a < -5) | if | 3
                +1 a > 0 && b || a < -5 | || operator | 3
                +1 a > 0 && b | && operator | 3
                +1 for (String s : l) | loop | 4
                +1 while (a > 1 ? b : !b) | loop | 5
                +1 a > 1 ? b : !b | ?: operator | 5
                +1 if (b) | if | 9
                +1 for (;;) | loop | 15
                +1 if (b) | if | 17
                +1 catch (RuntimeException e) | catch | 19
                +1 case 1: | case | 24
                +1 case 3: | case | 25
                """, parts("A.java", JAVA, CC, "f"));
    }

    public void testNestingInJava() {
        assertEquals("""
                +1 for (;;) | loop | 15
                +1 try | try | 16
                +1 () -> | lambda | 17
                +1 if (b) | if | 17
                """, parts("A.java", JAVA, NESTING, "f"));
    }

    private static final String KOTLIN = """
            class A(val x: Int = if (System.nanoTime() > 0) 1 else 2) {
                fun f(a: Int, b: Boolean, l: List<String>?): Int {
                    val n = l ?: return f(a, !b, l)
                    if (a > 0 && b || a < -5) {
                        n.forEach { if (b) println(it) }
                    } else if (b) {
                        println(a)
                    } else {
                        println(b)
                    }
                    outer@ for (i in 0..a) {
                        do {
                            try {
                                if (b) break@outer
                            } catch (e: Exception) {
                                println(e)
                            }
                        } while (b)
                    }
                    fun local() { while (b) println(a) }
                    return when (a) {
                        1 -> 1
                        2, 3 if b -> 2
                        else -> 3
                    }
                }
            }
            """;

    public void testCognitiveInKotlin() {
        assertEquals("""
                +1 f(a, !b, l) | the method calls itself | 3
                +1 if (a > 0 && b || a < -5) | if | 4
                +1 a > 0 && b | series of && | 4
                +1 a > 0 && b || a < -5 | series of || | 4
                +3 if (b) println(it) | if, 2 for nesting | 5
                +1 if (b) | else if | 6
                +1 else | else | 8
                +1 for (i in 0..a) | loop | 11
                +2 do | loop, 1 for nesting | 12
                +3 if (b) break@outer | if, 2 for nesting | 14
                +1 break@outer | jump to a label | 14
                +3 catch (e: Exception) | catch, 2 for nesting | 15
                +2 while (b) println(a) | loop, 1 for nesting | 20
                +1 when (a) | when | 21
                """, parts("A.kt", KOTLIN, COGNITIVE, "f"));
    }

    public void testCyclomaticInKotlin() {
        assertEquals("""
                +1 f(a: Int, b: Boolean, l: List<String>?): Int | every method starts at 1 | 2
                +1 l ?: return f(a, !b, l) | ?: operator | 3
                +1 if (a > 0 && b || a < -5) | if | 4
                +1 a > 0 && b || a < -5 | || operator | 4
                +1 a > 0 && b | && operator | 4
                +1 if (b) println(it) | if | 5
                +1 if (b) | if | 6
                +1 for (i in 0..a) | loop | 11
                +1 do | loop | 12
                +1 if (b) break@outer | if | 14
                +1 catch (e: Exception) | catch | 15
                +1 while (b) println(a) | loop | 20
                +1 1 -> 1 | case | 22
                +1 2, 3 if b -> 2 | case | 23
                +1 2, 3 if b -> 2 | condition of a case | 23
                """, parts("A.kt", KOTLIN, CC, "f"));
    }

    public void testNestingInKotlin() {
        assertEquals("""
                +1 for (i in 0..a) | loop | 11
                +1 do | loop | 12
                +1 try | try | 13
                +1 if (b) break@outer | if | 14
                """, parts("A.kt", KOTLIN, NESTING, "f"));
    }

    // Only the deepest way in counts, and each level of it
    public void testTheLevelsOfNestingOfEachKind() {
        assertEquals("""
                +1 { … } | block | 3
                +1 synchronized (this) | synchronized | 3
                +1 finally | finally | 3
                +1 switch (1) | switch | 3
                +1 do | loop | 3
                """, parts("A.java", """
                class A {
                    void f(boolean b) {
                        { synchronized (this) { try { f(b); } finally { switch (1) { default: do { f(b); } while (b); } } } }
                    }
                }
                """, NESTING, "f"));
        assertEquals("""
                +1 g() | local function | 3
                +1 object : Runnable | local or anonymous class | 3
                +1 else | else | 3
                +1 while (b) | loop | 3
                """, parts("A.kt", """
                class A {
                    fun f(b: Boolean) {
                        fun g() { object : Runnable { override fun run() { if (b) f(b) else { while (b) { f(b) } } } } }
                    }
                }
                """, NESTING, "f"));
        assertEquals("""
                +1 when (a) | when | 1
                +1 { println() } | lambda | 1
                """, parts("A.kt", "fun f(a: Int) { when (a) { 1 -> { run { println() } } } }", NESTING, "f"));
    }

    public void testTheTotalsOfAClassAreItsMethods() {
        assertEquals("""
                +1 ready() | method | 11
                +1 step() | method | 12
                +3 arrow(int k) | method | 13
                +3 expression(int k) | method | 20
                +4 unbraced(boolean p, boolean q) | method | 27
                +2 create(boolean b) | method | 28
                """, parts("Modern.java", ModernFixture.SOURCE, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "Modern"));
    }

    // A method that adds nothing is not in the list
    public void testTheCognitiveTotalHasOnlyTheMethodsThatAdd() {
        assertEquals("""
                +3 arrow(int k) | method | 13
                +1 expression(int k) | method | 20
                +6 unbraced(boolean p, boolean q) | method | 27
                +2 create(boolean b) | method | 28
                """, parts("Modern.java", ModernFixture.SOURCE, ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, "Modern"));
    }

    // The initialization is a part of its own
    public void testTheTotalsOfAKotlinClass() {
        assertEquals("""
                +2 A(val x: Int = if (System.nanoTime() > 0) 1 else 2) | initialization of the class | 1
                +12 f(a: Int, b: Boolean, l: List<String>?): Int | method | 2
                """, parts("A.kt", KOTLIN, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "A"));
        assertEquals("""
                +2 A(val x: Int = if (System.nanoTime() > 0) 1 else 2) | initialization of the class | 1
                +22 f(a: Int, b: Boolean, l: List<String>?): Int | method | 2
                """, parts("A.kt", KOTLIN, ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY, "A"));
    }

    // Its row is the class itself
    public void testTheInitializationOfAKotlinClass() {
        final MetricBreakdown breakdown = breakdown("A.kt", KOTLIN, CC, "A");
        assertEquals("A.<init>(Int)", breakdown.name());
        assertEquals("""
                +1 A(val x: Int = if (System.nanoTime() > 0) 1 else 2) | every method starts at 1 | 1
                +1 if (System.nanoTime() > 0) 1 else 2 | if | 1
                """, shown(breakdown));
    }

    public void testNameValueAndElement() {
        final MetricBreakdown breakdown = breakdown("A.java", "package p;\n" + JAVA, CC, "f");
        assertEquals("p.A.f(int, boolean, List<String>)", breakdown.name());
        assertEquals(13, breakdown.value());
        assertSame(CC, breakdown.metric());
        assertSame(named(getFile(), "f"), breakdown.element().getElement());
    }

    public void testTheLargestFirstAndThenInTheOrderOfTheCode() {
        final MetricBreakdown breakdown = breakdown("A.java", JAVA, COGNITIVE, "f");
        assertEquals(List.of("4 5", "3 5", "3 17", "2 4", "2 19", "1 3"), breakdown.largestFirst().stream()
                .limit(6).map(part -> part.amount() + " " + part.line()).toList());
    }

    public void testAValueOfZeroHasNoParts() {
        final MetricBreakdown breakdown = breakdown("A.java", "class A { int f() { return 1; } }", COGNITIVE, "f");
        assertEquals(0, breakdown.value());
        assertEquals(List.of(), breakdown.parts());
    }

    // Neither has a row in the results
    public void testWithoutAValueThereIsNoBreakdown() {
        assertNull(breakdown("I.java", "interface I { int f(); }", CC, "f"));
        assertNull(breakdown("I.kt", "interface I { fun f(): Int }", CC, "f"));
        assertNull(breakdown("I.java", "interface I { int f(); }", ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "I"));
        assertNull("the metric is of another level", breakdown("A.java", JAVA, CC, "A"));
    }

    public void testAMetricThatIsNotToldInParts() {
        assertFalse(MetricBreakdown.supports(MethodMetrics.NPATH_COMPLEXITY));
        assertNull(breakdown("A.java", JAVA, MethodMetrics.NPATH_COMPLEXITY, "f"));
        for (final Metric metric : MetricBreakdown.METRICS) {
            assertTrue(metric.getId(), MetricBreakdown.supports(metric));
        }
    }

    // The code is one line, whatever it has inside, and not too long
    public void testTheCodeOfAPartIsOneShortLine() {
        final String parts = parts("A.java", """
                class A {
                    void f(String s) {
                        if (s.equals("{ a")   // it's {why}
                                && s.length() > 1) {
                            s.trim();
                        }
                        if (s.contains("%s")) s.trim();
                    }
                }
                """.formatted("x".repeat(200)), COGNITIVE, "f");
        assertEquals("""
                +1 if (s.equals("{ a") && s.length() > 1) | if | 3
                +1 s.equals("{ a") && s.length() > 1 | series of && | 4
                +1 if (s.contains("xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx… | if | 7
                """, parts);
    }

    public void testTheReasonsInSpanish() {
        final PsiFile file = myFixture.configureByText("A.java", JAVA);
        final MetricBreakdown breakdown = Languages.spanish(() -> BreakdownTestSupport.inBackground(
                () -> MetricBreakdown.of(COGNITIVE, named(file, "f"))));
        assertEquals(List.of("if", "serie de &&", "serie de ||", "bucle, 1 por anidamiento"),
                breakdown.parts().stream().limit(4).map(MetricBreakdown.Part::reason).toList());
    }
}
