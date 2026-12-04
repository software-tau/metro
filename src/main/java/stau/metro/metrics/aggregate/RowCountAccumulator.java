package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RowTally;
import stau.metro.core.RunContext;
import stau.metro.metrics.VisitingAccumulator;

/// A [VisitingAccumulator] that adds up counts per row of the level of its metric, in [#counts]: it creates the
/// project's row at the start when the metric is a project metric and posts every row at the end. The subclass
/// creates the other rows ([RowCounts#addRows]) and adds to them.
public abstract class RowCountAccumulator extends VisitingAccumulator {

    protected final RowCounts counts;

    private final RowTally tally = new RowTally() {
        @Override
        public void addRows(@NotNull PsiElement element) {
            counts.addRows(element);
        }

        @Override
        public void add(@NotNull PsiElement element, int amount) {
            counts.add(element, amount);
        }

        @Override
        public void addDenominator(@NotNull PsiElement element, int amount) {
            throw new UnsupportedOperationException("Not a ratio metric: " + metric.getId());
        }
    };

    protected RowCountAccumulator(Metric metric) {
        super(metric);
        this.counts = new RowCounts(metric, staging);
    }

    /// The rows of [#counts], for a contribution of a language.
    @Override
    protected final @NotNull RowTally tally() {
        return tally;
    }

    @Override
    public void start(@NotNull RunContext context) {
        super.start(context);
        if (metric.getLevel() == MetricLevel.PROJECT) {
            counts.addProjectRow(context.getProject());
        }
    }

    @Override
    public final void finish(@NotNull ResultSink sink) {
        counts.postAll(sink);
    }
}
