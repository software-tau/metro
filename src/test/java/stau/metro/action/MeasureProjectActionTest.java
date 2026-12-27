package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.content.Content;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.RunningScopes;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.ShownBalloons;
import stau.metro.ui.MeasureProject;
import stau.metro.ui.results.MetricsView;
import stau.metro.ui.results.ResultsToolWindow;

import javax.swing.JPanel;
import java.util.Arrays;
import java.util.List;

/// Measure Whole Project: the whole project with the selected profile, with nothing to choose.
public class MeasureProjectActionTest extends MetricTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile previousProfile;
    private MetricsProfile profile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        LastCalculation.getInstance(getProject()).clear();
        ResultsToolWindow.register(getProject());
        repository = MetricsProfileRepository.getInstance();
        previousProfile = repository.getSelectedProfile();
        profile = repository.createEmptyProfile(repository.generateNewProfileName("measure test"));
        profile.getMetricInstance("project.files").setEnabled(true);
        repository.setSelectedProfile(profile);
        myFixture.addClass("class A {}");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                    .getContentManager().removeAllContents(true);
            StauMetroConfig.getInstance().setShowOnlyWarnings(false);
            repository.deleteProfile(profile);
            repository.setSelectedProfile(previousProfile);
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private Content[] contents() {
        return ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                .getContentManager().getContents();
    }

    private AnActionEvent update(AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event;
    }

    private void measure() {
        final MeasureProjectAction action = new MeasureProjectAction();
        action.actionPerformed(update(action));
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
    }

    public void testItIsFoundByItsNameAndNotInTheCodeMenu() {
        final AnAction action = ActionManager.getInstance().getAction(MeasureProject.ACTION_ID);
        assertTrue(String.valueOf(action), action instanceof MeasureProjectAction);
        Languages.english(() -> assertEquals("Measure Whole Project", update(action).getPresentation().getText()));
        final ActionGroup code = (ActionGroup) ActionManager.getInstance().getAction("StauMetro.Actions");
        assertFalse(Arrays.asList(code.getChildren(TestActionEvent.createTestEvent(action))).contains(action));
    }

    public void testItIsDisabledWithoutAProject() {
        final MeasureProjectAction action = new MeasureProjectAction();
        final AnActionEvent event = TestActionEvent.createTestEvent(action, DataContext.EMPTY_CONTEXT);
        action.update(event);
        assertFalse(event.getPresentation().isEnabled());
    }

    public void testItMeasuresTheProjectWithItsTestsAndCanBeRepeated() {
        underTestRoot(() -> {
            final PsiFile test = myFixture.addFileToProject("tests/ATest.java", "class ATest {}");
            measure();
            assertEquals(1, contents().length);
            final LastCalculation.Request last = LastCalculation.getInstance(getProject()).get();
            assertSame(profile, last.profile());
            assertEquals(AnalysisScope.PROJECT, last.scope().getScopeType());
            assertTrue("the tests too", last.scope().contains(test.getVirtualFile()));

            final RepeatLastCalculationAction repeat = new RepeatLastCalculationAction();
            final AnActionEvent event = update(repeat);
            assertTrue(event.getPresentation().isEnabled());
            repeat.actionPerformed(event);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            assertEquals(2, contents().length);
        });
    }

    // With the box of the dialog on, a project with nothing beyond a threshold opened no results
    public void testTheFilterOfTheLastResultsDoesNotHideThem() {
        StauMetroConfig.getInstance().setShowOnlyWarnings(true);
        measure();
        assertEquals(1, contents().length);
        assertTrue("and the option stays as it was", StauMetroConfig.getInstance().isShowOnlyWarnings());
    }

    public void testWhileTheProjectIsMeasuredItSaysSoAndStartsNothing() {
        final Disposable shown = Disposer.newDisposable();
        final ShownBalloons balloons = ShownBalloons.of(getProject(), shown);
        final AnalysisScope running = new AnalysisScope(getProject());
        final RunningScopes scopes = RunningScopes.getInstance(getProject());
        assertTrue(scopes.claim(running));
        try {
            Languages.english(() -> {
                final AnActionEvent event = update(new MeasureProjectAction());
                assertFalse(event.getPresentation().isEnabled());
                assertEquals("The whole project is already being measured. Wait for that run to end.",
                        event.getPresentation().getDescription());
                MeasureProject.start(getProject(), new JPanel());
                assertEquals(List.of("The whole project is already being measured. Wait for that run to end."),
                        balloons.texts());
            });
        } finally {
            scopes.release(running);
            Disposer.dispose(shown);
        }
        assertTrue(update(new MeasureProjectAction()).getPresentation().isEnabled());
    }

    // The run waits by itself, and says so in its progress
    public void testItIsEnabledWhileTheIdeIndexes() {
        DumbModeTestUtils.runInDumbModeSynchronously(getProject(),
                () -> assertTrue(update(new MeasureProjectAction()).getPresentation().isEnabled()));
        assertTrue(new MeasureProjectAction().isDumbAware());
    }
}
