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
 * Counts per row of the level of a metric (see {@link RowsOf}). A row exists only because the calculator created it with {@link #addRows} or
 * {@link #addProjectRow}, and exactly the rows created are posted, each with its count (0 if nothing was added).
 * {@link #add} never creates a row: adding to a row that was not created is a programming error.
 */
public final class RowCounts {

    private final Metric metric;
    private final Set<Object> rows = new LinkedHashSet<>();
    private final CountsByKey<Object> counts = new CountsByKey<>();

    public RowCounts(Metric metric) {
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

    /** Adds to the rows of the element, which must have been created with {@link #addRows}. */
    public void add(PsiElement e, int amount) {
        for (final Object row : RowsOf.of(metric, e)) {
            assert rows.contains(row) : "row not created: " + row;
            counts.add(row, amount);
        }
    }

    public void postAll(ResultSink sink) {
        for (final Object row : rows) {
            sink.record(metric, row, counts.get(row));
        }
    }
}
