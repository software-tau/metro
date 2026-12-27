package stau.metro.breakdown;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.help.RowContext;
import stau.metro.profile.MetricInstance;
import stau.metro.ui.help.ExplanationDialog;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/// What [BreakdownPopup] is asked to show.
///
/// @param metric  a metric that is told in parts ([MetricBreakdown#supports])
/// @param element finds the PSI element whose value it is, or gives `null` if it is gone; called in a background
///                thread, inside a read action
/// @param shown   the value that the user sees where the popup is asked for, if it may be older than the code: the
///                popup says when it is not the value of now; `null` if it cannot be
/// @param about   opens the help of the metric (Explain This Metric); called in the EDT
public record BreakdownRequest(@NotNull Metric metric, @NotNull Supplier<?> element, @Nullable Double shown,
                               @NotNull Consumer<MetricBreakdown> about) {

    /// The value of now, whose help is that of the metric with the element and the thresholds given.
    ///
    /// @param thresholds gives a metric as the profile that judges the value has it
    public static @NotNull BreakdownRequest of(@NotNull Project project, @NotNull Metric metric,
                                               @NotNull Supplier<?> element,
                                               @NotNull Function<Metric, MetricInstance> thresholds) {
        return new BreakdownRequest(metric, element, null, breakdown -> {
            final MetricInstance instance = thresholds.apply(metric);
            new ExplanationDialog(project).show(instance,
                    RowContext.of(instance, breakdown.name(), breakdown.value()), thresholds);
        });
    }

    /// The same request from a place that shows this value.
    public @NotNull BreakdownRequest showing(@Nullable Double value) {
        return new BreakdownRequest(metric, element, value, about);
    }
}
