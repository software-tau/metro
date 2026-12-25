package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.keymap.KeymapManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.content.Content;
import com.intellij.util.ui.UIUtil;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRunListener;
import stau.metro.run.RunningScopes;
import stau.metro.scope.ChangedFilesException;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.ShownNotices;
import stau.metro.testutil.Tooltips;
import stau.metro.ui.results.MetricsView;
import stau.metro.ui.results.NoResults;
import stau.metro.ui.results.ResultsToolWindow;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/// Repeat Last Calculation: the scope and the profile of the last calculation, with no dialog.
public class RepeatLastCalculationActionTest extends MetricTestCase {

    private static final String ACTION_ID = "StauMetro.RepeatLastCalculation";

    private MetricsProfileRepository repository;
    private MetricsProfile previousProfile;
    private boolean previousShowOnlyWarnings;
    private MetricsProfile profile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        LastCalculation.getInstance(getProject()).clear();
        ResultsToolWindow.register(getProject());
        repository = MetricsProfileRepository.getInstance();
        previousProfile = repository.getSelectedProfile();
        previousShowOnlyWarnings = StauMetroConfig.getInstance().isShowOnlyWarnings();
        StauMetroConfig.getInstance().setShowOnlyWarnings(false);
        profile = repository.createEmptyProfile(repository.generateNewProfileName("repeat test"));
        profile.getMetricInstance("project.files").setEnabled(true);
        repository.setSelectedProfile(profile);
        myFixture.addClass("class A {}");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                    .getContentManager().removeAllContents(true);
        } finally {
            try {
                repository.deleteProfile(profile);
                repository.setSelectedProfile(previousProfile);
                StauMetroConfig.getInstance().setShowOnlyWarnings(previousShowOnlyWarnings);
            } finally {
                super.tearDown();
            }
        }
    }

    public void testItIsInTheCodeMenuWithADefaultShortcut() {
        final AnAction action = ActionManager.getInstance().getAction(ACTION_ID);

        assertTrue(String.valueOf(action), action instanceof RepeatLastCalculationAction);
        final ActionGroup menu = (ActionGroup) ActionManager.getInstance().getAction("InspectCodeGroup");
        assertTrue("Not in the Code menu", containsDeep(menu, action));
        final Shortcut[] shortcuts = KeymapManager.getInstance().getKeymap("$default").getShortcuts(ACTION_ID);
        assertEquals(1, shortcuts.length);
        assertTrue(shortcuts[0] instanceof KeyboardShortcut);
    }

    public void testItIsDisabledUntilSomethingWasCalculated() {
        final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
        final AnActionEvent event = event(action);

        action.update(event);

        assertFalse(event.getPresentation().isEnabled());
    }

    public void testItIsDisabledWithoutAProject() {
        final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
        final AnActionEvent event = TestActionEvent.createTestEvent(action, DataContext.EMPTY_CONTEXT);

        action.update(event);

        assertFalse(event.getPresentation().isEnabled());
    }

    public void testItRepeatsTheLastCalculationWithoutAskingAndOpensNewResults() {
        analyze(new AnalysisScope(getProject()));
        assertEquals(1, contents());
        final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
        final AnActionEvent event = event(action);
        action.update(event);
        assertTrue(event.getPresentation().isEnabled());

        action.actionPerformed(event);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(2, contents());
    }

    public void testItKeepsTheScopeAndTheProfileOfTheLastCalculationNotTheSelectedOne() throws Exception {
        final AnalysisScope scope = new AnalysisScope(getProject());
        analyze(scope);
        final MetricsProfile other = repository.createEmptyProfile(repository.generateNewProfileName("other"));
        try {
            repository.setSelectedProfile(other);

            final LastCalculation.Request last = LastCalculation.getInstance(getProject()).get();

            assertSame(scope, last.scope());
            assertSame(profile, last.profile());
            new RepeatLastCalculationAction().actionPerformed(event(new RepeatLastCalculationAction()));
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            assertTrue(tabTitle(1), tabTitle(1).contains(profile.getName()));
        } finally {
            repository.setSelectedProfile(profile);
            repository.deleteProfile(other);
        }
    }

    public void testWhenTheProfileWasDeletedNothingIsCalculated() throws Exception {
        final MetricsProfile doomed = repository.createEmptyProfile(repository.generateNewProfileName("doomed"));
        doomed.getMetricInstance("project.files").setEnabled(true);
        repository.setSelectedProfile(doomed);
        analyze(new AnalysisScope(getProject()));
        assertEquals(1, contents());
        repository.deleteProfile(doomed);
        repository.setSelectedProfile(profile);

        final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
        action.actionPerformed(event(action));
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(1, contents());
    }

    public void testRepeatingAScopeOfChangedFilesListsTheFilesAgain() {
        final var file = myFixture.addClass("package q; public class B {}").getContainingFile().getVirtualFile();
        final FakeChangedFilesProvider provider = new FakeChangedFilesProvider(List.of(file))
                .install(getTestRootDisposable());
        analyze(new ChangedFilesScope(getProject(), "main", null));
        assertEquals(List.of("main"), provider.asked);

        final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
        action.actionPerformed(event(action));
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(List.of("main", "main"), provider.asked);
        assertEquals(2, contents());
    }

    // MTR-138: two runs over the same scope at once would list its files while the other clears them
    public void testItIsDisabledWhileItsRunLastsAndEnabledWhenItEnds() {
        final List<Boolean> enabledDuringTheRun = enabledWhileListing(provider -> {
        });

        assertEquals(List.of(false, false), enabledDuringTheRun);
        assertTrue(enabled());
        assertEquals(2, contents());
    }

    public void testItIsEnabledAgainWhenItsRunIsCancelled() {
        final List<Boolean> enabledDuringTheRun = enabledWhileListing(provider -> {
            throw new ProcessCanceledException();
        });

        assertEquals(List.of(false, false), enabledDuringTheRun);
        assertTrue(enabled());
        assertEquals(1, contents());
    }

    public void testItIsEnabledAgainWhenItsRunFails() {
        final List<Boolean> enabledDuringTheRun = enabledWhileListing(
                provider -> provider.failure = () -> new ChangedFilesException("no such reference"));

        assertEquals(List.of(false, false), enabledDuringTheRun);
        assertTrue(enabled());
        assertEquals(1, contents());
    }

    // When the action runs all the same (it was enabled when the run started), it starts no other run
    public void testWhileItsRunLastsItCalculatesNothing() {
        final AnalysisScope scope = new AnalysisScope(getProject());
        analyze(scope);
        assertEquals(1, contents());
        final RunningScopes running = RunningScopes.getInstance(getProject());
        assertTrue(running.claim(scope));
        try {
            final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
            action.actionPerformed(event(action));
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

            assertEquals(1, contents());
            assertTrue(running.isRunning(scope));
        } finally {
            running.release(scope);
        }
    }

    // Calculates a scope of changed files and repeats it. Each run takes, in its thread, whether the action is enabled
    // when it lists the files; then the second one runs `second`. Returns whether it was enabled, for each run.
    private List<Boolean> enabledWhileListing(Consumer<FakeChangedFilesProvider> second) {
        final var file = myFixture.addClass("package q; public class B {}").getContainingFile().getVirtualFile();
        final FakeChangedFilesProvider provider = new FakeChangedFilesProvider(List.of(file))
                .install(getTestRootDisposable());
        final List<Boolean> enabled = new CopyOnWriteArrayList<>();
        provider.whenAsked = () -> {
            enabled.add(enabled());
            if (enabled.size() == 2) {
                second.accept(provider);
            }
        };
        analyze(new ChangedFilesScope(getProject(), "main", null));
        assertEquals(1, contents());

        final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
        action.actionPerformed(event(action));
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        return enabled;
    }

    private boolean enabled() {
        final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
        final AnActionEvent event = event(action);
        action.update(event);
        return event.getPresentation().isEnabled();
    }

    // MTR-190: in its title and in a notice above the results, not in the tooltip of the tab, where the platform shows
    // the title, which is always cut
    public void testTheTabOfChangedFilesSaysItCoversOnlyThemInItsTitleAndAboveTheResults() {
        final var file = myFixture.addClass("package q; public class B {}").getContainingFile().getVirtualFile();
        new FakeChangedFilesProvider(List.of(file)).install(getTestRootDisposable());

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            analyze(new ChangedFilesScope(getProject(), "main", null));

            final Content content = content(0);
            assertTrue(content.getDisplayName(), content.getDisplayName().contains("Only files changed since main"));
            for (String shown : ShownNotices.shownTextInEveryTab(content.getComponent(), "Package, module")) {
                assertTrue(shown, shown.startsWith("Package, module, file type and project metrics of this run "
                        + "cover only"));
            }
            return null;
        });
    }

    public void testTheTabOfAWholeProjectRunHasNoSuchNotice() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            analyze(new AnalysisScope(getProject()));

            assertEquals("", ShownNotices.shownText(content(0).getComponent(), "changed since"));
            return null;
        });
    }

    public void testChangedFilesWithNothingToMeasureSayWhy() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());

        analyze(new ChangedFilesScope(getProject(), "main", null));

        assertEquals(0, contents());
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final var run = new stau.metro.run.MetricsRun();
            run.setCalculatedMetrics(List.of(stau.metro.metrics.project.ProjectMetrics.NUM_FILES));
            assertEquals("No Java or Kotlin file to measure has changed since 'main'. Choose another branch, tag or commit, "
                            + "or another scope.",
                    NoResults.reason(run, profile, new ChangedFilesScope(getProject(), "main", null)));
            return null;
        });
    }

    // The balloons that show these messages read HTML
    public void testTheMessagesShowTheNamesAsTheyAre() throws IOException {
        final MetricsProfile named = repository.createEmptyProfile("R &amp; D");
        try {
            StauLocale.withOverride(Locale.ENGLISH, () -> {
                final var scope = new ChangedFilesScope(getProject(), "<b>main</b>", null);
                final var run = new stau.metro.run.MetricsRun();
                run.setCalculatedMetrics(List.of(stau.metro.metrics.project.ProjectMetrics.NUM_FILES));
                run.setSourceFiles(0);
                assertEquals("No Java or Kotlin file to measure has changed since '<b>main</b>'. Choose another branch, tag or "
                                + "commit, or another scope.",
                        Tooltips.shown(NoResults.reason(run, named, scope)));
                run.setSourceFiles(1);
                assertEquals("None of the metrics of profile 'R &amp; D' got values in the measured scope. Choose "
                                + "another scope, or a profile with other metrics.",
                        Tooltips.shown(NoResults.reason(run, named, new AnalysisScope(getProject()))));
                run.setCalculatedMetrics(List.of());
                assertEquals("Profile 'R &amp; D' has no enabled metrics. Enable some in Code | Metrics Profiles..., or "
                                + "choose another profile in Calculate Metrics...",
                        Tooltips.shown(NoResults.reason(run, named, new AnalysisScope(getProject()))));
                final String deleted = Tooltips.shown(RepeatLastCalculationAction.deleted(named));
                assertTrue(deleted, deleted.contains("'R &amp; D'"));
                return null;
            });
        } finally {
            repository.deleteProfile(named);
        }
    }

    // MTR-119: only a README changed: no tab, and the reason is that nothing to measure changed
    public void testChangedFilesWithNoSourceFileOpenNoTab() {
        final var readme = myFixture.addFileToProject("README.md", "# Notes").getVirtualFile();
        new FakeChangedFilesProvider(List.of(readme)).install(getTestRootDisposable());

        analyze(new ChangedFilesScope(getProject(), "main", null));

        assertEquals(0, contents());
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final var run = new stau.metro.run.MetricsRun();
            run.setCalculatedMetrics(List.of(stau.metro.metrics.project.ProjectMetrics.NUM_FILES));
            run.setSourceFiles(0);
            assertEquals("No Java or Kotlin file to measure has changed since 'main'. Choose another branch, tag or commit, "
                            + "or another scope.",
                    // the scope as the run lists it: with the README
                    NoResults.reason(run, profile,
                            new ChangedFilesScope(getProject(), "main", null).resolve()));
            return null;
        });
    }

    public void testTheTextFollowsThePluginLanguage() {
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
            final AnActionEvent event = event(action);

            action.update(event);

            assertEquals("Repetir el último cálculo", event.getPresentation().getText());
            return null;
        });
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final RepeatLastCalculationAction action = new RepeatLastCalculationAction();
            final AnActionEvent event = event(action);

            action.update(event);

            assertEquals("Repeat Last Calculation", event.getPresentation().getText());
            return null;
        });
    }

    public void testTheResultsToolbarOffersIt() {
        analyze(new AnalysisScope(getProject()));

        final ActionToolbar toolbar = UIUtil.uiTraverser(content(0).getComponent()).filter(ActionToolbar.class).first();
        assertNotNull(toolbar);
        final AnAction action = ActionManager.getInstance().getAction(ACTION_ID);

        assertTrue("Not in the toolbar of the results",
                List.of(((DefaultActionGroup) toolbar.getActionGroup()).getChildActionsOrStubs()).contains(action));
    }

    // MTR-167: Calculate Metrics tells its run once the tab shows it, and not a run without results
    public void testAFinishedRunIsToldOnceShownAndOneWithoutResultsIsNot() {
        final List<Integer> tabsWhenTold = new ArrayList<>();
        final List<MetricsProfile> profiles = new ArrayList<>();
        getProject().getMessageBus().connect(getTestRootDisposable()).subscribe(MetricsRunListener.TOPIC,
                (run, itsProfile) -> {
                    tabsWhenTold.add(contents());
                    profiles.add(itsProfile);
                });

        analyze(new AnalysisScope(getProject()));
        assertEquals(List.of(1), tabsWhenTold);
        assertEquals(List.of(profile), profiles);

        final var readme = myFixture.addFileToProject("README.md", "# Notes").getVirtualFile();
        new FakeChangedFilesProvider(List.of(readme)).install(getTestRootDisposable());
        analyze(new ChangedFilesScope(getProject(), "main", null));
        assertEquals(List.of(1), tabsWhenTold);
    }

    private void analyze(AnalysisScope scope) {
        new ProjectMetricsAction().analyze(getProject(), scope);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
    }

    private AnActionEvent event(AnAction action) {
        return TestActionEvent.createTestEvent(action, SimpleDataContext.getProjectContext(getProject()));
    }

    private int contents() {
        return ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                .getContentManager().getContentCount();
    }

    private Content content(int index) {
        return ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                .getContentManager().getContent(index);
    }

    private String tabTitle(int index) {
        return content(index).getDisplayName();
    }

    private static boolean containsDeep(ActionGroup group, AnAction target) {
        for (AnAction child : group.getChildren(null)) {
            if (child == target || child instanceof ActionGroup nested && containsDeep(nested, target)) {
                return true;
            }
        }
        return false;
    }
}
