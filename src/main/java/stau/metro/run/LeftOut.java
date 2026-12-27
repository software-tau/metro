package stau.metro.run;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// Why a run of the history is not beside the run shown, in the Summary, in Evolution... or among those to compare
/// with. The first three are of what decides the values besides the code: joined, they would show as changes of it.
/// [MeasurementTexts] says them.
public enum LeftOut {
    /// Another version of the plugin measured it, which can give other values to the same code
    OTHER_VERSION,
    /// The project excluded other code from the metrics ([MetricsRun#hasOtherExcludedCodeThan])
    OTHER_EXCLUDED_CODE,
    /// Other measurement options were on ([MetricsRun#optionsOnlyInOneOf])
    OTHER_OPTIONS,
    /// It does not have the values of all the metrics that the run shown is judged by, or some of them failed
    OTHER_METRICS,
    /// Its file cannot be read
    UNREADABLE,
    /// It was made after the run shown
    LATER;

    /// Why the values of two runs of one scope and profile can differ although the code is the same.
    ///
    /// @return the first reason; `null` if both were measured in the same way
    public static @Nullable LeftOut between(@NotNull MetricsRun run, @NotNull MetricsRun other) {
        if (run.hasOtherVersionThan(other)) {
            return OTHER_VERSION;
        }
        if (run.hasOtherExcludedCodeThan(other)) {
            return OTHER_EXCLUDED_CODE;
        }
        return run.optionsOnlyInOneOf(other).isEmpty() ? null : OTHER_OPTIONS;
    }
}
