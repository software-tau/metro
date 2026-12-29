package stau.metro.ui.results;

import com.intellij.openapi.project.Project;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.BreakdownPopup;
import stau.metro.breakdown.BreakdownRequest;
import stau.metro.breakdown.CyclePopup;
import stau.metro.breakdown.CycleRequest;
import stau.metro.help.RowContext;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsRun;
import stau.metro.ui.help.ExplanationDialog;

import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/// The numbers of a results table that are links: a click on one shows what it comes from ([BreakdownPopup]) or, for the
/// metric Cyclic Dependencies, the cycle that it counts ([CyclePopup]). Only those of the metrics that have that detail,
/// above 0 and in results that know the code: not in those read from a file.
final class ValueLinks {

    private final ResultsTable table;
    // The cell whose number is under the mouse; -1 for none
    private int hoveredRow = -1;
    private int hoveredColumn = -1;

    ValueLinks(@NotNull ResultsTable table) {
        this.table = table;
        final MouseAdapter hover = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                final boolean link = isLinkAt(e.getPoint());
                hover(link ? table.rowAtPoint(e.getPoint()) : -1, link ? table.columnAtPoint(e.getPoint()) : -1);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover(-1, -1);
            }
        };
        table.addMouseListener(hover);
        table.addMouseMotionListener(hover);
    }

    private void hover(int row, int column) {
        if (row == hoveredRow && column == hoveredColumn) {
            return;
        }
        table.repaint(table.getCellRect(hoveredRow, hoveredColumn, true));
        hoveredRow = row;
        hoveredColumn = column;
        table.repaint(table.getCellRect(row, column, true));
        table.setCursor(row < 0 ? null : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    /// @param project whose help of the metric the popup opens
    /// @param row     of the view, as the column
    /// @param column  of the view
    /// @return the cycles that the number of the cell counts; `null` if there are none to show
    @Nullable CycleRequest cycleAt(@Nullable Project project, int row, int column) {
        final Cell cell = cellAt(row, column);
        return cell == null ? null : CycleRequest.of(table.run(), cell.metric().getMetric(), cell.element(),
                value -> explain(project, cell, value));
    }

    /// As [#cycleAt], of what the number of the cell comes from.
    @Nullable BreakdownRequest breakdownAt(@Nullable Project project, int row, int column) {
        final Cell cell = cellAt(row, column);
        final MetricsRun run = table.run();
        return cell == null || run == null ? null : BreakdownRequest.ofRow(run, cell.metric().getMetric(),
                cell.element(), detail -> explain(project, cell, detail.value()));
    }

    // The value of an element, and the model that has it
    private record Cell(MetricTableModel model, String element, MetricInstance metric) {
    }

    private @Nullable Cell cellAt(int row, int column) {
        if (row < 0 || column < 0 || !(table.getModel() instanceof MetricTableModel model)) {
            return null;
        }
        final String element = model.getMeasuredObjectAtRow(row);   // the model sorts itself: view row == model row
        final int modelColumn = table.convertColumnIndexToModel(column);
        return element == null || model.isElementColumn(modelColumn)
                ? null : new Cell(model, element, model.getMetricForColumn(modelColumn));
    }

    private static void explain(@Nullable Project project, Cell cell, double value) {
        new ExplanationDialog(project).show(cell.metric(), RowContext.of(cell.metric(), cell.element(), value),
                cell.model()::thresholdsOf);
    }

    /// Whether the number of the cell is a link.
    boolean isLink(int row, int column) {
        return hintOf(row, column) != null;
    }

    /// What a click on the number of the cell does, for its tooltip; `null` if it is not a link.
    @Nullable @Nls String hintOf(int row, int column) {
        if (cycleAt(null, row, column) != null) {
            return MetroBundle.message("cycle.hint");
        }
        return breakdownAt(null, row, column) == null ? null : MetroBundle.message("breakdown.hint");
    }

    // On the number, or its icon, and not on the rest of the cell, where a click only selects the row
    private boolean isLinkAt(Point point) {
        final int row = table.rowAtPoint(point);
        final int column = table.columnAtPoint(point);
        if (!isLink(row, column)) {
            return false;
        }
        final Rectangle cell = table.getCellRect(row, column, false);
        final int width = table.prepareRenderer(table.getCellRenderer(row, column), row, column).getPreferredSize().width;
        return cell.x + cell.width - point.x <= width;
    }

    /// Shows what the number comes from if the click is on a link.
    ///
    /// @return whether it is, so that the click does nothing else
    boolean click(@NotNull Project project, @NotNull MouseEvent event) {
        final int changesSelection = InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;
        if (event.getButton() != MouseEvent.BUTTON1 || event.isPopupTrigger()
                || (event.getModifiersEx() & changesSelection) != 0 || !isLinkAt(event.getPoint())) {
            return false;
        }
        final int row = table.rowAtPoint(event.getPoint());
        final int column = table.columnAtPoint(event.getPoint());
        final Rectangle cell = table.getCellRect(row, column, false);
        final RelativePoint below = new RelativePoint(table, new Point(cell.x, cell.y + cell.height));
        final CycleRequest cycle = cycleAt(project, row, column);
        final BreakdownRequest breakdown = breakdownAt(project, row, column);
        if (cycle != null) {
            CyclePopup.show(project, cycle, below);
        } else if (breakdown != null) {
            BreakdownPopup.show(project, breakdown, below);
        }
        return true;
    }

    /// How the number of a cell looks: as a link if it is one, underlined with the mouse on it. A selected one keeps the
    /// color of the selection.
    @NotNull SimpleTextAttributes look(@NotNull SimpleTextAttributes usual, boolean selected, int row, int column) {
        if (!isLink(row, column)) {
            return usual;
        }
        final SimpleTextAttributes link = selected ? usual
                : usual.derive(-1, JBUI.CurrentTheme.Link.Foreground.ENABLED, null, null);
        return underlined(link, row, column);
    }

    /// The same text, underlined if the mouse is on the link of the cell.
    @NotNull SimpleTextAttributes underlined(@NotNull SimpleTextAttributes usual, int row, int column) {
        return row == hoveredRow && column == hoveredColumn
                ? usual.derive(usual.getStyle() | SimpleTextAttributes.STYLE_UNDERLINE, null, null, null) : usual;
    }
}
