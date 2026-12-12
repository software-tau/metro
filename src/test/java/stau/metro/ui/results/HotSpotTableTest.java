package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.pom.Navigatable;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.HotSpotFixture;

import javax.swing.*;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class HotSpotTableTest extends BasePlatformTestCase {

    private final List<String> opened = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();

    private HotSpotTable table() {
        return new HotSpotTable((level, element) -> () -> new RecordingNavigatable(level + " " + element),
                (level, element) -> {
                    shown.add(level + " " + element);
                    return true;
                });
    }

    private final class RecordingNavigatable implements Navigatable {
        private final String element;

        RecordingNavigatable(String element) {
            this.element = element;
        }

        @Override
        public void navigate(boolean requestFocus) {
            opened.add(element);
        }

        @Override
        public boolean canNavigate() {
            return true;
        }

        @Override
        public boolean canNavigateToSource() {
            return true;
        }
    }

    private static List<HotSpotGroup> groups() {
        return HotSpotGroups.group(HotSpotFixture.nested(), HotSpotFixture.TYPES);
    }

    private HotSpotTable nested(boolean snapshot) {
        final HotSpotTable table = table();
        table.setSize(800, 400);
        table.show(groups(), snapshot);
        table.doLayout();
        return table;
    }

    private static HotSpotTableModel model(HotSpotTable table) {
        return (HotSpotTableModel) table.getModel();
    }

    private static List<String> rows(HotSpotTable table) {
        final List<String> rows = new ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++) {
            rows.add(model(table).elementAt(row));
        }
        return rows;
    }

    private static int elementColumn(JTable table) {
        return table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
    }

    // A press of the first button, dispatched as the toolkit does: to processMouseEvent and then to the listeners
    private static void press(JTable table, Point point) {
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0,
                point.x, point.y, 1, false, MouseEvent.BUTTON1));
    }

    private static void pressArrow(HotSpotTable table, int row) {
        final Rectangle arrow = Objects.requireNonNull(table.arrowBounds(row));
        press(table, new Point((int) arrow.getCenterX(), (int) arrow.getCenterY()));
    }

    private static void doubleClick(JTable table, int row, int column) {
        final Rectangle cell = table.getCellRect(row, column, true);
        final MouseEvent clicked = new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                (int) cell.getCenterX(), (int) cell.getCenterY(), 2, false, MouseEvent.BUTTON1);
        for (MouseListener listener : table.getMouseListeners()) {
            listener.mouseClicked(clicked);
        }
    }

    private static void key(JTable table, int keyCode) {
        final Object binding = table.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(keyCode, 0));
        assertNotNull("no binding for " + keyCode, binding);
        table.getActionMap().get(binding).actionPerformed(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, null));
    }

    private static JLabel cell(JTable table, int row, int column) {
        return (JLabel) table.getCellRenderer(row, column)
                .getTableCellRendererComponent(table, table.getValueAt(row, column), false, false, row, column);
    }

    private static JLabel element(JTable table, int row) {
        return cell(table, row, elementColumn(table));
    }

    private static String accessibleNameAt(JTable table, int row, int column) {
        return table.getAccessibleContext().getAccessibleTable().getAccessibleAt(row, column).getAccessibleContext()
                .getAccessibleName();
    }

    public void testClassesStartCollapsedWithAnArrow() {
        final HotSpotTable table = nested(false);
        assertEquals(3, table.getRowCount());
        final Rectangle arrow = table.arrowBounds(0);
        assertNotNull(arrow);
        assertTrue(table.getCellRect(0, elementColumn(table), false).contains(arrow));
        assertNull(table.arrowBounds(2));
    }

    public void testAPressOnTheArrowExpandsAndCollapses() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);
        assertEquals(5, table.getRowCount());
        pressArrow(table, 0);
        assertEquals(3, table.getRowCount());
        assertEquals(List.of(), opened);
    }

    public void testAPressOnTheArrowWithAutoscrollOpensNothing() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean autoscroll = config.isAutoscroll();
        try {
            config.setAutoscroll(true);
            final HotSpotTable table = nested(false);
            pressArrow(table, 0);
            new ResultsAutoscroll().scrollToSource(table);
            final long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
            while (System.nanoTime() < end) {
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            }
            assertEquals(List.of(), opened);
        } finally {
            config.setAutoscroll(autoscroll);
        }
    }

    // A press on the arrow that moves a pixel before the release neither selects the row nor lets autoscroll open it
    public void testADragFromTheArrowKeepsTheSelection() {
        final HotSpotTable table = nested(false);
        table.setRowSelectionInterval(1, 1);   // p.Big
        final Rectangle arrow = Objects.requireNonNull(table.arrowBounds(0));
        final int x = (int) arrow.getCenterX();
        final int y = (int) arrow.getCenterY();
        press(table, new Point(x, y));
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(),
                InputEvent.BUTTON1_DOWN_MASK, x + 1, y, 0, false, MouseEvent.NOBUTTON));
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
                x + 1, y, 1, false, MouseEvent.BUTTON1));
        assertEquals(5, table.getRowCount());
        assertEquals("p.Big", model(table).elementAt(table.getSelectedRow()));
        assertTrue(table.isSelectionRestored());
    }

    public void testADoubleClickOnAContextRowOpensItsClass() {
        final HotSpotTable table = nested(false);
        doubleClick(table, 0, elementColumn(table));
        assertEquals(List.of("CLASS p.Util"), opened);
    }

    public void testShowInTableWorksForAContextRow() {
        final HotSpotTable table = nested(false);
        assertTrue(table.showInTable(0));
        assertEquals(List.of("CLASS p.Util"), shown);
    }

    public void testRightExpandsAndLeftCollapsesOrGoesToTheClass() {
        final HotSpotTable table = nested(false);
        table.setRowSelectionInterval(0, 0);
        key(table, KeyEvent.VK_RIGHT);
        assertEquals(5, table.getRowCount());
        assertEquals(0, table.getSelectedRow());

        table.setRowSelectionInterval(2, 2);   // p.Util.format()
        key(table, KeyEvent.VK_LEFT);
        assertEquals(0, table.getSelectedRow());
        assertEquals(5, table.getRowCount());
        key(table, KeyEvent.VK_LEFT);
        assertEquals(3, table.getRowCount());
        assertEquals(0, table.getSelectedRow());
    }

    public void testCollapsingAClassSelectsItWhenOneOfItsMethodsWasSelected() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);
        table.setRowSelectionInterval(1, 1);
        pressArrow(table, 0);
        assertEquals(3, table.getRowCount());
        assertEquals(0, table.getSelectedRow());
        assertTrue(table.isSelectionRestored());
    }

    public void testExpandingAClassKeepsTheSelection() {
        final HotSpotTable table = nested(false);
        table.setRowSelectionInterval(1, 1);   // p.Big
        pressArrow(table, 0);
        assertEquals(3, table.getSelectedRow());
        assertEquals("p.Big", model(table).elementAt(3));
    }

    public void testAContextRowHasNoSeverityExcessOrCount() {
        final HotSpotTable table = nested(false);
        final int severity = table.convertColumnIndexToView(HotSpotTableModel.SEVERITY_COLUMN);
        final JLabel error = cell(table, 1, severity);
        assertNotNull(error.getIcon());
        final JLabel context = cell(table, 0, severity);
        assertNull(context.getIcon());
        assertNull(context.getToolTipText());
        final String name = context.getAccessibleContext().getAccessibleName();
        assertTrue(name, name == null || name.isEmpty());

        final JLabel excess = cell(table, 0, table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN));
        assertEquals("", excess.getText());
        assertNull(excess.getToolTipText());
        assertEquals("", cell(table, 0, table.convertColumnIndexToView(HotSpotTableModel.COUNT_COLUMN)).getText());
    }

    public void testAMethodShowsItsNameWithoutTheClass() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);
        final JLabel method = element(table, 1);
        assertEquals("parse()", method.getText());
        assertEquals("p.Util.parse()", method.getToolTipText());
        assertEquals("p.Util.parse()", method.getAccessibleContext().getAccessibleName());
        assertEquals("p.Util.parse()", table.getValueAt(1, HotSpotTableModel.ELEMENT_COLUMN));

        final int column = elementColumn(table);
        // 80 and not 40: the indent and the space of the arrow take 48 pixels with the arrows of the tests, 20 wide
        table.getColumnModel().getColumn(column).setWidth(80);
        final JLabel cut = element(table, 1);
        assertTrue(cut.getText(), cut.getText().startsWith("…"));
        assertTrue(cut.getPreferredSize().width <= table.getCellRect(1, column, false).width);
    }

    public void testMethodsAreIndentedUnderTheirClass() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);
        final int kotlin = rows(table).indexOf("p.KKt.top()");
        assertTrue(margin(table, 1) > margin(table, 0));
        assertEquals(margin(table, 0), margin(table, kotlin));   // the names of the first level align
    }

    // The width of the cell of the element besides its text: the indent and the arrow, or the space of the arrow
    private static int margin(JTable table, int row) {
        final JLabel label = element(table, row);
        return label.getPreferredSize().width - label.getFontMetrics(label.getFont()).stringWidth(label.getText());
    }

    public void testTheAccessibleNameOfAClassSaysItsStateAndItsMethods() {
        english(() -> {
            final HotSpotTable table = nested(false);
            final int column = elementColumn(table);
            assertEquals("p.Util, collapsed, methods beyond thresholds: 2", accessibleNameAt(table, 0, column));
            pressArrow(table, 0);
            assertEquals("p.Util, expanded, methods beyond thresholds: 2", accessibleNameAt(table, 0, column));
        });
        spanish(() -> {
            final HotSpotTable table = nested(false);
            assertEquals("p.Util, contraído, métodos fuera de umbral: 2",
                    accessibleNameAt(table, 0, elementColumn(table)));
        });
    }

    public void testTheMenuExpandsAndCollapsesAll() {
        english(() -> {
            final HotSpotTable table = nested(false);
            final AnAction[] items = table.menu(0, new Point(0, 0)).getChildActionsOrStubs();
            final List<AnAction> actions = Arrays.stream(items)
                    .filter(item -> item.getTemplatePresentation().getText() != null).toList();
            assertEquals(List.of("Show in Table", "Copy", "Copy as Markdown", "Copy All as Markdown", "Expand All",
                            "Collapse All"),
                    actions.stream().map(item -> item.getTemplatePresentation().getText()).toList());
            actions.get(4).actionPerformed(TestActionEvent.createTestEvent(actions.get(4)));
            assertEquals(7, table.getRowCount());
            actions.get(5).actionPerformed(TestActionEvent.createTestEvent(actions.get(5)));
            assertEquals(3, table.getRowCount());
        });
    }

    public void testSortingFromTheHeaderKeepsTheMethodsUnderTheirClass() {
        final HotSpotTable table = nested(false);
        model(table).expandAll();
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
        assertEquals(List.of("p.Util", "p.Util.parse()", "p.Util.format()", "p.Big", "p.Big.sign()",
                "p.Big.verify()", "p.KKt.top()"), rows(table));
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
        assertEquals(List.of("p.KKt.top()", "p.Big", "p.Big.verify()", "p.Big.sign()", "p.Util", "p.Util.format()",
                "p.Util.parse()"), rows(table));
    }

    public void testASnapshotKeepsTheExpandedClassesTheSortAndTheSelection() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);   // p.Util
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
        final int format = rows(table).indexOf("p.Util.format()");
        table.setRowSelectionInterval(format, format);

        table.show(groups(), true);

        assertEquals(7, table.getColumnCount());
        assertEquals(List.of("p.Big", "p.KKt.top()", "p.Util", "p.Util.format()", "p.Util.parse()"), rows(table));
        assertEquals(3, table.getSelectedRow());
        assertEquals(new RowSorter.SortKey(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING),
                table.getRowSorter().getSortKeys().get(0));
    }

    // The table in a scroll pane of the given number of rows, at the top. The viewport lays out before it scrolls, as
    // the one of a window does when it validates; here no window does, so the rows that a change adds would not count.
    private static JScrollPane scrolled(HotSpotTable table, int rows) {
        final JScrollPane scrollPane = new JScrollPane();
        scrollPane.setBorder(null);
        scrollPane.setViewport(new JViewport() {
            @Override
            public void scrollRectToVisible(Rectangle rectangle) {
                getParent().doLayout();
                doLayout();
                super.scrollRectToVisible(rectangle);
            }
        });
        scrollPane.setViewportView(table);
        scrollPane.setSize(800, rows * table.getRowHeight());
        scrollPane.doLayout();
        scrollPane.getViewport().doLayout();
        return scrollPane;
    }

    private static JScrollPane scrolled(HotSpotTable table) {
        return scrolled(table, 2);
    }

    private static Point viewPosition(HotSpotTable table) {
        return ((JViewport) table.getParent()).getViewPosition();
    }

    private static void scrollToRow(HotSpotTable table, int row) {
        ((JViewport) table.getParent()).setViewPosition(new Point(0, table.getCellRect(row, 0, true).y));
    }

    private void assertSelectionVisible(HotSpotTable table, String element) {
        final int row = table.getSelectedRow();
        assertEquals(element, model(table).elementAt(row));
        final Rectangle cell = table.getCellRect(row, 0, true);
        assertTrue(cell + " is not in " + table.getVisibleRect(), table.getVisibleRect().contains(cell));
        assertEquals(List.of(), opened);   // the view follows the selection, the editor does not
    }

    public void testSortingKeepsTheSelectedHotSpotInView() {
        final HotSpotTable table = nested(false);
        model(table).expandAll();
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);   // p.KKt.top() last
        scrolled(table);
        final int last = rows(table).indexOf("p.KKt.top()");
        table.setRowSelectionInterval(last, last);
        scrollToRow(table, last);
        assertSelectionVisible(table, "p.KKt.top()");

        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);   // p.KKt.top() first

        assertEquals(0, table.getSelectedRow());
        assertSelectionVisible(table, "p.KKt.top()");
        assertTrue(table.isSelectionRestored());
    }

    public void testCollapsingAClassAboveTheSelectionKeepsItInView() {
        final HotSpotTable table = nested(false);
        model(table).expandAll();
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
        scrolled(table);
        final int big = rows(table).indexOf("p.Big");
        table.setRowSelectionInterval(big, big);
        scrollToRow(table, big);
        assertSelectionVisible(table, "p.Big");

        pressArrow(table, 0);   // p.Util, two rows above

        assertEquals(5, table.getRowCount());
        assertSelectionVisible(table, "p.Big");
    }

    public void testExpandingAClassAboveTheSelectionKeepsItInView() {
        final HotSpotTable table = nested(false);
        scrolled(table);
        table.setRowSelectionInterval(2, 2);   // p.KKt.top()
        scrollToRow(table, 2);
        assertSelectionVisible(table, "p.KKt.top()");

        pressArrow(table, 0);   // p.Util

        assertEquals(5, table.getRowCount());
        assertSelectionVisible(table, "p.KKt.top()");
    }

    public void testExpandAllAndCollapseAllKeepTheSelectionInView() {
        english(() -> {
            final HotSpotTable table = nested(false);
            scrolled(table);
            table.setRowSelectionInterval(2, 2);   // p.KKt.top()
            scrollToRow(table, 2);
            final AnAction[] items = table.menu(0, new Point(0, 0)).getChildActionsOrStubs();
            final AnAction expandAll = action(items, "Expand All");
            final AnAction collapseAll = action(items, "Collapse All");

            expandAll.actionPerformed(TestActionEvent.createTestEvent(expandAll));
            assertEquals(7, table.getRowCount());
            assertSelectionVisible(table, "p.KKt.top()");

            table.setRowSelectionInterval(3, 3);   // p.Big
            scrollToRow(table, 3);
            collapseAll.actionPerformed(TestActionEvent.createTestEvent(collapseAll));
            assertEquals(3, table.getRowCount());
            assertSelectionVisible(table, "p.Big");
        });
    }

    private static AnAction action(AnAction[] items, String text) {
        return Arrays.stream(items).filter(item -> text.equals(item.getTemplatePresentation().getText()))
                .findFirst().orElseThrow(() -> new AssertionError(text));
    }

    public void testCollapsingTheClassOfTheSelectedMethodSelectsAndShowsTheClass() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);   // p.Util
        scrolled(table);
        table.setRowSelectionInterval(2, 2);   // p.Util.format()
        scrollToRow(table, 2);
        assertSelectionVisible(table, "p.Util.format()");

        pressArrow(table, 0);

        assertEquals(3, table.getRowCount());
        assertSelectionVisible(table, "p.Util");
    }

    public void testNothingScrollsWithoutASelection() {
        final HotSpotTable table = nested(false);
        scrolled(table);
        scrollToRow(table, 1);
        final Point position = viewPosition(table);

        pressArrow(table, 0);   // p.Util

        assertEquals(-1, table.getSelectedRow());
        assertEquals(position, viewPosition(table));
    }

    public void testNothingScrollsInAViewportWithoutHeight() {
        final HotSpotTable table = nested(false);
        scrolled(table, 0);
        table.setRowSelectionInterval(2, 2);   // p.KKt.top()
        final Point position = viewPosition(table);

        pressArrow(table, 0);   // p.Util

        assertEquals(5, table.getRowCount());
        assertEquals(position, viewPosition(table));
    }

    // The user scrolled away from the selection: a click on another class does not take the view back to it
    public void testASelectionOutOfViewStaysOutOfView() {
        final HotSpotTable table = nested(false);
        scrolled(table);
        table.setRowSelectionInterval(2, 2);   // p.KKt.top()
        scrollToRow(table, 0);
        assertFalse(table.getVisibleRect().intersects(table.getCellRect(2, 0, true)));
        final Point position = viewPosition(table);

        pressArrow(table, 0);   // p.Util

        assertEquals(5, table.getRowCount());
        assertEquals(position, viewPosition(table));
    }

    // The refresh is the Summary's: it keeps the view where it was and scrolls to the selection itself
    public void testARefreshDoesNotScrollTheTable() {
        final HotSpotTable table = nested(false);
        model(table).expandAll();
        scrolled(table);
        table.setRowSelectionInterval(6, 6);
        scrollToRow(table, 0);
        final Point position = ((JViewport) table.getParent()).getViewPosition();

        table.show(groups(), false);

        assertEquals(position, ((JViewport) table.getParent()).getViewPosition());
    }
}
