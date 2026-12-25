package stau.metro.ui.results;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.content.Content;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import static stau.metro.testutil.Languages.english;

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

    /// A charts provider whose dialogs only remember what they were made for and whether they were shown
    private final class RecordingCharts implements ChartsProvider {

        final List<Metric> created = new ArrayList<>();
        final List<Metric> shown = new ArrayList<>();

        private DialogWrapper dialog(Metric metric) {
            created.add(metric);
            final DialogWrapper dialog = new DialogWrapper(getProject(), false) {
                {
                    init();
                }

                @Override
                protected @Nullable JComponent createCenterPanel() {
                    return new JPanel();
                }

                @Override
                public void show() {
                    shown.add(metric);
                }
            };
            Disposer.register(getTestRootDisposable(), dialog.getDisposable());
            return dialog;
        }

        @Override
        public boolean hasCharts(@NotNull Metric metric, boolean hasSnapshot) {
            return true;
        }

        @Override
        public @NotNull DialogWrapper createDialog(@NotNull Project project, @NotNull ChartSource source,
                                                   @NotNull Predicate<String> navigator,
                                                   @NotNull Function<String, @Nullable SmartPsiElementPointer<?>>
                                                           pointers) {
            return dialog(source.initial());
        }

        @Override
        public @NotNull JComponent createHistogram(@NotNull ChartData data, @NotNull Disposable parent) {
            throw new UnsupportedOperationException();
        }

        @Override
        public @NotNull DialogWrapper createEvolutionDialog(@NotNull Project project, @NotNull EvolutionData data) {
            return dialog(data.metric());
        }
    }

    private RecordingCharts recordCharts() {
        final RecordingCharts charts = new RecordingCharts();
        ExtensionTestUtil.maskExtensions(ChartsProvider.EP_NAME, List.of(charts), getTestRootDisposable());
        return charts;
    }

    // The results of a run with its date, which Evolution... needs, with two metrics
    private MetricsDisplay displayWithTwoMetrics() {
        final MetricsRun run = new MetricsRun();
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.a()", 1.0);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.a()", 3.0);
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        return display;
    }

    // The menu of the column of a metric, selected as whoever shows the menu does
    private DefaultActionGroup menuOf(JTable table, Metric metric) {
        final MetricTableModel model = (MetricTableModel) table.getModel();
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (model.getColumnId(column).equals(metric.getId())) {
                final int viewColumn = table.convertColumnIndexToView(column);
                table.setColumnSelectionInterval(viewColumn, viewColumn);
                return ColumnMenu.create(getProject(), table, viewColumn);
            }
        }
        throw new AssertionError("No column " + metric.getId());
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

    // Another view of the same profile may hide a column while the menu is open
    public void testTheChartsOfAMenuAreThoseOfItsColumnWhereverItIsNow() {
        final RecordingCharts charts = recordCharts();
        final ToolWindow toolWindow = resultsToolWindow();
        final MetricsDisplay display = displayWithTwoMetrics();
        toolWindow.getContentManager().addContent(toolWindow.getContentManager().getFactory()
                .createContent(display.getComponent(), "", true));
        final JTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final Metric cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final DefaultActionGroup menu = english(() -> menuOf(table, cc));

        model.setColumnHidden(MethodMetrics.LINES_OF_CODE.getId(), true);
        perform(menu, "Charts...");
        perform(menu, "Evolution...");
        assertEquals(List.of(cc, cc), charts.shown);

        model.setColumnHidden(MethodMetrics.LINES_OF_CODE.getId(), false);
        model.setColumnHidden(cc.getId(), true);
        perform(menu, "Charts...");
        perform(menu, "Evolution...");
        assertEquals("nothing for a column that is gone", List.of(cc, cc), charts.created);
    }

    // As when the tab is closed while the runs of the history are read
    public void testNoChartsOfATableWhoseResultsTabIsGone() {
        final RecordingCharts charts = recordCharts();
        resultsToolWindow();
        final JTable table = displayWithTwoMetrics().getTable(MetricLevel.METHOD);
        final DefaultActionGroup menu = english(() -> menuOf(table, MethodMetrics.CYCLOMATIC_COMPLEXITY));

        perform(menu, "Evolution...");
        perform(menu, "Charts...");

        assertEquals(List.of(), charts.created);
    }

    // CMP-08: the button of the toolbar opens the charts of what is selected, in the Summary and in a table
    public void testTheButtonOpensTheChartsOfTheSelection() {
        final RecordingCharts charts = recordCharts();
        final ToolWindow toolWindow = resultsToolWindow();
        final MetricsRun run = new MetricsRun();
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.bad()", 25.0);
        methods.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.ok()", 1.0);
        methods.postValue(MethodMetrics.LINES_OF_CODE, "A.bad()", 30.0);
        final MetricsView view = new MetricsView(getProject());
        final MetricsDisplay display = view.getMetricsDisplay();
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        toolWindow.getContentManager().addContent(toolWindow.getContentManager().getFactory()
                .createContent(display.getComponent(), "", true));
        final AnAction button = view.chartsAction();

        display.getTabbedPane().setSelectedIndex(0);
        display.getSummaryPanel().hotSpotTable().clearSelection();
        AnActionEvent event = updated(button);
        assertTrue(event.getPresentation().isVisible());
        assertFalse(event.getPresentation().isEnabled());
        assertEquals(MetroBundle.message("charts.action.no-selection"), event.getPresentation().getDescription());

        display.getSummaryPanel().hotSpotTable().setRowSelectionInterval(0, 0);
        event = updated(button);
        assertTrue(event.getPresentation().isEnabled());
        button.actionPerformed(event);
        assertEquals(List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY), charts.shown);

        // in a table, those of the selected column
        display.getTabbedPane().setSelectedComponent(display.tabOf(MetricLevel.METHOD));
        final JTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final int lines = table.convertColumnIndexToView(model.columnOf(MethodMetrics.LINES_OF_CODE.getId()));
        table.setRowSelectionInterval(0, 0);
        table.setColumnSelectionInterval(lines, lines);
        button.actionPerformed(updated(button));
        assertEquals(List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY, MethodMetrics.LINES_OF_CODE), charts.shown);

        // and without one, of the first that has charts, which the name is not
        final int name = table.convertColumnIndexToView(model.getElementColumn());
        table.setColumnSelectionInterval(name, name);
        button.actionPerformed(updated(button));
        assertEquals(3, charts.shown.size());
    }

    // A hidden column has no charts to open: those of another metric of the hot spot beyond a threshold
    public void testTheChartsOfAHotSpotLeaveOutTheHiddenColumns() {
        final RecordingCharts charts = recordCharts();
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.bad()", 25.0);
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        display.getTabbedPane().setSelectedIndex(0);
        display.getSummaryPanel().hotSpotTable().setRowSelectionInterval(0, 0);
        assertNotNull(display.columnToChart(charts));

        ((MetricTableModel) display.getTable(MetricLevel.METHOD).getModel())
                .setColumnHidden(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId(), true);

        assertNull(display.columnToChart(charts));
    }

    private static AnActionEvent updated(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event;
    }
}
