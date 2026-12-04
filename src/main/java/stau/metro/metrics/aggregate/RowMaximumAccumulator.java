package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RowTally;
import stau.metro.core.RunContext;
import stau.metro.metrics.VisitingAccumulator;

/// A [VisitingAccumulator] that keeps the highest value per row of the level of its metric, in [#maxima]: it creates
/// the project's row at the start when the metric is a project metric and posts every row at the end. The subclass
/// creates the other rows ([RowMaxima#addRows]) and offers values to them. For a contribution of a language, `add`
/// offers the amount.
public abstract class RowMaximumAccumulator extends VisitingAccumulator {

    protected final RowMaxima maxima;

    private final RowTally tally = new RowTally() {
        @Override
        public void addRows(@NotNull PsiElement element) {
            maxima.addRows(element);
        }

        @Override
        public void add(@NotNull PsiElement element, int amount) {
            maxima.offer(element, amount);
        }

        @Override
        public void addDenominator(@NotNull PsiElement element, int amount) {
            throw new UnsupportedOperationException("Not a ratio metric: " + metric.getId());
        }
    };

    protected RowMaximumAccumulator(Metric metric) {
        super(metric);
        this.maxima = new RowMaxima(metric, staging);
    }

    /// The rows of [#maxima], for a contribution of a language.
    @Override
    protected final @NotNull RowTally tally() {
        return tally;
    }

    @Override
    public void start(@NotNull RunContext context) {
        super.start(context);
        if (metric.getLevel() == MetricLevel.PROJECT) {
            maxima.addProjectRow(context.getProject());
        }
    }

    @Override
    public final void finish(@NotNull ResultSink sink) {
        maxima.postAll(sink);
    }
}
