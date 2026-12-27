package stau.metro.editor;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.core.Metric;
import stau.metro.help.ThresholdTexts;
import stau.metro.hotspots.Crossing;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;

/// The value of a metric for an element of a file as the code is now ([FileMetrics]), and what the thresholds and the
/// accepted values of the project say of it: the same as the hints and the inspection.
///
/// @param assessment how the value compares with the thresholds; [Assessment#NONE] for a metric that the profile does
///                   not judge
/// @param acceptance what the project accepted for the metric of the element, or `null`; it may be at a better value
/// @param accepted   whether the acceptance covers the value, which is then not reported
public record LiveValue(@NotNull Metric metric, double value, @NotNull Assessment assessment,
                        @Nullable Acceptance acceptance, boolean accepted) {

    /// Whether the value is beyond a threshold and not accepted: what the inspection reports.
    public boolean isBeyond() {
        return assessment.severity().isProblem() && !accepted;
    }

    /// Whether the profile judges the metric.
    public boolean isJudged() {
        return !assessment.limits().isEmpty();
    }

    /// The threshold that the value goes beyond and by how much, accepted or not; `null` if it goes beyond none.
    public @Nullable Crossing crossing() {
        final Limit crossed = assessment.crossed();
        return crossed == null ? null
                : new Crossing(metric, value, crossed, assessment.severity(), Crossing.excess(value, crossed));
    }

    /// What the metric measures, in one sentence of plain text; `null` if the catalog does not have it.
    public @Nullable @Nls String summary() {
        return EditorTexts.summary(metric);
    }

    /// The value as the results show it.
    public @NotNull @Nls String shown() {
        return MetricValueFormat.formatInText(metric, value);
    }

    /// The value and what the thresholds say of it, as a problem of the inspection words it: "23: beyond the error
    /// threshold (> 20)".
    public @NotNull @Nls String sentence() {
        return ThresholdTexts.valueSentence(metric, value, assessment);
    }
}
