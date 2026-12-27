package stau.metro.ui.file;

import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import org.jetbrains.annotations.NotNull;
import stau.metro.ai.PromptCopy;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;
import stau.metro.i18n.MetroBundle;

import javax.swing.JComponent;
import java.awt.event.MouseEvent;

/// What explains a value in the tabs Current File and My Changes, and what asks for help with its element.
final class ValueDetails {

    private ValueDetails() {
    }

    /// Opens what the click on a row of the metrics asks for: the help of the metric with one on its name, and with one
    /// on the value, or a double click anywhere, the same as Enter ([#open]).
    static void clicked(@NotNull FileMetrics metrics, @NotNull MeasuredElement element, @NotNull MetricList list,
                        @NotNull MouseEvent event) {
        final LiveValue value = list.getSelectedValue();
        final MetricList.Link link = list.linkAt(event.getPoint());
        if (value == null) {
            return;
        }
        if (event.getClickCount() == 1 && link == MetricList.Link.NAME) {
            metrics.explain(element, value.metric());
        } else if (event.getClickCount() == 1 && link == MetricList.Link.VALUE
                || event.getClickCount() == 2 && link == null) {
            open(metrics, element, value, list);
        }
    }

    /// Opens what adds up to the value or, if its metric is not told in parts, the help of the metric: what Enter on its
    /// row does.
    ///
    /// @param where the list to open it by, under its selected row
    static void open(@NotNull FileMetrics metrics, @NotNull MeasuredElement element, @NotNull LiveValue value,
                     @NotNull JComponent where) {
        metrics.openValue(element, value, JBPopupFactory.getInstance().guessBestPopupLocation(where));
    }

    /// Adds to a menu what adds up to the value, if its metric is told in parts, and the help of the metric.
    static void addTo(@NotNull DefaultActionGroup menu, @NotNull FileMetrics metrics, @NotNull MeasuredElement element,
                      @NotNull LiveValue value, @NotNull JComponent where) {
        final String name = value.metric().getDisplayName();
        if (MetricBreakdown.supports(value.metric())) {
            menu.add(new RowAction(MetroBundle.message("breakdown.action.metric", name), () -> true,
                    () -> open(metrics, element, value, where)));
        }
        menu.add(new RowAction(MetroBundle.message("ui.explanation.open-action.metric", name), () -> true,
                () -> metrics.explain(element, value.metric())));
    }

    /// Adds to a menu the prompt that asks an AI assistant to improve the element.
    static void addPromptTo(@NotNull DefaultActionGroup menu, @NotNull FileMetrics metrics,
                            @NotNull MeasuredElement element, @NotNull JComponent where) {
        menu.add(new RowAction(MetroBundle.message("ai.copy.action"), () -> true,
                () -> metrics.copyPrompt(element, () -> PromptCopy.under(where))));
    }
}
