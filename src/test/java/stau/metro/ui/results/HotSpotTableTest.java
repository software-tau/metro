package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.pom.Navigatable;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.baseline.Acceptance;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.testutil.Tooltips;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import javax.swing.*;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
        assertEquals("", cell(table, 0, table.convertColumnIndexToView(HotSpotTableModel.COUNT_COLUMN)).getText());
    }

    public void testAMethodShowsItsNameWithoutTheClass() {
        final HotSpotTable table = nested(false);
        pressArrow(table, 0);
        final JLabel method = element(table, 1);
        assertEquals("parse()", method.getText());
        assertEquals("p.Util.parse()", Tooltips.shown(method.getToolTipText()));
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
    private static ChangeFrequency commits(int ofBig) {
        return new ChangeFrequency(LocalDate.of(2025, 12, 22), Map.of(MetricLevel.CLASS, Map.of("p.Big", ofBig),
                MetricLevel.METHOD, Map.of("p.Util.parse()", 2, "p.Util.format()", 2, "p.Big.sign()", ofBig,
                        "p.Big.verify()", ofBig)), List.of());
    }

    private static List<String> columnNames(JTable table) {
        final List<String> names = new ArrayList<>();
        for (int column = 0; column < table.getColumnCount(); column++) {
            names.add(table.getColumnName(column));
        }
        return names;
    }

    // MTR-194: the columns come with the counts, which are ready after the hot spots are shown
    public void testTheCommitsAddTheirColumnsAndKeepTheSortTheExpandedClassesAndTheSelection() {
        english(() -> {
            final HotSpotTable table = nested(true);
            pressArrow(table, 0);   // p.Util
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.CHANGE_COLUMN);
            final List<String> before = rows(table);
            final int format = before.indexOf("p.Util.format()");
            table.setRowSelectionInterval(format, format);

            table.showFrequency(groups(), true, false, commits(10));

            assertEquals(List.of("Excess", "Commits", "Priority", "Beyond thresholds", "Explanation", "Change"),
                    columnNames(table).subList(3, 9));
            assertEquals(before, rows(table));
            assertEquals(format, table.getSelectedRow());
            assertEquals(new RowSorter.SortKey(HotSpotTableModel.CHANGE_COLUMN, SortOrder.ASCENDING),
                    table.getRowSorter().getSortKeys().get(0));
        });
    }

    public void testNewCommitsKeepTheWidthsAndTheOrderOfTheColumnsAndSortAgain() {
        final HotSpotTable table = nested(false);
        table.showFrequency(groups(), false, false, commits(10));
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.PRIORITY_COLUMN);
        assertEquals(List.of("p.Big", "p.Util", "p.KKt.top()"), rows(table));
        table.moveColumn(table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN), 0);
        final var moved = table.getColumnModel().getColumn(0);

        table.showFrequency(groups(), false, false, commits(1));

        assertSame(moved, table.getColumnModel().getColumn(0));
        assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), rows(table));   // +200% by 2 before +100% by 1
    }

    public void testASortByTheCommitsIsDroppedWithTheirColumns() {
        final HotSpotTable table = nested(false);
        table.showFrequency(groups(), false, false, commits(10));
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.COMMITS_COLUMN);

        table.showFrequency(groups(), false, false, ChangeFrequency.NONE);

        assertEquals(6, table.getColumnCount());
        assertEquals(List.of(), table.getRowSorter().getSortKeys());
        assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), rows(table));
    }

    public void testTheTooltipsSayWhatTheCommitsAndThePriorityAre() {
        english(() -> {
            final HotSpotTable table = nested(false);
            table.showFrequency(groups(), false, false, commits(10));
            final int commits = table.convertColumnIndexToView(HotSpotTableModel.COMMITS_COLUMN);
            final int priority = table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN);

            assertEquals("10", cell(table, 1, commits).getText());
            assertEquals("Commits: those since December 22, 2025 that changed the file of the element, in any part"
                    + " of it.", Tooltips.shown(cell(table, 1, commits).getToolTipText()));
            assertEquals("10", cell(table, 1, priority).getText());
            assertEquals("Excess × commits: +100% × 10", Tooltips.shown(cell(table, 1, priority).getToolTipText()));
            // a class listed only for its methods, and an element that was not counted
            for (int row : new int[]{0, 2}) {
                assertEquals("", cell(table, row, commits).getText());
                assertNull(cell(table, row, commits).getToolTipText());
                assertEquals("", cell(table, row, priority).getText());
            }
            assertNull(cell(table, 2, priority).getToolTipText());
        });
    }

    // p.Util has no value of its own; p.Big is barely beyond a threshold, and its method sign() far beyond another
    private static List<HotSpotGroup> placedByMethods() {
        return HotSpotGroups.group(List.of(HotSpotFixture.method("p.Big.sign()", 60, Change.NONE),
                HotSpotFixture.method("p.Util.parse()", 30, Change.NONE),
                HotSpotFixture.type(MetricLevel.CLASS, "p.Big", 11)), HotSpotFixture.TYPES);
    }

    // The number of the row does not explain its place: the tooltip says which method gives it, and its value
    public void testTheTooltipNamesTheMethodThatPlacesItsClass() {
        english(() -> {
            final HotSpotTable table = table();
            table.show(placedByMethods(), false, false, commits(10));
            final int excess = table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN);
            final int priority = table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN);
            assertEquals(List.of("p.Big", "p.Util"), rows(table));

            assertEquals("+10%", cell(table, 0, excess).getText());
            assertTooltip("v(G) 11 > warning 10\nThis column sorts it by its method sign(): +200%",
                    cell(table, 0, excess));
            assertEquals("1", cell(table, 0, priority).getText());
            assertTooltip("Excess × commits: +10% × 10\nThis column sorts it by its method sign(): 20",
                    cell(table, 0, priority));
            assertEquals("", cell(table, 1, excess).getText());
            assertTooltip("This column sorts it by its method parse(): +50%", cell(table, 1, excess));
            assertTooltip("This column sorts it by its method parse(): 1", cell(table, 1, priority));

            pressArrow(table, 0);
            assertTooltip("v(G) 60 > error 20", cell(table, 1, excess));   // sign() itself
        });
        spanish(() -> {
            final HotSpotTable table = table();
            table.show(placedByMethods(), false, false, commits(10));
            assertTooltip("Esta columna la ordena por su método parse(): +50%",
                    cell(table, 1, table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN)));
        });
    }

    // What the tooltip shows, and the same for a screen reader, in one line
    private static void assertTooltip(String expected, JLabel cell) {
        assertEquals(expected, Tooltips.shown(cell.getToolTipText()));
        assertEquals(expected.replace("\n", "; "), cell.getAccessibleContext().getAccessibleDescription());
    }

    // The platform reads the tooltips as HTML: a limit below has a <, a constructor of Kotlin is <init>, and the reason
    // of an accepted value comes from a file of the project, which anyone may have written
    public void testTheTooltipsShowNamesLimitsAndReasonsAsTheyAre() {
        english(() -> {
            final String constructor = "demo.Config.<init>(java.util.List<String>)";
            final String reason = "legacy <T> & co <img src='x.png'>";
            final Crossing below = new Crossing(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES, 0.1,
                    new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.33, Source.REFERENCE), Severity.WARNING, 0.7);
            final HotSpot hotSpot = new HotSpot(MetricLevel.METHOD, constructor, List.of(below), Change.NONE,
                    Map.of(below.metric(), new Acceptance(below.metric().getId(), constructor, 0.1, reason)));
            final HotSpotTable table = table();
            table.show(HotSpotGroups.group(List.of(HotSpotFixture.smelling(hotSpot, DesignSmell.FEATURE_ENVY, 8, 0.1,
                    2)), Map.of()), false);
            table.getColumnModel().getColumn(elementColumn(table)).setWidth(80);   // the name is cut

            assertTooltip(constructor, element(table, 0));
            assertTooltip("LAA 10.00% < warning 33.00%",
                    cell(table, 0, table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN)));
            final JLabel explanation = cell(table, 0, table.convertColumnIndexToView(
                    HotSpotTableModel.EXPLANATION_COLUMN));
            assertTooltip("LAA 10.00% < warning 33.00% (accepted: " + reason + ")", explanation);
            assertFalse(explanation.getToolTipText(), explanation.getToolTipText().contains("<img"));
            assertTooltip("Feature Envy: ATFD 8 > 5, LAA 10.00% < 33.00%, FDP 2 ≤ 5",
                    cell(table, 0, table.convertColumnIndexToView(HotSpotTableModel.SMELLS_COLUMN)));
        });
    }

    // MTR-195
    public void testTheSmellsHaveAColumnOnlyWhenThereAreSome() {
        english(() -> {
            final HotSpotTable table = nested(false);
            pressArrow(table, 0);   // p.Util
            table.show(HotSpotGroups.group(HotSpotFixture.smelly(), HotSpotFixture.TYPES), false);

            assertEquals(List.of("Element", "Category", "Smells", "Excess", "Beyond thresholds", "Explanation"),
                    columnNames(table).subList(1, 7));
            assertEquals(5, table.getRowCount());   // p.Util is still expanded
            final int smells = table.convertColumnIndexToView(HotSpotTableModel.SMELLS_COLUMN);
            assertEquals("Feature Envy, Brain Method", cell(table, 1, smells).getText());
            assertTooltip("Feature Envy: ATFD 6 > 5, LAA 0.00% < 33.00%, FDP 1 ≤ 5\nBrain Method: LOC"
                    + " 90 > 65, v(G) 60 ≥ 4, NBD 4 ≥ 3, NOAV 11 > 7", cell(table, 1, smells));
            assertEquals("", cell(table, 2, smells).getText());
            assertNull(cell(table, 2, smells).getToolTipText());
            assertTooltip("God Class: ATFD 12 > 5, WMC 61 ≥ 47, TCC 18.00% < 33.00%\nIn its methods:"
                    + " Feature Envy 1", cell(table, 3, smells));
            assertTrue(table.allAsMarkdown(), table.allAsMarkdown().contains("| God Class · in methods: 1 |"));

            // the first click puts the most smells first, and the sort goes with the column
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.SMELLS_COLUMN);
            assertEquals(new RowSorter.SortKey(HotSpotTableModel.SMELLS_COLUMN, SortOrder.DESCENDING),
                    table.getRowSorter().getSortKeys().get(0));
            table.show(groups(), false);
            assertEquals(6, table.getColumnCount());
            assertEquals(List.of(), table.getRowSorter().getSortKeys());
        });
    }

    public void testTheCommitsGoAfterTheSmells() {
        english(() -> {
            final HotSpotTable table = nested(false);
            table.showFrequency(HotSpotGroups.group(HotSpotFixture.smelly(), HotSpotFixture.TYPES), true, true,
                    commits(10));
            assertEquals(List.of("Element", "Category", "Smells", "Excess", "Commits", "Priority", "Beyond thresholds",
                    "Explanation", "Change"), columnNames(table).subList(1, 10));
        });
    }

    private static List<HotSpotGroup> smelly() {
        return HotSpotGroups.group(HotSpotFixture.smelly(), HotSpotFixture.TYPES);
    }

    // As the user leaves the table: Element narrower, Excess first and the rows sorted by Element
    private static List<TableColumn> arrange(HotSpotTable table) {
        table.getColumnModel().getColumn(elementColumn(table)).setPreferredWidth(123);
        table.moveColumn(table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN), 0);
        table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
        return Collections.list(table.getColumnModel().getColumns());
    }

    private static List<String> shownNames(List<TableColumn> columns) {
        return columns.stream().map(column -> String.valueOf(column.getHeaderValue())).toList();
    }

    // The columns that stay are the same ones, in the same order, with the width and the sort the user gave them
    private static void assertArranged(HotSpotTable table, List<TableColumn> before, String... names) {
        final List<TableColumn> now = Collections.list(table.getColumnModel().getColumns());
        assertEquals(List.of(names), shownNames(now));
        assertEquals(before.stream().filter(now::contains).toList(), now.stream().filter(before::contains).toList());
        assertEquals(123, table.getColumnModel().getColumn(elementColumn(table)).getPreferredWidth());
        assertEquals(List.of(new RowSorter.SortKey(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING)),
                table.getRowSorter().getSortKeys());
        assertEquals(List.of("p.Big", "p.KKt.top()", "p.Util"), rows(table));
    }

    // Each new column goes after the one it follows by default, wherever the user put that one
    public void testColumnsThatComeAndGoLeaveTheOthersAsTheyWere() {
        english(() -> {
            final HotSpotTable table = nested(false);
            final List<TableColumn> before = arrange(table);
            assertArranged(table, before, "Excess", "", "Element", "Category", "Beyond thresholds", "Explanation");

            table.showFrequency(groups(), false, false, commits(10));
            assertArranged(table, before, "Excess", "Commits", "Priority", "", "Element", "Category",
                    "Beyond thresholds", "Explanation");
            assertTrue(Collections.list(table.getColumnModel().getColumns()).containsAll(before));

            table.show(groups(), true, false, commits(10));
            assertArranged(table, before, "Excess", "Commits", "Priority", "", "Element", "Category",
                    "Beyond thresholds", "Explanation", "Change");
            table.show(smelly(), true, true, commits(10));
            assertArranged(table, before, "Excess", "Commits", "Priority", "", "Element", "Category", "Smells",
                    "Beyond thresholds", "Explanation", "Change");

            final List<TableColumn> all = Collections.list(table.getColumnModel().getColumns());
            table.show(groups(), false, false, ChangeFrequency.NONE);
            assertArranged(table, all, "Excess", "", "Element", "Category", "Beyond thresholds", "Explanation");
            assertEquals(before, Collections.list(table.getColumnModel().getColumns()));
        });
    }

    public void testAColumnThatComesHasItsRendererAndItsWidth() {
        final HotSpotTable fresh = table();
        fresh.show(smelly(), true, true, commits(10));
        final HotSpotTable table = nested(false);
        table.show(smelly(), true, true, commits(10));
        for (int number : new int[]{HotSpotTableModel.SMELLS_COLUMN, HotSpotTableModel.COMMITS_COLUMN,
                HotSpotTableModel.PRIORITY_COLUMN, HotSpotTableModel.CHANGE_COLUMN}) {
            final TableColumn expected = fresh.getColumnModel().getColumn(fresh.convertColumnIndexToView(number));
            final TableColumn column = table.getColumnModel().getColumn(table.convertColumnIndexToView(number));
            assertEquals(expected.getPreferredWidth(), column.getPreferredWidth());
            assertEquals(expected.getCellRenderer() == null, column.getCellRenderer() == null);
        }
    }

    // The columns that stay are not made again, so their headers need the language of the plugin
    public void testTheHeadersFollowTheLanguageWhenColumnsCome() {
        final HotSpotTable table = english(() -> nested(false));
        spanish(() -> table.showFrequency(groups(), false, false, commits(10)));
        assertEquals("Elemento", table.getColumnModel().getColumn(elementColumn(table)).getHeaderValue());
        assertEquals("Prioridad", table.getColumnModel().getColumn(
                table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN)).getHeaderValue());
    }

    private static void header(HotSpotTable table, int id, int x) {
        final JTableHeader header = table.getTableHeader();
        header.dispatchEvent(new MouseEvent(header, id, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, x,
                header.getHeight() / 2, 1, false, MouseEvent.BUTTON1));
    }

    // Presses the header of the column in its middle and drags it 10 pixels to the right
    private static int drag(HotSpotTable table, int number) {
        table.setSize(1400, 400);
        table.doLayout();
        final JTableHeader header = table.getTableHeader();
        header.setSize(1400, 30);
        final int x = (int) header.getHeaderRect(table.convertColumnIndexToView(number)).getCenterX();
        header(table, MouseEvent.MOUSE_PRESSED, x);
        header(table, MouseEvent.MOUSE_DRAGGED, x + 10);
        assertEquals(number, header.getDraggedColumn().getModelIndex());
        return x + 10;
    }

    // The commits are counted in the background, and their columns come while the user moves another
    public void testAColumnCanBeDraggedWhileOthersCome() {
        final HotSpotTable table = nested(false);
        final int x = drag(table, HotSpotTableModel.ELEMENT_COLUMN);
        final int place = elementColumn(table);

        table.showFrequency(groups(), false, false, commits(10));
        table.doLayout();
        for (int step = 1; step <= 40; step++) {
            header(table, MouseEvent.MOUSE_DRAGGED, x + step * 10);
        }
        header(table, MouseEvent.MOUSE_RELEASED, x + 400);

        assertTrue(columnNames(table).toString(), elementColumn(table) > place);
        assertNull(table.getTableHeader().getDraggedColumn());
        assertEquals(8, table.getColumnCount());
    }

    public void testTheDragOfAColumnThatGoesEnds() {
        final HotSpotTable table = nested(false);
        table.showFrequency(groups(), false, false, commits(10));
        final int x = drag(table, HotSpotTableModel.PRIORITY_COLUMN);

        table.showFrequency(groups(), false, false, ChangeFrequency.NONE);
        assertNull(table.getTableHeader().getDraggedColumn());
        final List<String> names = columnNames(table);
        header(table, MouseEvent.MOUSE_DRAGGED, x + 100);
        header(table, MouseEvent.MOUSE_DRAGGED, x - 300);
        header(table, MouseEvent.MOUSE_RELEASED, x - 300);
        assertEquals(names, columnNames(table));
    }

    public void testTheResizeOfAColumnThatGoesEnds() {
        final HotSpotTable table = nested(false);
        table.showFrequency(groups(), false, false, commits(10));
        final JTableHeader header = table.getTableHeader();
        header.setResizingColumn(table.getColumnModel().getColumn(
                table.convertColumnIndexToView(HotSpotTableModel.PRIORITY_COLUMN)));

        table.showFrequency(groups(), false, false, ChangeFrequency.NONE);

        assertNull(header.getResizingColumn());
    }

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
