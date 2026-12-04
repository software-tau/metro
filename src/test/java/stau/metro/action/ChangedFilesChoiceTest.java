package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.util.ui.UIUtil;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.testutil.MetricTestCase;
import stau.metro.ui.results.MetricsView;
import stau.metro.ui.results.ResultsToolWindow;
import stau.metro.ui.scope.ChangedFilesChoice;

import javax.swing.*;
import java.util.List;
import java.util.Locale;

/// The "Only files changed since" row of the scope dialog of Calculate Metrics.
public class ChangedFilesChoiceTest extends MetricTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile previousProfile;
    private boolean previousShowOnlyWarnings;
    private MetricsProfile profile;
    private VirtualFile classFile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        LastCalculation.getInstance(getProject()).clear();
        ResultsToolWindow.register(getProject());
        repository = MetricsProfileRepository.getInstance();
        previousProfile = repository.getSelectedProfile();
        previousShowOnlyWarnings = StauMetroConfig.getInstance().isShowOnlyWarnings();
        StauMetroConfig.getInstance().setShowOnlyWarnings(false);
        profile = repository.createEmptyProfile(repository.generateNewProfileName("changed files test"));
        profile.getMetricInstance("project.files").setEnabled(true);
        repository.setSelectedProfile(profile);
        classFile = myFixture.addClass("package p; public class A {}").getContainingFile().getVirtualFile();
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

    public void testTheRowAppearsWhenAProviderServesTheProject() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());

        final ChangedFilesChoice choice = ChangedFilesChoice.create(getProject());

        assertNotNull(choice);
        assertFalse(choice.isSelected());
        assertNotNull(checkBox(new ProjectMetricsAction().getAdditionalActionSettings(getProject(), null)));
    }

    // Without the Git plugin there is no provider: the plugin loads, and the row is not there
    public void testTheRowIsAbsentWithoutAProvider() {
        FakeChangedFilesProvider.installNone(getTestRootDisposable());

        assertNull(ChangedFilesChoice.create(getProject()));
        assertNull(checkBox(new ProjectMetricsAction().getAdditionalActionSettings(getProject(), null)));
    }

    // A project the provider does not serve (it does not use Git)
    public void testTheRowIsAbsentInAProjectWithoutRepository() {
        final FakeChangedFilesProvider provider = new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        provider.available = false;

        assertNull(ChangedFilesChoice.create(getProject()));
        assertNull(checkBox(new ProjectMetricsAction().getAdditionalActionSettings(getProject(), null)));
    }

    public void testTheListStartsWithTheDefaultReferenceAndIsForTheCheckBoxSelected() {
        final FakeChangedFilesProvider provider = new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        provider.references = List.of("main", "develop", "feature");
        final ChangedFilesChoice choice = ChangedFilesChoice.create(getProject());

        assertEquals(List.of("main", "develop", "feature"), choice.getSuggestions());
        assertEquals("main", choice.getReference());
        assertFalse(choice.isReferenceEnabled());

        choice.setSelected(true);

        assertTrue(choice.isReferenceEnabled());
    }

    public void testACommitCanBeTypedAndItsSpacesAreIgnored() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        final ChangedFilesChoice choice = ChangedFilesChoice.create(getProject());

        choice.setReference("  3f2a9bc  ");

        assertEquals("3f2a9bc", choice.getReference());
    }

    public void testTheTextFollowsThePluginLanguageAndHasAMnemonic() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final JBCheckBox box = checkBox(new ProjectMetricsAction().getAdditionalActionSettings(getProject(), null));
            assertEquals("Only files changed since:", box.getText());
            assertEquals('F', Character.toUpperCase((char) box.getMnemonic()));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final JBCheckBox box = checkBox(new ProjectMetricsAction().getAdditionalActionSettings(getProject(), null));
            assertEquals("Solo ficheros cambiados desde:", box.getText());
            return null;
        });
    }

    public void testWithTheRowSelectedTheRunIsOverTheFilesChangedSinceTheReference() {
        final FakeChangedFilesProvider provider = new FakeChangedFilesProvider(List.of(classFile))
                .install(getTestRootDisposable());
        final ProjectMetricsAction action = new ProjectMetricsAction();
        final JComponent settings = action.getAdditionalActionSettings(getProject(), null);
        checkBox(settings).setSelected(true);
        references(settings).getEditor().setItem("develop");

        analyze(action, new AnalysisScope(getProject()));

        assertEquals(List.of("develop"), provider.asked);
        assertEquals(1, contents());
        final LastCalculation.Request last = LastCalculation.getInstance(getProject()).get();
        assertTrue(last.scope().getClass().getName(), last.scope() instanceof ChangedFilesScope);
        assertEquals("develop", ((ChangedFilesScope) last.scope()).getReference());
        assertTrue(tabTitle(), tabTitle().contains("changed since develop"));
    }

    public void testWithTheRowLeftAloneTheRunIsOverTheScopeChosen() {
        final FakeChangedFilesProvider provider = new FakeChangedFilesProvider(List.of(classFile))
                .install(getTestRootDisposable());
        final ProjectMetricsAction action = new ProjectMetricsAction();
        action.getAdditionalActionSettings(getProject(), null);
        final AnalysisScope chosen = new AnalysisScope(getProject());

        analyze(action, chosen);

        assertEquals(List.of(), provider.asked);
        assertSame(chosen, LastCalculation.getInstance(getProject()).get().scope());
        assertFalse(tabTitle(), tabTitle().contains("changed since"));
    }

    // The row of a dialog does not leak into the next calculation of the same action
    public void testTheRowOfADialogAlreadyClosedIsNotUsedAgain() {
        new FakeChangedFilesProvider(List.of(classFile)).install(getTestRootDisposable());
        final ProjectMetricsAction action = new ProjectMetricsAction();
        checkBox(action.getAdditionalActionSettings(getProject(), null)).setSelected(true);
        analyze(action, new AnalysisScope(getProject()));
        final AnalysisScope chosen = new AnalysisScope(getProject());

        analyze(action, chosen);

        assertSame(chosen, LastCalculation.getInstance(getProject()).get().scope());
    }

    private void analyze(ProjectMetricsAction action, AnalysisScope scope) {
        action.analyze(getProject(), scope);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
    }

    private int contents() {
        return ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                .getContentManager().getContentCount();
    }

    private String tabTitle() {
        return ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                .getContentManager().getContent(0).getDisplayName();
    }

    private static JBCheckBox checkBox(JComponent settings) {
        for (JBCheckBox box : UIUtil.findComponentsOfType(settings, JBCheckBox.class)) {
            if (box.getText().startsWith("Only files changed since") || box.getText().startsWith("Solo ficheros cambiados")) {
                return box;
            }
        }
        return null;
    }

    private static ComboBox<?> references(JComponent settings) {
        for (ComboBox<?> box : UIUtil.findComponentsOfType(settings, ComboBox.class)) {
            if (box.isEditable() && box.getItemCount() > 0 && "main".equals(box.getItemAt(0))) {
                return box;
            }
        }
        throw new AssertionError("The list of references is not in the dialog");
    }
}
