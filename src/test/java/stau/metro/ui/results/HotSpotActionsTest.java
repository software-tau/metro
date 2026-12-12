package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import org.jdom.Element;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;

import javax.swing.*;
import java.util.List;
import java.util.Map;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// MTR-166: Next Hot Spot and Previous Hot Spot, registered by id, go through the hot spots of the Summary of the
/// selected tab of the tool window, and are disabled without one.
public class HotSpotActionsTest extends MetricsViewTestCase {

    private static final String NEXT = "StauMetro.NextHotSpot";
    private static final String PREVIOUS = "StauMetro.PreviousHotSpot";

    private Metric cyclomatic;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        cyclomatic = enabledCyclomatic(profile).getMetric();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            // the light project is shared by the tests
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    // v(G) by method; catalog thresholds: warning 10, error 20
    private MetricsView show(Map<String, Double> values) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        values.forEach((method, value) -> run.getResults(MetricLevel.METHOD).postValue(cyclomatic, method, value));
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return view;
    }

    private static String selected(MetricsView view) {
        final HotSpotTable table = view.getMetricsDisplay().getSummaryPanel().hotSpotTable();
        return ((HotSpotTableModel) table.getModel()).elementAt(table.getSelectedRow());
    }

    public void testTheActionsAreDisabledWithoutResults() {
        assertFalse(update(NEXT).getPresentation().isEnabled());
        assertFalse(update(PREVIOUS).getPresentation().isEnabled());
    }

    public void testTheActionsAreDisabledWhenTheSelectedTabIsNotAView() {
        show(Map.of("A.bad()", 25.0));
        final Content other = ContentFactory.getInstance().createContent(new JPanel(), "other", false);
        contentManager().addContent(other);
        contentManager().setSelectedContent(other);

        assertFalse(update(NEXT).getPresentation().isEnabled());
        assertFalse(update(PREVIOUS).getPresentation().isEnabled());
    }

    public void testTheActionsAreDisabledWhenTheSummaryListsNoHotSpots() {
        show(Map.of("A.fine()", 2.0));

        assertFalse(update(NEXT).getPresentation().isEnabled());
        assertFalse(update(PREVIOUS).getPresentation().isEnabled());
    }

    public void testTheActionsGoThroughTheSummaryAndShowIt() {
        final MetricsView view = show(Map.of("A.bad()", 25.0, "A.worse()", 30.0, "A.fine()", 2.0));
        final MetricsDisplay display = view.getMetricsDisplay();
        display.getTabbedPane().setSelectedIndex(1);   // the tab of the methods
        assertFalse(view.isSummarySelected());

        assertTrue(update(NEXT).getPresentation().isEnabled());
        perform(NEXT);
        assertTrue(view.isSummarySelected());
        assertEquals("A.worse()", selected(view));   // worst first
        perform(NEXT);
        assertEquals("A.bad()", selected(view));
        perform(NEXT);
        assertEquals("A.worse()", selected(view));
        perform(PREVIOUS);
        assertEquals("A.bad()", selected(view));
    }

    public void testTheAcceptedHotSpotsHiddenAreLeftOut() {
        final MetricsView view = show(Map.of("A.bad()", 25.0, "A.worse()", 30.0));
        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.worse()", 30, null)));
        ResultsUpdates.waitForShown();

        perform(NEXT);
        assertEquals("A.bad()", selected(view));
        perform(NEXT);
        assertEquals("A.bad()", selected(view));

        // shown, they are gone through too
        view.setShowAccepted(true);
        ResultsUpdates.waitForShown();
        perform(PREVIOUS);
        assertEquals("A.worse()", selected(view));
    }

    // The hot spot selected is accepted and leaves the rows, and the selection with it: Next goes on to the one after
    public void testAfterAcceptingTheSelectedHotSpotNextGoesToTheOneAfterIt() {
        final MetricsView view = show(Map.of("A.a()", 40.0, "A.b()", 35.0, "A.c()", 30.0, "A.d()", 25.0));
        perform(NEXT);
        perform(NEXT);
        assertEquals("A.b()", selected(view));

        ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(cyclomatic, "A.b()", 35, null)));
        ResultsUpdates.waitForShown();
        assertEquals(-1, view.getMetricsDisplay().getSummaryPanel().hotSpotTable().getSelectedRow());

        perform(NEXT);
        assertEquals("A.c()", selected(view));
        perform(PREVIOUS);
        assertEquals("A.a()", selected(view));
    }

    // The Next Occurrence of the IDE finds the Summary in the selected results tab only while it is the selected tab
    public void testNextOccurrenceGoesToHotSpotsOnlyWhileTheSummaryIsSelected() {
        final MetricsView view = show(Map.of("A.bad()", 25.0));
        final AnAction nextOccurrence = action("NextOccurence");
        assertTrue(view.isSummarySelected());
        assertTrue(occurrenceEvent(nextOccurrence).getPresentation().isEnabled());

        view.getMetricsDisplay().getTabbedPane().setSelectedIndex(1);   // the tab of the methods
        assertFalse(occurrenceEvent(nextOccurrence).getPresentation().isEnabled());
    }

    private AnActionEvent occurrenceEvent(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action, SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject())
                .add(PlatformDataKeys.CONTENT_MANAGER, contentManager())
                .build());
        action.update(event);
        return event;
    }

    public void testTheTextFollowsTheLanguageOfThePlugin() {
        spanish(() -> {
            assertEquals("Punto caliente siguiente", update(NEXT).getPresentation().getText());
            assertEquals("Punto caliente anterior", update(PREVIOUS).getPresentation().getText());
        });
        english(() -> {
            assertEquals("Next Hot Spot", update(NEXT).getPresentation().getText());
            assertEquals("Previous Hot Spot", update(PREVIOUS).getPresentation().getText());
            assertTrue(update(NEXT).getPresentation().getDescription().startsWith("Select the next hot spot"));
        });
    }

    private void perform(String id) {
        final AnActionEvent event = update(id);
        assertTrue(id, event.getPresentation().isEnabled());
        action(id).actionPerformed(event);
    }

    private AnActionEvent update(String id) {
        final AnAction action = action(id);
        final AnActionEvent event = TestActionEvent.createTestEvent(action,
                SimpleDataContext.builder().add(CommonDataKeys.PROJECT, getProject()).build());
        action.update(event);
        return event;
    }

    private static AnAction action(String id) {
        final AnAction action = ActionManager.getInstance().getAction(id);
        assertNotNull(id, action);
        return action;
    }
}
