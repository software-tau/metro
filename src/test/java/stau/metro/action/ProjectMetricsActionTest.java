package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.analysis.AnalysisUIOptions;
import com.intellij.analysis.BaseAnalysisActionDialog;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.util.ui.UIUtil;
import stau.metro.core.LanguageSupport;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;
import stau.metro.testutil.Tooltips;
import stau.metro.ui.UserHelp;
import stau.metro.ui.results.MetricsView;
import stau.metro.ui.results.NoResults;
import stau.metro.ui.results.ResultsUpdates;
import stau.metro.ui.results.ResultsToolWindow;

import javax.swing.JComponent;
import java.io.IOException;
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
            assertEquals("Profile '" + profile.getName() + "' has no enabled metrics. Enable some in Code | "
                            + "Metrics Profiles..., or choose another profile in Calculate Metrics...",
                    NoResults.reason(nothingCalculated, profile, new AnalysisScope(getProject())));

            final MetricsRun noValues = new MetricsRun();
            noValues.setCalculatedMetrics(List.of(MethodMetrics.LINES_OF_CODE));
            assertEquals("None of the metrics of profile '" + profile.getName()
                            + "' got values in the measured scope. Choose another scope, or a profile with other "
                            + "metrics.",
                    NoResults.reason(noValues, profile, new AnalysisScope(getProject())));
            return null;
        });
    }

    // A directory of resources, say: whatever the profile, there was nothing to measure
    public void testARunOverAScopeWithoutSourceFilesBlamesTheScopeAndNotTheProfile() {
        final MetricsRun run = new MetricsRun();
        run.setCalculatedMetrics(List.of(MethodMetrics.LINES_OF_CODE));
        run.setSourceFiles(0);
        final AnalysisScope scope = new AnalysisScope(getProject());
        assertEquals(scope.getDisplayName() + " has no Java or Kotlin file to measure. Choose another scope.",
                Tooltips.shown(Languages.english(() -> NoResults.reason(run, profile, scope))));
        assertEquals(scope.getDisplayName() + " no tiene ningún fichero Java o Kotlin que medir. Elige otro ámbito.",
                Tooltips.shown(Languages.spanish(() -> NoResults.reason(run, profile, scope))));

        run.setSourceFiles(1);
        final String reason = Languages.english(() -> NoResults.reason(run, profile, scope));
        assertTrue(reason, reason.contains(profile.getName()));
    }

    // With the Kotlin plugin disabled, a scope of Kotlin files has files, and another one like it would not help
    public void testWithoutTheKotlinPluginTheMessageOfAScopeWithoutFilesSaysThatKotlinIsNotMeasured() {
        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(), getTestRootDisposable());
        final MetricsRun run = new MetricsRun();
        run.setCalculatedMetrics(List.of(MethodMetrics.LINES_OF_CODE));
        run.setSourceFiles(0);
        final AnalysisScope scope = new AnalysisScope(getProject());
        assertEquals(scope.getDisplayName() + " has no Java file to measure, and Kotlin files are not measured while "
                        + "the Kotlin plugin is disabled. Enable it or choose another scope.",
                Tooltips.shown(Languages.english(() -> NoResults.reason(run, profile, scope))));
        assertEquals(scope.getDisplayName() + " no tiene ningún fichero Java que medir, y los ficheros Kotlin no se "
                        + "miden con el plugin de Kotlin desactivado. Actívalo o elige otro ámbito.",
                Tooltips.shown(Languages.spanish(() -> NoResults.reason(run, profile, scope))));

        // a run of the whole project that found no Kotlin file
        run.setUnmeasuredLanguage(false);
        assertEquals(scope.getDisplayName() + " has no Java or Kotlin file to measure. Choose another scope.",
                Tooltips.shown(Languages.english(() -> NoResults.reason(run, profile, scope))));
    }

    // The same for the files changed since a reference, if there is a Kotlin one among them
    public void testWithoutTheKotlinPluginTheMessageOfNoChangeSaysThatKotlinIsNotMeasured() {
        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(), getTestRootDisposable());
        final var kotlin = myFixture.addFileToProject("p/K.kt", "package p\nclass K").getVirtualFile();
        final FakeChangedFilesProvider provider = new FakeChangedFilesProvider(List.of(kotlin))
                .install(getTestRootDisposable());
        assertEquals("No Java file to measure has changed since 'main', and the Kotlin files that changed are not "
                + "measured while the Kotlin plugin is disabled. Enable it to measure them.",
                Languages.english(this::reasonOfTheChangedFiles));
        assertEquals("Ningún fichero Java que medir ha cambiado desde «main», y los ficheros Kotlin que han cambiado "
                + "no se miden con el plugin de Kotlin desactivado. Actívalo para medirlos.",
                Languages.spanish(this::reasonOfTheChangedFiles));

        // a README, a script that the settings do not measure, or nothing at all
        final String nothing = "No Java or Kotlin file to measure has changed since 'main'. Choose another branch, tag or "
                + "commit, or another scope.";
        provider.files = List.of(myFixture.addFileToProject("README.md", "# Notes").getVirtualFile());
        assertEquals(nothing, Languages.english(this::reasonOfTheChangedFiles));
        provider.files = List.of(myFixture.addFileToProject("build.gradle.kts", "plugins { java }").getVirtualFile());
        assertEquals(nothing, Languages.english(this::reasonOfTheChangedFiles));
        provider.files = List.of();
        assertEquals(nothing, Languages.english(this::reasonOfTheChangedFiles));
    }

    // What a run of the files changed since main says
    private String reasonOfTheChangedFiles() {
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", null);
        final MetricsRun run = BackgroundRun.calculate(getProject(), scope, Profiles.prebuilt("complexity"), 60_000);
        return Tooltips.shown(NoResults.reason(run, profile, scope.resolve()));
    }

    // The message quotes the box of the dialog that hides the values, by the name the dialog shows
    public void testTheMessageOfNothingBeyondAThresholdNamesTheBoxOfTheDialog() {
        for (final Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                final String message = MetricsLauncher.nothingBeyondAThreshold();
                final JComponent settings = new ProjectMetricsAction().getAdditionalActionSettings(getProject(), null);
                assertTrue(message, UIUtil.findComponentsOfType(settings, JBCheckBox.class).stream()
                        .anyMatch(box -> message.contains(box.getText())));
                return null;
            });
        }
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
            assertEquals("Calcular m\u00e9tricas de c\u00f3digo de un \u00e1mbito elegido", expected);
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

    public void testTheDialogIsTitledAsTheActionWithoutTheEllipsisOfTheMenu() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals("Calculate Metrics", new ProjectMetricsAction().getDialogTitle());
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals("Calcular métricas",
                    new ProjectMetricsAction().getDialogTitle());
            return null;
        });
    }

    // The platform would say Analyze, in the language of the IDE
    public void testTheOkButtonOfTheDialogSaysCalculateInTheLanguageOfThePlugin() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        assertEquals("Calculate", Languages.english(this::okButtonText));
        assertEquals("Calcular", Languages.spanish(this::okButtonText));
    }

    private String okButtonText() {
        final ProjectMetricsAction action = new ProjectMetricsAction();
        final AnalysisScope scope = new AnalysisScope(getProject());
        final BaseAnalysisActionDialog dialog = action.getAnalysisDialog(getProject(), action.getDialogTitle(), "",
                false, AnalysisUIOptions.getInstance(getProject()),
                BaseAnalysisActionDialog.standardItems(getProject(), scope, getModule(), null));
        try {
            assertTrue("the dialog has the settings of the action", action.holdsDialogState());
            return dialog.getOKButtonText();
        } finally {
            Disposer.dispose(dialog.getDisposable());
            action.canceled();
        }
    }

    public void testTheHelpOfTheDialogIsThatOfThePlugin() {
        assertEquals(UserHelp.CALCULATE, new ProjectMetricsAction().getHelpTopic());
    }

    // The editor judges with the selected profile: looking at another one in the dialog and leaving must not change it
    public void testCancellingTheDialogLeavesTheProfileAndTheFilterAsTheyWere() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        StauMetroConfig.getInstance().setShowOnlyWarnings(false);
        final ProjectMetricsAction action = new ProjectMetricsAction();
        final MetricsProfile other = Profiles.prebuilt("dependencies");
        assertSame(profile, repository.getSelectedProfile());

        chooseInTheDialogOf(action, other);
        assertSame(other, repository.getSelectedProfile());
        assertTrue(StauMetroConfig.getInstance().isShowOnlyWarnings());
        action.canceled();

        assertSame(profile, repository.getSelectedProfile());
        assertFalse(StauMetroConfig.getInstance().isShowOnlyWarnings());
    }

    // Deleted in the profiles dialog, which selects another one
    public void testCancellingTheDialogDoesNotSelectAProfileDeletedMeanwhile() throws IOException {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        final ProjectMetricsAction action = new ProjectMetricsAction();
        final MetricsProfile other = Profiles.prebuilt("dependencies");

        chooseInTheDialogOf(action, other);
        repository.deleteProfile(profile);
        action.canceled();

        assertSame(other, repository.getSelectedProfile());
    }

    public void testAcceptingTheDialogKeepsTheProfileAndTheFilterChosen() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        StauMetroConfig.getInstance().setShowOnlyWarnings(false);
        final ProjectMetricsAction action = new ProjectMetricsAction();
        final MetricsProfile other = Profiles.prebuilt("file-count");

        chooseInTheDialogOf(action, other);
        action.analyze(getProject(), new AnalysisScope(getProject()));
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        ResultsUpdates.waitForShown();
        // the platform does not, but nothing would be put back
        action.canceled();

        assertSame(other, repository.getSelectedProfile());
        assertTrue(StauMetroConfig.getInstance().isShowOnlyWarnings());
    }

    // Chooses the profile and to show only the results beyond a threshold
    private void chooseInTheDialogOf(ProjectMetricsAction action, MetricsProfile chosen) {
        final JComponent settings = action.getAdditionalActionSettings(getProject(), null);
        UIUtil.findComponentsOfType(settings, ComboBox.class).stream()
                .filter(combo -> combo.getSelectedItem() instanceof MetricsProfile).findFirst().orElseThrow()
                .setSelectedItem(chosen);
        final String filter = UIUtil.removeMnemonic(MetroBundle.message("ui.scope.only-exceeding"));
        UIUtil.findComponentsOfType(settings, JBCheckBox.class).stream()
                .filter(box -> filter.equals(box.getText())).findFirst().orElseThrow().doClick();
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
