package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiClass;
import stau.metro.core.Metric;
import stau.metro.core.MethodMeasure;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.psi.MethodSignatures;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.InterruptedMetric;
import stau.metro.testutil.TestMetric;
import stau.metro.testutil.WriteInterruption;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/// A write action that comes while a step of a run is in progress interrupts it, and the step runs again: only the
/// attempt that completes publishes values and changes the state of an accumulator.
public class MetricsRunnerWriteActionTest extends MetricsRunnerTestCase {

    // The value of the interrupted attempt was reported under the old name: it is not posted. The value posted is that
    // of the attempt that completed, the last one: the second, or a later one if another write action cancelled one
    public void testAMeasureInterruptedByARenameReportsOnlyTheNewName() {
        final PsiClass aClass = myFixture.addClass("class A { void before() { } }");
        final AtomicInteger attempts = new AtomicInteger();
        final WriteInterruption rename = WriteInterruption.of(getProject(),
                () -> aClass.getMethods()[0].setName("after"));
        final TestMetric renamed = formProbe("Renamed", MetricLevel.METHOD,
                () -> (MethodMeasure) (method, context, out) -> {
                    out.value(attempts.incrementAndGet());
                    rename.interruptUntilDone();
                });

        final MetricsRun run = calculateInBackground(profile(renamed), new AnalysisScope(getProject()));

        assertTrue(rename.isDone());
        final String after = MethodSignatures.of(aClass.getMethods()[0]);
        assertTrue(after, after.contains("after"));
        assertEquals(List.of(after), List.of(run.getResults(MetricLevel.METHOD).getMeasuredObjects()));
        assertTrue(String.valueOf(attempts.get()), attempts.get() >= 2);
        assertEquals((double) attempts.get(), value(run, MetricLevel.METHOD, renamed, after));
    }

    // Accumulators of each kind of state (counts per row, ratios per row, a set of packages, the factors and their
    // finish) interrupted at every step, before and after their work, give the values of a run without writes
    public void testInterruptedAccumulatorsGiveTheValuesOfARunWithoutWrites() {
        myFixture.addClass("package p; public class A { private int a; public int b() { return a; } }");
        myFixture.addClass("package p; public class B extends A { public int b() { return 2; } }");
        myFixture.addClass("package q; /** Doc. */ public interface I { int i(); }");
        myFixture.addClass("package q; class C implements I { public int i() { return new p.B().b(); } }");
        final List<Metric> metrics = List.of(ProjectMetrics.NUM_CLASSES, ProjectMetrics.NUM_PACKAGES,
                ProjectMetrics.COMMENT_RATIO, ProjectMetrics.ATTRIBUTE_HIDING_FACTOR,
                ProjectMetrics.METHOD_HIDING_FACTOR, ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                ProjectMetrics.POLYMORPHISM_FACTOR, ProjectMetrics.COUPLING_FACTOR);
        final MetricsRun plain = calculateInBackground(profile(metrics.toArray(new Metric[0])),
                new AnalysisScope(getProject()));
        final Map<InterruptedMetric.Point, AtomicInteger> interruptions = InterruptedMetric.newCounts();
        final Metric[] interrupted = metrics.stream()
                .map(metric -> new InterruptedMetric(metric, getProject(), interruptions))
                .toArray(Metric[]::new);

        final MetricsRun withWrites = calculateInBackground(profile(interrupted), new AnalysisScope(getProject()));

        // the computation of the wrapped metric files its values under that metric
        for (Metric metric : metrics) {
            final MetricsResult.Fraction expected =
                    plain.getResults(MetricLevel.PROJECT).getFractionForMetric(metric, "project");
            assertNotNull(metric.getId(), expected);
            assertEquals(metric.getId(), expected,
                    withWrites.getResults(MetricLevel.PROJECT).getFractionForMetric(metric, "project"));
        }
        assertEquals(2 * metrics.size(), interruptions.get(InterruptedMetric.Point.START).get());
        assertEquals(2 * metrics.size(), interruptions.get(InterruptedMetric.Point.FIRST_FILE).get());
        assertEquals(2 * metrics.size(), interruptions.get(InterruptedMetric.Point.FINISH).get());
    }
}
