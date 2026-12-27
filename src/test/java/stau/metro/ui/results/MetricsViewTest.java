package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.keymap.KeymapUtil;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.content.Content;
import com.intellij.util.ui.UIUtil;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.run.RunningScopes;
import stau.metro.run.TimeStamp;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeName;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.testutil.Profiles;

import javax.swing.*;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

public class MetricsViewTest extends MetricsViewTestCase {

    public void testUpdateAfterLanguageSwitchTranslatesTheContentTitle() {
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsView view = StauLocale.withOverride(Locale.ENGLISH, () -> {
            final MetricsView created = new MetricsView(getProject());
            created.show(sampleRun(), new MetricsProfile("p", List.of()), scope, false);
            ResultsUpdates.waitForShown();
            return created;
        });
        assertTrue(contentManager().getContents()[0].getDescription(),
                contentManager().getContents()[0].getDescription().startsWith("Profile: p · "));

        spanish(() -> {
            view.update(sampleRun());
            ResultsUpdates.waitForShown();
        });
        assertTrue(contentManager().getContents()[0].getDescription(),
                contentManager().getContents()[0].getDescription().startsWith("Perfil: p · "));
    }

    private ActionToolbar shownToolbar() {
        final MetricsView view = new MetricsView(getProject());
        view.show(sampleRun(), new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return UIUtil.uiTraverser(contentManager().getContents()[0].getComponent())
                .filter(ActionToolbar.class)
                .filter(candidate -> MetricsView.TOOL_WINDOW_ID.equals(candidate.getPlace()))
                .first();
    }

    // The buttons of the toolbar, those of its popups after the button that opens them
    private static List<AnAction> buttons(DefaultActionGroup group) {
        final List<AnAction> buttons = new ArrayList<>();
        for (AnAction action : group.getChildActionsOrStubs()) {
            if (action instanceof Separator) {
                continue;
            }
            buttons.add(action);
            if (action instanceof DefaultActionGroup popup) {
                buttons.addAll(buttons(popup));
            }
        }
        return buttons;
    }

    // RES-01: the platform shows the description of a button, and so why it is disabled, only when the action asks for
    // it
    public void testTheTooltipOfEveryButtonSaysWhatItDoes() {
        final List<AnAction> buttons = buttons((DefaultActionGroup) shownToolbar().getActionGroup());
        assertTrue(buttons.toString(), buttons.size() > 15);
        for (AnAction action : buttons) {
            final String name = action.getClass().getSimpleName();
            assertTrue(name, action instanceof TooltipDescriptionProvider);
            final AnActionEvent event = TestActionEvent.createTestEvent(action);
            action.update(event);
            final Presentation presentation = event.getPresentation();
            assertFalse(name, presentation.getDescription() == null || presentation.getDescription().isBlank());
            // The platform leaves out a description that only repeats the name
            assertFalse(name, presentation.getDescription().equals(presentation.getText()));
        }
    }

    // The items of a popup show this property, not their description
    public void testTheItemsOfThePopupsHaveTheirDescriptionAsTooltip() {
        int items = 0;
        for (AnAction button : ((DefaultActionGroup) shownToolbar().getActionGroup()).getChildActionsOrStubs()) {
            if (!(button instanceof ToolbarPopupGroup popup)) {
                continue;
            }
            for (AnAction action : popup.getChildActionsOrStubs()) {
                if (action instanceof Separator) {
                    continue;
                }
                items++;
                final AnActionEvent event = TestActionEvent.createTestEvent(action);
                action.update(event);
                assertNotNull(action.toString(), event.getPresentation().getDescription());
                assertEquals(event.getPresentation().getDescription(),
                        event.getPresentation().getClientProperty(ActionUtil.TOOLTIP_TEXT));
                // An icon would take the place of the check mark, which says that the option is on
                assertTrue(action.toString(), !(action instanceof ToggleAction)
                        || event.getPresentation().getIcon() == null);
            }
        }
        assertEquals("of View Options, Compare and Project Baseline", 5 + 5 + 3, items);
    }

    public void testGroupByPackageIsRememberedAndFollowedByTheSummary() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean saved = config.isGroupByPackage();
        try {
            config.setGroupByPackage(false);
            final MetricsView view = new MetricsView(getProject());
            final ToggleGroupByPackageAction toggle = new ToggleGroupByPackageAction(view);
            final AnActionEvent event = TestActionEvent.createTestEvent(toggle);
            assertFalse(toggle.isSelected(event));

            toggle.setSelected(event, true);

            assertTrue(toggle.isSelected(event));
            assertTrue(config.isGroupByPackage());
            assertTrue(view.getMetricsDisplay().getSummaryPanel().isGroupByPackage());
            assertTrue("the next results too", new MetricsView(getProject()).isGroupByPackage());
        } finally {
            config.setGroupByPackage(saved);
        }
    }

    public void testTheTooltipOfAButtonHasTheShortcutOfItsRegisteredAction() {
        final MetricsView view = new MetricsView(getProject());
        for (Map.Entry<String, AnAction> button : Map.of("StauMetro.Recalculate", view.updateAction(),
                "StauMetro.RecalculateAndCompare", view.updateWithDiffAction(),
                "StauMetro.CompareWithSnapshot", view.diffSnapshotAction(),
                "StauMetro.CompareWithPrevious", view.compareWithPreviousAction(),
                "StauMetro.ExportResults", view.exportAction(),
                "StauMetro.ShowCharts", view.chartsAction()).entrySet()) {
            final String shortcut = KeymapUtil.getFirstKeyboardShortcutText(button.getKey());
            assertFalse(button.getKey(), shortcut.isEmpty());
            assertEquals(shortcut, KeymapUtil.getFirstKeyboardShortcutText(button.getValue()));
        }
    }

    // RES-03: at the usual height about eight or nine buttons fit: what reads the results goes first, and what is used
    // once in a while is in a popup
    public void testTheToolbarStartsWithWhatReadsTheResults() {
        final List<String> names = new ArrayList<>();
        for (AnAction action : ((DefaultActionGroup) shownToolbar().getActionGroup()).getChildActionsOrStubs()) {
            names.add(action instanceof Separator ? "|" : action.getClass().getSimpleName());
        }
        assertEquals(List.of("UpdateMetricsViewAction", "UpdateWithDiffAction", "|",
                "ToggleOnlyWarningsAction", "ViewOptionsGroup", "ChartsAction", "|",
                "ExportAction", "CompareGroup", "BaselineGroup", "EditThresholdsAction"), names);
    }

    public void testDismissComparisonIsThereOnlyInAComparison() {
        final MetricsView view = new MetricsView(getProject());
        view.show(sampleRun(), new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        final AnAction dismiss = new RemoveDiffAction(view);
        assertFalse(visible(dismiss));

        view.reloadAsDiff(sampleRun());
        ResultsUpdates.waitForShown();
        assertTrue(visible(dismiss));

        view.removeDiffOverlay();
        ResultsUpdates.waitForShown();
        assertFalse(visible(dismiss));
    }

    private static boolean visible(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event.getPresentation().isEnabledAndVisible();
    }

    // SUM-02, ONB-01: a disabled button says why
    public void testADisabledButtonSaysWhy() {
        english(() -> {
            final MetricsView view = new MetricsView(getProject());
            assertEquals("There are no results to export yet", descriptionOfDisabled(new ExportAction(view, getProject())));
            final MetricsRun undated = sampleRun();
            undated.setTimestamp(null);
            view.show(undated, new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            assertEquals("Not available because these results have no date. Use Recalculate first.",
                    descriptionOfDisabled(new CompareWithPreviousAction(view, getProject())));
            view.getMetricsDisplay().getTabbedPane().setSelectedIndex(0);
            assertEquals("Select a metrics tab, such as Classes, to choose its columns",
                    descriptionOfDisabled(new ColumnsAction(view)));

            view.setCalculating(true);
            final String running = MetroBundle.message("scope.already.running");
            assertEquals(running, descriptionOfDisabled(new UpdateMetricsViewAction(view, getProject())));
            assertEquals(running, descriptionOfDisabled(new CreateBaselineAction(view, getProject())));
            view.setCalculating(false);
        });
    }

    private static String descriptionOfDisabled(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        assertFalse(event.getPresentation().isEnabled());
        return event.getPresentation().getDescription();
    }

    // The buttons show only their icon, so two with the same one could be told apart only by their tooltips
    public void testNoTwoButtonsOfTheToolbarShareAnIcon() {
        final MetricsView view = new MetricsView(getProject());
        view.show(sampleRun(), new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        final ActionToolbar toolbar = UIUtil.uiTraverser(contentManager().getContents()[0].getComponent())
                .filter(ActionToolbar.class)
                .filter(candidate -> MetricsView.TOOL_WINDOW_ID.equals(candidate.getPlace()))
                .first();
        assertNotNull(toolbar);

        final Map<Icon, Class<?>> buttons = new HashMap<>();
        final List<String> shared = new ArrayList<>();
        for (AnAction action : ((DefaultActionGroup) toolbar.getActionGroup()).getChildActionsOrStubs()) {
            if (action instanceof Separator) {
                continue;
            }
            final Icon icon = action.getTemplatePresentation().getIcon();
            assertNotNull(action.getClass().getSimpleName(), icon);
            final Class<?> other = buttons.putIfAbsent(icon, action.getClass());
            if (other != null) {
                shared.add(other.getSimpleName() + " and " + action.getClass().getSimpleName());
            }
        }
        assertEquals(List.of(), shared);
        assertEquals(9, buttons.size());
    }

    // U-11: Update keeps saying which snapshot the cells are compared with
    public void testUpdateWithASnapshotShownKeepsTheComparisonInTheTitle() {
        english(() -> {
            final MetricsView view = new MetricsView(getProject());
            view.show(sampleRun(), new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            final MetricsRun snapshot = sampleRun();
            snapshot.setTimestamp(new TimeStamp("Sat, 14 Nov 2026 12:00:00 UTC"));
            view.reloadAsDiff(snapshot);
            ResultsUpdates.waitForShown();

            view.update(sampleRun());
            ResultsUpdates.waitForShown();

            final String title = contentManager().getContents()[0].getDisplayName();
            assertTrue(title, title.startsWith(new TimeStamp("Sat, 14 Nov 2026 12:00:00 UTC").toShortDisplayString()
                    + " → "));
            final String whole = contentManager().getContents()[0].getDescription();
            assertTrue(whole, whole.contains(" · Compared with: Sat, 14 Nov 2026 ") && whole.contains(" · Run at: "));
        });
    }

    // RES-09: the platform cuts the end of a long title, and the date is what tells two runs of a profile and a scope
    // apart; the title in full is the tooltip of the tab
    public void testTheTitleStartsWithTheDate() {
        english(() -> {
            final MetricsRun run = sampleRun();
            final TimeStamp date = new TimeStamp("Sat, 14 Nov 2026 12:00:00 UTC");
            run.setTimestamp(date);
            final AnalysisScope scope = new AnalysisScope(getProject());
            new MetricsView(getProject()).show(run, new MetricsProfile("p", List.of()), scope, false);
            ResultsUpdates.waitForShown();
            final Content content = contentManager().getContents()[0];

            assertEquals("a whole project is not named: there is no other", date.toShortDisplayString() + " · p",
                    content.getDisplayName());
            assertEquals("Profile: p · Scope: " + ScopeName.of(scope) + " · Run at: " + date.toDisplayString(),
                    content.getDescription());
        });
    }

    // The scope tells apart the tabs of the parts of a project
    public void testTheTitleNamesAScopeThatIsNotTheWholeProject() {
        english(() -> {
            final MetricsRun run = sampleRun();
            run.setTimestamp(null);
            final AnalysisScope scope = new AnalysisScope(getModule());
            new MetricsView(getProject()).show(run, new MetricsProfile("p", List.of()), scope, false);
            ResultsUpdates.waitForShown();

            assertEquals("p · " + ScopeName.of(scope), contentManager().getContents()[0].getDisplayName());
        });
    }

    public void testTheTitleOfARunWithoutADateStartsWithTheProfile() {
        english(() -> {
            final MetricsRun run = sampleRun();
            run.setTimestamp(null);
            final AnalysisScope scope = new AnalysisScope(getProject());
            new MetricsView(getProject()).show(run, new MetricsProfile("p", List.of()), scope, false);
            ResultsUpdates.waitForShown();

            assertEquals("p", contentManager().getContents()[0].getDisplayName());
        });
    }

    // An IDE profile and a project profile may have the same name: the title says which one it is only then, also when
    // the other is created with the tab open
    public void testTheTitleSaysTheKindOfTheProfileOnlyWhenAnotherHasItsName() throws IOException {
        final String name = profile.getName();
        final Content content = english(() -> {
            new MetricsView(getProject()).show(sampleRun(), profile, new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            return contentManager().getContents()[0];
        });
        assertTrue(content.getDisplayName(), content.getDisplayName().endsWith(" · " + name));
        assertTrue(content.getDescription(), content.getDescription().startsWith("Profile: " + name + " · "));

        final MetricsProfile ofProject = english(() -> {
            try {
                return repository.duplicateProfile(profile, name, getProject());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        try {
            assertTrue(content.getDisplayName(), content.getDisplayName().endsWith(" · " + name + " (IDE)"));
            assertTrue(content.getDescription(), content.getDescription().startsWith("Profile: " + name + " (IDE) · "));
            spanish(() -> {
                new MetricsView(getProject()).show(sampleRun(), ofProject, new AnalysisScope(getProject()), true);
                ResultsUpdates.waitForShown();
                final String title = contentManager().getContents()[1].getDisplayName();
                assertTrue(title, title.endsWith(" · " + name + " (proyecto)"));
            });
        } finally {
            repository.deleteProfile(ofProject);
        }
    }

    // U-13: the date of the title follows the language of the plugin
    public void testTheTitleShowsTheDateInThePluginLanguage() {
        spanish(() -> {
            final MetricsRun run = sampleRun();
            run.setTimestamp(new TimeStamp("Sat, 14 Nov 2026 12:00:00 UTC"));
            new MetricsView(getProject()).show(run, new MetricsProfile("p", List.of()),
                    new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            final String title = contentManager().getContents()[0].getDisplayName();
            assertTrue(title, title.startsWith("14 nov"));
            final String whole = contentManager().getContents()[0].getDescription();
            assertTrue(whole, whole.contains(" · Ejecuci\u00f3n: s\u00e1b, 14 nov 2026 "));
        });
    }

    // U-13: the project row is painted in the language of the plugin; its key does not change
    public void testTheProjectRowIsShownInThePluginLanguage() {
        spanish(() -> {
            final MetricsRun run = sampleRun();
            run.record(ProjectMetrics.LINES_OF_CODE, getProject(), 10.0);
            final MetricsView view = new MetricsView(getProject());
            view.show(run, new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            final MetricTableModel model = (MetricTableModel) view.getMetricsDisplay()
                    .getTable(MetricLevel.PROJECT).getModel();

            assertEquals("project", model.getValueAt(0, model.getElementColumn()));
            assertEquals("Proyecto", model.getElementText(0, "project"));
        });
    }

    private static boolean enabled(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event.getPresentation().isEnabled();
    }

    // D-02: like its sibling actions, Remove Diff reads Swing state and so declares the EDT
    public void testRemoveDiffActionUpdatesOnTheEdt() throws NoSuchMethodException {
        // The platform default is already the EDT, so the declaration itself is what is checked
        assertEquals(RemoveDiffAction.class,
                RemoveDiffAction.class.getMethod("getActionUpdateThread").getDeclaringClass());
        final MetricsView view = new MetricsView(getProject());
        assertEquals(ActionUpdateThread.EDT, new RemoveDiffAction(view).getActionUpdateThread());
    }

    // U-04: while a recalculation of the view is running neither Update nor Update with Differences starts another
    public void testUpdatesAreDisabledWhileTheViewIsCalculating() {
        final MetricsView view = new MetricsView(getProject());
        view.show(sampleRun(), new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        final AnAction update = new UpdateMetricsViewAction(view, getProject());
        final AnAction updateWithDiff = new UpdateWithDiffAction(view, getProject());
        assertEquals(ActionUpdateThread.EDT, update.getActionUpdateThread());
        assertEquals(ActionUpdateThread.EDT, updateWithDiff.getActionUpdateThread());
        assertTrue(enabled(update));
        assertTrue(enabled(updateWithDiff));

        view.setCalculating(true);
        assertFalse(enabled(update));
        assertFalse(enabled(updateWithDiff));

        view.setCalculating(false);
        assertTrue(enabled(update));
        assertTrue(enabled(updateWithDiff));
    }

    // U-04: the actions mark the view while their run lasts and clear it when it ends
    public void testAnUpdateMarksTheViewUntilItsRunEnds() {
        // A run with results, which the view shows
        myFixture.addFileToProject("A.java", "class A {}");
        profile.getMetricInstance("project.files").setEnabled(true);
        final MetricsView view = new MetricsView(getProject());
        final MetricsRun earlier = sampleRun();
        earlier.setTimestamp(new TimeStamp("Sat, 14 Nov 2026 12:00:00 UTC"));
        view.show(earlier, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        final Content content = contentManager().getContents()[0];
        for (AnAction action : List.of(new UpdateMetricsViewAction(view, getProject()),
                new UpdateWithDiffAction(view, getProject()))) {
            // The new title is set when the results arrive, before the run ends
            final List<Boolean> calculatingWhenTitled = new ArrayList<>();
            final PropertyChangeListener listener = event -> {
                if (Content.PROP_DISPLAY_NAME.equals(event.getPropertyName())) {
                    calculatingWhenTitled.add(view.isCalculating());
                }
            };
            content.addPropertyChangeListener(listener);
            try {
                action.actionPerformed(TestActionEvent.createTestEvent(action));
                ResultsUpdates.waitForShown();
                PlatformTestUtil.waitWithEventsDispatching("the run did not end", () -> !view.isCalculating(), 30);
            } finally {
                content.removePropertyChangeListener(listener);
            }
            assertFalse(calculatingWhenTitled.isEmpty());
            assertFalse(calculatingWhenTitled.contains(false));
            assertTrue(enabled(action));
        }
    }

    // MTR-167: a recalculation tells its run once the view shows it, and not a run without results
    public void testARecalculationTellsItsRunOnceShownAndNotOneWithoutResults() {
        myFixture.addFileToProject("A.java", "class A {}");
        profile.getMetricInstance("project.files").setEnabled(true);
        final List<MetricsRun> told = new ArrayList<>();
        final List<MetricsRun> shownWhenTold = new ArrayList<>();
        final List<MetricsView> views = new ArrayList<>();
        getProject().getMessageBus().connect(getTestRootDisposable()).subscribe(MetricsRunListener.TOPIC,
                (run, itsProfile) -> {
                    told.add(run);
                    shownWhenTold.add(views.get(views.size() - 1).getCurrentRun());
                });
        for (MetricsProfile calculated : List.of(profile, new MetricsProfile("nothing enabled", List.of()))) {
            final MetricsView view = new MetricsView(getProject());
            views.add(view);
            view.show(sampleRun(), calculated, new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            final AnAction update = new UpdateMetricsViewAction(view, getProject());
            update.actionPerformed(TestActionEvent.createTestEvent(update));
            ResultsUpdates.waitForShown();
            PlatformTestUtil.waitWithEventsDispatching("the run did not end", () -> !view.isCalculating(), 30);
        }

        assertEquals(1, told.size());
        assertSame(views.get(0).getCurrentRun(), told.get(0));
        assertSame(told.get(0), shownWhenTold.get(0));
        assertTrue(told.get(0).hasResults());
    }

    // As Calculate Metrics, which opens no tab for them: without a metric to calculate, or without a changed file
    public void testARecalculationWithoutResultsKeepsThePreviousOnes() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        myFixture.addFileToProject("A.java", "class A {}");
        profile.getMetricInstance("project.files").setEnabled(true);
        for (boolean withDiff : new boolean[]{false, true}) {
            for (boolean changedFiles : new boolean[]{false, true}) {
                final MetricsView view = new MetricsView(getProject());
                final MetricsRun shown = sampleRun();
                view.show(shown, changedFiles ? profile : new MetricsProfile("nothing enabled", List.of()),
                        changedFiles ? new ChangedFilesScope(getProject(), "main", null)
                                : new AnalysisScope(getProject()), false);
                ResultsUpdates.waitForShown();
                final AnAction action = withDiff ? new UpdateWithDiffAction(view, getProject())
                        : new UpdateMetricsViewAction(view, getProject());

                action.actionPerformed(TestActionEvent.createTestEvent(action));
                PlatformTestUtil.waitWithEventsDispatching("the run did not end", () -> !view.isCalculating(), 30);
                ResultsUpdates.waitForShown();

                assertSame(shown, view.getCurrentRun());
                assertFalse(view.hasDiffOverlay());
                assertSame(shown, view.shown().run());
            }
        }
    }

    // The files changed since a reference are listed as they are on disk: a file only edited would not be one of them
    public void testARecalculationSavesTheDocumentsFirst() {
        final VirtualFile file = myFixture.addFileToProject("A.java", "class A {}").getVirtualFile();
        profile.getMetricInstance("project.files").setEnabled(true);
        final FileDocumentManager documents = FileDocumentManager.getInstance();
        final Document document = documents.getDocument(file);
        final List<Boolean> unsaved = new CopyOnWriteArrayList<>();
        new FakeChangedFilesProvider(List.of(file)).install(getTestRootDisposable()).whenAsked =
                () -> unsaved.add(documents.isDocumentUnsaved(document));
        final MetricsView view = new MetricsView(getProject());
        view.show(sampleRun(), profile, new ChangedFilesScope(getProject(), "main", null), false);
        ResultsUpdates.waitForShown();
        for (AnAction action : List.of(new UpdateMetricsViewAction(view, getProject()),
                new UpdateWithDiffAction(view, getProject()))) {
            unsaved.clear();
            WriteCommandAction.runWriteCommandAction(getProject(), () -> document.insertString(0, "// edited\n"));
            assertTrue(documents.isDocumentUnsaved(document));

            action.actionPerformed(TestActionEvent.createTestEvent(action));
            PlatformTestUtil.waitWithEventsDispatching("the run did not end", () -> !view.isCalculating(), 30);
            ResultsUpdates.waitForShown();

            assertEquals("unsaved when the changed files were listed", List.of(false), unsaved);
        }
    }

    // MTR-138: the scope of a view is the one of the calculation that opened it, which Repeat Last Calculation and the
    // other views of that scope share: while a run of it lasts, neither update starts another over the same object
    public void testUpdatesAreDisabledWhileARunOfTheScopeLastsElsewhere() {
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsView view = new MetricsView(getProject());
        final MetricsRun shown = sampleRun();
        view.show(shown, new MetricsProfile("p", List.of()), scope, false);
        ResultsUpdates.waitForShown();
        final RunningScopes running = RunningScopes.getInstance(getProject());
        assertTrue(running.claim(scope));
        try {
            for (AnAction action : List.of(new UpdateMetricsViewAction(view, getProject()),
                    new UpdateWithDiffAction(view, getProject()))) {
                assertFalse(enabled(action));

                // run all the same, it calculates nothing
                action.actionPerformed(TestActionEvent.createTestEvent(action));
                ResultsUpdates.waitForShown();
                assertSame(shown, view.getCurrentRun());
                assertFalse(view.isCalculating());
                assertTrue(running.isRunning(scope));
            }
        } finally {
            running.release(scope);
        }
        assertTrue(enabled(new UpdateMetricsViewAction(view, getProject())));
        assertTrue(enabled(new UpdateWithDiffAction(view, getProject())));
    }

    // R2-3: an update over a scope that is no longer valid does not leave the view marked as calculating
    public void testAnUpdateOverAScopeNoLongerValidEnds() {
        final AnalysisScope invalid = new AnalysisScope(getProject()) {
            @Override
            public boolean isValid() {
                return false;
            }
        };
        final MetricsView view = new MetricsView(getProject());
        view.show(sampleRun(), new MetricsProfile("p", List.of()), invalid, false);
        ResultsUpdates.waitForShown();
        for (AnAction action : List.of(new UpdateMetricsViewAction(view, getProject()),
                new UpdateWithDiffAction(view, getProject()))) {
            action.actionPerformed(TestActionEvent.createTestEvent(action));
            ResultsUpdates.waitForShown();
            assertFalse(view.isCalculating());
            assertTrue(enabled(action));
        }
    }

    public void testAPrebuiltProfileIsNotTakenForAUserProfileWithItsOldName() throws IOException {
        final MetricsProfile prebuilt = Profiles.prebuilt("quick-health-check");
        MetricsProfile userProfile = null;
        try {
            final MetricsView view = StauLocale.withOverride(Locale.ENGLISH, () -> {
                final MetricsRun run = sampleRun();
                run.setProfileName(prebuilt.getName());
                final MetricsView created = new MetricsView(getProject());
                created.show(run, prebuilt, new AnalysisScope(getProject()), false);
                ResultsUpdates.waitForShown();
                return created;
            });
            final String englishName = StauLocale.withOverride(Locale.ENGLISH, prebuilt::getName);
            userProfile = StauLocale.withOverride(StauLocale.SPANISH, () -> {
                try {
                    return repository.createEmptyProfile(englishName);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            spanish(() -> {
                assertSame(prebuilt, view.getCurrentProfile());
            });
        } finally {
            if (userProfile != null) {
                repository.deleteProfile(userProfile);
            }
            repository.setSelectedProfile(original);
        }
    }

    public void testAPrebuiltProfileChangedAfterALanguageSwitchRefreshesTheView() {
        final MetricsProfile prebuilt = Profiles.prebuilt("quick-health-check");
        final MetricInstance cyclomatic = prebuilt.getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId());
        assertNotNull(cyclomatic);
        final boolean wasEnabled = cyclomatic.isEnabled();
        cyclomatic.setEnabled(true);
        try {
            final JComponent root = StauLocale.withOverride(Locale.ENGLISH, () -> {
                showViewOf(prebuilt, cyclomatic);
                return contentManager().getContents()[0].getComponent();
            });
            spanish(() -> {
                cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
                MetricsProfileRepository.publishProfileChanged(prebuilt.getName());
                ResultsUpdates.waitForShown();
            });
            assertTrue(headerTooltip(root, "v(G)"), headerTooltip(root, "v(G)").contains("&gt; 12"));
        } finally {
            cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Inherit());
            cyclomatic.setEnabled(wasEnabled);
        }
    }

    public void testRefreshActionsAreUnavailableWhileIndexing() {
        assertFalse(DumbAware.class.isAssignableFrom(UpdateMetricsViewAction.class));
        assertFalse(DumbAware.class.isAssignableFrom(UpdateWithDiffAction.class));
    }

    public void testRefreshThresholdsRebuildsTheHeaderTooltips() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricsRun run = sampleRun();
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic.getMetric(), "A.m()", 11.0);
        english(() -> {
            final MetricsView view = new MetricsView(getProject());
            view.show(run, profile, new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            final JComponent root = contentManager().getContents()[0].getComponent();
            assertTrue(headerTooltip(root, "v(G)"), headerTooltip(root, "v(G)").contains("Warning &gt; 10 · "));

            cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
            view.refreshThresholds();
            ResultsUpdates.waitForShown();

            assertTrue(headerTooltip(root, "v(G)"),
                    headerTooltip(root, "v(G)").contains("Warning &gt; 12 (custom threshold)"));
        });
    }

    // U1: the results keep the thresholds of the profile of their run when another profile is selected
    public void testRefreshThresholdsUsesTheProfileOfTheRunNotTheSelectedOne() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        final MetricsRun run = sampleRun();
        run.setProfileName(profile.getName());
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic.getMetric(), "A.m()", 11.0);
        english(() -> {
            final MetricsView view = new MetricsView(getProject());
            view.show(run, profile, new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();

            repository.setSelectedProfile(Profiles.prebuilt("complexity"));
            view.refreshThresholds();
            ResultsUpdates.waitForShown();

            final JComponent root = contentManager().getContents()[0].getComponent();
            assertTrue(headerTooltip(root, "v(G)"),
                    headerTooltip(root, "v(G)").contains("Warning &gt; 12 (custom threshold)"));
        });
    }

    // U1: after the profile is reloaded from disk (Cancel in the configuration dialog) the view edits the new object
    public void testCurrentProfileFollowsAReloadedProfile() {
        final MetricsRun run = sampleRun();
        run.setProfileName(profile.getName());
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();

        repository.reloadProfileFromStorage(profile);
        ResultsUpdates.waitForShown();

        final MetricsProfile reloaded = repository.getProfileByName(profile.getName());
        assertNotSame(profile, reloaded);
        assertSame(reloaded, view.getCurrentProfile());
    }

    // MTR-155: a tab closed while its first results are worked out shows nothing
    public void testClosingTheTabStopsItsFirstUpdate() {
        final MetricsView view = new MetricsView(getProject());
        view.show(sampleRun(), new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
        final MetricsDisplay display = view.getMetricsDisplay();
        assertTrue(display.isUpdating());

        contentManager().removeAllContents(true);
        ResultsUpdates.waitForShown();

        assertFalse(view.isSubscribedToProfileChanges());
        assertFalse(display.hasShown());
        assertFalse(display.isUpdating());
    }

    // MTR-155: Recalculate and Recalculate and Compare that end after the tab was closed show nothing in it
    public void testARecalculationThatEndsAfterTheTabClosedShowsNothing() {
        for (boolean withDiff : new boolean[]{false, true}) {
            final MetricsView view = new MetricsView(getProject());
            final MetricsRun shown = sampleRun();
            view.show(shown, new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            final AnAction action = withDiff ? new UpdateWithDiffAction(view, getProject())
                    : new UpdateMetricsViewAction(view, getProject());

            // Closed first, so that the tab is closed when the run ends however the test runs the task
            contentManager().removeAllContents(true);
            action.actionPerformed(TestActionEvent.createTestEvent(action));
            PlatformTestUtil.waitWithEventsDispatching("the run did not end", () -> !view.isCalculating(), 30);
            ResultsUpdates.waitForShown();

            assertSame(shown, view.getCurrentRun());
            assertFalse(view.hasDiffOverlay());
            assertFalse(view.getMetricsDisplay().isUpdating());
            assertSame(shown, view.shown().run());
        }
    }
}
