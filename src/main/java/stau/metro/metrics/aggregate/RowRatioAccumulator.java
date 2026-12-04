package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RowTally;
import stau.metro.core.RunContext;
import stau.metro.metrics.VisitingAccumulator;

/// A [VisitingAccumulator] that adds up ratios per row of the level of its metric, in [#ratios]: it creates the
/// project's row at the start when the metric is a project metric and posts every row at the end. The subclass
/// creates the other rows ([RowRatios#addRows]) and adds to them.
public abstract class RowRatioAccumulator extends VisitingAccumulator {

    protected final RowRatios ratios;

    private final RowTally tally = new RowTally() {
        @Override
        public void addRows(@NotNull PsiElement element) {
            ratios.addRows(element);
        }

        @Override
        public void add(@NotNull PsiElement element, int amount) {
            ratios.addNumerator(element, amount);
        }

        @Override
        public void addDenominator(@NotNull PsiElement element, int amount) {
            ratios.addDenominator(element, amount);
        }
    };

    protected RowRatioAccumulator(Metric metric) {
        super(metric);
        this.ratios = new RowRatios(metric, staging);
    }

    /// The rows of [#ratios], for a contribution of a language.
    @Override
    protected final @NotNull RowTally tally() {
        return tally;
    }

    @Override
    public void start(@NotNull RunContext context) {
        super.start(context);
        if (metric.getLevel() == MetricLevel.PROJECT) {
            ratios.addProjectRow(context.getProject());
        }
    }

    @Override
    public final void finish(@NotNull ResultSink sink) {
        ratios.postAll(sink);
    }
}
