package stau.metro.ui.results;

import com.intellij.ui.components.ActionLink;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.ui.LiteralText;

import java.util.List;

/// Says above the tabs, while a comparison is on, what the results are compared with and from when, beside the links
/// that leave only the changed rows in the tables and that end the comparison. When both sides have the same values it
/// says so, as the tables then look as they do without a comparison.
final class ComparisonNotice {

    /// Where the results compared with come from.
    ///
    /// @param file the name of the snapshot file, null for the other kinds
    record Origin(@NotNull Kind kind, @Nullable String file) {

        /// The latest run of the history before the one shown.
        static final Origin PREVIOUS_RUN = new Origin(Kind.PREVIOUS_RUN, null);
        /// A run of the history that the user chose.
        static final Origin EARLIER_RUN = new Origin(Kind.EARLIER_RUN, null);
        /// The results that the view showed before Recalculate and Compare.
        static final Origin RECALCULATED = new Origin(Kind.RECALCULATED, null);
        /// Earlier results of which nothing else is known.
        static final Origin UNKNOWN = new Origin(Kind.UNKNOWN, null);

        static @NotNull Origin snapshot(@NotNull String file) {
            return new Origin(Kind.SNAPSHOT, file);
        }

        /// @return where they come from once the view shows a newer run than the one they were compared with first
        @NotNull Origin afterAnotherRun() {
            return switch (kind) {
                case PREVIOUS_RUN, RECALCULATED -> EARLIER_RUN;
                case EARLIER_RUN, SNAPSHOT, UNKNOWN -> this;
            };
        }

        private @Nls String text() {
            return switch (kind) {
                case PREVIOUS_RUN -> MetroBundle.message("ui.compare.notice.previous-run");
                case EARLIER_RUN -> MetroBundle.message("ui.compare.notice.earlier-run");
                case RECALCULATED -> MetroBundle.message("ui.compare.notice.recalculated");
                case SNAPSHOT -> MetroBundle.message("ui.compare.notice.snapshot", file);
                case UNKNOWN -> MetroBundle.message("ui.compare.notice.results");
            };
        }
    }

    enum Kind {
        PREVIOUS_RUN, EARLIER_RUN, RECALCULATED, SNAPSHOT, UNKNOWN
    }

    private final NoticeStrip strip = new NoticeStrip();
    private final ActionLink onlyChanged;
    private final ActionLink dismiss;

    /// @param toggleOnlyChanged leaves in the tables only the changed rows, or every row again
    /// @param endComparison     shows the results alone again
    ComparisonNotice(@NotNull Runnable toggleOnlyChanged, @NotNull Runnable endComparison) {
        onlyChanged = strip.addLink(toggleOnlyChanged);
        dismiss = strip.addLink(endComparison);
    }

    @NotNull NoticeStrip getComponent() {
        return strip;
    }

    /// Follows the comparison that the tables show now, in the language of the plugin.
    ///
    /// @param comparedWith the results compared with, null without a comparison
    /// @param shown        the results shown, whose moment tells whether that of the others needs its seconds
    /// @param changed      whether some value of the results is another one there
    /// @param changedOnly  whether the tables show only the changed rows
    void refresh(@Nullable MetricsRun comparedWith, @Nullable MetricsRun shown, @NotNull Origin origin,
                 boolean changed, boolean changedOnly) {
        if (comparedWith == null) {
            strip.beSilent();
            return;
        }
        final String compared = comparedWith.getTimestamp() == null
                ? MetroBundle.message("ui.compare.notice.undated", origin.text())
                : MetroBundle.message("ui.compare.notice", origin.text(),
                comparedWith.getTimestamp().toShortDisplayString(shown == null ? null : shown.getTimestamp()));
        onlyChanged.setText(MetroBundle.message(changedOnly ? "ui.compare.notice.show-unchanged"
                : "ui.only-changed.action"));
        LiteralText.setToolTip(onlyChanged, changedOnly ? null : MetroBundle.message("ui.only-changed.hint"));
        onlyChanged.setVisible(changed || changedOnly);
        dismiss.setText(MetroBundle.message("ui.compare.dismiss-action"));
        LiteralText.setToolTip(dismiss, MetroBundle.message("ui.compare.dismiss-hint"));
        strip.say(false, List.of(MetroBundle.message(changed ? "ui.compare.notice.worse" : "ui.compare.notice.no-change",
                compared)));
    }

    // For tests: what it says, null without a comparison
    @Nullable String text() {
        return strip.hasToSay() ? strip.lines().getFirst() : null;
    }

    // For tests
    @NotNull ActionLink getOnlyChangedLink() {
        return onlyChanged;
    }

    // For tests
    @NotNull ActionLink getDismissLink() {
        return dismiss;
    }
}
