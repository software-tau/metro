package stau.metro.testutil;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Runs every given metric over a whole project and prints every value, for the golden tests.
 */
public final class GoldenRun {

    private GoldenRun() {
    }

    public static MetricsRun calculateAll(Project project, List<Metric> metrics) {
        return BackgroundRun.calculate(project, new AnalysisScope(project),
                BackgroundRun.enabledProfile("golden", metrics), 120_000);
    }

    /**
     * One line per value, {@code level, metric id, measured object, numerator, denominator}, sorted, with a final
     * newline.
     */
    public static String lines(MetricsRun run) {
        final List<String> lines = new ArrayList<>();
        for (MetricLevel level : MetricLevel.values()) {
            final MetricsResult result = run.getResults(level);
            for (Metric metric : result.getMetrics()) {
                for (String measured : result.getMeasuredObjects()) {
                    final MetricsResult.Fraction fraction = result.getFractionForMetric(metric, measured);
                    if (fraction != null) {
                        lines.add(String.join("\t", level.exportName(), metric.getId(), measured,
                                Double.toString(fraction.numerator()), Double.toString(fraction.denominator())));
                    }
                }
            }
        }
        lines.sort(Comparator.naturalOrder());
        return String.join("\n", lines) + "\n";
    }
}
