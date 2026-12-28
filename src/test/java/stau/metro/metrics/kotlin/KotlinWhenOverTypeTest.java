package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.testutil.LoggedErrors;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/// The `when` expressions over each sealed or enum type ([KotlinWhenSubjects]), by the definitions of the plan
/// (`docs/plans/2026-12-12-kotlin-when-over-type.md`), with values computed by hand. Every run is off the EDT, with
/// the input built outside any read action as the runner builds it ([KotlinFixtures#calculateInBackground]), since
/// the type of each subject is asked to the Analysis API.
public class KotlinWhenOverTypeTest extends MetricTestCase {

    private static final String SHAPES = """
            sealed class Shape
            class Circle(val r: Int) : Shape()
            class Square(val side: Int) : Shape()
            object Empty : Shape()
            """;

    private int dirs;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
    }

    // the code goes in a file of package p, in a directory of its own for each call
    private PsiFile kotlin(String name, String code) {
        return myFixture.addFileToProject("d" + (++dirs) + "/p/" + name + ".kt", "package p\n" + code + "\n");
    }

    private Map<String, Double> values(Metric metric, List<PsiFile> files) {
        return values(metric, new AnalysisScope(getProject()), files);
    }

    private Map<String, Double> values(Metric metric, AnalysisScope scope, List<PsiFile> files) {
        return KotlinFixtures.calculateInBackground(getProject(), scope, List.of(metric), files).get(metric);
    }

    public void testEachWhenThatGoesThroughTheCasesOfASealedClassCounts() {
        final List<PsiFile> files = List.of(kotlin("K", SHAPES + """
                fun area(s: Shape): Int = when (s) { is Circle -> s.r; is Square -> s.side; Empty -> 0 }
                fun name(s: Shape?): String = when (s) { is Circle -> "c"; else -> "?" }
                fun empty(s: Shape): Boolean = when (s) { Empty -> true; else -> false }
                fun bound(s: Shape): Int = when (val t = s) { is Square -> t.side; else -> 0 }
                fun guarded(s: Shape): Int = when (s) { is Circle if s.r > 0 -> 1; else -> 0 }
                fun nothing(s: Shape): Int = when (s) { else -> 0 }
                fun same(s: Shape, t: Shape): Int = when (s) { t -> 1; else -> 0 }
                fun any(x: Any): Int = when (x) { is Circle -> 1; else -> 0 }
                fun noSubject(s: Shape): Int = when { s is Circle -> 1; else -> 0 }
                fun nested(s: Shape, t: Shape): Int = when (s) { is Circle -> when (t) { is Square -> 1; else -> 2 }; else -> 0 }
                """));
        // area, name (with else, nullable), empty (an object), bound (the subject variable), guarded and the two of
        // nested; not one with only else, one that compares with a value, one over Any or one without subject; the
        // subclasses are not sealed and have no value
        assertEquals(Map.of("p.Shape", 7.0), values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, files));
    }

    public void testEnumsAndSealedInterfacesOfKotlinAndJava() {
        final PsiFile level = myFixture.addFileToProject("j/p/Level.java", "package p; public enum Level { LOW, HIGH }");
        final PsiFile route = myFixture.addFileToProject("j/p/Route.java",
                "package p; public sealed interface Route permits Home {}");
        final PsiFile home = myFixture.addFileToProject("j/p/Home.java", "package p; public final class Home implements Route {}");
        final PsiFile plain = myFixture.addFileToProject("j/p/Plain.java", "package p; public class Plain {}");
        final List<PsiFile> files = List.of(level, route, home, plain, kotlin("K", """
                enum class Color { RED, GREEN }
                sealed interface Event
                class Click(val x: Int) : Event
                object Close : Event
                interface Plainly
                fun paint(c: Color): Int = when (c) { Color.RED -> 1; Color.GREEN -> 2 }
                fun favourite(c: Color, f: Color): Int = when (c) { f -> 1; else -> 0 }
                fun handle(e: Event): Int = when (e) { is Click -> e.x; Close -> 0 }
                fun low(l: Level): Int = when (l) { Level.LOW -> 1; else -> 2 }
                fun go(r: Route): Int = when (r) { is Home -> 1; else -> 0 }
                """));
        // a Java type has a value, a class or interface that is neither sealed nor an enum has none
        assertEquals(Map.of("p.Color", 1.0, "p.Level", 1.0), values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, files));
        assertEquals(Map.of("p.Event", 1.0, "p.Route", 1.0), values(KotlinMetrics.INTERFACE_WHEN_OVER_TYPE, files));
    }

    public void testTheCompilerTellsTheTypeOfItAndOfASmartCast() {
        final List<PsiFile> files = List.of(kotlin("K", SHAPES + """
                fun viaIt(s: Shape): Int = s.let { when (it) { is Circle -> 1; else -> 0 } }
                fun smart(x: Any): Int = if (x is Shape) when (x) { is Circle -> 1; else -> 0 } else -1
                fun call(): Int = when (make()) { is Square -> 1; else -> 0 }
                fun make(): Shape = Empty
                """));
        assertEquals(Map.of("p.Shape", 3.0), values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, files));
    }

    // An entry without its condition yet, while the code is written: the others of the file go on counting
    public void testAWhenHalfWrittenLeavesTheOthersCounting() {
        final List<PsiFile> files = new ArrayList<>(List.of(kotlin("Shapes", SHAPES)));
        for (final String broken : List.of("-> 1", "val -> 1", "Empty, -> 1", "?: -> 1")) {
            final int number = files.size();
            files.add(kotlin("K" + number, """
                    fun empty%d(s: Shape): Boolean = when (s) { Empty -> true; else -> false }
                    fun half%d(x: Any): Int = when (x) { %s }
                    """.formatted(number, number, broken)));
        }
        assertEquals(Map.of("p.Shape", 4.0), values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, files));
        // the rule of the cases reads the same code when the compiler does not answer, and a subject without its value
        files.add(kotlin("K" + files.size(), "fun noValue(): Int = when (val s) { is Circle -> 1; else -> 0 }"));
        final Runnable restore = KotlinTypes.replaceSubjectRule(KotlinWhenCases::subjectClass);
        try {
            assertEquals(Map.of("p.Shape", 5.0), values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, files));
        } finally {
            restore.run();
        }
    }

    public void testOnlyTheWhenOfTheFilesOfTheScopeCount() {
        final PsiFile shapes = kotlin("Shapes", SHAPES + "fun area(s: Shape): Int = when (s) { is Circle -> s.r; else -> 0 }");
        final PsiFile other = myFixture.addFileToProject("d" + dirs + "/p/Other.kt", """
                package p
                fun other(s: Shape): Int = when (s) { is Square -> s.side; else -> 0 }
                fun more(s: Shape): Int = when (s) { Empty -> 0; else -> 1 }
                """);
        assertEquals(Map.of("p.Shape", 3.0),
                values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, List.of(shapes, other)));
        // a run over the file of the sealed class only, as one over the files changed since a branch would be
        final List<PsiFile> partial = List.of(shapes);
        assertEquals(Map.of("p.Shape", 1.0), values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, scopeOf(partial), partial));
    }

    public void testTheRuleOfTheCasesAnswersWhenTheCompilerDoesNot() {
        final List<PsiFile> files = List.of(kotlin("K", SHAPES + """
                enum class Color { RED, GREEN }
                sealed class Expr
                sealed class Binary : Expr()
                class Add : Binary()
                class Num : Expr()
                fun area(s: Shape): Int = when (s) { is Circle -> s.r; else -> 0 }
                fun viaIt(s: Shape): Int = s.let { when (it) { is Square -> 1; else -> 0 } }
                fun any(x: Any): Int = when (x) { is Circle -> 1; else -> 0 }
                fun paint(c: Color): Int = when (c) { Color.RED -> 1; else -> 2 }
                fun eval(e: Expr): Int = e.let { when (it) { is Add -> 1; is Num -> 2; else -> 0 } }
                fun binary(e: Expr): Int = e.let { when (it) { is Add -> 1; else -> 0 } }
                """));
        final Runnable restore = KotlinTypes.replaceSubjectRule(KotlinWhenCases::subjectClass);
        try {
            // the written type, or the cases: Square is a Shape, Add and Num share Expr, and Add alone gives its
            // nearest sealed supertype; a subject written as Any is not a Shape
            assertEquals(Map.of("p.Shape", 2.0, "p.Color", 1.0, "p.Expr", 1.0, "p.Binary", 1.0),
                    values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, files));
        } finally {
            restore.run();
        }
    }

    // The compiler can overflow the stack on a deep expression of a function where anything is resolved
    // (KotlinCohesionTest), so the deep expression has no candidate and the walk goes through it, while the `when`
    // of the same file is resolved
    public void testAHugeExpressionDoesNotOverflowTheStack() {
        final List<PsiFile> files = List.of(kotlin("K", SHAPES
                + "fun huge(a: Boolean) = a" + " || a".repeat(1_999) + "\n"
                + "fun area(s: Shape): Int = when (s) { is Circle -> s.r; else -> 0 }"));
        assertEquals(Map.of("p.Shape", 1.0), values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, files));
    }

    // The real risk: the compiler builds the whole function of a candidate, here one with an expression 2000 levels
    // deep, and may overflow the stack. Whether it does depends on the size of the stack, the JIT, the version of the
    // compiler and what the suite ran before, so both outcomes pass: the run ends, and either the compiler overflows,
    // the file counts nothing and the failure is logged once, or it does not and the file counts its two `when`. The
    // `when` of the other file counts in both. A failure made certain is testAFileOnWhichTheCompilerFailsCountsNothing
    public void testAWhenInTheFunctionOfAHugeExpressionDoesNotStopTheRun() {
        final PsiFile risky = kotlin("Risky", SHAPES
                + "fun risky(s: Shape, a: Boolean): Int = if (a" + " || a".repeat(1_999)
                + ") when (s) { is Circle -> 1; else -> 0 } else 0\n"
                + "fun area(s: Shape): Int = when (s) { is Square -> s.side; else -> 0 }");
        final PsiFile other = myFixture.addFileToProject("d" + dirs + "/p/Other.kt", """
                package p
                fun other(s: Shape): Int = when (s) { Empty -> 0; else -> 1 }
                """);
        final AtomicReference<Map<String, Double>> counted = new AtomicReference<>();
        final LoggedErrors.Logged logged = LoggedErrors.capture(
                () -> counted.set(values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, List.of(risky, other))));
        assertTrue(logged.errors().toString(), logged.errors().size() <= 1);
        if (logged.errors().isEmpty()) {
            assertEquals(Map.of("p.Shape", 3.0), counted.get());
        } else {
            assertEquals(Map.of("p.Shape", 1.0), counted.get());
            assertTrue(logged.errors().getFirst(), logged.errors().getFirst().endsWith("Risky.kt"));
            // the compiler may wrap the overflow in an exception of its own
            assertTrue(String.valueOf(logged.errorCauses().getFirst()),
                    causedByStackOverflow(logged.errorCauses().getFirst()));
        }
    }

    private static boolean causedByStackOverflow(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof StackOverflowError) {
                return true;
            }
        }
        return false;
    }

    // A failure of the compiler on one file, made certain: that file counts nothing, the failure is logged once with
    // its file, and the other files keep their counts
    public void testAFileOnWhichTheCompilerFailsCountsNothing() {
        final PsiFile broken = kotlin("Broken", SHAPES + """
                fun broken(s: Shape): Int = when (s) { is Circle -> 1; else -> 0 }
                fun area(s: Shape): Int = when (s) { is Square -> s.side; else -> 0 }
                """);
        final PsiFile other = myFixture.addFileToProject("d" + dirs + "/p/Other.kt", """
                package p
                fun other(s: Shape): Int = when (s) { Empty -> 0; else -> 1 }
                fun more(s: Shape): Int = when (s) { is Circle -> 0; else -> 1 }
                """);
        final Runnable restore = KotlinTypes.replaceSubjectRule(expression -> {
            if (expression.getContainingKtFile().getName().equals("Broken.kt")) {
                throw new IllegalStateException("the compiler failed");
            }
            return KotlinWhenCases.subjectClass(expression);
        });
        try {
            final LoggedErrors.Logged logged = LoggedErrors.capture(() -> assertEquals(Map.of("p.Shape", 2.0),
                    values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, List.of(broken, other))));
            assertEquals(1, logged.errors().size());
            assertTrue(logged.errors().getFirst(), logged.errors().getFirst().endsWith("Broken.kt"));
            assertTrue(logged.errorCauses().getFirst() instanceof IllegalStateException);
        } finally {
            restore.run();
        }
    }

    // the class and the interface metrics of one run share the input, built once: each candidate is resolved once
    public void testTheClassAndInterfaceMetricsOfOneRunBuildTheInputOnce() {
        final List<PsiFile> files = List.of(kotlin("K", SHAPES + """
                sealed interface Event
                object Close : Event
                fun area(s: Shape): Int = when (s) { is Circle -> s.r; else -> 0 }
                fun handle(e: Event): Int = when (e) { Close -> 0 }
                """));
        final AtomicInteger asked = new AtomicInteger();
        final Runnable restore = KotlinTypes.replaceSubjectRule(expression -> {
            asked.incrementAndGet();
            return KotlinWhenCases.subjectClass(expression);
        });
        try {
            final Map<Metric, Map<String, Double>> values = KotlinFixtures.calculateInBackground(getProject(),
                    new AnalysisScope(getProject()),
                    List.of(KotlinMetrics.CLASS_WHEN_OVER_TYPE, KotlinMetrics.INTERFACE_WHEN_OVER_TYPE), files);
            assertEquals(Map.of("p.Shape", 1.0), values.get(KotlinMetrics.CLASS_WHEN_OVER_TYPE));
            assertEquals(Map.of("p.Event", 1.0), values.get(KotlinMetrics.INTERFACE_WHEN_OVER_TYPE));
            assertEquals(2, asked.get());
        } finally {
            restore.run();
        }
    }

    // A Java getter gives a platform type (`Kind!`), whose class is that of its bounds
    public void testAWhenOverTheValueOfAJavaGetterCounts() {
        final PsiFile level = myFixture.addFileToProject("j/p/Level.java", "package p; public enum Level { LOW, HIGH }");
        final PsiFile route = myFixture.addFileToProject("j/p/Route.java",
                "package p; public sealed interface Route permits Home {}");
        final PsiFile home = myFixture.addFileToProject("j/p/Home.java", "package p; public final class Home implements Route {}");
        final PsiFile task = myFixture.addFileToProject("j/p/Task.java", """
                package p;
                public class Task {
                    public Level getLevel() { return Level.LOW; }
                    public Route route() { return new Home(); }
                }""");
        final List<PsiFile> files = List.of(level, route, home, task, kotlin("K", """
                fun low(t: Task): Int = when (t.level) { Level.LOW -> 1; else -> 2 }
                fun go(t: Task): Int = when (t.route()) { is Home -> 1; else -> 0 }
                fun bound(t: Task): Int = when (val l = t.getLevel()) { Level.HIGH -> 1; else -> l.ordinal }
                """));
        assertEquals(Map.of("p.Level", 2.0), values(KotlinMetrics.CLASS_WHEN_OVER_TYPE, files));
        assertEquals(Map.of("p.Route", 1.0), values(KotlinMetrics.INTERFACE_WHEN_OVER_TYPE, files));
    }
}
