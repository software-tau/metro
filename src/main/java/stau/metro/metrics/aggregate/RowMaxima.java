package stau.metro.metrics.aggregate;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.metrics.MaximaByKey;
import stau.metro.metrics.StagedSet;
import stau.metro.metrics.Staging;

/**
 * The highest value per row of the level of a metric (see {@link RowsOf}). Rows work as in {@link RowCounts}: a row
 * exists only because the calculator created it with {@link #addRows} or {@link #addProjectRow}, and exactly the rows
 * created are posted, each with its highest value (0 if nothing was offered). {@link #offer} never creates a row:
 * offering to a row that was not created is a programming error. The rows and the values are part of the staged state
 * of the accumulator ({@link Staging}).
 */
public final class RowMaxima {

    private final Metric metric;
    private final StagedSet<Object> rows;
    private final MaximaByKey<Object> maxima;

    public RowMaxima(Metric metric, Staging staging) {
        this.metric = metric;
        this.rows = staging.set();
        this.maxima = staging.maxima();
    }

    /** Creates the rows of the element that do not exist yet; an element without rows creates none. */
    public void addRows(PsiElement e) {
        for (final Object row : RowsOf.of(metric, e)) {
            rows.add(row);
        }
    }

    /** Creates the project's single row. Only for a project metric. */
    public void addProjectRow(Project project) {
        if (metric.getLevel() != MetricLevel.PROJECT) {
            throw new IllegalStateException(
                    "Only the project level has a row without an element: " + metric.getLevel());
        }
        rows.add(project);
    }

    /** Offers a value to the rows of the element, which must have been created with {@link #addRows}. */
    public void offer(PsiElement e, int value) {
        for (final Object row : RowsOf.of(metric, e)) {
            assert rows.contains(row) : "row not created: " + row;
            maxima.offer(row, value);
        }
    }

    public void postAll(ResultSink sink) {
        for (final Object row : rows) {
            sink.record(metric, row, maxima.get(row));
        }
    }
}
