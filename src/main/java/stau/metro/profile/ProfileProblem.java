package stau.metro.profile;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// Something in the XML of a profile that was not read as it is written, such as a typo in a file written by hand: the
/// profile works without it, so whoever judges with the profile must say so ([MetricsProfile#getProblems]).
///
/// @param kind      what is wrong
/// @param metricId  the `metricId` of the element, empty if it has none
/// @param attribute the attribute, empty for [Kind#UNKNOWN_METRIC]
/// @param value     the value of the attribute, empty when it is not what is wrong
public record ProfileProblem(@NotNull Kind kind, @NonNls @NotNull String metricId, @NonNls @NotNull String attribute,
                             @NonNls @NotNull String value) {

    public enum Kind {
        /// No provider offers the metric: a typo, a metric of a newer version or one of a plugin that is not loaded.
        UNKNOWN_METRIC,
        /// The metric does not say whether it is enabled, and so is not.
        NO_ENABLED,
        /// An attribute that a metric does not have.
        UNKNOWN_ATTRIBUTE,
        /// A value that is not one of its attribute: the metric is off, or the threshold that of the catalog.
        INVALID_VALUE
    }

    /// The problem in the language of the plugin.
    public @NotNull @Nls String text() {
        return switch (kind) {
            case UNKNOWN_METRIC -> MetroBundle.message("profile.problem.unknown-metric", metricId);
            case NO_ENABLED -> MetroBundle.message("profile.problem.no-enabled", metricId, attribute);
            case UNKNOWN_ATTRIBUTE -> MetroBundle.message("profile.problem.unknown-attribute", metricId, attribute);
            case INVALID_VALUE -> MetroBundle.message("profile.problem.invalid-value", metricId, attribute, value);
        };
    }
}
