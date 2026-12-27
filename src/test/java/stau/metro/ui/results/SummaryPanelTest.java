package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.util.IconLoader;
import com.intellij.pom.Navigatable;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.PopupHandler;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.speedSearch.SpeedSearchSupply;
import com.intellij.util.ui.UIUtil;
import stau.metro.baseline.Acceptance;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.testutil.Tooltips;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.LiteralText;

import javax.accessibility.AccessibleRole;
import javax.accessibility.AccessibleState;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.plaf.FontUIResource;
import javax.swing.table.TableColumn;
import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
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
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class SummaryPanelTest extends BasePlatformTestCase {

    private static final MetricDefinition CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;

    // The keys of the elements opened and shown in their table
    private final List<String> opened = new ArrayList<>();
    private final List<Boolean> focuses = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();

    private SummaryPanel panel() {
        return new SummaryPanel((level, element) -> () -> new RecordingNavigatable(element), (level, element) -> {
            shown.add(element);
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
            focuses.add(requestFocus);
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

    private static void click(JTable table, int row, int column, int modifiers, int clickCount) {
        final Rectangle cell = table.getCellRect(row, column, true);
        final MouseEvent clicked = new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                modifiers, (int) cell.getCenterX(), (int) cell.getCenterY(), clickCount, false, MouseEvent.BUTTON1);
        for (MouseListener listener : table.getMouseListeners()) {
            listener.mouseClicked(clicked);
        }
    }

    private static HotSpot hotSpot(String element, double value, Change change) {
        final ThresholdLevel level = value > 20 ? ThresholdLevel.ERROR : ThresholdLevel.WARNING;
        final double limit = level == ThresholdLevel.ERROR ? 20 : 10;
        return new HotSpot(MetricLevel.METHOD, element, List.of(new Crossing(CC, value,
                new Limit(Side.ABOVE, level, limit, Source.REFERENCE),
                level == ThresholdLevel.ERROR ? Severity.ERROR : Severity.WARNING, (value - limit) / limit)), change);
    }

    // A warning, like hotSpot(element, 12, Change.NONE), of a class
    private static HotSpot classHotSpot(String element) {
        return new HotSpot(MetricLevel.CLASS, element, List.of(new Crossing(CC, 12,
                new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE), Severity.WARNING, 0.2)),
                Change.NONE);
    }

    private static HotSpotReport report(boolean snapshot) {
        final List<HotSpot> hotSpots = List.of(hotSpot("A.big()", 30, Change.NEW), hotSpot("A.small()", 12,
                Change.NONE));
        return new HotSpotReport(hotSpots, 850, true, snapshot, snapshot ? 3 : 0);
    }

    // p.Big did not change and its method verify() did; p.Util changed and is no hot spot
    public void testOnlyChangedKeepsTheHotSpotsOfTheElementsThatChanged() {
        final SummaryPanel panel = panel();
        final HotSpotReport report = nestedReport(true);
        final List<HotSpotGroup> groups = HotSpotGroups.group(report.hotSpots(), HotSpotFixture.TYPES);
        panel.show(report, groups, List.of(), Map.of(MetricLevel.CLASS, Set.of("p.Util"), MetricLevel.METHOD,
                Set.of("p.Util.parse()", "p.Big.verify()", "p.Other.calm()")), false);
        final HotSpotTableModel model = (HotSpotTableModel) panel.hotSpotTable().getModel();
        assertEquals(6, model.hotSpotsInOrder().size());

        panel.setOnlyChanged(true);

        assertEquals(List.of("p.Util.parse()", "p.Big", "p.Big.verify()"), elementsInOrder(panel));
        assertEquals("the whole run", HotSpotTexts.globalLine(report), panel.globalLineText());
        assertNull(panel.messageText());

        panel.setOnlyChanged(false);
        assertEquals(6, elementsInOrder(panel).size());
    }

    public void testOnlyChangedWithoutAnySaysSo() {
        final SummaryPanel panel = panel();
        final HotSpotReport report = nestedReport(true);
        final List<HotSpotGroup> groups = HotSpotGroups.group(report.hotSpots(), HotSpotFixture.TYPES);

        panel.show(report, groups, List.of(), Map.of(MetricLevel.METHOD, Set.of("p.Other.calm()")), true);

        assertEquals(MetroBundle.message("summary.no.changed.hot.spots"), panel.messageText());
        assertFalse(panel.hasHotSpots());
        panel.setOnlyChanged(false);
        assertNull(panel.messageText());
        assertTrue(panel.hasHotSpots());
    }

    // The view turns it off without a comparison; until then the results on screen may still have none
    public void testOnlyChangedDoesNothingWithoutAComparison() {
        final SummaryPanel panel = panel();
        final HotSpotReport report = nestedReport(false);
        panel.show(report, HotSpotFixture.TYPES);

        panel.setOnlyChanged(true);

        assertEquals(6, elementsInOrder(panel).size());
        assertNull(panel.messageText());
    }

    private static List<String> elementsInOrder(SummaryPanel panel) {
        return ((HotSpotTableModel) panel.hotSpotTable().getModel()).hotSpotsInOrder().stream()
                .map(HotSpot::element).toList();
    }

    private static HotSpotReport nestedReport(boolean snapshot) {
        return new HotSpotReport(HotSpotFixture.nested(), 850, true, snapshot, 0);
    }

    // A panel whose table has a size, so that its cells have a width
    private SummaryPanel laidOutPanel() {
        final SummaryPanel panel = panel();
        panel.hotSpotTable().setSize(800, 400);
        return panel;
    }

    private static List<String> rows(HotSpotTable table) {
        final HotSpotTableModel model = (HotSpotTableModel) table.getModel();
        final List<String> rows = new ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++) {
            rows.add(model.elementAt(row));
        }
        return rows;
    }

    // A press of the first button on the arrow of the row, dispatched as the toolkit does
    private static void pressArrow(HotSpotTable table, int row) {
        table.doLayout();
        final Rectangle arrow = Objects.requireNonNull(table.arrowBounds(row));
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0,
                (int) arrow.getCenterX(), (int) arrow.getCenterY(), 1, false, MouseEvent.BUTTON1));
    }

    public void testWithAllTheMethodsNestUnderTheirClass() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(nestedReport(false), HotSpotFixture.TYPES);
            assertEquals(3, panel.hotSpotTable().getRowCount());
            assertEquals("Hot spots: 6 of 850 elements · errors: 3", panel.globalLineText());
            assertEquals("Methods 5", panel.levelLink(MetricLevel.METHOD).getText());
            assertEquals("Classes 1", panel.levelLink(MetricLevel.CLASS).getText());   // p.Util is no hot spot
        });
    }

    public void testAChosenLevelShowsAFlatListWithWholeNames() {
        english(() -> {
            final SummaryPanel panel = laidOutPanel();
            panel.show(nestedReport(false), HotSpotFixture.TYPES);
            final HotSpotTable table = panel.hotSpotTable();

            panel.levelLink(MetricLevel.METHOD).doClick();
            assertEquals(List.of("p.Util.parse()", "p.Big.sign()", "p.Big.verify()", "p.KKt.top()",
                    "p.Util.format()"), rows(table));
            assertNull(table.arrowBounds(0));
            table.doLayout();
            final int c = table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
            final JLabel label = (JLabel) table.getCellRenderer(0, c)
                    .getTableCellRendererComponent(table, table.getValueAt(0, c), false, false, 0, c);
            assertEquals("p.Util.parse()", label.getText());

            panel.levelLink(MetricLevel.CLASS).doClick();
            assertEquals(List.of("p.Big"), rows(table));
            assertEquals("Cyclomatic 40 > error 20", table.getValueAt(0, HotSpotTableModel.EXPLANATION_COLUMN));

            panel.levelLink(null).doClick();
            assertEquals(3, table.getRowCount());
        });
    }

    // Only methods have smells: with the classes chosen none is shown, but the table is still that of the same report
    public void testALevelKeepsTheColumnsTheirWidthsAndTheSort() {
        english(() -> {
            final SummaryPanel panel = laidOutPanel();
            panel.show(new HotSpotReport(HotSpotFixture.nested().stream().map(hotSpot ->
                    hotSpot.element().equals("p.Util.parse()") ? HotSpotFixture.smelling(hotSpot,
                            DesignSmell.FEATURE_ENVY, 6, 0, 1) : hotSpot).toList(), 850, true, false, 0),
                    HotSpotFixture.TYPES);
            final HotSpotTable table = panel.hotSpotTable();
            table.getColumnModel().getColumn(table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN))
                    .setPreferredWidth(123);
            table.moveColumn(table.convertColumnIndexToView(HotSpotTableModel.SMELLS_COLUMN), 0);
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.SMELLS_COLUMN);
            final List<TableColumn> columns = Collections.list(table.getColumnModel().getColumns());
            final var sort = table.getRowSorter().getSortKeys();

            for (MetricLevel level : new MetricLevel[]{MetricLevel.CLASS, MetricLevel.METHOD, null}) {
                panel.levelLink(level).doClick();
                assertEquals(columns, Collections.list(table.getColumnModel().getColumns()));
                assertEquals(sort, table.getRowSorter().getSortKeys());
                assertEquals(123, table.getColumnModel().getColumn(table.convertColumnIndexToView(
                        HotSpotTableModel.ELEMENT_COLUMN)).getPreferredWidth());
            }

            panel.levelLink(MetricLevel.CLASS).doClick();
            panel.showFrequency(new ChangeFrequency(LocalDate.of(2025, 12, 22),
                    Map.of(MetricLevel.CLASS, Map.of("p.Big", 10)), List.of()));   // counted with a level chosen
            assertEquals(0, table.convertColumnIndexToView(HotSpotTableModel.SMELLS_COLUMN));

            // the smells of the report are gone, as when the last hot spot that had one is accepted
            panel.show(nestedReport(false), HotSpotFixture.TYPES);
            assertEquals(-1, table.convertColumnIndexToView(HotSpotTableModel.SMELLS_COLUMN));
            assertTrue(Collections.list(table.getColumnModel().getColumns()).containsAll(columns.subList(1,
                    columns.size())));
        });
    }

    public void testTheExpandedClassesSurviveALevelAndARefresh() {
        english(() -> {
            final SummaryPanel panel = laidOutPanel();
            panel.show(nestedReport(false), HotSpotFixture.TYPES);
            final HotSpotTable table = panel.hotSpotTable();

            pressArrow(table, 0);
            assertEquals(5, table.getRowCount());
            panel.levelLink(MetricLevel.METHOD).doClick();
            assertEquals(5, table.getRowCount());   // the five methods, flat
            panel.levelLink(null).doClick();
            assertEquals(5, table.getRowCount());
            assertEquals("p.Util.parse()", rows(table).get(1));

            panel.show(nestedReport(true), HotSpotFixture.TYPES);
            assertEquals(5, table.getRowCount());
            assertEquals(7, table.getColumnCount());
        });
    }

    public void testChoosingAllSelectsTheCollapsedClassOfTheSelectedMethod() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(nestedReport(false), HotSpotFixture.TYPES);
            final HotSpotTable table = panel.hotSpotTable();

            panel.levelLink(MetricLevel.METHOD).doClick();
            table.setRowSelectionInterval(1, 1);   // p.Big.sign()
            panel.levelLink(null).doClick();

            assertEquals(1, table.getSelectedRow());
            assertEquals("p.Big", rows(table).get(1));
        });
    }

    public void testARunWithoutClassRowsStaysFlat() {
        english(() -> {
            final SummaryPanel panel = laidOutPanel();
            panel.show(nestedReport(false), Map.of());
            final HotSpotTable table = panel.hotSpotTable();
            assertEquals(6, table.getRowCount());
            table.doLayout();
            for (int row = 0; row < table.getRowCount(); row++) {
                assertNull(table.arrowBounds(row));
            }
        });
    }

    public void testALongElementNameIsCutAtTheStartAndKeptInTheTooltip() {
        english(() -> {
            final String name = "com.example.operations.LongClassName.method()";
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(hotSpot(name, 30, Change.NONE)), 850, true, false, 0));
            final JTable table = panel.hotSpotTable();
            final int c = table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
            table.getColumnModel().getColumn(c).setWidth(120);

            final JLabel label = (JLabel) table.getCellRenderer(0, c)
                    .getTableCellRendererComponent(table, table.getValueAt(0, c), false, false, 0, c);
            assertTrue(label.getText(), label.getText().startsWith("…"));
            assertTrue(label.getText(), label.getText().endsWith("method()"));
            assertEquals(name, Tooltips.shown(label.getToolTipText()));
        });
    }

    public void testACutNameFitsInTheCellWithAColumnMargin() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(hotSpot("com.example.Operations.aVeryLongMethodNameThatNeedsCutting()",
                    30, Change.NONE)), 850, true, false, 0));
            final JTable table = panel.hotSpotTable();
            final int c = table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
            table.setIntercellSpacing(new Dimension(60, 1));
            table.getColumnModel().getColumn(c).setWidth(140);

            final JLabel label = (JLabel) table.getCellRenderer(0, c)
                    .getTableCellRendererComponent(table, table.getValueAt(0, c), false, false, 0, c);
            assertTrue(label.getText(), label.getText().startsWith("…"));
            assertTrue(label.getPreferredSize().width <= table.getCellRect(0, c, false).width);
        });
    }

    public void testLevelLinksShowTheCountsAndFilterTheTable() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(hotSpot("A.big()", 30, Change.NONE),
                    hotSpot("A.small()", 12, Change.NONE), classHotSpot("A")), 850, true, false, 0));

            assertTrue(panel.levelLinksShown());
            assertEquals("All", panel.levelLink(null).getText());
            assertEquals("Methods 2", panel.levelLink(MetricLevel.METHOD).getText());
            assertEquals("Classes 1", panel.levelLink(MetricLevel.CLASS).getText());
            assertFalse(panel.levelLink(MetricLevel.PACKAGE).isVisible());

            panel.levelLink(MetricLevel.CLASS).doClick();
            assertEquals(1, panel.hotSpotTable().getRowCount());
            assertEquals("Hot spots: 3 of 850 elements · errors: 1", panel.globalLineText());

            panel.levelLink(null).doClick();
            assertEquals(3, panel.hotSpotTable().getRowCount());
        });
    }

    public void testAnEmptySummaryDropsTheChosenLevel() {
        english(() -> {
            final SummaryPanel panel = panel();
            final List<HotSpot> mixed = List.of(hotSpot("A.big()", 30, Change.NONE), classHotSpot("A"));
            panel.show(new HotSpotReport(mixed, 850, true, false, 0));
            panel.levelLink(MetricLevel.CLASS).doClick();

            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));   // the message: no hot spots at all
            panel.show(new HotSpotReport(mixed, 850, true, false, 0));
            assertEquals(2, panel.hotSpotTable().getRowCount());
        });
    }

    public void testTheBoldOfTheChosenLevelFollowsTheLookAndFeel() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(hotSpot("A.big()", 30, Change.NONE), classHotSpot("A")), 850, true,
                    false, 0));
            panel.levelLink(MetricLevel.CLASS).doClick();
            final Object before = UIManager.get("Label.font");
            final Font font = new FontUIResource(UIManager.getFont("Label.font").deriveFont(31f));
            UIManager.put("Label.font", font);
            try {
                SwingUtilities.updateComponentTreeUI(panel.getComponent());
                final ActionLink chosen = panel.levelLink(MetricLevel.CLASS);
                final ActionLink other = panel.levelLink(MetricLevel.METHOD);
                assertEquals(31f, chosen.getFont().getSize2D());
                assertTrue(chosen.getFont().isBold());
                assertEquals(31f, other.getFont().getSize2D());
                assertFalse(other.getFont().isBold());
                assertEquals("Classes 1", chosen.getText());
            } finally {
                UIManager.put("Label.font", before);
            }
        });
    }

    public void testTheChosenLevelLinkIsSelectedForScreenReaders() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(hotSpot("A.big()", 30, Change.NONE), classHotSpot("A")), 850, true,
                    false, 0));
            assertTrue(selected(panel.levelLink(null)));
            assertFalse(selected(panel.levelLink(MetricLevel.CLASS)));

            panel.levelLink(MetricLevel.CLASS).doClick();
            assertFalse(selected(panel.levelLink(null)));
            assertTrue(selected(panel.levelLink(MetricLevel.CLASS)));
            assertFalse(selected(panel.levelLink(MetricLevel.METHOD)));
            assertEquals(AccessibleRole.HYPERLINK, panel.levelLink(MetricLevel.CLASS).getAccessibleContext()
                    .getAccessibleRole());
        });
    }

    private static boolean selected(ActionLink link) {
        return link.getAccessibleContext().getAccessibleStateSet().contains(AccessibleState.SELECTED);
    }

    public void testASingleLevelShowsNoLinks() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            assertFalse(panel.levelLinksShown());
        });
    }

    public void testTheChosenLevelSurvivesARefreshAndIsDroppedWhenItEmpties() {
        english(() -> {
            final SummaryPanel panel = panel();
            final List<HotSpot> mixed = List.of(hotSpot("A.big()", 30, Change.NONE), classHotSpot("A"));
            panel.show(new HotSpotReport(mixed, 850, true, false, 0));
            panel.levelLink(MetricLevel.CLASS).doClick();

            panel.show(new HotSpotReport(mixed, 850, true, true, 0));   // a snapshot: the Change column appears
            assertEquals(1, panel.hotSpotTable().getRowCount());

            panel.show(new HotSpotReport(List.of(hotSpot("A.big()", 30, Change.NONE),
                    hotSpot("A.small()", 12, Change.NONE)), 850, true, true, 0));   // no class hot spots left
            assertEquals(2, panel.hotSpotTable().getRowCount());
        });
    }

    public void testTheHotSpotTableHasSpeedSearch() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));

            assertNotNull(SpeedSearchSupply.getSupply(panel.hotSpotTable(), true));
        });
    }

    public void testColumnsAndRowsWithoutSnapshot() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));

            final JTable table = panel.hotSpotTable();
            assertEquals(6, table.getColumnCount());
            assertEquals("Element", table.getColumnName(HotSpotTableModel.ELEMENT_COLUMN));
            assertEquals("Metrics", table.getColumnName(HotSpotTableModel.COUNT_COLUMN));
            assertEquals("Explanation", table.getColumnName(HotSpotTableModel.EXPLANATION_COLUMN));
            assertEquals("A.big()", table.getValueAt(0, HotSpotTableModel.ELEMENT_COLUMN));
            assertEquals("method", table.getValueAt(0, HotSpotTableModel.LEVEL_COLUMN));
            assertEquals(1, table.getValueAt(0, HotSpotTableModel.COUNT_COLUMN));
            assertEquals("Cyclomatic 30 > error 20", table.getValueAt(0, HotSpotTableModel.EXPLANATION_COLUMN));
            assertEquals("Hot spots: 2 of 850 elements · errors: 1", panel.globalLineText());
            assertNull(panel.messageText());
        });
    }

    public void testTheExcessColumnShowsHowFarTheWorstMetricGoes() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));   // A.big() 30 and A.small() 12, limits 20 and 10
            final JTable table = panel.hotSpotTable();
            final int column = table.convertColumnIndexToView(HotSpotTableModel.EXCESS_COLUMN);
            assertEquals("Excess", table.getColumnName(column));
            assertEquals(0.5, (Double) table.getValueAt(0, column), 1e-9);
            final JLabel cell = (JLabel) table.prepareRenderer(table.getCellRenderer(0, column), 0, column);
            assertEquals("+50%", cell.getText());
            assertEquals(SwingConstants.RIGHT, cell.getHorizontalAlignment());
            assertEquals("Cyclomatic Complexity 30, beyond the error threshold > 20", Tooltips.shown(cell.getToolTipText()));
        });
    }

    public void testSortingByExcessIsNumeric() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(hotSpot("A.half()", 30, Change.NONE),
                    hotSpot("A.twice()", 60, Change.NONE)), 850, true, false, 0));
            final JTable table = panel.hotSpotTable();
            table.getRowSorter().setSortKeys(
                    List.of(new RowSorter.SortKey(HotSpotTableModel.EXCESS_COLUMN, SortOrder.DESCENDING)));

            final int element = table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);
            assertEquals("A.twice()", table.getValueAt(0, element));
        });
    }

    // A click on a header toggles the sort of its column: on Excess the first one puts the largest on top
    public void testTheFirstClickOnExcessSortsTheLargestFirst() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(hotSpot("A.half()", 30, Change.NONE),
                    hotSpot("A.twice()", 60, Change.NONE)), 850, true, false, 0));
            final JTable table = panel.hotSpotTable();
            final int element = table.convertColumnIndexToView(HotSpotTableModel.ELEMENT_COLUMN);

            table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
            assertEquals(List.of(new RowSorter.SortKey(HotSpotTableModel.EXCESS_COLUMN, SortOrder.DESCENDING)),
                    table.getRowSorter().getSortKeys());
            assertEquals("A.twice()", table.getValueAt(0, element));

            table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);
            assertEquals("A.half()", table.getValueAt(0, element));

            table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
            assertEquals(new RowSorter.SortKey(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING),
                    table.getRowSorter().getSortKeys().get(0));
            assertEquals(new RowSorter.SortKey(HotSpotTableModel.EXCESS_COLUMN, SortOrder.ASCENDING),
                    table.getRowSorter().getSortKeys().get(1));
        });
    }

    public void testTheModelSortsItsOwnRows() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(hotSpot("A.half()", 30, Change.NONE),
                    hotSpot("A.twice()", 60, Change.NONE)), 850, true, false, 0));
            final JTable table = panel.hotSpotTable();

            table.getRowSorter().toggleSortOrder(HotSpotTableModel.EXCESS_COLUMN);

            final HotSpotTableModel model = (HotSpotTableModel) table.getModel();
            assertEquals("A.twice()", model.elementAt(0));
            assertEquals(1, table.convertRowIndexToModel(1));
            assertEquals(List.of(new RowSorter.SortKey(HotSpotTableModel.EXCESS_COLUMN, SortOrder.DESCENDING)),
                    model.sortKeys());
        });
    }

    public void testASortKeepsTheSelectedHotSpot() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            final JTable table = panel.hotSpotTable();
            table.setRowSelectionInterval(1, 1);   // A.small()

            table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);

            assertEquals(0, table.getSelectedRow());
            assertEquals("A.small()", table.getValueAt(0, HotSpotTableModel.ELEMENT_COLUMN));
            assertTrue(panel.hotSpotTable().isSelectionRestored());
        });
    }

    public void testAtMostThreeSortKeysAreKept() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            final RowSorter<?> sorter = panel.hotSpotTable().getRowSorter();

            sorter.toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
            sorter.toggleSortOrder(HotSpotTableModel.LEVEL_COLUMN);
            sorter.toggleSortOrder(HotSpotTableModel.COUNT_COLUMN);
            sorter.toggleSortOrder(HotSpotTableModel.EXPLANATION_COLUMN);

            final List<? extends RowSorter.SortKey> keys = sorter.getSortKeys();
            assertEquals(3, keys.size());
            assertEquals(new RowSorter.SortKey(HotSpotTableModel.EXPLANATION_COLUMN, SortOrder.ASCENDING), keys.get(0));
            assertTrue(keys.stream().noneMatch(key -> key.getColumn() == HotSpotTableModel.ELEMENT_COLUMN));
        });
    }

    public void testAutoscrollDoesNotFollowTheSelectionAfterTheColumnsChange() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            final JTable table = panel.hotSpotTable();
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
            table.setRowSelectionInterval(1, 1);

            panel.show(report(true));

            assertEquals(7, table.getColumnCount());
            assertEquals("A.small()", table.getValueAt(table.getSelectedRow(), HotSpotTableModel.ELEMENT_COLUMN));
            assertTrue(panel.hotSpotTable().isSelectionRestored());
        });
    }

    public void testSnapshotAddsTheChangeColumnAndDifferences() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(true));

            final JTable table = panel.hotSpotTable();
            assertEquals(7, table.getColumnCount());
            assertEquals("New", table.getValueAt(0, HotSpotTableModel.CHANGE_COLUMN));
            assertEquals("", table.getValueAt(1, HotSpotTableModel.CHANGE_COLUMN));
            assertTrue(panel.globalLineText(), panel.globalLineText().endsWith("no longer hot spots: 3"));
        });
    }

    public void testTheSummaryShowsOnlyTheGlobalLineAndTheHotSpots() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            assertEquals("Hot spots: 2 of 850 elements · errors: 1", panel.globalLineText());
            assertEquals(2, panel.getComponent().getComponentCount());   // the line and the scroll pane of the table
        });
    }

    public void testAnEmptySummaryShowsOnlyTheMessage() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            assertEquals("nothing above it", 0, ((BorderLayout) panel.getComponent().getLayout())
                    .getLayoutComponent(BorderLayout.NORTH).getPreferredSize().height);
            assertEquals("No value is beyond a threshold · elements: 850", panel.messageText());
        });
    }

    public void testEmptyStates() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(), 850, false, false, 0));
            assertEquals("The metrics of this profile have no thresholds, so there are no hot spots. To set some, use "
                    + "Edit Thresholds...", panel.messageText());

            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            assertEquals("No value is beyond a threshold · elements: 850", panel.messageText());
        });
    }

    // U-12: a refresh with the same columns keeps their widths and order, and selects the same hot spot again
    public void testARefreshKeepsWidthsColumnOrderAndSelection() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            final JTable table = panel.hotSpotTable();
            table.getColumnModel().getColumn(1).setPreferredWidth(111);
            table.moveColumn(1, 2);
            table.setRowSelectionInterval(1, 1);
            assertEquals("A.small()", table.getValueAt(1, 2));

            panel.show(new HotSpotReport(List.of(hotSpot("A.small()", 12, Change.NONE),
                    hotSpot("A.big()", 30, Change.NONE)), 850, true, false, 0));

            assertEquals("Element", table.getColumnName(2));
            assertEquals(111, table.getColumnModel().getColumn(2).getPreferredWidth());
            assertEquals(0, table.getSelectedRow());
            assertEquals("A.small()", table.getValueAt(table.getSelectedRow(), 2));
        });
    }

    private static HotSpotReport longReport(int count) {
        final List<HotSpot> hotSpots = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            hotSpots.add(hotSpot("A.m" + String.format("%03d", i) + "()", 12, Change.NONE));
        }
        return new HotSpotReport(hotSpots, 850, true, false, 0);
    }

    private static JScrollPane scrollPaneOf(SummaryPanel panel) {
        return (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, panel.hotSpotTable());
    }

    // A panel with a size, laid out, so that its viewport has a height
    private static void layOut(SummaryPanel panel) {
        panel.getComponent().setSize(800, 300);
        panel.getComponent().validate();
        final JScrollPane scrollPane = scrollPaneOf(panel);
        scrollPane.setSize(800, 300);
        scrollPane.doLayout();
        scrollPane.getViewport().doLayout();
    }

    // MTR-139: a refresh reuses the scroll pane of the table
    public void testARefreshKeepsTheSameScrollPane() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(longReport(300));
            final JScrollPane first = scrollPaneOf(panel);
            assertNotNull(first);
            panel.show(longReport(299));
            assertSame(first, scrollPaneOf(panel));
            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            panel.show(longReport(300));
            assertSame(first, scrollPaneOf(panel));
        });
    }

    // The table of a panel with 300 hot spots, row 150 selected, the view scrolled to it
    private HotSpotTable scrolledToRow150(SummaryPanel panel) {
        panel.show(longReport(300));
        layOut(panel);
        final HotSpotTable table = panel.hotSpotTable();
        table.setRowSelectionInterval(150, 150);
        scrollPaneOf(panel).getViewport().setViewPosition(new Point(0, table.getCellRect(150, 0, true).y));
        assertTrue(scrollPaneOf(panel).getViewport().getViewPosition().y > 0);
        return table;
    }

    // MTR-139: the selected hot spot is in view again after a refresh that left the view elsewhere
    public void testARefreshBringsTheSelectedRowIntoView() {
        english(() -> {
            final SummaryPanel panel = panel();
            final HotSpotTable table = scrolledToRow150(panel);
            final JViewport viewport = scrollPaneOf(panel).getViewport();
            viewport.setViewPosition(new Point(0, 0));
            assertFalse(viewport.getViewRect().intersects(table.getCellRect(150, 0, true)));

            panel.show(longReport(300));

            assertEquals(150, table.getSelectedRow());
            final JViewport after = scrollPaneOf(panel).getViewport();
            assertTrue(after.getViewRect().intersects(table.getCellRect(150, 0, true)));
        });
    }

    // MTR-139: a refresh leaves the view where it was when the selected row is already in it
    public void testARefreshKeepsThePositionOfTheSelectedRow() {
        english(() -> {
            final SummaryPanel panel = panel();
            final HotSpotTable table = scrolledToRow150(panel);
            final JViewport viewportBefore = scrollPaneOf(panel).getViewport();
            final int before = viewportBefore.getViewPosition().y;

            panel.show(longReport(300));
            layOut(panel);

            assertEquals(150, table.getSelectedRow());
            // The same viewport: a new one would start at the top, whatever the table remembers
            assertSame(viewportBefore, scrollPaneOf(panel).getViewport());
            assertEquals(before, scrollPaneOf(panel).getViewport().getViewPosition().y);
        });
    }

    // MTR-139: when the selected hot spot goes (it was accepted), the view stays where it was
    public void testARefreshWithoutTheSelectedRowKeepsThePosition() {
        english(() -> {
            final SummaryPanel panel = panel();
            final HotSpotTable table = scrolledToRow150(panel);
            final JViewport viewportBefore = scrollPaneOf(panel).getViewport();
            final int before = viewportBefore.getViewPosition().y;

            final List<HotSpot> remaining = new ArrayList<>(longReport(300).hotSpots());
            remaining.remove(150);
            panel.show(new HotSpotReport(remaining, 850, true, false, 0));
            layOut(panel);

            assertEquals(-1, table.getSelectedRow());
            // The same viewport: a new one would start at the top, whatever the table remembers
            assertSame(viewportBefore, scrollPaneOf(panel).getViewport());
            assertEquals(before, scrollPaneOf(panel).getViewport().getViewPosition().y);
        });
    }

    // MTR-139: a list that shrinks past the old position shows its last rows, not an empty view
    public void testAShorterListKeepsTheViewWithinTheRows() {
        english(() -> {
            final SummaryPanel panel = panel();
            final HotSpotTable table = scrolledToRow150(panel);
            scrollPaneOf(panel).getViewport().setViewPosition(new Point(0, table.getCellRect(280, 0, true).y));
            table.clearSelection();

            panel.show(longReport(100));
            layOut(panel);

            final JViewport viewport = scrollPaneOf(panel).getViewport();
            assertTrue(viewport.getViewPosition().y > 0);
            assertTrue(viewport.getViewRect().intersects(table.getCellRect(99, 0, true)));
            assertTrue(viewport.getViewPosition().y + viewport.getExtentSize().height <= table.getHeight());
        });
    }

    // MTR-139: a Summary without height (in a tab that is not shown) is not scrolled to the row on a refresh
    public void testARefreshWithoutAViewportHeightLeavesThePosition() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(longReport(300));
            final HotSpotTable table = panel.hotSpotTable();
            table.setRowSelectionInterval(150, 150);
            final JViewport viewport = scrollPaneOf(panel).getViewport();
            assertEquals(0, viewport.getExtentSize().height);

            panel.show(longReport(300));

            assertEquals(0, scrollPaneOf(panel).getViewport().getViewPosition().y);
        });
    }

    // MTR-139: choosing a level refreshes the list as the other refreshes do
    public void testChoosingALevelKeepsTheSelectedRowInView() {
        english(() -> {
            final SummaryPanel panel = panel();
            final HotSpotTable table = scrolledToRow150(panel);
            final JViewport viewport = scrollPaneOf(panel).getViewport();
            viewport.setViewPosition(new Point(0, 0));

            panel.levelLink(null).doClick();

            assertEquals(150, table.getSelectedRow());
            assertTrue(scrollPaneOf(panel).getViewport().getViewRect()
                    .intersects(table.getCellRect(150, 0, true)));
        });
    }

    // R2-7: the hot spot selected again after a refresh or a sort is not opened by autoscroll; one the user selects is
    public void testAutoscrollDoesNotOpenTheHotSpotSelectedAgain() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            final HotSpotTable table = panel.hotSpotTable();
            final ResultsAutoscroll autoscroll = new ResultsAutoscroll();
            table.setRowSelectionInterval(1, 1);

            panel.show(report(false));
            autoscroll.scrollToSource(table);
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
            autoscroll.scrollToSource(table);
            final long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
            while (System.nanoTime() < end) {
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            }
            assertEquals(List.of(), opened);

            table.setRowSelectionInterval(0, 0);
            autoscroll.scrollToSource(table);
            PlatformTestUtil.waitWithEventsDispatching("autoscroll did not open the row",
                    () -> !opened.isEmpty(), 10);
            assertEquals(1, opened.size());
        });
    }

    public void testSortIsKeptAcrossARefreshWithTheSameColumnCount() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            final JTable table = panel.hotSpotTable();
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
            final List<? extends RowSorter.SortKey> before = table.getRowSorter().getSortKeys();

            panel.show(report(false));

            assertEquals(before, table.getRowSorter().getSortKeys());
        });
    }

    public void testSortKeyOnTheChangeColumnIsDroppedWhenItDisappears() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(true));
            final JTable table = panel.hotSpotTable();
            table.getRowSorter().setSortKeys(List.of(
                    new RowSorter.SortKey(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING),
                    new RowSorter.SortKey(HotSpotTableModel.CHANGE_COLUMN, SortOrder.DESCENDING)));

            panel.show(report(false));

            assertEquals(List.of(new RowSorter.SortKey(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING)),
                    table.getRowSorter().getSortKeys());
        });
    }

    public void testActionsUseTheHotSpotOfTheClickedRowEvenWhenSorted() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            final JTable table = panel.hotSpotTable();
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
            table.getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);
            assertEquals("A.small()", table.getValueAt(0, HotSpotTableModel.ELEMENT_COLUMN));

            panel.hotSpotTable().open(0, true);
            assertTrue(panel.hotSpotTable().showInTable(1));

            assertEquals("A.small()", opened.get(0));
            assertEquals("A.big()", shown.get(0));
        });
    }

    // U16: on macOS ctrl+click is button 1 with ctrl; with autoscroll it used to open the editor instead of the menu
    public void testASingleClickDoesNotOpenTheEditor() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean autoscroll = config.isAutoscroll();
        try {
            config.setAutoscroll(true);
            english(() -> {
                final SummaryPanel panel = panel();
                panel.show(report(false));

                click(panel.hotSpotTable(), 0, 1, InputEvent.CTRL_DOWN_MASK, 1);

                assertEquals(List.of(), opened);
            });
        } finally {
            config.setAutoscroll(autoscroll);
        }
    }

    public void testADoubleClickOpensWithTheFocus() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));

            click(panel.hotSpotTable(), 0, 1, 0, 2);

            assertEquals(List.of("A.big()"), opened);
            assertEquals(List.of(true), focuses);
        });
    }

    // U16: PopupHandler opens the menu with the popup trigger of the platform, which is ctrl+click on macOS
    public void testTheHotSpotMenuIsAPopupHandler() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));

            assertTrue(Arrays.stream(panel.hotSpotTable().getMouseListeners())
                    .anyMatch(PopupHandler.class::isInstance));
        });
    }

    public void testShowInTableFromTheMenu() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));

            // Showing the popup needs a visible invoker, so the menu is built and its action run directly
            final AnAction[] items = HotSpotTableTest.itemsOf(panel.hotSpotTable().menu(1, new Point(0, 0)));
            assertEquals(5, items.length);
            assertEquals("Jump to Source", items[0].getTemplatePresentation().getText());
            assertEquals("Show in Table", items[1].getTemplatePresentation().getText());
            assertEquals("Copy", items[2].getTemplatePresentation().getText());
            assertEquals("Copy as Markdown", items[3].getTemplatePresentation().getText());
            assertEquals("Copy All as Markdown", items[4].getTemplatePresentation().getText());
            items[1].actionPerformed(TestActionEvent.createTestEvent(items[1]));

            assertEquals(List.of("A.small()"), shown);
        });
    }

    // The rows may change while the menu is open, as when a calculation of the same results ends
    public void testShowInTableFromTheMenuShowsTheHotSpotItWasOpenedOn() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            final AnAction showInTable = panel.hotSpotTable().menu(1, new Point(0, 0)).getChildActionsOrStubs()[1];

            panel.show(new HotSpotReport(List.of(hotSpot("A.worse()", 40, Change.NONE),
                    hotSpot("A.big()", 30, Change.NONE), hotSpot("A.small()", 12, Change.NONE)), 850, true, false, 0));
            showInTable.actionPerformed(TestActionEvent.createTestEvent(showInTable));
            panel.show(new HotSpotReport(List.of(hotSpot("A.big()", 30, Change.NONE)), 850, true, false, 0));
            showInTable.actionPerformed(TestActionEvent.createTestEvent(showInTable));

            assertEquals(List.of("A.small()", "A.small()"), shown);
        });
    }

    // A comparison that starts or ends while the menu is open gives the table another model
    public void testExpandAllFromTheMenuExpandsTheRowsShownNow() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(nestedReport(false), HotSpotFixture.TYPES);
            final DefaultActionGroup menu = panel.hotSpotTable().menu(0, new Point(0, 0));
            final int collapsed = panel.hotSpotTable().getRowCount();

            panel.show(nestedReport(true), HotSpotFixture.TYPES);
            perform(menu, "Expand All");
            assertEquals(collapsed + 4, panel.hotSpotTable().getRowCount());
            perform(menu, "Collapse All");
            assertEquals(collapsed, panel.hotSpotTable().getRowCount());
        });
    }

    private static void perform(DefaultActionGroup menu, String text) {
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (text.equals(item.getTemplatePresentation().getText())) {
                item.actionPerformed(TestActionEvent.createTestEvent(item));
                return;
            }
        }
        throw new AssertionError("No item " + text);
    }

    public void testTheTextsFollowTheLanguageOfThePlugin() {
        final SummaryPanel panel = panel();
        english(() -> panel.show(nestedReport(false), HotSpotFixture.TYPES));
        assertEquals("All", panel.levelLink(null).getText());
        assertEquals("Element", headers(panel).get(HotSpotTableModel.ELEMENT_COLUMN));

        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            panel.show(nestedReport(false), HotSpotFixture.TYPES);
            assertEquals("Todos", panel.levelLink(null).getText());
            final HotSpotTable table = panel.hotSpotTable();
            final List<Object> names = new ArrayList<>();
            for (int column = 0; column < table.getColumnCount(); column++) {
                names.add(table.getModel().getColumnName(table.convertColumnIndexToModel(column)));
            }
            assertEquals(names, headers(panel));
            assertEquals("Elemento", headers(panel).get(HotSpotTableModel.ELEMENT_COLUMN));
            return null;
        });
    }

    private static List<Object> headers(SummaryPanel panel) {
        final List<Object> headers = new ArrayList<>();
        panel.hotSpotTable().getColumnModel().getColumns().asIterator()
                .forEachRemaining(column -> headers.add(column.getHeaderValue()));
        return headers;
    }

    // Tab in a JTable moves to the next cell; in the Summary it moves to the next component
    public void testTabLeavesTheHotSpotTable() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));

            for (JTable table : List.of(panel.hotSpotTable())) {
                assertEquals(Set.of(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0)),
                        table.getFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS));
                assertEquals(Set.of(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK)),
                        table.getFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS));
            }
        });
    }

    public void testSeverityCellsHaveATextForTooltipsAndScreenReaders() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            assertSeverityCell(panel.hotSpotTable(), 0, "Error");
            assertSeverityCell(panel.hotSpotTable(), 1, "Warning");
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            assertSeverityCell(panel.hotSpotTable(), 0, "Error");
            assertSeverityCell(panel.hotSpotTable(), 1, "Aviso");
            return null;
        });
    }

    private static void assertSeverityCell(JTable table, int row, String expected) {
        final JComponent cell = (JComponent) table.prepareRenderer(table.getCellRenderer(row, 0), row, 0);
        assertEquals(expected, Tooltips.shown(cell.getToolTipText()));
        assertEquals(expected, cell.getAccessibleContext().getAccessibleName());
    }

    public void testAMetricNotCalculatedAsksForARecalculation() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(), 850, false, true, true, false, 0));
            assertEquals("The metrics with thresholds were not calculated in this run. Calculate them again"
                    + " · elements: 850", panel.messageText());
        });
    }

    // The message is above the link of the accepted elements, in a panel of its own
    private static JLabel messageOf(SummaryPanel panel) {
        return UIUtil.uiTraverser(panel.showAcceptedLink().getParent()).filter(JLabel.class).first();
    }

    // Two hot spots and one with every value accepted, shown or left out
    private static HotSpotReport withAccepted(boolean shown) {
        final HotSpot known = hotSpot("A.known()", 25, Change.NONE);
        final Metric metric = known.mostExceeded().metric();
        final HotSpot accepted = new HotSpot(known.level(), known.element(), known.crossings(), Change.NONE,
                Map.of(metric, new Acceptance(metric.getId(), known.element(), 25, null)));
        final List<HotSpot> hotSpots = new ArrayList<>(report(false).hotSpots());
        if (shown) {
            hotSpots.add(1, accepted);
        }
        return new HotSpotReport(hotSpots, 850, true, true, false, false, 0, 1, shown);
    }

    // SUM-09: the count of the accepted elements was a text to read, and a button far from it showed them
    public void testTheCountOfTheAcceptedElementsShowsAndHidesThem() {
        english(() -> {
            final SummaryPanel panel = panel();
            final List<Boolean> asked = new ArrayList<>();
            panel.setShowAccepted(asked::add);

            panel.show(withAccepted(false));
            assertTrue(panel.acceptedLink().isVisible());
            assertEquals("Accepted, hidden: 1", panel.acceptedLink().getText());
            assertEquals("Show the accepted hot spots", Tooltips.shown(panel.acceptedLink().getToolTipText()));
            panel.acceptedLink().doClick();
            assertEquals(List.of(true), asked);

            panel.show(withAccepted(true));
            assertEquals("Accepted: 1", panel.acceptedLink().getText());
            assertEquals("Hide the accepted hot spots", Tooltips.shown(panel.acceptedLink().getToolTipText()));
            panel.acceptedLink().doClick();
            assertEquals(List.of(true, false), asked);

            // Copy as Markdown keeps the whole line
            assertTrue(panel.globalLineText(), panel.globalLineText().endsWith(" · accepted: 1"));

            panel.show(report(false));
            assertFalse(panel.acceptedLink().isVisible());
        });
        spanish(() -> {
            final SummaryPanel panel = panel();
            panel.show(withAccepted(false));
            assertEquals("Aceptados, ocultos: 1", panel.acceptedLink().getText());
            assertEquals("Mostrar los puntos calientes aceptados",
                    Tooltips.shown(panel.acceptedLink().getToolTipText()));
        });
    }

    public void testALinkUnderTheMessageShowsTheAcceptedHotSpots() {
        english(() -> {
            final SummaryPanel panel = panel();
            final List<Boolean> asked = new ArrayList<>();
            panel.setShowAccepted(asked::add);

            panel.show(new HotSpotReport(List.of(), 850, true, true, false, false, 0, 2, false));
            assertEquals("No hot spots besides the accepted ones · elements: 850 · accepted, hidden: 2",
                    panel.messageText());
            assertTrue(panel.showAcceptedLink().isVisible());
            assertEquals("Show the accepted hot spots", panel.showAcceptedLink().getText());
            panel.showAcceptedLink().doClick();
            assertEquals(List.of(true), asked);

            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            assertFalse(panel.showAcceptedLink().isVisible());
        });
    }

    // The link that had the focus may go with the refresh that it asks for
    public void testTheFocusLeavesALinkThatIsNoLongerShown() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(withAccepted(false));
            assertSame(panel.acceptedLink(), panel.focusToRestore(panel.acceptedLink()));

            panel.show(report(false));
            assertSame(panel.hotSpotTable(), panel.focusToRestore(panel.acceptedLink()));
        });
    }

    public void testTheFirstLineSaysWhatAHotSpotIs() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            assertEquals("A hot spot is an element with at least one metric beyond a threshold of the profile."
                    + " The total counts all the elements measured.",
                    Tooltips.shown(globalLineOf(panel).getToolTipText()));
        });
    }

    private static JLabel globalLineOf(SummaryPanel panel) {
        return UIUtil.uiTraverser(panel.getComponent()).filter(JLabel.class)
                .filter(label -> label.getText() != null && label.getText().startsWith("<html>Hot spots: "))
                .first();
    }

    // SUM-09: a red icon on a row with nothing left to look at is a false alarm
    public void testTheSeverityOfAnAcceptedHotSpotIsGrayAndSaysSo() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(withAccepted(true));
            final JTable table = panel.hotSpotTable();

            assertSeverityCell(table, 0, "Error");
            assertSame(AllIcons.General.Error, severityIcon(table, 0));
            assertSeverityCell(table, 1, "Error (accepted)");
            assertEquals(IconLoader.getDisabledIcon(AllIcons.General.Error), severityIcon(table, 1));
            assertSeverityCell(table, 2, "Warning");
            assertSame(AllIcons.General.Warning, severityIcon(table, 2));
        });
        spanish(() -> {
            final SummaryPanel panel = panel();
            panel.show(withAccepted(true));
            assertSeverityCell(panel.hotSpotTable(), 1, "Error (aceptado)");
        });
    }

    private static Icon severityIcon(JTable table, int row) {
        return ((JLabel) table.prepareRenderer(table.getCellRenderer(row, 0), row, 0)).getIcon();
    }

    public void testFocusGoesToTheMessageWhenTheRefreshEmptiesTheReport() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            final JLabel message = messageOf(panel);
            assertSame(message, SummaryPanel.focusAfterRefresh(panel.hotSpotTable(), panel.getComponent(), message,
                    panel.hotSpotTable()));
        });
    }

    public void testFocusMovesFromTheMessageToTheHotSpotTableWhenTheRefreshBringsHotSpots() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            final JLabel message = messageOf(panel);
            panel.show(report(false));
            assertSame(panel.hotSpotTable(), panel.focusToRestore(message));
        });
    }

    public void testFocusStaysOnTheMessageWhenTheRefreshLeavesTheReportEmpty() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            final JLabel message = messageOf(panel);
            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            assertSame(message, panel.focusToRestore(message));
        });
    }

    public void testFocusStaysOnTheTableThatIsStillShown() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            assertSame(panel.hotSpotTable(), SummaryPanel.focusAfterRefresh(panel.hotSpotTable(),
                    panel.getComponent(), panel.hotSpotTable()));
        });
    }

    public void testFocusIsNotTakenWhenTheSummaryDidNotHaveIt() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            assertNull(SummaryPanel.focusAfterRefresh(null, panel.getComponent(),
                    messageOf(panel), panel.hotSpotTable()));
        });
    }

    public void testTheMessageCanTakeTheFocus() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            assertTrue(messageOf(panel).isFocusable());
        });
    }

    // Keyboard users without a screen reader see where the focus is when the message has it
    public void testTheMessageShowsWhenItHasTheFocus() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(new HotSpotReport(List.of(), 850, true, false, 0));
            final JComponent message = messageOf(panel);
            final Insets unfocused = message.getBorder().getBorderInsets(message);
            for (FocusListener listener : message.getFocusListeners()) {
                listener.focusGained(new FocusEvent(message, FocusEvent.FOCUS_GAINED));
            }
            final Border focused = message.getBorder();
            assertNotSame(SummaryPanel.MESSAGE_BORDER, focused);
            assertEquals(unfocused, focused.getBorderInsets(message));   // the text does not move
            for (FocusListener listener : message.getFocusListeners()) {
                listener.focusLost(new FocusEvent(message, FocusEvent.FOCUS_LOST));
            }
            assertSame(SummaryPanel.MESSAGE_BORDER, message.getBorder());
        });
    }

    public void testSeverityIsTheAccessibleNameOfTheCell() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            assertEquals("Error", accessibleNameAt(panel.hotSpotTable(), 0));
            assertEquals("Warning", accessibleNameAt(panel.hotSpotTable(), 1));
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final SummaryPanel panel = panel();
            panel.show(report(false));
            assertEquals("Error", accessibleNameAt(panel.hotSpotTable(), 0));
            assertEquals("Aviso", accessibleNameAt(panel.hotSpotTable(), 1));
            return null;
        });
    }

    // A notice wraps to the width it is given and grows to show all its lines, as in a tool window docked to a side,
    // and shrinks back when it is wide again. Its height follows its width from the layout after the one that gave it
    public void testANoticeWrapsToANarrowWidthAndGrowsToShowAllItsLines() {
        final WrappingText notice = new WrappingText();
        final String line = "Package, module and project metrics of this run cover only the files changed since main "
                + "and the uncommitted changes, not the whole project.";
        notice.setText(LiteralText.html(List.of(line, line)));
        final int unwrapped = notice.getPreferredSize().height;
        final JPanel panel = new JPanel(new java.awt.BorderLayout());
        panel.add(notice, java.awt.BorderLayout.NORTH);

        panel.setSize(200, 1000);
        panel.doLayout();
        panel.doLayout();
        final int narrow = notice.getHeight();
        assertTrue(narrow + " <= 2 * " + unwrapped, narrow > 2 * unwrapped);
        assertEquals(narrow, notice.getPreferredSize().height);

        panel.setSize(5000, 1000);
        panel.doLayout();
        panel.doLayout();
        assertEquals(unwrapped, notice.getHeight());
    }

    // A container that ends its layout is valid, whatever was asked for while it was in it: the layout with the height of
    // the new lines is asked for afterwards
    public void testANoticeOfAnotherWidthAsksForAnotherLayoutAfterTheOneInCourse() {
        final WrappingText notice = new WrappingText();
        notice.setText(LiteralText.html(List.of("Git failed in a directory with a long path: could not read it")));
        final JPanel panel = new JPanel(new java.awt.BorderLayout());
        panel.add(notice, java.awt.BorderLayout.NORTH);
        final List<JComponent> asked = new ArrayList<>();
        final RepaintManager manager = RepaintManager.currentManager(panel);
        RepaintManager.setCurrentManager(new RepaintManager() {
            @Override
            public void addInvalidComponent(JComponent component) {
                asked.add(component);
            }
        });
        try {
            panel.setSize(120, 1000);
            panel.doLayout();
            asked.clear();
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            assertEquals(List.of(notice), asked);
        } finally {
            RepaintManager.setCurrentManager(manager);
        }
    }

    private static String accessibleNameAt(JTable table, int row) {
        return table.getAccessibleContext().getAccessibleTable().getAccessibleAt(row, 0).getAccessibleContext()
                .getAccessibleName();
    }
}
