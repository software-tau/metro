package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.psi.PsiManager;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.GoldenRun;
import stau.metro.testutil.LoggedErrors;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;

/// Guard of the error "Non-idempotent computation" of the Kotlin plugin (see "Pendientes heredados" of the design of
/// batch 4): the platform logs it, at random, when a call to a member that arrives through two supertypes, one of
/// Kotlin and one of Java, resolves differently in two threads. The values never moved because of it. The test runs
/// the metrics that resolve or search several times, collects that error instead of failing on it, and fails on any
/// other error and on any value that changes between runs.
public class KotlinTwoSupertypesTest extends MetricTestCase {

    private static final List<Metric> METRICS = List.of(MethodMetrics.NUM_TIMES_CALLED, ClassMetrics.NUM_DEPENDENCIES,
            ClassMetrics.RESPONSE_FOR_CLASS, MethodMetrics.NUM_OVERRIDES, MethodMetrics.NUM_IMPLEMENTATIONS);

    private static final int RUNS = 5;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        myFixture.addFileToProject("probe/JCloseable.java",
                "package probe;\npublic interface JCloseable { void close(); }\n");
        myFixture.addFileToProject("r/Src.kt", """
                package r
                interface KSink { fun close() }
                interface KBuffered : KSink, probe.JCloseable
                abstract class KBoth : KSink, probe.JCloseable
                class Impl : KBuffered { override fun close() {} }
                class Both : KBoth() { override fun close() {} }
                """);
        for (int i = 0; i < 10; i++) {
            myFixture.addFileToProject("r/U" + i + ".kt", """
                    package r
                    class U%d(val b: KBuffered, val k: KBoth, val x: Impl) {
                        fun m() { b.close(); k.close(); x.close() }
                        fun n(list: List<KBuffered>, j: probe.JCloseable, s: KSink) { list.forEach { it.close() }; j.close(); s.close() }
                    }
                    """.formatted(i));
        }
    }

    // dropPsiCaches also increments the modification count, which invalidates the cached values that depend on it
    private void invalidate() {
        WriteCommandAction.runWriteCommandAction(getProject(), () -> {
            PsiManager.getInstance(getProject()).dropPsiCaches();
        });
    }

    private static String value(String lines, String level, Metric metric, String key) {
        final String prefix = level + "\t" + metric.getId() + "\t" + key + "\t";
        for (final String line : lines.split("\n")) {
            if (line.startsWith(prefix)) {
                return line.substring(prefix.length());
            }
        }
        return null;
    }

    public void testTheValuesDoNotChangeWhateverThePlatformLogs() {
        String first = null;
        for (int i = 0; i < RUNS; i++) {
            invalidate();
            final String[] lines = new String[1];
            final List<String> errors = new ArrayList<>(LoggedErrors.loggedErrors(() -> {
                final MetricsRun run = BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                        BackgroundRun.enabledProfile("guard", METRICS), 300_000);
                lines[0] = GoldenRun.lines(run);
            }));
            for (final String error : errors) {
                assertTrue("run " + i + ": an error other than the known one: " + error,
                        error.contains("Non-idempotent computation"));
            }
            assertNotNull(lines[0]);
            if (first == null) {
                first = lines[0];
            } else {
                assertEquals("run " + i + " gives other values than the first", first, lines[0]);
            }
        }

        final Metric called = MethodMetrics.NUM_TIMES_CALLED;
        assertEquals("40.0\t1.0", value(first, "Method", called, "probe.JCloseable.close()"));
        assertEquals("40.0\t1.0", value(first, "Method", called, "r.KSink.close()"));
        assertEquals("60.0\t1.0", value(first, "Method", called, "r.Impl.close()"));
        assertEquals("50.0\t1.0", value(first, "Method", called, "r.Both.close()"));
        final Metric implementations = MethodMetrics.NUM_IMPLEMENTATIONS;
        assertEquals("2.0\t1.0", value(first, "Method", implementations, "r.KSink.close()"));
        assertEquals("2.0\t1.0", value(first, "Method", implementations, "probe.JCloseable.close()"));
    }
}
