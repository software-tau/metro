package stau.metro.ui.results;

import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.EmptyTexts;
import stau.metro.ui.LiteralText;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;

/// Says that filters hide rows of the table of a level, beside its field of the filter by name: how many rows are
/// left of how many, in its tooltip which filters hide them, and a link that shows them all. A table left without
/// rows says why where they would be, with the same link. While every row is shown there is nothing to see.
final class HiddenRowsNotice {

    private final ResultsTable table;
    private final ActionListener showAll;
    private final JPanel panel = new JPanel(new BorderLayout(JBUI.scale(8), 0));
    private final JBLabel count = new JBLabel();
    private final ActionLink link;

    /// @param showAll turns off the filters of the table
    HiddenRowsNotice(@NotNull ResultsTable table, @NotNull Runnable showAll) {
        this.table = table;
        this.showAll = event -> showAll.run();
        link = new ActionLink("", this.showAll);
        panel.setBorder(JBUI.Borders.empty(0, 8));
        panel.add(count, BorderLayout.CENTER);
        panel.add(link, BorderLayout.EAST);
        panel.setVisible(false);
    }

    @NotNull JComponent getComponent() {
        return panel;
    }

    // For tests
    @NotNull JBLabel getCount() {
        return count;
    }

    // For tests
    @NotNull ActionLink getLink() {
        return link;
    }

    /// Follows the rows that the table shows now, in the language of the plugin.
    ///
    /// @param acceptedHidden whether "only warnings" leaves out rows because their values are accepted
    void refresh(boolean acceptedHidden) {
        if (!(table.getModel() instanceof MetricTableModel model)) {
            return;
        }
        final int shown = model.getElementRowCount();
        final int all = model.getUnfilteredRowCount();
        final boolean hidden = shown < all;
        panel.setVisible(hidden);
        if (!hidden) {
            EmptyTexts.install(table);
            return;
        }
        final String filters = String.join(" · ", filtersOf(model));
        count.setText(MetroBundle.message("ui.rows.count", NumberTexts.formatCount(shown),
                NumberTexts.formatCount(all)));
        LiteralText.setToolTip(count, List.of(
                MetroBundle.message("ui.rows.hidden", NumberTexts.formatCount(all - shown), filters),
                MetroBundle.message("ui.rows.hidden.totals")));
        link.setText(MetroBundle.message("ui.rows.show-all"));
        if (shown == 0) {
            table.getEmptyText().setText(emptyText(model, filters, acceptedHidden))
                    .appendLine(link.getText(), SimpleTextAttributes.LINK_ATTRIBUTES, showAll);
        } else {
            EmptyTexts.install(table);
        }
    }

    // The filters that hide rows now, by the names that they have in the toolbar
    private static List<String> filtersOf(MetricTableModel model) {
        final List<String> filters = new ArrayList<>(3);
        if (model.getRowCountToFilter() < model.getUnfilteredRowCount()) {
            filters.add(MetroBundle.message("ui.only-exceeding.action"));
        }
        if (model.getElementRowCount() < model.getRowCountToFilter()) {
            if (model.showsOnlyChangedRows()) {
                filters.add(MetroBundle.message("ui.only-changed.action"));
            }
            if (!model.getNameFilterOfRows().isEmpty()) {
                filters.add(MetroBundle.message("ui.rows.filter.name", model.getNameFilterOfRows()));
            }
        }
        return filters;
    }

    // Why there is no row: the filter that hides them, or all of them when they are several
    private static String emptyText(MetricTableModel model, String filters, boolean acceptedHidden) {
        final boolean named = !model.getNameFilterOfRows().isEmpty();
        if (model.getRowCountToFilter() == 0) {
            return MetroBundle.message(acceptedHidden ? "ui.rows.none.exceeding.accepted" : "ui.rows.none.exceeding");
        }
        if (model.getRowCountToFilter() < model.getUnfilteredRowCount() || named && model.showsOnlyChangedRows()) {
            return MetroBundle.message("ui.rows.none.several", filters);
        }
        return named ? MetroBundle.message("ui.rows.none.name", model.getNameFilterOfRows())
                : MetroBundle.message("ui.rows.none.changed");
    }
}
