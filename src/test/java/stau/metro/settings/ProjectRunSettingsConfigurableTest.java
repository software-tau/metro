package stau.metro.settings;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableEP;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.UIUtil;
import stau.metro.i18n.PluginLanguage;
import stau.metro.testutil.SharedRunSettings;

import javax.swing.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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
            // a file read as not exact in a test must not stay so for the next one, nor a list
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

    // The list is of the project whether it shares the options or not
    public void testTheListOfExcludedCodeIsApartFromTheOptions() {
        final JCheckBox share = box("Share the measurement options with the project");
        configurable.reset();
        final ExcludedCodePanel excluded = Objects.requireNonNull(configurable.getExcludedPanel());
        assertTrue(excluded.getTable().isEnabled());
        assertFalse(configurable.isModified());

        excluded.replace(null, "src/legacy");
        excluded.replace(null, "**/generated");
        assertTrue(configurable.isModified());
        configurable.apply();
        assertEquals(ExcludedCode.of(List.of("**/generated", "src/legacy")), store.getExcluded());
        assertNull("not shared", store.getShared());
        assertFalse(configurable.isModified());

        share.setSelected(true);
        excluded.replace("src/legacy", "src/old");
        configurable.apply();
        assertNotNull(store.getShared());
        assertEquals(List.of("**/generated", "src/old"), store.getExcluded().patterns());

        excluded.getTable().setRowSelectionInterval(0, 1);
        excluded.removeSelected();
        assertTrue(configurable.isModified());
        configurable.reset();
        assertEquals("not applied", store.getExcluded(), excluded.list());
    }

    // After Exclude from Metrics in the Project view, with the settings open, or a pull
    public void testTheListFollowsAChangeMadeElsewhereWhileThePageIsUnchanged() {
        box("Share the measurement options with the project");
        configurable.reset();
        final ExcludedCodePanel excluded = Objects.requireNonNull(configurable.getExcludedPanel());

        store.setExcluded(ExcludedCode.of(List.of("a")));
        configurable.resetIfUnchanged();
        assertEquals(List.of("a"), excluded.list().patterns());

        excluded.replace(null, "mine");
        store.setExcluded(ExcludedCode.of(List.of("b")));
        configurable.resetIfUnchanged();
        assertEquals(List.of("a", "mine"), excluded.list().patterns());
    }

    // Exclude from Metrics in the Project view, with a change of the list not applied yet: the window is not modal
    public void testApplyKeepsWhatWasExcludedElsewhere() {
        store.setExcluded(ExcludedCode.of(List.of("src/legacy", "src/old", "src/gone")));
        box("Share the measurement options with the project");
        configurable.reset();
        final ExcludedCodePanel excluded = Objects.requireNonNull(configurable.getExcludedPanel());
        excluded.replace(null, "src/generated");
        excluded.replace("src/old", "src/older");
        store.setExcluded(ExcludedCode.of(List.of("src/legacy", "src/old", "src/samples")));

        configurable.apply();

        assertEquals(List.of("src/generated", "src/legacy", "src/older", "src/samples"),
                store.getExcluded().patterns());
        assertEquals("the page shows them", store.getExcluded(), excluded.list());
        assertFalse(configurable.isModified());
    }

    // After Apply the dialog stays open
    public void testApplyKeepsTheSelectionOfTheList() {
        box("Share the measurement options with the project");
        configurable.reset();
        final ExcludedCodePanel excluded = Objects.requireNonNull(configurable.getExcludedPanel());
        excluded.replace(null, "src/legacy");
        excluded.replace(null, "src/old");
        assertEquals(1, excluded.getTable().getSelectedRow());

        configurable.apply();

        assertEquals(1, excluded.getTable().getSelectedRow());
    }

    // Each of the options by itself, and none when only the list was changed on the page
    public void testApplyKeepsTheSharedOptionsThatChangedElsewhere() {
        store.setShared(new RunSettings(false, true, false, false));
        final JCheckBox share = box("Share the measurement options with the project");
        final JCheckBox generated = box("Measure generated code");
        configurable.reset();
        box("Measure Kotlin scripts (.kts)").setSelected(false);
        store.setShared(new RunSettings(true, true, true, true));
        configurable.apply();
        assertEquals(new RunSettings(true, false, true, true), store.getShared());
        assertTrue("the page shows it", generated.isSelected());
        assertFalse(configurable.isModified());

        Objects.requireNonNull(configurable.getExcludedPanel()).replace(null, "src/legacy");
        store.setShared(null);
        configurable.apply();
        assertNull(store.getShared());
        assertFalse(share.isSelected());
        assertEquals(List.of("src/legacy"), store.getExcluded().patterns());

        // shared in both: here with the options of the IDE, of which one was changed
        share.setSelected(true);
        generated.setSelected(true);
        store.setShared(new RunSettings(false, true, false, false));
        configurable.apply();
        assertEquals(new RunSettings(true, true, false, false), store.getShared());

        // not shared any more on the page, whatever changed in the options elsewhere
        share.setSelected(false);
        store.setShared(RunSettings.DEFAULT);
        configurable.apply();
        assertNull(store.getShared());
        assertFalse(configurable.isModified());
    }

    // Each entry says what it does: how many files, none, as after a rename, or why it is not a path
    public void testEachEntrySaysHowManyFilesItCovers() {
        final VirtualFile legacy = myFixture.addFileToProject("legacy/A.java", "class A {}").getVirtualFile()
                .getParent();
        myFixture.addFileToProject("legacy/B.kt", "class B");
        myFixture.addFileToProject("legacy/notes.md", "# Notes");
        final String directory = Objects.requireNonNull(ExcludedCode.entryFor(getProject(), legacy));
        store.setExcluded(ExcludedCode.of(List.of(directory, "gone/away", "/opt/old")));
        box("Share the measurement options with the project");
        configurable.reset();
        final JTable table = Objects.requireNonNull(configurable.getExcludedPanel()).getTable();

        PlatformTestUtil.waitWithEventsDispatching("not counted", () -> !texts(table).containsValue("Counting..."), 20);

        final Map<String, String> texts = texts(table);
        assertEquals("2", texts.get(directory));
        assertEquals("None", texts.get("gone/away"));
        assertEquals(ExcludedCode.problemOf("/opt/old"), texts.get("/opt/old"));
        for (int row = 0; row < table.getRowCount(); row++) {
            final SimpleColoredComponent cell = (SimpleColoredComponent) table.prepareRenderer(
                    table.getCellRenderer(row, ExcludedCodePanel.FILES_COLUMN), row, ExcludedCodePanel.FILES_COLUMN);
            assertEquals("an icon beside what is wrong", directory.equals(table.getValueAt(row, 0)),
                    cell.getIcon() == null);
        }
    }

    private static Map<String, String> texts(JTable table) {
        final Map<String, String> texts = new HashMap<>();
        for (int row = 0; row < table.getRowCount(); row++) {
            texts.put((String) table.getValueAt(row, ExcludedCodePanel.PATH_COLUMN),
                    (String) table.getValueAt(row, ExcludedCodePanel.FILES_COLUMN));
        }
        return texts;
    }

    public void testTheDialogDoesNotAcceptATextThatIsNotAPath() {
        final ExcludedCodeDialog dialog = new ExcludedCodeDialog(getProject(), new JPanel(), null);
        try {
            assertEquals("Exclude Code from the Metrics", dialog.getTitle());
            assertEquals("blank: OK is off, without an error", "",
                    Objects.requireNonNull(dialog.doValidate()).message);
            dialog.setEntry("/opt/legacy");
            assertEquals(ExcludedCode.problemOf("/opt/legacy"),
                    Objects.requireNonNull(dialog.doValidate()).message);
            // as Windows copies it
            dialog.setEntry(" src\\legacy\\ ");
            assertNull(dialog.doValidate());
            assertEquals("src/legacy", dialog.entry());
            dialog.setEntry("**/*Dto.kt");
            assertNull(dialog.doValidate());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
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
