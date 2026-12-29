package stau.metro.breakdown;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import stau.metro.breakdown.MetricGroups.Row;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/// Checks the classes that a run keeps as coupled to each one against the values that it gives.
public final class KeptCouplings {

    public static final List<Metric> METRICS = List.of(ClassMetrics.COUPLING_BETWEEN_OBJECTS,
            ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS, InterfaceMetrics.COUPLING_BETWEEN_OBJECTS);

    private KeptCouplings() {
    }

    public static @NotNull MetricsRun calculate(@NotNull Project project, @NotNull AnalysisScope scope) {
        return BackgroundRun.calculate(project, scope, BackgroundRun.enabledProfile("couplings", METRICS), 120_000);
    }

    /// Runs the three metrics over the scope and checks every value: its groups have as many classes as it says, and each
    /// one has the code that makes the dependency.
    public static void check(@NotNull Project project, @NotNull AnalysisScope scope) {
        final MetricsRun run = calculate(project, scope);
        for (final Metric metric : METRICS) {
            final MetricsResult results = run.getResults(metric.getLevel());
            for (final Map.Entry<String, Double> value : results.getValuesByElement(metric).entrySet()) {
                final String what = metric.getId() + " of " + value.getKey();
                final BreakdownRequest request = BreakdownRequest.ofRow(run, metric, value.getKey(), detail -> {
                });
                if (value.getValue() == 0) {
                    assertNull(what, request);
                    continue;
                }
                assertNotNull(what, request);
                final MetricGroups groups = BreakdownTestSupport.inBackground(
                        () -> (MetricGroups) request.detailOf((PsiElement) request.element().get()));
                assertEquals(what, value.getValue(), groups.value(), 0);
                assertEquals(what, value.getValue(), groups.rows().stream().mapToInt(Row::amount).sum(), 0);
                for (final Row group : groups.rows()) {
                    for (final Row aClass : group.rows()) {
                        assertFalse(what + ": no code of " + aClass,
                                BreakdownTestSupport.inBackground(() -> aClass.later().get()).isEmpty());
                    }
                }
            }
        }
    }
}
