package stau.metro.ui.results;

import com.intellij.ide.TreeExpander;
import com.intellij.pom.Navigatable;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.run.ElementPlace;
import stau.metro.run.ElementPlaces;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.testutil.Tooltips;

import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The Summary with its hot spots grouped by package, as the user reads and drives it.
public class SummaryGroupsTest extends BasePlatformTestCase {

    // As those of HotSpotFixture, whose classes are of the package p, with one more class and hot spots of packages
    private static final Map<String, MetricLevel> TYPES = Map.of("p.Big", MetricLevel.CLASS, "p.Util",
            MetricLevel.CLASS, "q.r.Order", MetricLevel.CLASS);

    private final List<String> opened = new ArrayList<>();
    private final MetricsRun run = new MetricsRun();

    private void place(MetricLevel level, String element, @Nullable String module, String packageName) {
        run.getResults(level).setPlaceForMeasuredObject(element, new ElementPlace(module, packageName));
    }

    private static List<HotSpot> hotSpots() {
        final List<HotSpot> hotSpots = new ArrayList<>(HotSpotFixture.nested());
        hotSpots.add(1, HotSpotFixture.method("q.r.Order.total()", 50, Change.NONE));
        hotSpots.add(HotSpotFixture.type(MetricLevel.PACKAGE, "p", 11));
        return hotSpots;
    }

    private SummaryPanel panel(String moduleOfOrder) {
        for (HotSpot hotSpot : HotSpotFixture.nested()) {
            place(hotSpot.level(), hotSpot.element(), "app", "p");
        }
        place(MetricLevel.CLASS, "p.Util", "app", "p");
        place(MetricLevel.CLASS, "q.r.Order", moduleOfOrder, "q.r");
        place(MetricLevel.METHOD, "q.r.Order.total()", moduleOfOrder, "q.r");
        final SummaryPanel panel = new SummaryPanel((level, element) -> () -> new RecordingNavigatable(element),
                (level, element) -> true);
        panel.setGroupByPackage(true);
        panel.hotSpotTable().setSize(900, 400);
        show(panel, hotSpots());
        panel.hotSpotTable().doLayout();
        return panel;
    }

    private SummaryPanel panel() {
        return panel("app");
    }

    private void show(SummaryPanel panel, List<HotSpot> hotSpots) {
        panel.show(new HotSpotReport(hotSpots, 850, true, false, 0), HotSpotGroups.group(hotSpots, TYPES), List.of(),
                Map.of(), false, ElementPlaces.of(run));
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

    private static HotSpotTableModel model(SummaryPanel panel) {
        return (HotSpotTableModel) panel.hotSpotTable().getModel();
    }

    // The names of the rows as they are shown, each one level in from the row it is inside of
    private static List<String> rows(SummaryPanel panel) {
        final HotSpotTableModel model = model(panel);
        final List<String> rows = new ArrayList<>();
        for (int row = 0; row < model.getRowCount(); row++) {
            rows.add("  ".repeat(model.depthAt(row)) + model.shownName(row));
        }
        return rows;
    }

    private static void key(JTable table, int keyCode) {
        final Object binding = table.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(keyCode, 0));
        assertNotNull("no binding for " + keyCode, binding);
        table.getActionMap().get(binding).actionPerformed(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, null));
    }

    private static JLabel cell(JTable table, int row, int column) {
        final int c = table.convertColumnIndexToView(column);
        return (JLabel) table.getCellRenderer(row, c)
                .getTableCellRendererComponent(table, table.getValueAt(row, c), false, false, row, c);
    }

    public void testTheHotSpotsAreUnderTheirPackageOrderedByItsWorst() {
        final SummaryPanel panel = panel();
        assertEquals(List.of("p", "  Util", "  Big", "  KKt.top()", "q.r", "  Order"), rows(panel));

        panel.setGroupByPackage(false);
        assertEquals(List.of("p.Util", "q.r.Order", "p.Big", "p.KKt.top()", "p"), rows(panel));
    }

    // The box beside the filters says what the toggle under the eye does, and the view stores and shows what it asks for
    public void testTheBoxOfTheFiltersGroupsByPackage() {
        final SummaryPanel panel = panel();
        final JCheckBox box = panel.filters().groupByPackageBox();
        assertEquals(english(() -> "Group by Package"), english(() -> {
            panel.setGroupByPackage(true);
            return box.getText();
        }));
        assertTrue(box.isVisible());
        assertTrue(box.isSelected());

        box.doClick();
        assertFalse(panel.isGroupByPackage());
        assertEquals(List.of("p.Util", "q.r.Order", "p.Big", "p.KKt.top()", "p"), rows(panel));

        panel.setGroupByPackage(true);
        assertTrue("the toggle under the eye", box.isSelected());
    }

    public void testWithSeveralModulesThePackagesAreUnderThem() {
        assertEquals(List.of("app", "  p", "    Util", "    Big", "    KKt.top()", "lib", "  q.r", "    Order"),
                rows(panel("lib")));
    }

    public void testTheRowOfAPackageCountsWhatItHasInside() {
        english(() -> {
            final SummaryPanel panel = panel();
            // the six hot spots inside first, which a narrow column would cut, and then its own value
            assertEquals("inside: 6 · errors: 3 · Cyclomatic 11 > warning 10",
                    panel.hotSpotTable().getValueAt(0, HotSpotTableModel.EXPLANATION_COLUMN));
            assertEquals("inside: 1 · errors: 1",
                    panel.hotSpotTable().getValueAt(4, HotSpotTableModel.EXPLANATION_COLUMN));

            panel.filters().nameField().setText("Big");
            assertEquals(List.of("p", "  Big"), rows(panel));
            assertEquals("shown: 3 of 6 · errors: 2",
                    panel.hotSpotTable().getValueAt(0, HotSpotTableModel.EXPLANATION_COLUMN));
            final String tooltip = Tooltips.shown(cell(panel.hotSpotTable(), 0, HotSpotTableModel.EXPLANATION_COLUMN)
                    .getToolTipText());
            assertTrue(tooltip, tooltip.contains("hot spots shown: 3 of 6 · errors: 2"));
        });
        spanish(() -> assertEquals("dentro: 1 · errores: 1",
                panel().hotSpotTable().getValueAt(4, HotSpotTableModel.EXPLANATION_COLUMN)));
    }

    public void testRightAndLeftWorkAsInATree() {
        final SummaryPanel panel = panel();
        final HotSpotTable table = panel.hotSpotTable();
        table.setRowSelectionInterval(0, 0);

        key(table, KeyEvent.VK_RIGHT);   // p is open: to its first class
        assertEquals(1, table.getSelectedRow());
        key(table, KeyEvent.VK_RIGHT);   // opens Util
        assertEquals(1, table.getSelectedRow());
        assertEquals("    parse()", rows(panel).get(2));
        key(table, KeyEvent.VK_RIGHT);
        assertEquals(2, table.getSelectedRow());

        key(table, KeyEvent.VK_LEFT);    // to its class
        assertEquals(1, table.getSelectedRow());
        key(table, KeyEvent.VK_LEFT);    // closes it
        assertEquals("  Big", rows(panel).get(2));
        key(table, KeyEvent.VK_LEFT);    // to its package
        assertEquals(0, table.getSelectedRow());
        key(table, KeyEvent.VK_LEFT);
        assertEquals(List.of("p", "q.r", "  Order"), rows(panel));
        assertEquals(List.of(), opened);
    }

    public void testEnterAndADoubleClickFoldAPackageAndOpenAClass() {
        final SummaryPanel panel = panel();
        final HotSpotTable table = panel.hotSpotTable();
        table.setRowSelectionInterval(4, 4);
        key(table, KeyEvent.VK_ENTER);
        assertEquals(5, table.getRowCount());
        final Rectangle cell = table.getCellRect(4, 0, true);
        final MouseEvent clicked = new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                (int) cell.getCenterX(), (int) cell.getCenterY(), 2, false, MouseEvent.BUTTON1);
        for (MouseListener listener : table.getMouseListeners()) {
            listener.mouseClicked(clicked);
        }
        assertEquals(6, table.getRowCount());
        assertEquals(List.of(), opened);

        assertFalse(table.followsSelection(4));
        assertTrue(table.followsSelection(5));
        table.setRowSelectionInterval(5, 5);
        key(table, KeyEvent.VK_ENTER);
        assertEquals(6, table.getRowCount());
    }

    public void testExpandAllAndCollapseAll() {
        final SummaryPanel panel = panel();
        final TreeExpander expander = panel.hotSpotTable().treeExpander();
        assertNotNull(expander);
        assertTrue(expander.canExpand());
        expander.expandAll();
        assertEquals(11, panel.hotSpotTable().getRowCount());
        assertFalse(expander.canExpand());
        expander.collapseAll();
        assertEquals(List.of("p", "q.r"), rows(panel));
        assertFalse(expander.canCollapse());

        panel.setGroupByPackage(false);
        final List<HotSpot> flat = List.of(HotSpotFixture.method("p.KKt.top()", 12, Change.NONE));
        show(panel, flat);
        assertNull("nothing to expand", panel.hotSpotTable().treeExpander());
    }

    // What the user folded stays so when the results are updated
    public void testTheFoldedPackagesSurviveAnUpdateAndTheSort() {
        final SummaryPanel panel = panel();
        final HotSpotTable table = panel.hotSpotTable();
        table.setRowSelectionInterval(0, 0);
        key(table, KeyEvent.VK_LEFT);
        table.getRowSorter().setSortKeys(List.of(new RowSorter.SortKey(HotSpotTableModel.ELEMENT_COLUMN,
                SortOrder.DESCENDING)));
        assertEquals(List.of("q.r", "  Order", "p"), rows(panel));

        show(panel, hotSpots());

        assertEquals(List.of("q.r", "  Order", "p"), rows(panel));
        assertEquals(2, table.getSelectedRow());
    }

    public void testNextHotSpotGoesThroughThePackagesAndOpensThem() {
        final SummaryPanel panel = panel();
        panel.hotSpotTable().treeExpander().collapseAll();
        final List<String> visited = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            panel.goToHotSpot(true);
            visited.add(panel.selectedHotSpot().element());
        }
        assertEquals(List.of("p", "p.Util.parse()", "p.Util.format()", "p.Big", "p.Big.sign()", "p.Big.verify()",
                "p.KKt.top()", "q.r.Order.total()"), visited);
        assertEquals(visited, opened);
        panel.goToHotSpot(true);
        assertEquals("round at the end", "p", panel.selectedHotSpot().element());
    }

    public void testTheAccessibleNameSaysWhetherAPackageIsOpenAndWhatItHas() {
        english(() -> {
            final SummaryPanel panel = panel();
            final HotSpotTable table = panel.hotSpotTable();
            assertEquals("p, expanded, hot spots inside: 6 · errors: 3",
                    cell(table, 0, HotSpotTableModel.ELEMENT_COLUMN).getAccessibleContext().getAccessibleName());
            table.setRowSelectionInterval(4, 4);
            key(table, KeyEvent.VK_LEFT);
            assertEquals("q.r, collapsed, hot spots inside: 1 · errors: 1",
                    cell(table, 4, HotSpotTableModel.ELEMENT_COLUMN).getAccessibleContext().getAccessibleName());
        });
    }

    // The numbers of a package that is no hot spot are those of the worst inside, said in the tooltip; it has no commits
    public void testThePackageShowsTheWorstInsideInGrayAndNoCommits() {
        english(() -> {
            final SummaryPanel panel = panel();
            panel.showFrequency(new ChangeFrequency(LocalDate.of(2025, 12, 22),
                    Map.of(MetricLevel.METHOD, Map.of("q.r.Order.total()", 10)), List.of()));
            final HotSpotTable table = panel.hotSpotTable();
            final JLabel excess = cell(table, 4, HotSpotTableModel.EXCESS_COLUMN);
            assertEquals("+150%", excess.getText());
            assertTrue(Tooltips.shown(excess.getToolTipText()),
                    Tooltips.shown(excess.getToolTipText()).contains("Order.total()"));
            assertEquals("Error in Order.total()", Tooltips.shown(cell(table, 4, HotSpotTableModel.SEVERITY_COLUMN)
                    .getToolTipText()));
            assertEquals("", cell(table, 4, HotSpotTableModel.COMMITS_COLUMN).getText());
            assertEquals("10", cell(table, 5, HotSpotTableModel.COMMITS_COLUMN).getText());
        });
    }

    public void testAChosenLevelStaysUnderThePackages() {
        final SummaryPanel panel = panel();
        panel.levelLink(MetricLevel.METHOD).doClick();
        assertEquals(List.of("p", "  Util.parse()", "  Big.sign()", "  Big.verify()", "  KKt.top()", "  Util.format()",
                "q.r", "  Order.total()"), rows(panel));
        panel.levelLink(MetricLevel.PACKAGE).doClick();
        assertEquals(List.of("p"), rows(panel));
        assertFalse(model(panel).isNested());
    }

    // The elements copied have their whole names, as a row is read alone there
    public void testCopyAllHasTheRowsOfThePackages() {
        english(() -> {
            final SummaryPanel panel = panel();
            final String markdown = panel.hotSpotTable().allAsMarkdown();
            assertTrue(markdown, markdown.contains("| p |"));
            assertTrue(markdown, markdown.contains("| q.r.Order.total() |"));
            assertTrue(markdown, markdown.contains("inside: 6 · errors: 3"));
        });
    }

    // Results from a snapshot file do not say where their elements are: they stay as they are without groups
    public void testWithoutThePlacesTheClassesStayOnTheirOwn() {
        final SummaryPanel panel = new SummaryPanel((level, element) -> null, (level, element) -> true);
        panel.setGroupByPackage(true);
        panel.show(new HotSpotReport(HotSpotFixture.nested(), 850, true, false, 0), HotSpotFixture.TYPES);
        assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), rows(panel));
        assertEquals(Set.of(), model(panel).expanded());
    }
}
