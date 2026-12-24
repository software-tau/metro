package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.TestActionEvent;
import org.jdom.Element;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.BaselineListener;
import stau.metro.baseline.BaselineXml;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.testutil.Tooltips;

import javax.swing.*;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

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

    public void testTheNoticeOfABaselineAgreesWithItsNumberOfValues() {
        english(() -> {
            assertEquals("Baseline created: 1 value beyond a threshold accepted in .idea/stau-metro-baseline.xml",
                    CreateBaselineAction.createdText(1));
            assertEquals("Baseline created: 0 values beyond a threshold accepted in .idea/stau-metro-baseline.xml",
                    CreateBaselineAction.createdText(0));
            assertEquals("Baseline created: " + NumberTexts.formatCount(12345)
                            + " values beyond a threshold accepted in .idea/stau-metro-baseline.xml",
                    CreateBaselineAction.createdText(12345));
        });
        spanish(() -> {
            assertEquals("Línea base creada: 1 valor que supera un umbral aceptado en .idea/stau-metro-baseline.xml",
                    CreateBaselineAction.createdText(1));
            assertEquals("Línea base creada: " + NumberTexts.formatCount(12345)
                            + " valores que superan un umbral aceptados en .idea/stau-metro-baseline.xml",
                    CreateBaselineAction.createdText(12345));
        });
    }

    // The packages, modules and project of a run of changed files have the values of those files only
    public void testNoBaselineFromARunOfChangedFiles() {
        english(() -> {
            final MetricsRun run = run(Map.of("A.bad()", 25.0));
            run.setScopeKey("changed:main:project");
            final AnAction create = new CreateBaselineAction(show(run, false), getProject());
            final AnActionEvent event = TestActionEvent.createTestEvent(create);
            create.update(event);
            assertFalse(event.getPresentation().isEnabled());
            assertTrue(event.getPresentation().getDescription().startsWith("Not available"));
            create.actionPerformed(event);
            assertTrue(ProjectBaseline.getInstance(getProject()).getAcceptances().isEmpty());

            run.setScopeKey("project");
            assertTrue(isEnabled(create));
        });
    }

    // The file of a newer version is kept as it is, and the actions say so
    public void testNoChangeOfAFileOfANewerFormat() throws Exception {
        final Element newer = JDOMUtil.load("""
                <state formatVersion="2">
                  <accepted element="A.gone()" metric="method.cc" value="30" />
                </state>""");
        english(() -> {
            final MetricsView view = show(run(Map.of("A.bad()", 25.0)), false);
            final AnAction create = new CreateBaselineAction(view, getProject());
            assertTrue(isEnabled(create));

            ProjectBaseline.getInstance(getProject()).loadState(newer);
            ResultsUpdates.waitForShown();

            for (AnAction action : List.of(create, new RemoveMissingAcceptancesAction(view, getProject()))) {
                final AnActionEvent event = TestActionEvent.createTestEvent(action);
                action.update(event);
                assertFalse(event.getPresentation().isEnabled());
                assertTrue(event.getPresentation().getDescription().contains("has a format"));
            }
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
                    new MetricTableMouseListener(getProject(), table,
                            new AcceptanceActions(getProject(), table::run));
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

    // MTR-185: a run of the whole project, as the IDE leaves it: it knows its scope, the metrics it calculated and the
    // files it measured
    private MetricsRun wholeRun(Map<String, Double> values, AnalysisScope scope) {
        final MetricsRun run = run(values);
        run.setScope(scope);
        run.setCalculatedMetrics(List.of(cyclomatic));
        run.setSourceFiles(1);
        run.setUnmeasuredLanguage(false);
        run.setStartedAt(System.nanoTime());
        return run;
    }

    // MTR-185: Remove Acceptances of Missing Elements asks first, with how many, and removes only the acceptances of
    // the elements the run of the whole project does not find; Cancel removes nothing
    public void testRemoveAcceptancesOfMissingElements() {
        english(() -> {
            final Acceptance kept = new Acceptance(cyclomatic, "A.bad()", 25, null);
            final Acceptance gone = new Acceptance(cyclomatic, "Gone.m()", 30, "old");
            final Acceptance renamed = new Acceptance(cyclomatic, "Renamed.m()", 31, null);
            ProjectBaseline.getInstance(getProject()).accept(List.of(kept, gone, renamed));
            final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0, "A.ok()", 1.0),
                    new AnalysisScope(getProject())), false);
            final RemoveMissingAcceptancesAction action = new RemoveMissingAcceptancesAction(view, getProject());
            assertEquals("Remove Acceptances of Missing Elements", action.getTemplatePresentation().getText());
            final List<String> asked = new ArrayList<>();

            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.CANCEL;
            }, getTestRootDisposable());
            perform(action);
            assertEquals(3, ProjectBaseline.getInstance(getProject()).getAcceptances().size());

            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.OK;
            }, getTestRootDisposable());
            perform(action);
            assertEquals(List.of(kept), ProjectBaseline.getInstance(getProject()).getAcceptances().all());
            assertEquals(2, asked.size());
            assertTrue(asked.get(0), asked.get(0).contains("Remove 2 acceptances"));
            // which, by metric and element, and which settings decided what the run measured
            final String question = Tooltips.shown(asked.get(0));
            assertTrue(question, question.contains("\nmethod.cc Gone.m()\nmethod.cc Renamed.m()\n"));
            assertTrue(asked.get(0), asked.get(0).contains("The project does not share its measurement settings"));

            // nothing left to remove: nothing asked
            perform(action);
            assertEquals(2, asked.size());
            assertEquals(List.of(kept), ProjectBaseline.getInstance(getProject()).getAcceptances().all());

            // Undo of the balloon gives them back
            action.restore(List.of(gone, renamed));
            assertEquals(List.of(kept, gone, renamed),
                    ProjectBaseline.getInstance(getProject()).getAcceptances().all());
        });
    }

    // MTR-185: a tab that keeps an older run of the whole project does not take as missing an acceptance added after
    // that run began, as one of a class created since and accepted from a newer run: only the older ones are listed
    // and removed
    public void testAnAcceptanceAddedAfterTheRunIsNeverMissing() {
        english(() -> {
            final Acceptance gone = new Acceptance(cyclomatic, "Gone.m()", 30, null);
            ProjectBaseline.getInstance(getProject()).accept(List.of(gone));
            final MetricsView stale = show(wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject())), false);
            final Acceptance created = new Acceptance(cyclomatic, "New.m()", 22, null);
            // a newer run, in another tab, measured New and accepted its hot spot
            ProjectBaseline.getInstance(getProject()).accept(List.of(created));
            final List<String> asked = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.OK;
            }, getTestRootDisposable());

            perform(new RemoveMissingAcceptancesAction(stale, getProject()));

            assertEquals(1, asked.size());
            assertTrue(asked.get(0), asked.get(0).contains("Remove 1 acceptance "));
            assertTrue(asked.get(0), asked.get(0).contains("method.cc Gone.m()"));
            assertFalse(asked.get(0), asked.get(0).contains("New.m()"));
            assertEquals(List.of(created), ProjectBaseline.getInstance(getProject()).getAcceptances().all());
        });
    }

    // MTR-185: the question lists the first 10 acceptances and counts the rest; with settings the project shares, it
    // says that those decided what was measured
    public void testTheQuestionListsTheFirstTenWithSharedSettings() {
        english(() -> {
            final List<Acceptance> gone = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                gone.add(new Acceptance(cyclomatic, String.format(java.util.Locale.ROOT, "Gone.m%02d()", i), 30, null));
            }
            ProjectBaseline.getInstance(getProject()).accept(gone);
            final MetricsRun run = wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject()));
            run.setSettingsSource(MetricsRun.SettingsSource.SHARED);
            final MetricsView view = show(run, false);
            final List<String> asked = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.CANCEL;
            }, getTestRootDisposable());

            perform(new RemoveMissingAcceptancesAction(view, getProject()));

            assertEquals(1, asked.size());
            final String question = Tooltips.shown(asked.get(0));
            assertTrue(question, question.contains("Remove 12 acceptances"));
            assertTrue(question, question.contains("method.cc Gone.m09()\n\u2026 and 2 more"));
            assertFalse(question, question.contains("Gone.m10()"));
            assertTrue(question, question.contains("The measurement settings that the project shares"));
            assertFalse(question, question.contains("does not share"));
        });
    }

    // The dialog reads HTML, and the elements are those written in the baseline file, which anyone may have edited
    public void testTheQuestionShowsTheElementsAsTheyAre() {
        english(() -> {
            final String constructor = "p.Config.<init>(java.util.List<String>)";
            final String image = "p.Gone.m() <img src='x.png'>";
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, constructor, 30, null),
                    new Acceptance(cyclomatic, image, 30, null)));
            final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject())), false);
            final List<String> asked = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                asked.add(message);
                return Messages.CANCEL;
            }, getTestRootDisposable());

            perform(new RemoveMissingAcceptancesAction(view, getProject()));

            assertEquals(1, asked.size());
            assertFalse(asked.get(0), asked.get(0).contains("<img"));
            final String question = Tooltips.shown(asked.get(0));
            assertTrue(question, question.contains("\nmethod.cc " + constructor + "\n"));
            assertTrue(question, question.contains("\nmethod.cc " + image + "\n"));
        });
    }

    // MTR-185: a run of the whole project that could not measure every element that exists, as it recorded when it
    // ended, disables the action, and its description says why
    public void testRemoveAcceptancesOfMissingElementsIsDisabledForARunThatCouldNotMeasureEverything() {
        english(() -> {
            final MetricsRun kotlinOff = wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject()));
            kotlinOff.setUnmeasuredLanguage(true);
            final MetricsRun unloaded = wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject()));
            unloaded.setUnloadedModules(true);
            final MetricsRun inexact = wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject()));
            inexact.setSettingsSource(MetricsRun.SettingsSource.SHARED_INEXACT);
            for (var expected : Map.of(kotlinOff, "Kotlin plugin disabled", unloaded, "unloaded modules",
                    inexact, "did not read .idea/stau-metro-run.xml exactly").entrySet()) {
                final RemoveMissingAcceptancesAction action =
                        new RemoveMissingAcceptancesAction(show(expected.getKey(), false), getProject());
                final AnActionEvent event = TestActionEvent.createTestEvent(action);
                action.update(event);
                assertFalse(event.getPresentation().isEnabled());
                assertTrue(event.getPresentation().getDescription(),
                        event.getPresentation().getDescription().contains(expected.getValue()));
            }
        });
    }

    // MTR-185: a run of part of the project does not measure elements that still exist, and a run without what it
    // calculated (a snapshot, a run from the history) cannot tell: the action is disabled for them
    public void testRemoveAcceptancesOfMissingElementsNeedsARunOfTheWholeProject() {
        final AnalysisScope withoutTests = new AnalysisScope(getProject());
        withoutTests.setIncludeTestSource(false);
        for (AnalysisScope scope : List.of(new AnalysisScope(getModule()), withoutTests)) {
            final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0), scope), false);
            assertFalse(scope.getDisplayName(), isEnabled(new RemoveMissingAcceptancesAction(view, getProject())));
        }
        final MetricsView snapshot = show(run(Map.of("A.bad()", 25.0)), false);
        assertFalse(isEnabled(new RemoveMissingAcceptancesAction(snapshot, getProject())));
    }

    // MTR-185: it reads the run and the acceptances only, not the code, so it works the same while indexing
    public void testRemoveAcceptancesOfMissingElementsWhileIndexing() {
        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null),
                new Acceptance(cyclomatic, "Gone.m()", 30, null)));
        final MetricsView view = show(wholeRun(Map.of("A.bad()", 25.0), new AnalysisScope(getProject())), false);
        TestDialogManager.setTestDialog(message -> Messages.OK, getTestRootDisposable());
        final RemoveMissingAcceptancesAction action = new RemoveMissingAcceptancesAction(view, getProject());
        final DumbModeTestUtils.EternalTaskShutdownToken token =
                DumbModeTestUtils.startEternalDumbModeTask(getProject());
        try {
            assertTrue(DumbService.isDumb(getProject()));
            assertTrue(action.isDumbAware());
            assertTrue(isEnabled(action));
            action.actionPerformed(TestActionEvent.createTestEvent(action));
        } finally {
            DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token);
        }
        ResultsUpdates.waitForShown();
        assertEquals(List.of(new Acceptance(cyclomatic, "A.bad()", 25, null)),
                ProjectBaseline.getInstance(getProject()).getAcceptances().all());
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
