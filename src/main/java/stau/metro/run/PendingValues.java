package stau.metro.run;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/// The values that one step of a metric reports, held back until the step completes: the sink that `MetricsRunner`
/// gives a pass, so that a step that a write action interrupts and runs again posts nothing of the interrupted attempt.
/// [#post] hands them to the sink of the run in the order they were reported; [#discard] drops them. It checks nothing
/// itself: a value that the run rejects fails when it is posted.
///
/// Used inside the read action of the step, in the thread of the run. Not thread-safe.
final class PendingValues implements ResultSink {

    // a list that held the values of a large file is not kept for the rest of the run
    private static final int KEPT_CAPACITY = 256;

    private final ResultSink target;
    private List<Consumer<ResultSink>> values = new ArrayList<>();

    PendingValues(@NotNull ResultSink target) {
        this.target = target;
    }

    @Override
    public void record(@NotNull Metric metric, @NotNull Object element, double value) {
        values.add(sink -> sink.record(metric, element, value));
    }

    @Override
    public void record(@NotNull Metric metric, @NotNull Object element, double numerator, double denominator) {
        values.add(sink -> sink.record(metric, element, numerator, denominator));
    }

    @Override
    public void record(@NotNull Metric metric, @NotNull String key, @NotNull PsiElement element,
                       double numerator, double denominator) {
        values.add(sink -> sink.record(metric, key, element, numerator, denominator));
    }

    /// Posts the values to the sink of the run, in order, and forgets them. If the sink rejects one, the exception
    /// reaches the caller and the values after it are not posted.
    void post() {
        try {
            for (final Consumer<ResultSink> value : values) {
                value.accept(target);
            }
        } finally {
            discard();
        }
    }

    /// Drops the values not posted.
    void discard() {
        if (values.size() > KEPT_CAPACITY) {
            values = new ArrayList<>();
        } else {
            values.clear();
        }
    }
}
