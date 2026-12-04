package stau.metro.ui.results;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.content.Content;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;

import javax.swing.*;
import java.util.function.Function;

public class ShowChartsActionTest extends BasePlatformTestCase {

    // The profile the results are shown with
    private static MetricsProfile selectedProfile() {
        return MetricsProfileRepository.getInstance().getSelectedProfile();
    }

    // The charts module of the IDE of the tests: loaded
    private static ChartsProvider charts() {
        final ChartsProvider charts = ChartsProvider.getInstance();
        assertNotNull("no charts in the IDE of the tests", charts);
        return charts;
    }

    public void testThePointersAreThoseOfTheResultsShownWhenTheDialogOpens() {
        final PsiJavaFile file = (PsiJavaFile) myFixture.addFileToProject("p/A.java",
                "package p; class A { void m() {} }");
        final MetricsResult results = new MetricsResult();
        results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.A.m()", 1.0);
        results.setElementForMeasuredObject("p.A.m()", file.getClasses()[0].getMethods()[0]);
        final MetricTableModel model =
                new MetricTableModel(results, MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());
        final Function<String, SmartPsiElementPointer<?>> pointers = ShowChartsAction.pointersOf(model);
        assertNotNull(pointers.apply("p.A.m()"));
        assertNull(pointers.apply("p.A.gone()"));
        model.setResults(new MetricsResult());
        assertNotNull(pointers.apply("p.A.m()"));       // the results of when it was asked for
    }

    public void testAvailableForMetricsWithTabs() {
        final MetricsResult results = new MetricsResult();
        results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", 3.0);
        final MetricTableModel model =
                new MetricTableModel(results, MetricLevel.METHOD, new MetricTableSpecification(), selectedProfile());

        assertTrue(ShowChartsAction.isAvailable(charts(), model, model.getElementColumn() == 0 ? 1 : 0));
    }

    public void testRecursiveMetricNeedsASnapshot() {
        final MetricsResult results = new MetricsResult();
        results.postValue(PackageMetrics.LINES_OF_CODE_RECURSIVE, "p", 3.0);
        final MetricTableModel model =
                new MetricTableModel(results, MetricLevel.PACKAGE, new MetricTableSpecification(),
                        selectedProfile());
        final int column = model.getElementColumn() == 0 ? 1 : 0;

        assertFalse(ShowChartsAction.isAvailable(charts(), model, column));
        model.setSnapshotResults(results);
        assertTrue(ShowChartsAction.isAvailable(charts(), model, column));
    }

    public void testRecursiveMetricMissingFromTheSnapshotHasNoCharts() {
        final MetricDefinition recursive = PackageMetrics.LINES_OF_CODE_RECURSIVE;
        final MetricsResult results = new MetricsResult();
        results.postValue(recursive, "p", 3.0);
        final MetricsResult previous = new MetricsResult();
        previous.postValue(PackageMetrics.LINES_OF_CODE, "p", 3.0);
        final MetricTableModel model =
                new MetricTableModel(results, MetricLevel.PACKAGE, new MetricTableSpecification(),
                        selectedProfile());
        model.setSnapshotResults(previous);   // the union adds a column: look the metric up afterwards
        int column = -1;
        for (int i = 0; i < model.getColumnCount(); i++) {
            if (!model.isElementColumn(i) && model.getMetricForColumn(i).getMetric().equals(recursive)) {
                column = i;
            }
        }

        assertTrue(column >= 0);
        assertFalse(ShowChartsAction.isAvailable(charts(), model, column));
    }

    private MetricsDisplay displayWithAMethod() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.a()", 1.0);
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        return display;
    }

    private ToolWindow resultsToolWindow() {
        ResultsToolWindow.register(getProject());
        return ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID);
    }

    // G-08: with the results window hidden the element is selected after showing the window, not reported missing
    public void testNavigatingFromAChartShowsTheHiddenResultsWindow() {
        final ToolWindow toolWindow = resultsToolWindow();
        final MetricsDisplay display = displayWithAMethod();
        final Content content = toolWindow.getContentManager().getFactory().createContent(display.getComponent(), "",
                true);
        toolWindow.getContentManager().addContent(content);
        final Content other = toolWindow.getContentManager().getFactory().createContent(new JPanel(), "", true);
        toolWindow.getContentManager().addContent(other);
        toolWindow.getContentManager().setSelectedContent(other);
        toolWindow.hide();
        final JTable table = display.getTable(MetricLevel.METHOD);

        assertTrue(ShowChartsAction.navigate(getProject(), table, "A.a()"));

        assertEquals(0, table.getSelectedRow());
        // The headless tool window does not tell whether it was shown: the tab of the table is the one selected
        assertSame(content, toolWindow.getContentManager().getSelectedContent());
    }

    public void testNavigatingToAnElementOfAClosedResultsTabIsReportedMissing() {
        final ToolWindow toolWindow = resultsToolWindow();
        final MetricsDisplay display = displayWithAMethod();

        assertFalse(ShowChartsAction.navigate(getProject(), display.getTable(MetricLevel.METHOD), "A.a()"));
        assertEquals(-1, display.getTable(MetricLevel.METHOD).getSelectedRow());
        assertNotNull(toolWindow);
    }

    // G-08: closing the results tab closes the charts dialog that was opened from it
    public void testTheChartsDialogClosesWithItsResultsTab() {
        final ToolWindow toolWindow = resultsToolWindow();
        final MetricsDisplay display = displayWithAMethod();
        final Content content = toolWindow.getContentManager().getFactory().createContent(display.getComponent(), "",
                true);
        toolWindow.getContentManager().addContent(content);
        final JTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final DialogWrapper dialog = charts().createDialog(getProject(),
                ChartDataCollector.collect(model, model.getElementColumn() == 0 ? 1 : 0), element -> true,
                element -> null);

        ShowChartsAction.closeWithResultsTab(getProject(), table, dialog);
        assertFalse(dialog.isDisposed());
        toolWindow.getContentManager().removeContent(content, true);

        assertTrue(dialog.isDisposed());
    }

    // G-05: the charts name a file type by its description, not by the internal name that finds it in the table
    public void testTheChartsShowTheDescriptionOfAFileType() {
        final MetricsResult results = new MetricsResult();
        results.postValue(FileTypeMetrics.NUM_FILES, "JAVA", 3.0);
        results.setOriginalForMeasuredObject("JAVA", JavaFileType.INSTANCE);
        final MetricTableModel model = new MetricTableModel(results, MetricLevel.FILE_TYPE,
                new MetricTableSpecification(), selectedProfile());
        final int column = model.getElementColumn() == 0 ? 1 : 0;

        final ChartData data = ChartDataCollector.collect(model, column);

        assertEquals(1, data.elements().size());
        assertEquals("JAVA", data.elements().get(0).name());
        assertEquals(JavaFileType.INSTANCE.getDescription(), data.elements().get(0).shownName());
    }
}
