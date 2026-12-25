package stau.metro.help;

import org.jetbrains.annotations.NotNull;
import stau.metro.profile.MetricInstance;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.ThresholdResolver;

/// The row the help of a metric was opened from, which the help shows under its title: the element as its row names
/// it, the value the metric has there and what the thresholds say of that value.
///
/// @param element    the name of the element, as the results show it
/// @param value      the value of the metric for the element
/// @param assessment how the thresholds in force judge the value, as the cell of the value is painted
public record RowContext(@NotNull String element, double value, @NotNull Assessment assessment) {

    /// The row of an element whose value is judged by the thresholds of the instance ([ThresholdResolver#assess]),
    /// as a cell of the results table is.
    public static @NotNull RowContext of(@NotNull MetricInstance instance, @NotNull String element, double value) {
        return new RowContext(element, value, ThresholdResolver.assess(instance, value));
    }
}
