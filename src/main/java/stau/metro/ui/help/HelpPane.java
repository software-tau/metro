package stau.metro.ui.help;

import com.intellij.util.ui.HTMLEditorKitBuilder;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.help.RowContext;
import stau.metro.profile.MetricInstance;

import javax.swing.*;
import javax.swing.text.BadLocationException;
import javax.swing.text.html.HTMLEditorKit;
import java.awt.*;
import java.awt.geom.Rectangle2D;

public final class HelpPane {

    private static final String EMPTY_PAGE = "<html><body></body></html>";
    // The place of the text shown, until the pane is scrolled to it
    private static final Object PENDING_PLACE = new Object();

    private HelpPane() {
    }

    /// Where the reader of a help is. It goes by the caret, which is at the link he followed: that line comes back to
    /// the same height of the pane, also when the pane has another width by then.
    ///
    /// @param caret  the offset of the caret
    /// @param height how far the line of the caret is below the top of the pane, in pixels; negative when the pane is
    ///               scrolled past it
    record Place(int caret, int height) {

        static final Place START = new Place(0, Integer.MAX_VALUE);
    }

    // The platform kit applies the IDE font and colours; setContentType would replace it, so it is not called again.
    public static void configure(@NotNull JEditorPane pane) {
        final HTMLEditorKit kit = new HTMLEditorKitBuilder().build();
        // A title is nearer to what it heads than to what is before it
        kit.getStyleSheet().addRule(
                "h3 { margin-top: " + JBUI.scale(14) + "px; margin-bottom: " + JBUI.scale(3) + "px; }");
        pane.setEditorKit(kit);
        pane.setEditable(false);
        pane.setText(EMPTY_PAGE);
    }

    /// [#configure] for a pane that fills a scroll pane, as the help of a metric: with a margin, so that the text does
    /// not start at the edge.
    public static void configureWithMargin(@NotNull JEditorPane pane) {
        configure(pane);
        pane.setBorder(JBUI.Borders.empty(8, 12));
    }

    public static void clear(@NotNull JEditorPane pane) {
        pane.setText(EMPTY_PAGE);
    }

    /// Shows the help of a metric from its start.
    ///
    /// @param instance the metric as a profile has it: the help shows the thresholds in force there
    /// @param row      the row the help was opened from, or `null` when it was opened from no row
    public static void loadDescription(@NotNull MetricInstance instance, @Nullable RowContext row,
                                       @NotNull JEditorPane pane) {
        show(MetricHelpRenderer.explanation(instance, row), pane);
    }

    /// Shows the help of a metric where the reader left it.
    static void loadDescription(@NotNull MetricInstance instance, @Nullable RowContext row, @NotNull Place place,
                                @NotNull JEditorPane pane) {
        show(MetricHelpRenderer.explanation(instance, row), place, pane);
    }

    /// Shows the help of a metric again where the reader was, as after a change of its thresholds: the text is
    /// replaced and the pane stays scrolled to the same place.
    public static void reloadDescription(@NotNull MetricInstance instance, @Nullable RowContext row,
                                         @NotNull JEditorPane pane) {
        show(MetricHelpRenderer.explanation(instance, row), placeIn(pane, 0), pane);
    }

    /// Shows a help text, as HTML, from its start.
    public static void show(@NotNull String html, @NotNull JEditorPane pane) {
        show(html, Place.START, pane);
    }

    private static void show(String html, Place place, JEditorPane pane) {
        pane.setText(html);
        pane.setCaretPosition(Math.min(place.caret(), pane.getDocument().getLength()));
        // The caret, moved, scrolls to itself in a later event: after it, unless another text is shown by then. A copy
        // of the place tells one text from another shown at the same place
        final Place pending = new Place(place.caret(), place.height());
        pane.putClientProperty(PENDING_PLACE, pending);
        SwingUtilities.invokeLater(() -> {
            if (pane.getClientProperty(PENDING_PLACE) == pending) {
                pane.putClientProperty(PENDING_PLACE, null);
                scrollTo(pending, pane);
            }
        });
    }

    /// Where the reader is in the text of the pane.
    static @NotNull Place placeIn(@NotNull JEditorPane pane) {
        return placeIn(pane, pane.getCaretPosition());
    }

    private static Place placeIn(JEditorPane pane, int caret) {
        if (pane.getClientProperty(PENDING_PLACE) instanceof Place pending) {
            return pending;
        }
        final int top = pane.getParent() instanceof JViewport viewport ? viewport.getViewPosition().y : 0;
        return new Place(caret, lineOf(caret, pane) - top);
    }

    // No further than the text, which may be shorter now
    private static void scrollTo(Place place, JEditorPane pane) {
        if (pane.getParent() instanceof JViewport viewport) {
            final int top = Math.min(lineOf(pane.getCaretPosition(), pane) - place.height(),
                    pane.getHeight() - viewport.getExtentSize().height);
            viewport.setViewPosition(new Point(viewport.getViewPosition().x, Math.max(0, top)));
        }
    }

    // The top of the line of an offset; 0 in a pane without a size, as one not shown yet
    private static int lineOf(int offset, JEditorPane pane) {
        try {
            final Rectangle2D line = pane.modelToView2D(offset);
            return line == null ? 0 : (int) line.getY();
        } catch (BadLocationException e) {
            return 0;
        }
    }
}
