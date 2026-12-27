package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.KeepPopupOnPerform;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbAwareToggleAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;

import javax.swing.*;
import java.awt.*;
import java.util.function.IntConsumer;

/**
 * The menu of a column of a results table, from the header or a cell, with the mouse or with Show Context Menu on the
 * lead cell. Hide Column, the Columns submenu and Reset Layout change the layout of the table, which is saved.
 * Evolution... and Explain This Metric need a metric column, and Charts... and Evolution... an IDE with
 * charts ({@link ChartsProvider}), Evolution... also a run with a total, a mean or a selected row to follow; Show on
 * Map, a level whose elements have code. The sort items, and Worst First, are on every column, so that the keyboard can
 * sort too.
 * On the name column, Charts... opens those of the first metric column that has them.
 * In a comparison a metric column also offers Sort by Change and Sort by Relative Change.
 */
final class ColumnMenu {
    private ColumnMenu() {
    }

    /** The menu of a column from its header: {@link #create(Project, JTable, int, String)} for no row */
    static @NotNull DefaultActionGroup create(@NotNull Project project, @NotNull JTable table, int viewColumn) {
        return create(project, table, viewColumn, null);
    }

    /**
     * The items act on the column wherever it is when they run, and do nothing if it is gone: the columns may change
     * while the menu is open, as when another view of the same profile hides one.
     *
     * @param element the key of the row of the cell the menu is opened on, whose value Explain This Metric shows; null
     *                from the header
     */
    static @NotNull DefaultActionGroup create(@NotNull Project project, @NotNull JTable table, int viewColumn,
                                              @Nullable String element) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final int modelColumn = table.convertColumnIndexToModel(viewColumn);
        final String id = model.getColumnId(modelColumn);
        final DefaultActionGroup menu = new DefaultActionGroup();
        final ChartsProvider charts = ChartsProvider.getInstance();
        final String charted = charts == null || !model.isElementColumn(modelColumn)
                ? null : ShowChartsAction.columnWithCharts(charts, table);
        if (charted != null) {
            menu.add(new ShowChartsAction(project, table, charted, charts));
            menu.addSeparator();
        }
        if (!model.isElementColumn(modelColumn)) {
            if (charts != null && ShowChartsAction.isAvailable(charts, model, modelColumn)) {
                menu.add(new ShowChartsAction(project, table, id, charts));
            }
            if (charts != null && table instanceof ResultsTable results
                    && ShowEvolutionAction.isAvailable(results, modelColumn)) {
                menu.add(new ShowEvolutionAction(project, results, id, charts));
            }
            if (table instanceof ResultsTable results && results.showOnMap() != null) {
                final Metric metric = model.getMetricForColumn(modelColumn).getMetric();
                menu.add(DumbAwareAction.create(MetroBundle.message("map.show"),
                        event -> results.showOnMap().accept(metric)));
            }
            menu.add(new ShowExplanationAction(project, table, id, element));
            if (menu.getChildrenCount() > 0) {
                menu.addSeparator();
            }
        }
        menu.add(columnAction("column.sort.ascending", table, id, column -> sort(table, column, true)));
        menu.add(columnAction("column.sort.descending", table, id, column -> sort(table, column, false)));
        if (!model.isElementColumn(modelColumn) && model.hasSnapshot()) {
            menu.add(columnAction("column.sort.change", table, id, column -> sortByChange(table, column, false)));
            menu.add(columnAction("column.sort.relative-change", table, id,
                    column -> sortByChange(table, column, true)));
        }
        menu.add(DumbAwareAction.create(MetroBundle.message("column.sort.worst.first"), e -> sortWorstFirst(table)));
        menu.addSeparator();
        if (!model.isElementColumn(modelColumn)) {
            menu.add(columnAction("column.hide", table, id,
                    column -> ((MetricTableModel) table.getModel()).setColumnHidden(id, true)));
        }
        final DefaultActionGroup columns = columns(table, false);
        columns.setPopup(true);
        columns.getTemplatePresentation().setText(MetroBundle.message("column.columns"));
        menu.add(columns);
        menu.add(resetLayoutAction(table));
        return menu;
    }

    /**
     * The items that show or hide the column of each metric of the table, hidden or not, in the order of the columns
     *
     * @param withReset whether Reset Layout follows them
     */
    static @NotNull DefaultActionGroup columns(@NotNull JTable table, boolean withReset) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final DefaultActionGroup group = new DefaultActionGroup();
        for (MetricInstance instance : model.getMetricInstances()) {
            group.add(new ToggleColumnAction(model, instance.getMetric()));
        }
        if (withReset) {
            group.addSeparator();
            group.add(resetLayoutAction(table));
        }
        return group;
    }

    /** Forgets the sort, the order and widths of the columns and the hidden columns saved for the table */
    private static AnAction resetLayoutAction(@NotNull JTable table) {
        return DumbAwareAction.create(MetroBundle.message("column.reset-layout"),
                e -> ((MetricTableModel) table.getModel()).resetLayout());
    }

    // A check box item of a metric: whether its column is shown. The menu stays open to show or hide several.
    private static final class ToggleColumnAction extends DumbAwareToggleAction {

        private final MetricTableModel model;
        private final String id;

        ToggleColumnAction(@NotNull MetricTableModel model, @NotNull Metric metric) {
            super();
            this.model = model;
            this.id = metric.getId();
            // The names of metrics are not mnemonics
            getTemplatePresentation().setText(metric.getDisplayName() + " (" + metric.getAbbreviation() + ")", false);
            getTemplatePresentation().setKeepPopupOnPerform(KeepPopupOnPerform.Always);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public boolean isSelected(@NotNull AnActionEvent e) {
            return !model.isColumnHidden(id);
        }

        @Override
        public void setSelected(@NotNull AnActionEvent e, boolean state) {
            model.setColumnHidden(id, !state);
        }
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

    /** Sorts by the change of the values of the column in the comparison, worst first, as {@link #sort} sorts */
    static void sortByChange(@NotNull JTable table, int viewColumn, boolean relative) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        model.sortByChange(table.convertColumnIndexToModel(viewColumn), relative);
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

    // An item that acts on the column of an id, given where it is in the table when the item runs
    private static AnAction columnAction(@PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key, JTable table,
                                         String id, IntConsumer action) {
        return DumbAwareAction.create(MetroBundle.message(key), e -> {
            final int modelColumn = ((MetricTableModel) table.getModel()).columnOf(id);
            if (modelColumn >= 0) {
                action.accept(table.convertColumnIndexToView(modelColumn));
            }
        });
    }
}
