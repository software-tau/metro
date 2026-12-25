package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.core.RowTally;
import stau.metro.metrics.VisitingAccumulator;

/// A [VisitingAccumulator] that keeps the highest value per row of the level of its metric, in [#maxima], and posts
/// every row at the end. The subclass creates the rows ([RowMaxima#addRows]) and offers values to them. Without
/// anything to compare there is no maximum, so a project metric has no row either until an element creates it, unlike a
/// count, which is 0. For a contribution of a language, `add` offers the amount.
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
    public final void finish(@NotNull ResultSink sink) {
        maxima.postAll(sink);
    }
}
