package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.JBUI;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.settings.MetricDisplaySpecification;

import javax.swing.*;
import javax.swing.table.JTableHeader;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.List;

public class MetricTableMouseListenerTest extends BasePlatformTestCase {

    // The profile the results are shown with
    private static MetricsProfile selectedProfile() {
        return MetricsProfileRepository.getInstance().getSelectedProfile();
    }

    private JTable table;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 3.0);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", 1.0);
        // A saved layout where the user dragged the element-name column to the second position
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        specification.getSpecification(MetricLevel.METHOD)
                .setColumnOrder(new ArrayList<>(List.of("method.loc", "@element", "method.cc")));
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();
        table = display.getTable(MetricLevel.METHOD);
        assertTrue(((MetricTableModel) table.getModel()).isElementColumn(1));
    }

    private static <T extends MouseListener> T listener(Component component, Class<T> type) {
        for (MouseListener listener : component.getMouseListeners()) {
            if (type.isInstance(listener)) {
                return type.cast(listener);
            }
        }
        throw new AssertionError("No " + type.getSimpleName() + " on " + component);
    }

    public void testElementColumnFollowsTheSavedOrder() {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        assertEquals(1, model.getElementColumn());
        assertEquals("A.m()", model.getValueAt(0, model.getElementColumn()));
    }

    public void testDefaultWidthsSizeTheMovedElementColumn() {
        // No saved widths: each column is sized to its content, and those of one digit get the least width
        assertTrue(table.getColumnModel().getColumn(1).getPreferredWidth() > JBUI.scale(100));
        assertEquals(JBUI.scale(56), table.getColumnModel().getColumn(0).getPreferredWidth());
        assertEquals(JBUI.scale(56), table.getColumnModel().getColumn(2).getPreferredWidth());
    }

    private static List<String> texts(DefaultActionGroup menu) {
        final List<String> texts = new ArrayList<>();
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (!(item instanceof Separator)) {
                texts.add(item.getTemplatePresentation().getText());
            }
        }
        return texts;
    }

    private static void run(DefaultActionGroup menu, String text) {
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (text.equals(item.getTemplatePresentation().getText())) {
                item.actionPerformed(TestActionEvent.createTestEvent(item));
                return;
            }
        }
        throw new AssertionError("No item " + text);
    }

    // Its Charts... are those of the first metric column that has them
    public void testMenuOfTheMovedElementColumnSortsAndOpensTheCharts() {
        final DefaultActionGroup menu = ColumnMenu.create(getProject(), table, 1);
        assertEquals(List.of("Charts...", "Sort Ascending", "Sort Descending", "Worst First", "Columns", "Reset Layout"),
                texts(menu));
    }

    public void testMenuOfAMetricColumn() {
        final DefaultActionGroup menu = ColumnMenu.create(getProject(), table, 0);
        assertEquals(List.of("Charts...", "Show on Map", "Explain This Metric", "Sort Ascending", "Sort Descending",
                "Worst First", "Hide Column", "Columns", "Reset Layout"), texts(menu));
        final AnAction[] items = menu.getChildActionsOrStubs();
        assertEquals(11, items.length);
        assertEquals("Explain This Metric", items[2].getTemplatePresentation().getText());
        assertTrue(items[3] instanceof Separator);
    }

    public void testMenuOfAMetricColumnWithASnapshotStillExplainsTheMetric() {
        final MetricsResult previous = new MetricsResult();
        previous.postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 2.0);
        previous.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", 1.0);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        model.setSnapshotResults(previous);
        assertTrue(model.hasSnapshot());
        final DefaultActionGroup menu = ColumnMenu.create(getProject(), table, 0);
        assertEquals(List.of("Charts...", "Show on Map", "Explain This Metric", "Sort Ascending", "Sort Descending",
                "Sort by Change", "Sort by Relative Change", "Worst First", "Hide Column", "Columns", "Reset Layout"),
                texts(menu));
    }

    // In an IDE without the charts module (Android Studio, or the Charts plugin disabled) no charts provider loads
    public void testMenuOfAMetricColumnWithoutCharts() {
        ExtensionTestUtil.maskExtensions(ChartsProvider.EP_NAME, List.of(), getTestRootDisposable());

        final DefaultActionGroup menu = ColumnMenu.create(getProject(), table, 0);

        assertEquals(List.of("Show on Map", "Explain This Metric", "Sort Ascending", "Sort Descending", "Worst First",
                "Hide Column", "Columns", "Reset Layout"), texts(menu));
        assertTrue(menu.getChildActionsOrStubs()[2] instanceof Separator);
    }

    // MTR-82: the evolution of a column needs the date of the run, to find it among the runs of the history
    public void testMenuOfAMetricColumnOfADatedRunHasEvolution() {
        final MetricsRun run = new MetricsRun();
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 3.0);
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        final JTable dated = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) dated.getModel();
        final int column = dated.convertColumnIndexToView(model.getElementColumn() == 0 ? 1 : 0);

        final DefaultActionGroup menu = ColumnMenu.create(getProject(), dated, column);

        assertEquals(List.of("Charts...", "Evolution...", "Show on Map", "Explain This Metric", "Sort Ascending",
                "Sort Descending", "Worst First", "Hide Column", "Columns", "Reset Layout"), texts(menu));

        ExtensionTestUtil.maskExtensions(ChartsProvider.EP_NAME, List.of(), getTestRootDisposable());
        assertFalse(texts(ColumnMenu.create(getProject(), dated, column)).contains("Evolution..."));
    }

    // A recursive metric has no total and no mean: there is only the value of a selected row to follow
    public void testTheEvolutionOfARecursiveMetricNeedsASelectedRow() {
        final MetricsRun run = new MetricsRun();
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com", 100.0);
        run.getResults(MetricLevel.PACKAGE).postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "com.acme", 100.0);
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        final JTable packages = display.getTable(MetricLevel.PACKAGE);
        final MetricTableModel model = (MetricTableModel) packages.getModel();
        final int column = packages.convertColumnIndexToView(model.getElementColumn() == 0 ? 1 : 0);

        packages.clearSelection();
        assertFalse(texts(ColumnMenu.create(getProject(), packages, column)).contains("Evolution..."));

        packages.setRowSelectionInterval(0, 0);
        assertTrue(texts(ColumnMenu.create(getProject(), packages, column)).contains("Evolution..."));
    }

    public void testSortItemsSortByTheirColumn() {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        table.setColumnSelectionInterval(2, 2);
        final DefaultActionGroup menu = ColumnMenu.create(getProject(), table, 2);
        run(menu, "Sort Descending");
        assertEquals(table.convertColumnIndexToModel(2), model.getSortColumn());
        assertFalse(model.isAscending());
        assertEquals(2, table.getSelectedColumn());
        run(menu, "Sort Ascending");
        assertTrue(model.isAscending());
        run(menu, "Worst First");
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
    }

    private void clickHeader(int column) {
        final JTableHeader header = table.getTableHeader();
        final Rectangle rect = header.getHeaderRect(column);
        listener(header, MetricTableHeaderMouseListener.class).mouseClicked(new MouseEvent(header,
                MouseEvent.MOUSE_CLICKED, 0, 0, (int) rect.getCenterX(), (int) rect.getCenterY(), 1, false,
                MouseEvent.BUTTON1));
    }

    // Column 2 is v(G), whose higher values are worse: the first click puts them on top
    public void testHeaderClickTogglesTheSort() {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        for (boolean expectedAscending : new boolean[]{false, true}) {
            clickHeader(2);
            assertEquals(table.convertColumnIndexToModel(2), model.getSortColumn());
            assertEquals(expectedAscending, model.isAscending());
        }
    }

    public void testTheFirstClickOnTheElementColumnSortsAscending() {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        assertEquals(MetricTableModel.NO_SORT_COLUMN, model.getSortColumn());
        clickHeader(1);
        assertEquals(model.getElementColumn(), model.getSortColumn());
        assertTrue(model.isAscending());
        clickHeader(1);
        assertFalse(model.isAscending());
    }
}
