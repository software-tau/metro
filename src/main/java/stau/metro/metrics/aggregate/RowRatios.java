package stau.metro.metrics.aggregate;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.metrics.CountsByKey;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Numerator and denominator per row of the level of a metric, posted as a ratio. Rows work as in {@link RowCounts}: only
 * the rows created with {@link #addRows} or {@link #addProjectRow} are posted, each with 0 for a part nothing was
 * added to, and {@code addNumerator} and {@code addDenominator} never create a row.
 */
public final class RowRatios {

    private final Metric metric;
    private final Set<Object> rows = new LinkedHashSet<>();
    private final CountsByKey<Object> numerators = new CountsByKey<>();
    private final CountsByKey<Object> denominators = new CountsByKey<>();

    public RowRatios(Metric metric) {
        this.metric = metric;
    }

    /** Creates the rows of the element that do not exist yet; an element without rows creates none. */
    public void addRows(PsiElement e) {
        rows.addAll(RowsOf.of(metric, e));
    }

    /** Creates the project's single row. Only for a project metric. */
    public void addProjectRow(Project project) {
        if (metric.getLevel() != MetricLevel.PROJECT) {
            throw new IllegalStateException(
                    "Only the project level has a row without an element: " + metric.getLevel());
        }
        rows.add(project);
    }

    public void addNumerator(PsiElement e, int amount) {
        for (final Object row : RowsOf.of(metric, e)) {
            assert rows.contains(row) : "row not created: " + row;
            numerators.add(row, amount);
        }
    }

    public void addDenominator(PsiElement e, int amount) {
        for (final Object row : RowsOf.of(metric, e)) {
            assert rows.contains(row) : "row not created: " + row;
            denominators.add(row, amount);
        }
    }

    public void postAll(ResultSink sink) {
        for (final Object row : rows) {
            sink.record(metric, row, numerators.get(row), denominators.get(row));
        }
    }
}
