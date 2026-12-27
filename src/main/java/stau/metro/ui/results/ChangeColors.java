package stau.metro.ui.results;

import com.intellij.ui.JBColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.Color;

/// The colors of a comparison in the metric tables. The fills are soft, as they only mark which values changed: the
/// severity icons beside them are what is to be seen first. What got worse or better is in the color of the text, which
/// never says it alone: a value that got worse is in bold too, and an arrow says whether it went up or down.
final class ChangeColors {

    static final JBColor CHANGED = new JBColor(0xE3ECFD, 0x26334D);
    static final JBColor NEW = new JBColor(0xE2F3E5, 0x25382B);
    static final JBColor REMOVED = new JBColor(0xEBECF0, 0x393B40);
    static final JBColor WORSE_TEXT = new JBColor(0xB3222C, 0xF28B8B);
    static final JBColor BETTER_TEXT = new JBColor(0x1A7037, 0x7ACB8D);

    /// What a change of a value means, by the direction in which its metric gets worse.
    enum Turn { WORSE, BETTER, NEUTRAL }

    private ChangeColors() {
    }

    /// The color behind a value that is another one in the results it is compared with; `null` without a change.
    static @Nullable Color fill(@Nullable Double current, @Nullable Double previous) {
        if (current == null) {
            return previous == null ? null : REMOVED;
        }
        return previous == null ? NEW : current.equals(previous) ? null : CHANGED;
    }

    /// The color of the text of a value; `null` for the usual one.
    static @Nullable Color text(@NotNull Turn turn) {
        return switch (turn) {
            case WORSE -> WORSE_TEXT;
            case BETTER -> BETTER_TEXT;
            case NEUTRAL -> null;
        };
    }
}
