package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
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
    private static final String EXPORT = "StauMetro.ExportResults";

    public void testTheActionsAreDisabledWhileThereAreNoResults() {
        for (final String id : new String[]{RECALCULATE, RECALCULATE_AND_COMPARE, COMPARE_WITH_SNAPSHOT, EXPORT}) {
            assertFalse(id, update(id).getPresentation().isEnabled());
        }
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
        assertSame(view.exportAction(), new ExportResultsAction().targetIn(view));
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
