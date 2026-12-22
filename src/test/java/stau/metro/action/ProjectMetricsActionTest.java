package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.testutil.MetricTestCase;
import stau.metro.ui.results.MetricsView;
import stau.metro.ui.results.NoResults;
import stau.metro.ui.results.ResultsUpdates;
import stau.metro.ui.results.ResultsToolWindow;

import java.util.List;
import java.util.Locale;

public class ProjectMetricsActionTest extends MetricTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile previousProfile;
    private boolean previousShowOnlyWarnings;
    private MetricsProfile profile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ResultsToolWindow.register(getProject());
        repository = MetricsProfileRepository.getInstance();
        previousProfile = repository.getSelectedProfile();
        previousShowOnlyWarnings = StauMetroConfig.getInstance().isShowOnlyWarnings();
        profile = repository.createEmptyProfile(repository.generateNewProfileName("action test"));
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

    public void testProfileWithoutEnabledMetricsOpensNoResults() {
        analyze();

        assertEquals(0, contents());
    }

    // U-03: a run without values blames the profile only when it calculated no metric
    public void testARunWithoutValuesTellsAnEmptyProfileFromAScopeWithoutValues() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final MetricsRun nothingCalculated = new MetricsRun();
            nothingCalculated.setCalculatedMetrics(List.of());
            assertEquals("Profile '" + profile.getName() + "' has no enabled metrics",
                    NoResults.reason(nothingCalculated, profile, new AnalysisScope(getProject())));

            final MetricsRun noValues = new MetricsRun();
            noValues.setCalculatedMetrics(List.of(MethodMetrics.LINES_OF_CODE));
            assertEquals("None of the metrics of profile '" + profile.getName()
                            + "' got values in the analyzed scope",
                    NoResults.reason(noValues, profile, new AnalysisScope(getProject())));
            return null;
        });
    }

    public void testAMethodMetricOverAClassWithoutMethodsOpensNoResults() {
        profile.getMetricInstance(MethodMetrics.LINES_OF_CODE.getId()).setEnabled(true);
        StauMetroConfig.getInstance().setShowOnlyWarnings(false);

        analyze();

        assertEquals(0, contents());
    }

    public void testOnlyWarningsWithoutWarningsOpensNoResults() {
        profile.getMetricInstance("project.files").setEnabled(true);
        StauMetroConfig.getInstance().setShowOnlyWarnings(true);

        analyze();

        assertEquals(0, contents());
    }

    public void testResultsOpenInTheToolWindow() {
        profile.getMetricInstance("project.files").setEnabled(true);
        StauMetroConfig.getInstance().setShowOnlyWarnings(false);

        analyze();

        assertEquals(1, contents());
        final String name = ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                .getContentManager().getContent(0).getDisplayName();
        assertTrue(name, name.contains(profile.getName()));
    }

    public void testUpdateShowsTheDescriptionInThePluginLanguage() {
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final ProjectMetricsAction action = new ProjectMetricsAction();
            final AnActionEvent event = TestActionEvent.createTestEvent(action);

            action.update(event);

            final String expected = MetroBundle.message("action.StauMetro.CalculateMetrics.description");
            assertEquals("Calcula m\u00e9tricas de complejidad del c\u00f3digo para un \u00e1mbito elegido", expected);
            assertEquals(expected, event.getPresentation().getDescription());
            return null;
        });
    }

    /// The update of BaseAnalysisAction reads the files, the module and the PSI file of the context; on the EDT the
    /// platform logs an error for each of them that blames the plugin ("IDE error occurred" when the Code menu opens)
    public void testTheUpdateRunsOffTheEdtSinceItReadsTheContext() {
        assertEquals(ActionUpdateThread.BGT, new ProjectMetricsAction().getActionUpdateThread());
    }

    /// MTR-111: the platform would put its own "Scope" after the noun of the action, in the language of the IDE
    public void testTheScopeSectionOfTheDialogIsNamedInTheLanguageOfThePlugin() {
        assertEquals("Project Scope",
                StauLocale.withOverride(Locale.ENGLISH, ProjectMetricsAction::scopeSectionTitle));
        assertEquals("Ámbito del proyecto",
                StauLocale.withOverride(StauLocale.SPANISH, ProjectMetricsAction::scopeSectionTitle));
    }

    public void testTheScopeDialogTitleIsASentenceWithoutTheEllipsisOfTheMenu() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Specify Scope to Calculate Metrics", new ProjectMetricsAction().getDialogTitle());
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("Especificar el ámbito del cálculo de métricas",
                    new ProjectMetricsAction().getDialogTitle());
            return null;
        });
    }

    /// MTR-137: the action is one instance for the whole IDE; a cancelled dialog never reaches analyze(), so the row
    /// of the dialog, which leads to the project, stayed in the action until the next dialog. The platform calls
    /// canceled() when the dialog is closed without accepting it (BaseAnalysisAction.actionPerformed); a test cannot
    /// go through it, as the dialogs of a headless test are not modal and showAndGet() refuses them.
    public void testCancellingTheDialogLeavesNothingOfItInTheAction() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        final ProjectMetricsAction action = new ProjectMetricsAction();

        assertNotNull(action.getAdditionalActionSettings(getProject(), null));
        assertTrue(action.holdsDialogState());
        action.canceled();

        assertFalse(action.holdsDialogState());
    }

    public void testAcceptingTheDialogLeavesNothingOfItInTheActionEither() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        final ProjectMetricsAction action = new ProjectMetricsAction();
        action.getAdditionalActionSettings(getProject(), null);

        action.analyze(getProject(), new AnalysisScope(getProject()));
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        ResultsUpdates.waitForShown();

        assertFalse(action.holdsDialogState());
    }

    private void analyze() {
        new ProjectMetricsAction().analyze(getProject(), new AnalysisScope(getProject()));
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        ResultsUpdates.waitForShown();
    }

    private int contents() {
        return ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                .getContentManager().getContentCount();
    }
}
