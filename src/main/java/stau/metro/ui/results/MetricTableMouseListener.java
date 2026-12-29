package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.Project;
import com.intellij.ui.PopupHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.BreakdownItems;
import stau.metro.breakdown.CycleItems;
import stau.metro.core.Metric;
import stau.metro.hotspots.Crossing;
import stau.metro.profile.MetricInstance;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;

/// The mouse on the cells of a results table: a double click opens the element of the row, a click on a number that is a
/// link shows what it comes from ([ValueLinks]), and the popup menu offers the actions of the column under the mouse, and
/// Accept... and Remove Acceptance for the value of the cell (or, on the name column, for every value of the row) beyond
/// a threshold, and Exclude Package from Metrics.
class MetricTableMouseListener extends PopupHandler {

    private final Project project;
    private final ResultsTable table;
    private final @Nullable AcceptanceActions acceptances;

    MetricTableMouseListener(final Project project, final ResultsTable table) {
        this(project, table, null);
    }

    MetricTableMouseListener(final Project project, final ResultsTable table,
                             final @Nullable AcceptanceActions acceptances) {
        this.project = project;
        this.table = table;
        this.acceptances = acceptances;
    }

    @Override
    public void mouseClicked(final MouseEvent e) {
        // the second click of a double click too: the first one opened the popup, which this one closes
        if (table.valueLinks().click(project, e)) {
            return;
        }
        if (e.getButton() != MouseEvent.BUTTON1 || e.getClickCount() != 2 || e.isPopupTrigger()) {
            return;
        }
        final int row = table.rowAtPoint(e.getPoint());
        if (row >= 0) {
            table.open(row, true);
        }
    }

    @Override
    public void invokePopup(final Component component, final int x, final int y) {
        final Point point = new Point(x, y);
        final int row = table.rowAtPoint(point);
        final int column = table.columnAtPoint(point);
        if (row < 0 || column < 0) {
            return;
        }
        if (!table.isRowSelected(row)) {
            table.setRowSelectionInterval(row, row);
        }
        table.setColumnSelectionInterval(column, column);
        ColumnMenu.show(menu(row, column), component, x, y);
    }

    /// The menu of a cell: Jump to Source, Copy, Copy as Markdown, the acceptance items and Exclude Package from Metrics
    /// for a row of an element, then the menu of the column, whose Explain This Metric shows the value of the cell.
    @NotNull DefaultActionGroup menu(final int row, final int column) {
        final DefaultActionGroup menu = new DefaultActionGroup();
        menu.add(new JumpToSourceAction());
        menu.addSeparator();
        menu.add(CopyAction.create(table));
        menu.add(CopyAsMarkdownAction.selection(table));
        addAcceptanceItems(menu, row, column);
        // the model sorts itself: view row == model row
        final String element = table.getModel() instanceof MetricTableModel model
                ? model.getMeasuredObjectAtRow(row) : null;
        if (element != null && table.getModel() instanceof MetricTableModel model) {
            menu.addAll(ExcludePackageAction.of(project, model.level(), model.getResults(), element));
        }
        addBreakdown(menu, row, column);
        menu.addAll(ColumnMenu.create(project, table, column, element).getChildActionsOrStubs());
        return menu;
    }

    // What adds up to the value of the cell, or the cycle that it counts, above the help of its metric
    private void addBreakdown(final DefaultActionGroup menu, final int row, final int column) {
        menu.addAll(BreakdownItems.ofCell(table.valueLinks().breakdownAt(project, row, column)));
        menu.addAll(CycleItems.of(table.valueLinks().cycleAt(project, row, column)));
    }

    private void addAcceptanceItems(final DefaultActionGroup menu, final int row, final int column) {
        if (acceptances == null || !acceptances.isAvailable()
                || !(table.getModel() instanceof MetricTableModel model)) {
            return;
        }
        final String element = model.getMeasuredObjectAtRow(row);   // the model sorts itself: view row == model row
        if (element == null) {
            return;   // the Total and the Average
        }
        final int modelColumn = table.convertColumnIndexToModel(column);
        final List<MetricInstance> instances = model.isElementColumn(modelColumn)
                ? Arrays.asList(model.getMetricInstances()) : List.of(model.getMetricForColumn(modelColumn));
        final List<Crossing> crossings = AcceptanceActions.crossings(model.getResults(), element, instances);
        final List<Metric> metrics = instances.stream().map(MetricInstance::getMetric).toList();
        menu.addSeparator();
        menu.addAll(acceptances.items(model.getElementText(row, element), element, crossings, metrics));
    }
}
