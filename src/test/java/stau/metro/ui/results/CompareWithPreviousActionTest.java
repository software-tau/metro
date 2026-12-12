package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.util.io.NioFiles;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.TimeStamp;
import stau.metro.settings.StauMetroConfig;

import java.io.IOException;
import java.util.List;

/// MTR-82: Compare with Previous Run compares the results with the previous run of the history of the project, with
/// the same scope and profile, with no file to choose.
public class CompareWithPreviousActionTest extends MetricsViewTestCase {

    private static final String SCOPE = "directory:compare-with-previous";
    private static final String PROFILE = "user:compare with previous";

    private boolean savedHistory;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        savedHistory = StauMetroConfig.getInstance().isSaveHistory();
        StauMetroConfig.getInstance().setSaveHistory(true);
        NioFiles.deleteRecursively(history().getDirectory());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            NioFiles.deleteRecursively(history().getDirectory());
            StauMetroConfig.getInstance().setSaveHistory(savedHistory);
        } finally {
            super.tearDown();
        }
    }

    private RunHistory history() {
        return RunHistory.getInstance(getProject());
    }

    private static MetricsRun run(String timestamp, String scopeKey, double lines) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("compare with previous");
        run.setProfileKey(PROFILE);
        run.setScopeName("Directory 'compare-with-previous'");
        run.setScopeKey(scopeKey);
        run.setTimestamp(new TimeStamp(timestamp));
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.m()", lines);
        return run;
    }

    private MetricsView show(MetricsRun run) {
        final MetricsView view = new MetricsView(getProject());
        view.show(run, new MetricsProfile("compare with previous", List.of()), new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return view;
    }

    private static boolean enabled(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event.getPresentation().isEnabled();
    }

    public void testTheResultsAreComparedWithThePreviousRunOfTheirScopeAndProfile() throws IOException {
        history().save(run("Fri, 4 Dec 2026 10:00:00 +01:00 [Europe/Madrid]", SCOPE, 2.0));
        history().save(run("Fri, 4 Dec 2026 10:30:00 +01:00 [Europe/Madrid]", "module:other", 9.0));
        final MetricsRun current = run("Fri, 4 Dec 2026 11:00:00 +01:00 [Europe/Madrid]", SCOPE, 3.0);
        history().save(current);
        final MetricsView view = show(current);
        final AnAction action = view.compareWithPreviousAction();
        assertTrue(enabled(action));

        action.actionPerformed(TestActionEvent.createTestEvent(action));
        PlatformTestUtil.waitWithEventsDispatching("the comparison was not shown", view::hasDiffOverlay, 30);
        ResultsUpdates.waitForShown();

        final MetricsRun previous = view.getSnapshotRun();
        assertNotNull(previous);
        assertEquals(SCOPE, previous.getScopeKey());
        assertEquals(2.0, previous.getResults(MetricLevel.METHOD).getValueForMetric(
                previous.getResults(MetricLevel.METHOD).getMetrics()[0], "A.m()"));
    }

    public void testTheActionIsInTheToolbarAndFoundById() {
        final MetricsView view = show(run("Fri, 4 Dec 2026 11:00:00 +01:00 [Europe/Madrid]", SCOPE, 3.0));
        assertTrue(view.compareWithPreviousAction() instanceof CompareWithPreviousAction);
        assertEquals("Compare with Previous Run",
                view.compareWithPreviousAction().getTemplatePresentation().getText());
    }

    // MTR-155: a Recalculate shows a new run while the previous one of the run shown before is read: it is not
    // compared with it
    public void testARunRecalculatedMeanwhileIsNotComparedWithThePreviousRunOfTheOldOne() throws IOException {
        history().save(run("Fri, 4 Dec 2026 10:00:00 +01:00 [Europe/Madrid]", SCOPE, 2.0));
        final MetricsRun current = run("Fri, 4 Dec 2026 11:00:00 +01:00 [Europe/Madrid]", SCOPE, 3.0);
        history().save(current);
        final MetricsView view = show(current);
        final CompareWithPreviousAction.PreviousRunComparison comparison =
                new CompareWithPreviousAction.PreviousRunComparison(view, getProject(), current);
        comparison.run(new EmptyProgressIndicator());

        final MetricsRun recalculated = run("Fri, 4 Dec 2026 12:00:00 +01:00 [Europe/Madrid]", SCOPE, 4.0);
        view.update(recalculated);
        comparison.onSuccess();
        ResultsUpdates.waitForShown();

        assertFalse(view.hasDiffOverlay());
        assertSame(recalculated, view.getCurrentRun());
    }

    // MTR-155: the tab closed while the previous run is read: nothing is compared, nor worked out for the closed tab
    public void testAClosedTabIsNotCompared() throws IOException {
        history().save(run("Fri, 4 Dec 2026 10:00:00 +01:00 [Europe/Madrid]", SCOPE, 2.0));
        final MetricsRun current = run("Fri, 4 Dec 2026 11:00:00 +01:00 [Europe/Madrid]", SCOPE, 3.0);
        history().save(current);
        final MetricsView view = show(current);
        final CompareWithPreviousAction.PreviousRunComparison comparison =
                new CompareWithPreviousAction.PreviousRunComparison(view, getProject(), current);
        comparison.run(new EmptyProgressIndicator());

        contentManager().removeAllContents(true);
        comparison.onSuccess();

        assertFalse(view.hasDiffOverlay());
        assertFalse(view.getMetricsDisplay().isUpdating());
    }

    // The same comparison, with the view still showing the run it started from, is shown
    public void testTheComparisonOfTheRunStillShownIsShown() throws IOException {
        history().save(run("Fri, 4 Dec 2026 10:00:00 +01:00 [Europe/Madrid]", SCOPE, 2.0));
        final MetricsRun current = run("Fri, 4 Dec 2026 11:00:00 +01:00 [Europe/Madrid]", SCOPE, 3.0);
        history().save(current);
        final MetricsView view = show(current);
        final CompareWithPreviousAction.PreviousRunComparison comparison =
                new CompareWithPreviousAction.PreviousRunComparison(view, getProject(), current);
        comparison.run(new EmptyProgressIndicator());

        comparison.onSuccess();
        ResultsUpdates.waitForShown();

        assertTrue(view.hasDiffOverlay());
    }
}
