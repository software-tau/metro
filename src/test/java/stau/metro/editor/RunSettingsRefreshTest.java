package stau.metro.editor;

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.UIUtil;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.RunSettings;
import stau.metro.settings.StauMetroConfig;
import stau.metro.settings.StauMetroConfigurable;
import stau.metro.testutil.ExcludedPaths;
import stau.metro.testutil.SharedRunSettings;

import javax.swing.*;

/// MTR-164: when the measurement settings that apply to a project change, its open files are highlighted again, so
/// that the hints and the threshold inspection follow them; when they stay the same, they are not.
public class RunSettingsRefreshTest extends BasePlatformTestCase {

    private StauMetroConfig config;
    private RunSettings savedIde;
    private PsiFile file;
    private DaemonCodeAnalyzerImpl daemon;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        config = StauMetroConfig.getInstance();
        savedIde = RunSettings.ide();
        setIde(RunSettings.DEFAULT);
        file = myFixture.configureByText("Simple.java", "class Simple { int one() { return 1; } }");
        daemon = (DaemonCodeAnalyzerImpl) DaemonCodeAnalyzer.getInstance(getProject());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            setIde(savedIde);
            // a file read in a test must not stay for the next one
            ProjectRunSettings.getInstance(getProject()).noStateLoaded();
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            file = null;
            daemon = null;
            super.tearDown();
        }
    }

    private void setIde(RunSettings settings) {
        config.setIncludeGeneratedCode(settings.includeGeneratedCode());
        config.setMeasureKotlinScripts(settings.measureKotlinScripts());
        config.setMeasureGradleScripts(settings.measureGradleScripts());
        config.setMeasureOtherKotlinPlatforms(settings.measureOtherKotlinPlatforms());
    }

    // Whether the highlighting was restarted since the last call
    private boolean restarted() {
        final boolean restarted = !daemon.isAllAnalysisFinished(file);
        myFixture.doHighlighting();
        assertTrue(daemon.isAllAnalysisFinished(file));
        return restarted;
    }

    public void testAChangeOfTheExcludedCodeHighlightsTheProjectAgain() {
        restarted();

        ExcludedPaths.set(getProject(), getTestRootDisposable(), file.getVirtualFile());
        assertTrue(restarted());
        assertFalse(EditorElements.measures(file));

        ProjectRunSettings.getInstance(getProject()).setExcluded(ProjectRunSettings.getInstance(getProject())
                .getExcluded());
        assertFalse("the same list", restarted());
    }

    public void testAChangeOfTheFileOnDiskHighlightsTheProjectAgain() throws Exception {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(getProject());
        SharedRunSettings.share(getProject(), RunSettings.DEFAULT, getTestRootDisposable());
        restarted();

        // the platform reads the file again with the same values, in another layout: nothing to highlight again
        store.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <option name="includeGeneratedCode" value="false" />
                </state>"""));
        assertFalse(restarted());

        store.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <option name="includeGeneratedCode" value="true" />
                </state>"""));
        assertTrue(restarted());
    }

    // A file that goes, or a page that stops sharing, with the options of the IDE changes nothing that applies
    public void testTheSameOptionsThatApplyDoNotHighlightAgain() throws Exception {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(getProject());
        store.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <option name="measureKotlinScripts" value="false" />
                </state>"""));
        restarted();
        store.noStateLoaded();
        assertFalse(restarted());
        store.setShared(RunSettings.DEFAULT);
        assertFalse(restarted());
        store.setShared(null);
        assertFalse(restarted());
        store.setShared(new RunSettings(false, false, false, true));
        assertTrue(restarted());
    }

    // The Kotlin options of the IDE page highlight again the projects that share none, and not one that shares its own
    public void testTheOptionsOfTheIdeDoNotHighlightAgainAProjectThatSharesItsOwn() {
        restarted();
        toggleKotlinScriptsOfTheIde();
        assertTrue(restarted());

        SharedRunSettings.share(getProject(), RunSettings.DEFAULT, getTestRootDisposable());
        restarted();
        toggleKotlinScriptsOfTheIde();
        assertFalse(restarted());
    }

    private void toggleKotlinScriptsOfTheIde() {
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            final String text = MetroBundle.message("settings.measure.kotlin.scripts");
            final JCheckBox box = UIUtil.findComponentsOfType(configurable.createComponent(), JCheckBox.class)
                    .stream().filter(each -> text.equals(each.getText())).findFirst().orElseThrow();
            configurable.reset();
            box.setSelected(!box.isSelected());
            assertTrue(configurable.isModified());
            configurable.apply();
        } finally {
            configurable.disposeUIResources();
        }
    }
}
