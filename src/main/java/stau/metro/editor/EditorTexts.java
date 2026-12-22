package stau.metro.editor;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.core.Metric;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;

import java.util.List;

/// The texts of the hints and of the problems, in the language of the plugin. Values and limits are formatted as in
/// the results table; a crossing reads as in the Summary tab (`v(G) 12 > warning 10`).
final class EditorTexts {

    private EditorTexts() {
    }

    /// One metric of a hint: `v(G) 4`, or `v(G) 12 > warning 10` when the value goes beyond a threshold.
    static @NotNull @Nls String hintPart(@NotNull Metric metric, double value, @NotNull Assessment assessment) {
        final String shown = MetricValueFormat.format(metric, value);
        final Limit crossed = assessment.crossed();
        if (crossed == null) {
            return MetroBundle.message("editor.hint.value", metric.getAbbreviation(), shown);
        }
        return MetroBundle.message(assessment.severity() == Severity.ERROR ? "editor.hint.error" : "editor.hint.warning",
                metric.getAbbreviation(), shown, crossed.side().operator(),
                ThresholdTexts.formatLimit(metric, crossed.value()));
    }

    /// The text of a hint: its parts joined.
    static @NotNull @Nls String hint(@NotNull List<String> parts) {
        return join(parts);
    }

    /// One metric of the tooltip of a hint, by its full name: `Cyclomatic Complexity 12, beyond the warning threshold
    /// > 10`.
    static @NotNull @Nls String tooltipPart(@NotNull Metric metric, double value, @NotNull Assessment assessment) {
        final String shown = MetricValueFormat.format(metric, value);
        final Limit crossed = assessment.crossed();
        if (crossed == null) {
            return MetroBundle.message("editor.hint.tooltip.value", metric.getDisplayName(), shown);
        }
        return MetroBundle.message(
                assessment.severity() == Severity.ERROR ? "editor.hint.tooltip.error" : "editor.hint.tooltip.warning",
                metric.getDisplayName(), shown, crossed.side().operator(),
                ThresholdTexts.formatLimit(metric, crossed.value()));
    }

    /// The tooltip of a hint: its parts joined, with the profile whose thresholds it uses.
    static @NotNull @Nls String tooltip(@NotNull List<String> parts, @Nullable String profileName) {
        return profileName == null
                ? MetroBundle.message("editor.hint.tooltip.no-profile", join(parts))
                : MetroBundle.message("editor.hint.tooltip", profileName, join(parts));
    }

    /// The description of a problem: `Cyclomatic Complexity is 23: beyond the error threshold (> 20)`; for the
    /// initialization of a class (the `<init>` row of a Kotlin class), `Cyclomatic Complexity of the initialization of
    /// the class is 23: beyond the error threshold (> 20)`. A value that was accepted goes on with `; accepted` and the
    /// reason, if it has one, and one worse than accepted with `; accepted at 21`.
    ///
    /// @param acceptance the acceptance of the metric of the element, or `null`
    /// @param accepted   whether it covers the value
    static @NotNull @Nls String problem(@NotNull Metric metric, double value, @NotNull Limit crossed,
                                        @NotNull Severity severity, boolean initialization,
                                        @Nullable Acceptance acceptance, boolean accepted) {
        final boolean error = severity == Severity.ERROR;
        final String key = initialization
                ? error ? "inspection.threshold.problem.init.error" : "inspection.threshold.problem.init.warning"
                : error ? "inspection.threshold.problem.error" : "inspection.threshold.problem.warning";
        final String problem = MetroBundle.message(key,
                metric.getDisplayName(), MetricValueFormat.format(metric, value), crossed.side().operator(),
                ThresholdTexts.formatLimit(metric, crossed.value()));
        if (acceptance == null) {
            return problem;
        }
        if (!accepted) {
            return MetroBundle.message("inspection.threshold.problem.over.accepted", problem,
                    MetricValueFormat.format(metric, acceptance.value()));
        }
        return acceptance.reason() == null
                ? MetroBundle.message("inspection.threshold.problem.accepted", problem)
                : MetroBundle.message("inspection.threshold.problem.accepted.reason", problem, acceptance.reason());
    }

    private static @Nls String join(List<String> parts) {
        return parts.stream().reduce((first, second) -> MetroBundle.message("summary.joined", first, second))
                .orElse("");
    }
}
