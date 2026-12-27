package stau.metro.changes;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.editor.LiveValue;
import stau.metro.hotspots.Crossing;
import stau.metro.thresholds.Limit;

import java.util.Objects;

/// The value of a metric for an element after the changes, beside the one that it had before.
///
/// @param after  the value now
/// @param before the value before the changes, or `null` if there was none
/// @param worse  whether it got worse, or is beyond a threshold in a new element; if not, it got better
public record ValueChange(@NotNull LiveValue after, @Nullable LiveValue before, boolean worse) {

    /// Compares two values of a metric, as the project does with the values that it accepts: the one after is worse if it
    /// is beyond a threshold and further that way than the one before was, so that a value within its thresholds never
    /// is. It is better if the one before was beyond a threshold and it is not that far. Two values that look the same
    /// are the same. Whether the project accepts the one after is for who asks to look at.
    ///
    /// @return `null` if it is neither
    static @Nullable ValueChange of(@NotNull LiveValue after, @Nullable LiveValue before) {
        if (before == null) {
            return after.crossing() != null ? new ValueChange(after, null, true) : null;
        }
        if (before.shown().equals(after.shown())) {
            return null;
        }
        final Limit crossed = after.assessment().crossed();
        if (crossed != null && crossed.side().isCrossedBy(after.value(), before.value())) {
            return new ValueChange(after, before, true);
        }
        final Limit had = before.assessment().crossed();
        return had != null && had.side().isCrossedBy(before.value(), after.value())
                ? new ValueChange(after, before, false) : null;
    }

    /// How much it changed, as a share of the threshold that it is beyond now or was before, so that the changes of
    /// several metrics can be told apart; for a value that was not there, how far beyond its threshold it is.
    double size() {
        final Crossing now = Objects.requireNonNullElseGet(after.crossing(), before::crossing);
        return before == null ? now.excess()
                : Math.abs(after.value() - before.value()) / (now.isRelative() ? Math.abs(now.limit().value()) : 1);
    }
}
