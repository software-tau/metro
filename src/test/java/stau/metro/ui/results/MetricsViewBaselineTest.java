package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.testFramework.TestActionEvent;
import org.jdom.Element;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.BaselineListener;
import stau.metro.baseline.BaselineXml;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;

import javax.swing.*;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static stau.metro.testutil.Languages.english;

/// MTR-89: accepting hot spots from the results, the Summary and "only warnings" hiding them, the toggle that shows
/// them, a value that gets worse coming back, and a baseline created from a run.
public class MetricsViewBaselineTest extends MetricsViewTestCase {

    private Metric cyclomatic;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final MetricInstance instance = enabledCyclomatic(profile);
        cyclomatic = instance.getMetric();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            TestDialogManager.setTestInputDialog(null);
            // the light project is shared by the tests
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    // v(G) by method; catalog thresholds: warning 10, error 20
    private MetricsRun run(Map<String, Double> values) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        values.forEach((method, value) -> run.getResults(MetricLevel.METHOD).postValue(cyclomatic, method, value));
        return run;
    }

    private MetricsView show(MetricsRun run, boolean onlyWarnings) {
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), onlyWarnings);
        ResultsUpdates.waitForShown();
        return view;
    }

    private static SummaryPanel summary(MetricsView view) {
        return view.getMetricsDisplay().getSummaryPanel();
    }

    private static List<String> hotSpots(MetricsView view) {
        final SummaryPanel summary = summary(view);
        final List<String> elements = new ArrayList<>();
        if (summary.messageText() != null) {
            return elements;
        }
        final JTable table = summary.hotSpotTable();
        for (int row = 0; row < table.getRowCount(); row++) {
            elements.add((String) table.getValueAt(row, HotSpotTableModel.ELEMENT_COLUMN));
        }
        return elements;
    }

    private static String explanation(MetricsView view, int row) {
        return (String) summary(view).hotSpotTable().getValueAt(row, HotSpotTableModel.EXPLANATION_COLUMN);
    }

    private static AnAction item(DefaultActionGroup menu, String text) {
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (text.equals(item.getTemplatePresentation().getText())) {
                return item;
            }
        }
        throw new AssertionError("No item " + text);
    }

    private static boolean isEnabled(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event.getPresentation().isEnabled();
    }

    // Runs an item of a menu as the platform would, after its update, and waits for the views to follow
    private static void perform(AnAction action) {
        assertTrue(isEnabled(action));
        action.actionPerformed(TestActionEvent.createTestEvent(action));
        ResultsUpdates.waitForShown();
    }

    private DefaultActionGroup summaryMenu(MetricsView view, int row) {
        return summary(view).hotSpotTable().menu(row, new Point(0, 0));
    }

    public void testAcceptingAHotSpotHidesItFromTheSummary() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 1.0)), false);
            assertEquals(List.of("A.bad()", "A.warn()"), hotSpots(view));

            TestDialogManager.setTestInputDialog(message -> "Legacy parser");
            perform(item(summaryMenu(view, 0), "Accept..."));

            assertEquals(List.of("A.warn()"), hotSpots(view));
            assertTrue(summary(view).globalLineText(), summary(view).globalLineText().endsWith("accepted, hidden: 1"));
            final Acceptance acceptance = ProjectBaseline.getInstance(getProject()).getAcceptances()
                    .get(cyclomatic, "A.bad()");
            assertNotNull(acceptance);
            assertEquals(25.0, acceptance.value());
            assertEquals("Legacy parser", acceptance.reason());

            // Cancel accepts nothing
            TestDialogManager.setTestInputDialog(message -> null);
            perform(item(summaryMenu(view, 0), "Accept..."));
            assertEquals(List.of("A.warn()"), hotSpots(view));
        });
    }

    // MTR-104: the file read again from disk off the EDT, and a notice told there, reach the Summary in the EDT
    public void testAcceptancesChangedOffTheEdtReachTheSummaryOnTheEdt() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 1.0)), false);
            assertEquals(List.of("A.bad()", "A.warn()"), hotSpots(view));
            final Element file = BaselineXml.write(
                    Acceptances.NONE.with(List.of(new Acceptance(cyclomatic, "A.bad()", 25.0, null))));

            ResultsUpdates.offTheEdt(() -> {
                ProjectBaseline.getInstance(getProject()).loadState(file);
                // a publisher that does not move to the EDT itself
                getProject().getMessageBus().syncPublisher(BaselineListener.TOPIC).baselineChanged();
            });
            assertEquals("Nothing changed off the EDT", List.of("A.bad()", "A.warn()"), hotSpots(view));

            ResultsUpdates.waitForNoticesShown();
            assertEquals(List.of("A.warn()"), hotSpots(view));
        });
    }

    public void testTheToggleShowsWhatIsAcceptedAndRemoveAcceptanceBringsItBack() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0)), false);
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.bad()", 25, "known")));
            ResultsUpdates.waitForShown();
            assertEquals(List.of(), hotSpots(view));
            assertTrue(summary(view).messageText(),
                    summary(view).messageText().startsWith("No hot spots besides the accepted ones"));

            final ToggleShowAcceptedAction toggle = new ToggleShowAcceptedAction(view);
            toggle.setSelected(TestActionEvent.createTestEvent(toggle), true);
            ResultsUpdates.waitForShown();
            assertTrue(view.isShowAccepted());
            assertEquals(List.of("A.bad()"), hotSpots(view));
            assertTrue(explanation(view, 0), explanation(view, 0).endsWith("(accepted: known)"));

            perform(item(summaryMenu(view, 0), "Remove Acceptance"));
            assertTrue(ProjectBaseline.getInstance(getProject()).getAcceptances().isEmpty());
            assertEquals(List.of("A.bad()"), hotSpots(view));
            assertFalse(explanation(view, 0).contains("accepted"));
            assertFalse(isEnabled(item(summaryMenu(view, 0), "Remove Acceptance")));
        });
    }

    public void testAValueWorseThanAcceptedComesBack() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0)), false);
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null)));
            ResultsUpdates.waitForShown();
            assertEquals(List.of(), hotSpots(view));

            view.update(run(Map.of("A.bad()", 31.0)));
            ResultsUpdates.waitForShown();

            assertEquals(List.of("A.bad()"), hotSpots(view));
            assertTrue(explanation(view, 0), explanation(view, 0).endsWith("(accepted at 25)"));
            // accepting again takes the new value
            TestDialogManager.setTestInputDialog(message -> "");
            perform(item(summaryMenu(view, 0), "Accept..."));
            assertEquals(List.of(), hotSpots(view));
            assertEquals(31.0, ProjectBaseline.getInstance(getProject()).getAcceptances()
                    .get(cyclomatic, "A.bad()").value());
        });
    }

    // The check of the card: a baseline empties the Summary, and then only what is added shows up
    public void testABaselineLeavesOnlyWhatIsNew() {
        english(() -> {
            final Map<String, Double> before = Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 1.0);
            final MetricsView view = show(run(before), false);
            assertEquals(2, hotSpots(view).size());

            perform(new CreateBaselineAction(view, getProject()));

            assertEquals(List.of(), hotSpots(view));
            assertEquals(2, ProjectBaseline.getInstance(getProject()).getAcceptances().size());

            view.update(run(Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 14.0)));
            ResultsUpdates.waitForShown();
            assertEquals(List.of("A.ok()"), hotSpots(view));
        });
    }

    public void testOnlyWarningsHidesTheAcceptedRows() {
        final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.warn()", 12.0, "A.ok()", 1.0)), true);
        final Supplier<Integer> rows = () -> view.getMetricsDisplay().getTable(MetricLevel.METHOD).getRowCount();
        assertEquals(2, (int) rows.get());

        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null)));
        ResultsUpdates.waitForShown();
        assertEquals(1, (int) rows.get());

        view.setShowAccepted(true);
        ResultsUpdates.waitForShown();
        assertEquals(2, (int) rows.get());
    }

    public void testTheCellMenuAcceptsTheValueOfItsColumnOrOfTheRow() {
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0, "A.ok()", 1.0)), false);
            final ResultsTable table = view.getMetricsDisplay().getTable(MetricLevel.METHOD);
            final MetricTableModel model = (MetricTableModel) table.getModel();
            final MetricTableMouseListener listener =
                    new MetricTableMouseListener(getProject(), table, new AcceptanceActions(getProject()));
            final int bad = model.getRowOfMeasuredObject("A.bad()");
            final int ok = model.getRowOfMeasuredObject("A.ok()");
            final int metricColumn = table.convertColumnIndexToView(columnOf(model, cyclomatic));
            final int nameColumn = table.convertColumnIndexToView(model.getElementColumn());

            assertFalse(isEnabled(item(listener.menu(ok, metricColumn), "Accept...")));
            assertFalse(isEnabled(item(listener.menu(bad, metricColumn), "Remove Acceptance")));

            TestDialogManager.setTestInputDialog(message -> "from the table");
            perform(item(listener.menu(bad, metricColumn), "Accept..."));
            final Acceptance acceptance = ProjectBaseline.getInstance(getProject()).getAcceptances()
                    .get(cyclomatic, "A.bad()");
            assertNotNull(acceptance);
            assertEquals("from the table", acceptance.reason());
            assertEquals(List.of(), hotSpots(view));

            // the cells keep their colour: the value is still beyond the threshold
            perform(item(listener.menu(model.getRowOfMeasuredObject("A.bad()"), nameColumn), "Remove Acceptance"));
            assertTrue(ProjectBaseline.getInstance(getProject()).getAcceptances().isEmpty());
            assertEquals(List.of("A.bad()"), hotSpots(view));
        });
    }

    private static int columnOf(MetricTableModel model, Metric metric) {
        for (int column = 0; column < model.getColumnCount(); column++) {
            if (model.getColumnId(column).equals(metric.getId())) {
                return column;
            }
        }
        throw new AssertionError("No column " + metric.getId());
    }
}
