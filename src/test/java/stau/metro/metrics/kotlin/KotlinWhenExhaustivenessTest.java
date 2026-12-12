package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.psi.KtWhenExpression;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

/// Whether a `when` without `else` is exhaustive, as `method.cc` and `method.npath` see it: over an enum, a sealed
/// type and a `Boolean`, as an expression and as a statement, with and without `else`, covering every value or not.
/// The same values come from the compiler's answer ([KotlinTypes#isExhaustive]) and from the rule of the cases
/// ([KotlinWhenCases]), which answers when the compiler's one no longer links. Computed off the EDT
/// ([KotlinFixtures#inBackground]), as the Analysis API needs.
public class KotlinWhenExhaustivenessTest extends MetricTestCase {

    private static final String CODE = """
            package p
            enum class Color { RED, GREEN, BLUE }
            sealed interface Shape
            class Square : Shape
            sealed class Round : Shape
            class Circle : Round()
            class Oval : Round()
            object Dot : Shape
            typealias Figure = Shape
            fun x() {}
            fun y() {}
            fun color(): Color = Color.RED
            class C {
                var a = 0
                fun enumExpression(c: Color) = when (c) { Color.RED -> 1; Color.GREEN -> 2; Color.BLUE -> 3 }
                fun enumStatement(c: Color) { when (c) { Color.RED -> x(); Color.GREEN -> y(); Color.BLUE -> x() } }
                fun enumStatementMissing(c: Color) { when (c) { Color.RED -> x(); Color.GREEN -> y() } }
                fun enumExpressionWithElse(c: Color) = when (c) { Color.RED -> 1; else -> 2 }
                fun enumStatementWithElse(c: Color) { when (c) { Color.RED -> x(); else -> y() } }
                fun enumNullable(c: Color?) { when (c) { Color.RED -> x(); Color.GREEN -> y(); Color.BLUE -> x() } }
                fun enumNullableWithNull(c: Color?) = when (c) { Color.RED, Color.GREEN -> 1; Color.BLUE -> 2; null -> 3 }
                fun enumVariable() = when (val v = color()) { Color.RED -> 1; Color.GREEN -> 2; Color.BLUE -> 3 }
                fun enumCall() { when (color()) { Color.RED -> x(); Color.GREEN -> y(); Color.BLUE -> x() } }
                fun sealedExpression(s: Shape) = when (s) { is Square -> 1; is Round -> 2; Dot -> 3 }
                fun sealedSubclasses(s: Shape) = when (s) { is Square -> 1; is Circle -> 2; is Oval -> 3; is Dot -> 4 }
                fun sealedStatement(s: Shape) { when (s) { is Square -> x(); is Round -> y(); Dot -> x() } }
                fun sealedStatementMissing(s: Shape) { when (s) { is Square -> x(); is Circle -> y() } }
                fun sealedExpressionWithElse(s: Shape) = when (s) { is Square -> 1; else -> 2 }
                fun sealedGuard(s: Shape) { when (s) { is Square if a > 0 -> x(); is Round -> y(); Dot -> x() } }
                fun sealedAlias(s: Figure) { when (s) { is Square -> x(); is Round -> y(); Dot -> x() } }
                fun sealedCasesOverAny(o: Any) { when (o) { is Square -> x(); is Round -> y(); Dot -> x() } }
                fun booleanExpression(b: Boolean) = when (b) { true -> 1; false -> 2 }
                fun booleanStatement(b: Boolean) { when (b) { true -> x(); false -> y() } }
                fun booleanStatementMissing(b: Boolean) { when (b) { true -> x() } }
                fun booleanExpressionWithElse(b: Boolean) = when (b) { true -> 1; else -> 2 }
                fun booleanNullable(b: Boolean?) { when (b) { true -> x(); false -> y() } }
                fun booleanComparison(n: Int) { when (n > 0) { true -> x(); false -> y() } }
                fun intStatement(n: Int) { when (n) { 1 -> x(); 2 -> y() } }
                fun intExpressionWithElse(n: Int) = when (n) { 1 -> 1; else -> 2 }
                fun anyStatement(o: Any) { when (o) { is String -> x(); is Int -> y() } }
            }
            """;

    // An exhaustive when decides one entry less (cc) and has no path where no entry matches (npath)
    private static final Map<String, Double> CC = new TreeMap<>(Map.ofEntries(
            Map.entry("p.C.enumExpression(Color)", 3.0),
            Map.entry("p.C.enumStatement(Color)", 3.0),
            Map.entry("p.C.enumStatementMissing(Color)", 3.0),
            Map.entry("p.C.enumExpressionWithElse(Color)", 2.0),
            Map.entry("p.C.enumStatementWithElse(Color)", 2.0),
            Map.entry("p.C.enumNullable(Color?)", 4.0),
            Map.entry("p.C.enumNullableWithNull(Color?)", 3.0),
            Map.entry("p.C.enumVariable()", 3.0),
            Map.entry("p.C.enumCall()", 3.0),
            Map.entry("p.C.sealedExpression(Shape)", 3.0),
            Map.entry("p.C.sealedSubclasses(Shape)", 4.0),
            Map.entry("p.C.sealedStatement(Shape)", 3.0),
            Map.entry("p.C.sealedStatementMissing(Shape)", 3.0),
            Map.entry("p.C.sealedExpressionWithElse(Shape)", 2.0),
            Map.entry("p.C.sealedGuard(Shape)", 5.0),
            Map.entry("p.C.sealedAlias(Figure)", 3.0),
            Map.entry("p.C.sealedCasesOverAny(Any)", 4.0),
            Map.entry("p.C.booleanExpression(Boolean)", 2.0),
            Map.entry("p.C.booleanStatement(Boolean)", 2.0),
            Map.entry("p.C.booleanStatementMissing(Boolean)", 2.0),
            Map.entry("p.C.booleanExpressionWithElse(Boolean)", 2.0),
            Map.entry("p.C.booleanNullable(Boolean?)", 3.0),
            Map.entry("p.C.booleanComparison(Int)", 2.0),
            Map.entry("p.C.intStatement(Int)", 3.0),
            Map.entry("p.C.intExpressionWithElse(Int)", 2.0),
            Map.entry("p.C.anyStatement(Any)", 3.0),
            Map.entry("p.C.<init>()", 1.0)));

    private static final Map<String, Double> NPATH = new TreeMap<>(Map.ofEntries(
            Map.entry("p.C.enumExpression(Color)", 3.0),
            Map.entry("p.C.enumStatement(Color)", 3.0),
            Map.entry("p.C.enumStatementMissing(Color)", 3.0),
            Map.entry("p.C.enumExpressionWithElse(Color)", 2.0),
            Map.entry("p.C.enumStatementWithElse(Color)", 2.0),
            Map.entry("p.C.enumNullable(Color?)", 4.0),
            Map.entry("p.C.enumNullableWithNull(Color?)", 3.0),
            Map.entry("p.C.enumVariable()", 3.0),
            Map.entry("p.C.enumCall()", 3.0),
            Map.entry("p.C.sealedExpression(Shape)", 3.0),
            Map.entry("p.C.sealedSubclasses(Shape)", 4.0),
            Map.entry("p.C.sealedStatement(Shape)", 3.0),
            Map.entry("p.C.sealedStatementMissing(Shape)", 3.0),
            Map.entry("p.C.sealedExpressionWithElse(Shape)", 2.0),
            Map.entry("p.C.sealedGuard(Shape)", 5.0),
            Map.entry("p.C.sealedAlias(Figure)", 3.0),
            Map.entry("p.C.sealedCasesOverAny(Any)", 4.0),
            Map.entry("p.C.booleanExpression(Boolean)", 2.0),
            Map.entry("p.C.booleanStatement(Boolean)", 2.0),
            Map.entry("p.C.booleanStatementMissing(Boolean)", 2.0),
            Map.entry("p.C.booleanExpressionWithElse(Boolean)", 2.0),
            Map.entry("p.C.booleanNullable(Boolean?)", 3.0),
            Map.entry("p.C.booleanComparison(Int)", 2.0),
            Map.entry("p.C.intStatement(Int)", 3.0),
            Map.entry("p.C.intExpressionWithElse(Int)", 2.0),
            Map.entry("p.C.anyStatement(Any)", 3.0),
            Map.entry("p.C.<init>()", 1.0)));

    private PsiFile file;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        file = myFixture.addFileToProject("p/K.kt", CODE);
    }

    // the values of the rows of class C
    private Map<String, Double> values(Metric metric) {
        final Map<String, Double> values = new TreeMap<>();
        KotlinFixtures.inBackground(() -> calculate(metric, List.of(file))).forEach((key, value) -> {
            if (key.startsWith("p.C.")) {
                values.put(key, value);
            }
        });
        return values;
    }

    public void testTheCompilerDecidesWhichWhenIsExhaustive() {
        assertEquals(CC, values(MethodMetrics.CYCLOMATIC_COMPLEXITY));
        assertEquals(NPATH, values(MethodMetrics.NPATH_COMPLEXITY));
    }

    public void testTheRuleOfTheCasesGivesTheSameValues() {
        final Runnable restore = KotlinTypes.replaceCompilerRule(KotlinWhenCases::coverEveryValue);
        try {
            assertEquals(CC, values(MethodMetrics.CYCLOMATIC_COMPLEXITY));
            assertEquals(NPATH, values(MethodMetrics.NPATH_COMPLEXITY));
        } finally {
            restore.run();
        }
    }

    // a compiler's answer that no longer links, as after a change of its signature: the measure goes on
    public void testACompilerAnswerThatNoLongerLinksFallsBackToTheRuleOfTheCases() {
        final AtomicInteger calls = new AtomicInteger();
        final Runnable restore = KotlinTypes.replaceCompilerRule((KtWhenExpression expression) -> {
            calls.incrementAndGet();
            throw new NoSuchMethodError("computeMissingCases");
        });
        try {
            assertEquals(CC, values(MethodMetrics.CYCLOMATIC_COMPLEXITY));
            final int asked = calls.get();
            assertTrue(asked > 0);
            // once it failed, the rest of the session goes to the rule of the cases without asking again
            assertEquals(NPATH, values(MethodMetrics.NPATH_COMPLEXITY));
            assertEquals(asked, calls.get());
        } finally {
            restore.run();
        }
    }

    // the helper the metrics share: a `when` with a subject, with entries, without `else` and exhaustive
    private List<Boolean> exhaustiveWithoutElse() {
        final PsiFile whens = myFixture.addFileToProject("p/W.kt", """
                package p
                enum class Tint { RED, GREEN }
                sealed interface Form
                class Disc : Form
                object Dot2 : Form
                fun z() {}
                fun noSubject(c: Tint) { when { c == Tint.RED -> z(); c == Tint.GREEN -> z() } }
                fun withElse(c: Tint) { when (c) { Tint.RED -> z(); else -> z() } }
                fun variableWithElse() { when (val v = Tint.RED) { Tint.RED -> z(); else -> z() } }
                fun noEntries(c: Tint) { when (c) { } }
                fun enumExhaustive(c: Tint) { when (c) { Tint.RED -> z(); Tint.GREEN -> z() } }
                fun enumVariableExhaustive() { when (val v = Tint.RED) { Tint.RED -> z(); Tint.GREEN -> z() } }
                fun booleanExhaustive(b: Boolean) { when (b) { true -> z(); false -> z() } }
                fun sealedExhaustive(f: Form) { when (f) { is Disc -> z(); Dot2 -> z() } }
                fun enumMissing(c: Tint) { when (c) { Tint.RED -> z() } }
                fun intMissing(n: Int) { when (n) { 1 -> z() } }
                """);
        return KotlinFixtures.inBackground(() -> PsiTreeUtil.findChildrenOfType(whens, KtWhenExpression.class)
                .stream().map(KotlinTypes::isExhaustiveWithoutElse).toList());
    }

    private static final List<Boolean> EXHAUSTIVE_WITHOUT_ELSE =
            List.of(false, false, false, false, true, true, true, true, false, false);

    public void testOnlyAWhenWithSubjectEntriesAndNoElseThatIsExhaustiveIsExhaustiveWithoutElse() {
        assertEquals(EXHAUSTIVE_WITHOUT_ELSE, exhaustiveWithoutElse());
    }

    public void testTheRuleOfTheCasesGivesTheSameExhaustiveWithoutElse() {
        final Runnable restore = KotlinTypes.replaceCompilerRule(KotlinWhenCases::coverEveryValue);
        try {
            assertEquals(EXHAUSTIVE_WITHOUT_ELSE, exhaustiveWithoutElse());
        } finally {
            restore.run();
        }
    }
}
