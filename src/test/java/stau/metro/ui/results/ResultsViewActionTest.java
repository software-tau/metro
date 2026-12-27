package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.project.DumbService;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;

import javax.swing.*;
import java.util.Locale;

/// The actions registered by id, which have shortcuts and are found with Find Action, work on the view of the
/// selected tab of the tool window.
public class ResultsViewActionTest extends MetricsViewTestCase {

    private static final String RECALCULATE = "StauMetro.Recalculate";
    private static final String RECALCULATE_AND_COMPARE = "StauMetro.RecalculateAndCompare";
    private static final String COMPARE_WITH_SNAPSHOT = "StauMetro.CompareWithSnapshot";
    private static final String COMPARE_WITH_PREVIOUS = "StauMetro.CompareWithPrevious";
    private static final String EXPORT = "StauMetro.ExportResults";
    private static final String CHARTS = "StauMetro.ShowCharts";

    public void testTheActionsAreDisabledWhileThereAreNoResults() {
        for (final String id : new String[]{RECALCULATE, RECALCULATE_AND_COMPARE, COMPARE_WITH_SNAPSHOT, EXPORT,
                CHARTS}) {
            assertFalse(id, update(id).getPresentation().isEnabled());
        }
    }

    // CMP-08: on the Summary the charts are those of the selected hot spot
    public void testChartsAreEnabledInATableAndForASelectedHotSpot() {
        final MetricsDisplay display = showViewOf(profile, enabledCyclomatic(profile)).getMetricsDisplay();
        assertTrue(display.isSummarySelected());
        display.getSummaryPanel().hotSpotTable().clearSelection();
        assertFalse(update(CHARTS).getPresentation().isEnabled());

        display.getSummaryPanel().hotSpotTable().setRowSelectionInterval(0, 0);
        assertTrue(update(CHARTS).getPresentation().isEnabled());

        display.getTabbedPane().setSelectedComponent(display.tabOf(MetricLevel.METHOD));
        assertTrue(update(CHARTS).getPresentation().isEnabled());
    }

    public void testTheActionsAreEnabledWhenTheSelectedTabShowsResults() {
        showViewOf(profile, enabledCyclomatic(profile));

        for (final String id : new String[]{RECALCULATE, RECALCULATE_AND_COMPARE, COMPARE_WITH_SNAPSHOT, EXPORT}) {
            assertTrue(id, update(id).getPresentation().isEnabled());
        }
    }

    // A tab that is not a view of results, such as the empty state, has nothing to recalculate or export
    public void testTheActionsAreDisabledWhenTheSelectedTabIsNotAView() {
        showViewOf(profile, enabledCyclomatic(profile));
        final Content other = ContentFactory.getInstance().createContent(new JPanel(), "other", false);
        contentManager().addContent(other);
        contentManager().setSelectedContent(other);

        for (final String id : new String[]{RECALCULATE, RECALCULATE_AND_COMPARE, COMPARE_WITH_SNAPSHOT, EXPORT}) {
            assertFalse(id, update(id).getPresentation().isEnabled());
        }
    }

    public void testTheActionsFollowTheSelectedTab() {
        final MetricsView first = showViewOf(profile, enabledCyclomatic(profile));
        final MetricsView second = showViewOf(profile, enabledCyclomatic(profile));
        assertSame(second, MetricsView.selectedIn(getProject()));

        // One run at a time per view: the selected view is the one that counts
        second.setCalculating(true);
        assertFalse(update(RECALCULATE).getPresentation().isEnabled());
        assertFalse(update(RECALCULATE_AND_COMPARE).getPresentation().isEnabled());
        assertTrue(update(EXPORT).getPresentation().isEnabled());

        contentManager().setSelectedContent(contentManager().getContent(0));
        assertSame(first, MetricsView.selectedIn(getProject()));
        assertTrue(update(RECALCULATE).getPresentation().isEnabled());
        second.setCalculating(false);
    }

    public void testEachActionRunsTheToolbarActionOfItsView() {
        final MetricsView view = showViewOf(profile, enabledCyclomatic(profile));

        assertTrue(action(RECALCULATE) instanceof RecalculateResultsAction);
        assertSame(view.updateAction(), new RecalculateResultsAction().targetIn(view));
        assertSame(view.updateWithDiffAction(), new RecalculateAndCompareResultsAction().targetIn(view));
        assertSame(view.diffSnapshotAction(), new CompareWithSnapshotResultsAction().targetIn(view));
        assertTrue(action("StauMetro.CompareWithRun") instanceof CompareWithRunResultsAction);
        assertSame(view.compareWithRunAction(), new CompareWithRunResultsAction().targetIn(view));
        assertSame(view.exportAction(), new ExportResultsAction().targetIn(view));
        assertSame(view.chartsAction(), new ShowChartsResultsAction().targetIn(view));
    }

    public void testTheTextFollowsTheLanguageOfThePlugin() {
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("Recalcular", update(RECALCULATE).getPresentation().getText());
            assertEquals("Recalcular y comparar", update(RECALCULATE_AND_COMPARE).getPresentation().getText());
            assertEquals("Comparar con instantánea...", update(COMPARE_WITH_SNAPSHOT).getPresentation().getText());
            assertEquals("Exportar resultados...", update(EXPORT).getPresentation().getText());
            return null;
        });
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Recalculate", update(RECALCULATE).getPresentation().getText());
            assertEquals("Recalculate and Compare", update(RECALCULATE_AND_COMPARE).getPresentation().getText());
            assertEquals("Compare with Snapshot...", update(COMPARE_WITH_SNAPSHOT).getPresentation().getText());
            assertEquals("Export Results...", update(EXPORT).getPresentation().getText());
            assertEquals(MetroBundle.message("action." + EXPORT + ".description"),
                    update(EXPORT).getPresentation().getDescription());
            return null;
        });
    }

    public void testTheActionsAreDisabledWithoutAProject() {
        final AnActionEvent event = TestActionEvent.createTestEvent(action(EXPORT), DataContext.EMPTY_CONTEXT);
        action(EXPORT).update(event);
        assertFalse(event.getPresentation().isEnabled());
    }

    // While indexing, a shortcut is as available as the toolbar button it stands for: the actions that only read or
    // write the results are dumb-aware, like their buttons, and the ones that recalculate need the indexes, like theirs
    public void testWhileIndexingEachActionIsAvailableAsItsToolbarButton() {
        final MetricsView view = showViewOf(profile, enabledCyclomatic(profile));
        final DumbModeTestUtils.EternalTaskShutdownToken token =
                DumbModeTestUtils.startEternalDumbModeTask(getProject());
        try {
            assertTrue(DumbService.isDumb(getProject()));
            final String[] ids = {RECALCULATE, RECALCULATE_AND_COMPARE, COMPARE_WITH_SNAPSHOT, COMPARE_WITH_PREVIOUS,
                    EXPORT, CHARTS};
            final AnAction[] buttons = {view.updateAction(), view.updateWithDiffAction(), view.diffSnapshotAction(),
                    view.compareWithPreviousAction(), view.exportAction(), view.chartsAction()};
            for (int i = 0; i < ids.length; i++) {
                assertEquals(ids[i], buttons[i].isDumbAware(), action(ids[i]).isDumbAware());
                // The platform does not update an action that is not dumb-aware while indexing: it stays disabled
                if (buttons[i].isDumbAware()) {
                    final AnActionEvent shortcut = update(ids[i]);
                    final AnActionEvent button = event(buttons[i]);
                    buttons[i].update(button);
                    assertEquals(ids[i], button.getPresentation().isEnabled(), shortcut.getPresentation().isEnabled());
                }
            }
            assertTrue(EXPORT, action(EXPORT).isDumbAware());
            assertFalse(RECALCULATE, action(RECALCULATE).isDumbAware());
        } finally {
            DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token);
        }
    }

    // Next Hot Spot and Previous Hot Spot have no toolbar button: while indexing they are as available as the Next
    // Occurrence and Previous Occurrence of the IDE, which go through the same hot spots while the Summary is selected
    public void testWhileIndexingTheHotSpotActionsAreAvailableAsNextAndPreviousOccurrence() {
        showViewOf(profile, enabledCyclomatic(profile));
        final DumbModeTestUtils.EternalTaskShutdownToken token =
                DumbModeTestUtils.startEternalDumbModeTask(getProject());
        try {
            assertTrue(DumbService.isDumb(getProject()));
            final String[] ids = {"StauMetro.NextHotSpot", "StauMetro.PreviousHotSpot"};
            final String[] occurrences = {"NextOccurence", "PreviousOccurence"};
            for (int i = 0; i < ids.length; i++) {
                assertEquals(ids[i], action(occurrences[i]).isDumbAware(), action(ids[i]).isDumbAware());
                assertTrue(ids[i], action(ids[i]).isDumbAware());
                assertTrue(ids[i], update(ids[i]).getPresentation().isEnabled());
            }
        } finally {
            DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token);
        }
    }

    private AnActionEvent event(AnAction action) {
        final DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, getProject()).build();
        return TestActionEvent.createTestEvent(action, context);
    }

    private AnActionEvent update(String id) {
        final AnAction action = action(id);
        final DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, getProject()).build();
        final AnActionEvent event = TestActionEvent.createTestEvent(action, context);
        action.update(event);
        return event;
    }

    private static AnAction action(String id) {
        final AnAction action = ActionManager.getInstance().getAction(id);
        assertNotNull(id, action);
        return action;
    }
}
