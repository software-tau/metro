package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import java.awt.*;

/**
 * The menu of a column of a results table, from the header or a cell, with the mouse or with Show Context Menu on the
 * lead cell. Charts... and Learn More... need a metric column, and Charts... an IDE with charts
 * ({@link ChartsProvider}); the sort items, and Worst First, are on every column, so that the keyboard can sort too.
 */
final class ColumnMenu {
    private ColumnMenu() {
    }

    /**
     * @param viewColumn the column, already selected by the caller: ShowChartsAction and ShowExplanationAction read the
     *                   selected column when they run
     */
    static @NotNull DefaultActionGroup create(@NotNull Project project, @NotNull JTable table, int viewColumn) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final int modelColumn = table.convertColumnIndexToModel(viewColumn);
        final DefaultActionGroup menu = new DefaultActionGroup();
        if (!model.isElementColumn(modelColumn)) {
            final ChartsProvider charts = ChartsProvider.getInstance();
            if (charts != null && ShowChartsAction.isAvailable(charts, model, modelColumn)) {
                menu.add(new ShowChartsAction(project, table, charts));
            }
            menu.add(new ShowExplanationAction(project, table));
            if (menu.getChildrenCount() > 0) {
                menu.addSeparator();
            }
        }
        menu.add(sortAction("column.sort.ascending", table, viewColumn, true));
        menu.add(sortAction("column.sort.descending", table, viewColumn, false));
        menu.add(DumbAwareAction.create(MetroBundle.message("column.sort.worst.first"), e -> sortWorstFirst(table)));
        return menu;
    }

    /**
     * Shows a menu of the results as a popup menu of the platform, which marks the selected item as the keyboard and
     * the mouse move (a plain {@code JPopupMenu} with {@code JMenuItem}s does not)
     */
    static void show(@NotNull ActionGroup menu, @NotNull Component invoker, int x, int y) {
        ActionManager.getInstance().createActionPopupMenu(ActionPlaces.POPUP, menu).getComponent().show(invoker, x, y);
    }

    /** Sorts as a click on the header does and keeps the column selected */
    static void sort(@NotNull JTable table, int viewColumn, boolean ascending) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        model.changeSort(table.convertColumnIndexToModel(viewColumn), ascending);
        table.getTableHeader().repaint();
        table.setColumnSelectionInterval(viewColumn, viewColumn);
        table.repaint();
    }

    /** Goes back to the default order, worst first, as {@link #sort} does with a column */
    static void sortWorstFirst(@NotNull JTable table) {
        ((MetricTableModel) table.getModel()).sortWorstFirst();
        table.getTableHeader().repaint();
        table.repaint();
    }

    private static AnAction sortAction(String key, JTable table, int viewColumn, boolean ascending) {
        return DumbAwareAction.create(MetroBundle.message(key), e -> sort(table, viewColumn, ascending));
    }
}
