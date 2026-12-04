package stau.metro.ui.thresholds;

import org.jetbrains.annotations.NotNull;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;

import java.util.Collection;
import java.util.List;

/// How many of the elements of a run a set of limits flags: the values that cross a warning limit and the ones that
/// cross an error limit, out of all the values. An element beyond an error limit that lies further out than the
/// warning limit is in both counts.
///
/// @param total       the elements with a value
/// @param warning     the elements whose value crosses a limit of the warning level
/// @param error       the elements whose value crosses a limit of the error level
/// @param hasWarning  whether there is a limit of the warning level at all
/// @param hasError    whether there is a limit of the error level at all
record ThresholdCounts(int total, int warning, int error, boolean hasWarning, boolean hasError) {

    /// @param limits the effective limits of the metric, in the units of its values
    /// @param values the values of the elements; a `null` or `NaN` is an element without value
    static @NotNull ThresholdCounts of(@NotNull List<Limit> limits, @NotNull Collection<Double> values) {
        final List<Limit> warnings = limits.stream().filter(limit -> limit.level() == ThresholdLevel.WARNING).toList();
        final List<Limit> errors = limits.stream().filter(limit -> limit.level() == ThresholdLevel.ERROR).toList();
        int total = 0;
        int warning = 0;
        int error = 0;
        for (Double value : values) {
            if (value == null || value.isNaN()) {
                continue;
            }
            total++;
            if (crosses(warnings, value)) {
                warning++;
            }
            if (crosses(errors, value)) {
                error++;
            }
        }
        return new ThresholdCounts(total, warning, error, !warnings.isEmpty(), !errors.isEmpty());
    }

    private static boolean crosses(List<Limit> limits, double value) {
        for (Limit limit : limits) {
            if (limit.side().isCrossedBy(value, limit.value())) {
                return true;
            }
        }
        return false;
    }
}
