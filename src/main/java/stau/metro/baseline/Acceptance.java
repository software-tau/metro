package stau.metro.baseline;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.XmlText;

/// One metric of one element accepted beyond its thresholds at a value: "this method is complex and we know it".
///
/// @param metricId the stable id of the metric (`method.cc`), which also gives the level of the element
/// @param element  the key of the row of the element, qualified as [stau.metro.run.RowKeys] qualifies it when
///                 elements of several origins share a name
/// @param value    the value accepted, in the units of the computed values (a fraction for ratios)
/// @param reason   why it is accepted, or `null`; never blank, nor with a character that XML does not allow, which a
///                 pasted text can have and would keep the file of the acceptances from being saved
public record Acceptance(@NonNls @NotNull String metricId, @NotNull String element, double value,
                         @Nullable String reason) {

    public Acceptance {
        element = XmlText.of(element);
        reason = reason == null ? null : XmlText.spaced(reason).strip();
        if (reason != null && reason.isEmpty()) {
            reason = null;
        }
    }

    public Acceptance(@NotNull Metric metric, @NotNull String element, double value, @Nullable String reason) {
        this(metric.getId(), element, value, reason);
    }

    /// What an acceptance is found by: the metric and the element.
    public record Key(@NonNls @NotNull String metricId, @NotNull String element) {

        public static @NotNull Key of(@NotNull Metric metric, @NotNull String element) {
            return new Key(metric.getId(), element);
        }
    }

    public @NotNull Key key() {
        return new Key(metricId, element);
    }
}
