package stau.metro.ui.results;

import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.ui.LiteralText;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionListener;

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
        /// The results that the view showed before Recalculate and Compare.
        static final Origin RECALCULATED = new Origin(Kind.RECALCULATED, null);
        /// Earlier results of which nothing else is known.
        static final Origin UNKNOWN = new Origin(Kind.UNKNOWN, null);

        static @NotNull Origin snapshot(@NotNull String file) {
            return new Origin(Kind.SNAPSHOT, file);
        }

        private @Nls String text() {
            return switch (kind) {
                case PREVIOUS_RUN -> MetroBundle.message("ui.compare.notice.previous-run");
                case RECALCULATED -> MetroBundle.message("ui.compare.notice.recalculated");
                case SNAPSHOT -> MetroBundle.message("ui.compare.notice.snapshot", file);
                case UNKNOWN -> MetroBundle.message("ui.compare.notice.results");
            };
        }
    }

    enum Kind {
        PREVIOUS_RUN, RECALCULATED, SNAPSHOT, UNKNOWN
    }

    private final JPanel panel = new JPanel();
    private final JBLabel text = new JBLabel();
    private final ActionLink onlyChanged;
    private final ActionLink dismiss;

    /// @param toggleOnlyChanged leaves in the tables only the changed rows, or every row again
    /// @param endComparison     shows the results alone again
    ComparisonNotice(@NotNull Runnable toggleOnlyChanged, @NotNull Runnable endComparison) {
        onlyChanged = new ActionLink("", (ActionListener) event -> toggleOnlyChanged.run());
        dismiss = new ActionLink("", (ActionListener) event -> endComparison.run());
        panel.setLayout(new BoxLayout(panel, BoxLayout.X_AXIS));
        panel.setBorder(JBUI.Borders.empty(6, 8));
        // Without room for all, as with the long name of a file, the text is cut and the links stay whole
        text.setMinimumSize(new Dimension(0, 0));
        panel.add(text);
        panel.add(Box.createHorizontalStrut(JBUI.scale(12)));
        panel.add(onlyChanged);
        panel.add(Box.createHorizontalStrut(JBUI.scale(12)));
        panel.add(dismiss);
        panel.setVisible(false);
    }

    @NotNull JComponent getComponent() {
        return panel;
    }

    /// Follows the comparison that the tables show now, in the language of the plugin.
    ///
    /// @param comparedWith the results compared with, null without a comparison
    /// @param shown        the results shown, whose moment tells whether that of the others needs its seconds
    /// @param changed      whether some value of the results is another one there
    /// @param changedOnly  whether the tables show only the changed rows
    void refresh(@Nullable MetricsRun comparedWith, @Nullable MetricsRun shown, @NotNull Origin origin,
                 boolean changed, boolean changedOnly) {
        panel.setVisible(comparedWith != null);
        if (comparedWith == null) {
            return;
        }
        final String compared = comparedWith.getTimestamp() == null
                ? MetroBundle.message("ui.compare.notice.undated", origin.text())
                : MetroBundle.message("ui.compare.notice", origin.text(),
                comparedWith.getTimestamp().toShortDisplayString(shown == null ? null : shown.getTimestamp()));
        final String said = MetroBundle.message(changed ? "ui.compare.notice.worse" : "ui.compare.notice.no-change",
                compared);
        text.setText(said);
        LiteralText.setToolTip(text, said);
        onlyChanged.setText(MetroBundle.message(changedOnly ? "ui.compare.notice.show-unchanged"
                : "ui.only-changed.action"));
        LiteralText.setToolTip(onlyChanged, changedOnly ? null : MetroBundle.message("ui.only-changed.hint"));
        onlyChanged.setVisible(changed || changedOnly);
        dismiss.setText(MetroBundle.message("ui.compare.dismiss-action"));
        LiteralText.setToolTip(dismiss, MetroBundle.message("ui.compare.dismiss-hint"));
    }

    // For tests
    @NotNull JBLabel getText() {
        return text;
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
