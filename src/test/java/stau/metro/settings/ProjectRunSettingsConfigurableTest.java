package stau.metro.settings;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableEP;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.UIUtil;
import stau.metro.i18n.PluginLanguage;
import stau.metro.testutil.SharedRunSettings;

import javax.swing.*;
import java.util.List;

/// Settings | Tools | Stau Metro | Project (MTR-164): the measurement options that the project shares, on a page of
/// their own under that of the IDE, whose options it never changes.
public class ProjectRunSettingsConfigurableTest extends BasePlatformTestCase {

    private StauMetroConfig config;
    private PluginLanguage savedLanguage;
    private RunSettings savedIde;
    private ProjectRunSettings store;
    private ProjectRunSettingsConfigurable configurable;
    private JComponent panel;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        config = StauMetroConfig.getInstance();
        savedLanguage = config.getLanguage();
        savedIde = RunSettings.ide();
        config.setLanguage(PluginLanguage.EN);
        store = ProjectRunSettings.getInstance(getProject());
        SharedRunSettings.share(getProject(), null, getTestRootDisposable());
        configurable = new ProjectRunSettingsConfigurable(getProject());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            configurable.disposeUIResources();
            configurable = null;
            panel = null;
            setIde(savedIde);
            config.setLanguage(savedLanguage);
            // a file read as not exact in a test must not stay so for the next one
            store.noStateLoaded();
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private void setIde(RunSettings settings) {
        config.setIncludeGeneratedCode(settings.includeGeneratedCode());
        config.setMeasureKotlinScripts(settings.measureKotlinScripts());
        config.setMeasureGradleScripts(settings.measureGradleScripts());
        config.setMeasureOtherKotlinPlatforms(settings.measureOtherKotlinPlatforms());
    }

    private JCheckBox box(String text) {
        if (panel == null) {
            panel = configurable.createComponent();
        }
        return UIUtil.findComponentsOfType(panel, JCheckBox.class).stream()
                .filter(box -> text.equals(box.getText())).findFirst()
                .orElseThrow(() -> new AssertionError("No check box " + text));
    }

    private JBLabel note(String part) {
        return UIUtil.findComponentsOfType(panel, JBLabel.class).stream()
                .filter(label -> label.getText() != null && label.getText().contains(part)).findFirst()
                .orElseThrow(() -> new AssertionError("No note with " + part));
    }

    // A project stored in a file, as that of the test, has no .idea to commit
    public void testTheSharedFileIsThatOfTheProject() {
        assertEquals(".idea/stau-metro-run.xml", SharedFiles.pathOf(null, ProjectRunSettings.FILE_NAME));
        final String projectFile = getProject().getProjectFilePath();
        assertNotNull(projectFile);
        assertTrue(projectFile, projectFile.endsWith(".ipr"));
        assertTrue(projectFile,
                projectFile.endsWith("/" + SharedFiles.pathOf(getProject(), ProjectRunSettings.FILE_NAME)));
    }

    // Unshared, the options of the IDE are shown, as they apply, and cannot be edited; shared, they are those of the
    // project, apart from those of the IDE
    public void testSharingAndUnsharing() {
        setIde(new RunSettings(false, true, false, false));
        final JCheckBox share = box("Share the measurement options with the project");
        final JCheckBox generated = box("Measure generated code");
        final JCheckBox scripts = box("Measure Kotlin scripts (.kts)");
        final JCheckBox gradle = box("Include Gradle scripts (.gradle.kts)");
        final JCheckBox platforms = box("Measure Kotlin of other platforms (common, JS, Wasm, native)");
        assertTrue(note(SharedFiles.pathOf(getProject(), "stau-metro-run.xml")).isVisible());
        configurable.reset();
        assertFalse(share.isSelected());
        assertTrue(scripts.isSelected());
        for (JCheckBox box : List.of(generated, scripts, gradle, platforms)) {
            assertFalse(box.getText(), box.isEnabled());
        }
        assertFalse(note("newer version").isVisible());
        assertFalse(configurable.isModified());

        // the project starts with the options of the IDE, and changes them apart
        share.setSelected(true);
        assertTrue(generated.isEnabled());
        assertTrue(gradle.isEnabled());
        assertTrue(configurable.isModified());
        generated.setSelected(true);
        platforms.setSelected(true);
        scripts.setSelected(false);
        assertFalse(gradle.isEnabled());
        configurable.apply();
        assertEquals(new RunSettings(true, false, false, true), store.getShared());
        assertEquals(new RunSettings(false, true, false, false), RunSettings.ide());
        assertFalse(configurable.isModified());

        configurable.reset();
        assertTrue(share.isSelected());
        assertTrue(generated.isSelected());
        assertFalse(scripts.isSelected());

        // unchecked, the options of the IDE are shown again, and Apply deletes those of the project
        share.setSelected(false);
        assertFalse(generated.isSelected());
        assertTrue(scripts.isSelected());
        assertFalse(generated.isEnabled());
        assertTrue(configurable.isModified());
        configurable.apply();
        assertNull(store.getShared());
        assertEquals(new RunSettings(false, true, false, false), RunSettings.ide());
    }

    // A file this version did not read exactly is shown, and kept as it is
    public void testAFileNotReadExactlyIsLeftToBeEditedByHand() throws Exception {
        store.loadState(JDOMUtil.load("""
                <state formatVersion="2">
                  <option name="measureKotlinScripts" value="true" />
                  <option name="measureEverything" value="true" />
                </state>"""));
        final JCheckBox share = box("Share the measurement options with the project");
        configurable.reset();
        assertTrue(share.isSelected());
        assertTrue(box("Measure Kotlin scripts (.kts)").isSelected());
        assertFalse(share.isEnabled());
        assertFalse(box("Measure Kotlin scripts (.kts)").isEnabled());
        assertTrue(note("newer version").isVisible());
        assertFalse(configurable.isModified());
    }

    // Shown again, a page left as it was shows the options as they are now, after a pull say; one the user changed is
    // left alone
    public void testAPageLeftAsItWasFollowsTheFile() throws Exception {
        final JCheckBox share = box("Share the measurement options with the project");
        final JCheckBox scripts = box("Measure Kotlin scripts (.kts)");
        configurable.reset();
        assertFalse(share.isSelected());
        store.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <option name="measureKotlinScripts" value="true" />
                </state>"""));
        configurable.resetIfUnchanged();
        assertTrue(share.isSelected());
        assertTrue(scripts.isSelected());

        scripts.setSelected(false);
        store.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <option name="includeGeneratedCode" value="true" />
                  <option name="measureKotlinScripts" value="true" />
                </state>"""));
        configurable.resetIfUnchanged();
        assertFalse(scripts.isSelected());
        assertFalse(box("Measure generated code").isSelected());
        assertTrue(configurable.isModified());
    }

    // The platform does not reset the page after Apply, which leaves the dialog open: the page still follows the file
    public void testAPageFollowsTheFileAfterApply() throws Exception {
        final JCheckBox share = box("Share the measurement options with the project");
        final JCheckBox generated = box("Measure generated code");
        configurable.reset();
        share.setSelected(true);
        generated.setSelected(false);
        configurable.apply();
        assertFalse(configurable.isModified());

        store.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <option name="includeGeneratedCode" value="true" />
                </state>"""));
        configurable.resetIfUnchanged();

        assertTrue(generated.isSelected());
        assertFalse(configurable.isModified());
    }

    // The platform puts the page under that of the IDE, for each project but the default one, and gives it the project
    public void testThePlatformOpensThePageForTheProject() {
        final ConfigurableEP<Configurable> extension = Configurable.PROJECT_CONFIGURABLE.getExtensions(getProject())
                .stream().filter(each -> "stau.metro.settings.project".equals(each.id)).findFirst().orElseThrow();
        assertEquals("stau.metro.settings", extension.parentId);
        assertTrue(extension.nonDefaultProject);
        final Configurable created = extension.createConfigurable();
        assertInstanceOf(created, ProjectRunSettingsConfigurable.class);
        assertEquals("Project", created.getDisplayName());
        // the page of the IDE stays an application page
        assertTrue(Configurable.APPLICATION_CONFIGURABLE.getExtensionList().stream()
                .anyMatch(each -> "stau.metro.settings".equals(each.id)));
        created.disposeUIResources();
    }
}
