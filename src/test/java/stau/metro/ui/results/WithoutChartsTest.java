package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.export.CSVExporter;
import stau.metro.export.Exporter;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.testutil.BackgroundRun;

import javax.swing.*;
import java.awt.Point;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The plugin in an IDE without the charts module, as Android Studio or IntelliJ IDEA with the Charts plugin disabled:
 * no charts module of the plugin loads, so there is no charts provider, and the rest works.
 */
public class WithoutChartsTest extends BasePlatformTestCase {

    private static final String METHOD = "p.A.m(int)";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ExtensionTestUtil.maskExtensions(ChartsProvider.EP_NAME, List.of(), getTestRootDisposable());
    }

    public void testCalculatesExportsAndComparesWithoutCharts() throws IOException {
        assertNull(ChartsProvider.getInstance());
        myFixture.addFileToProject("p/A.java",
                "package p; class A { int m(int x) { if (x > 0) return 1; return 0; } }");
        final MetricsProfile profile = BackgroundRun.enabledProfile("without charts",
                MethodMetrics.CYCLOMATIC_COMPLEXITY);

        final MetricsRun run = BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()), profile, 60_000);
        run.setOrigin(profile.getName(), new AnalysisScope(getProject()));
        assertEquals(2.0, run.getResults(MetricLevel.METHOD)
                .getValueForMetric(MethodMetrics.CYCLOMATIC_COMPLEXITY, METHOD));

        final ByteArrayOutputStream csv = new ByteArrayOutputStream();
        Exporter.export(new CSVExporter(run), csv);
        assertTrue(csv.toString(StandardCharsets.UTF_8), csv.toString(StandardCharsets.UTF_8).contains(METHOD));

        final File snapshot = FileUtil.createTempFile("without-charts", ".xml", true);
        SnapshotFile.write(run, snapshot.getPath());
        final MetricsRun previous = SnapshotFile.read(snapshot).run();
        assertNotNull(previous);
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), run, profile);
        ResultsUpdates.waitForShown();
        display.overlayWithDiff(previous);
        ResultsUpdates.waitForShown();
        assertTrue(display.hasDiffOverlay());

        final JTable table = display.getTable(MetricLevel.METHOD);
        final MetricTableModel model = (MetricTableModel) table.getModel();
        final int column = model.getElementColumn() == 0 ? 1 : 0;
        assertEquals(Pair.create(2.0, 2.0), model.getValueAt(0, column));
        assertEquals(List.of("Show on Map", "Explain This Metric", "Sort Ascending", "Sort Descending", "Sort by Change",
                "Sort by Relative Change", "Worst First", "Hide Column", "Columns", "Reset Layout"),
                texts(ColumnMenu.create(getProject(), table, table.convertColumnIndexToView(column))));
        // The map is of the plugin itself
        final JTabbedPane tabs = display.getTabbedPane();
        assertSame(display.getMapPanel().getComponent(), tabs.getComponentAt(1));
        assertEquals("hot-spots", display.getMapPanel().colorId());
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

    // CMP-08: nothing in this IDE would make a button of charts work, so there is none, nor in the menu of a name
    public void testThereIsNoChartsButtonNorItem() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, METHOD, 25.0);
        final MetricsView view = new MetricsView(getProject());
        final MetricsDisplay display = view.getMetricsDisplay();
        display.setMetricsResults(new MetricDisplaySpecification(), run,
                MetricsProfileRepository.getInstance().getSelectedProfile());
        ResultsUpdates.waitForShown();

        for (AnAction action : List.of(view.chartsAction(),
                ActionManager.getInstance().getAction("StauMetro.ShowCharts"))) {
            final AnActionEvent event = TestActionEvent.createTestEvent(action);
            action.update(event);
            assertFalse(event.getPresentation().isVisible());
        }
        final JTable table = display.getTable(MetricLevel.METHOD);
        final int name = table.convertColumnIndexToView(((MetricTableModel) table.getModel()).getElementColumn());
        assertFalse(texts(ColumnMenu.create(getProject(), table, name)).contains("Charts..."));
        assertFalse(texts(display.getSummaryPanel().hotSpotTable().menu(0, new Point())).contains("Charts..."));
        assertFalse(texts(display.getSummaryPanel().hotSpotTable().menu(0, new Point())).contains("Evolution..."));
    }
}
