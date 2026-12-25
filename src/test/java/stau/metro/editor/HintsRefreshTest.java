package stau.metro.editor;

import com.intellij.codeInsight.hints.declarative.impl.DeclarativeInlayHintsPassFactory;
import com.intellij.codeInspection.ex.InspectionProfileImpl;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.profile.ProfileChangeAdapter;
import com.intellij.profile.codeInspection.InspectionProjectProfileManager;
import com.intellij.profile.codeInspection.ProjectInspectionProfileManager;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.util.ui.UIUtil;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.RunSettings;
import stau.metro.testutil.Profiles;
import stau.metro.testutil.SharedRunSettings;

import java.util.List;
import java.util.concurrent.ExecutionException;

/// The hints of an open editor are computed again without an edit when what they show changes. The platform makes no
/// pass for the hints of an editor whose code has not changed since the last one, so that the pass is there tells it.
public class HintsRefreshTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.configureByText("A.java", "class A { int m(int a) { return a > 0 ? a : -a; } }");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ProjectRunSettings.getInstance(getProject()).noStateLoaded();
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    // The platform makes the passes in the background
    private boolean computesHints() {
        final PsiFile file = getFile();
        final Editor editor = getEditor();
        try {
            return ApplicationManager.getApplication().executeOnPooledThread(() -> ReadAction.computeBlocking(
                    () -> new DeclarativeInlayHintsPassFactory().createHighlightingPass(file, editor) != null)).get();
        } catch (InterruptedException | ExecutionException e) {
            throw new AssertionError(e);
        }
    }

    private void highlight() {
        myFixture.doHighlighting();
        assertFalse("the hints are up to date", computesHints());
    }

    public void testRestartingTheHighlightingComputesTheHintsAgain() {
        highlight();
        EditorRefresh.restartHighlighting(project -> false);
        assertFalse(computesHints());
        EditorRefresh.restartHighlighting();
        assertTrue(computesHints());
    }

    public void testSelectingAnotherProfileComputesTheHintsAgain() {
        Profiles.withSelected(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK), () -> {
            highlight();
            MetricsProfileRepository.getInstance().setSelectedProfile(Profiles.prebuilt("complexity"));
            assertTrue(computesHints());
        });
    }

    // The hints judge with the profile of the options of the inspection
    public void testTheSettingsOfTheInspectionsComputeTheHintsAgain() {
        final InspectionProfileImpl inspections =
                InspectionProjectProfileManager.getInstance(getProject()).getCurrentProfile();
        highlight();
        // as applying Settings | Editor | Inspections does
        ProjectInspectionProfileManager.getInstance(getProject()).fireProfileChanged(inspections);
        assertTrue(computesHints());
        highlight();
        // as choosing another inspection profile does
        getProject().getMessageBus().syncPublisher(ProfileChangeAdapter.TOPIC).profileActivated(null, inspections);
        assertTrue(computesHints());
    }

    public void testTheMeasurementSettingsOfTheProjectComputeTheHintsAgain() {
        SharedRunSettings.share(getProject(), RunSettings.DEFAULT, getTestRootDisposable());
        highlight();
        ProjectRunSettings.getInstance(getProject()).setShared(new RunSettings(true, false, false, false));
        assertTrue(computesHints());
    }

    public void testTheAcceptedHotSpotsOfTheProjectComputeTheHintsAgain() {
        final ProjectBaseline baseline = ProjectBaseline.getInstance(getProject());
        final Acceptance acceptance = new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m(int)", 2, null);
        highlight();
        baseline.accept(List.of(acceptance));
        assertTrue(computesHints());
        highlight();
        baseline.remove(List.of(acceptance.key()));
        assertTrue(computesHints());
    }

    public void testFromAnotherThread() throws Exception {
        highlight();
        final Thread thread = new Thread(EditorRefresh::restartHighlighting);
        thread.start();
        thread.join();
        UIUtil.dispatchAllInvocationEvents();
        assertTrue(computesHints());
    }
}
