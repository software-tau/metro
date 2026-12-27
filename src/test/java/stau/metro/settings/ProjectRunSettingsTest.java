package stau.metro.settings;

import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jdom.Element;
import stau.metro.testutil.SharedRunSettings;

import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// The measurement settings that a project shares in `.idea/stau-metro-run.xml` (MTR-164): a stable XML that holds all
/// of them, and the settings a run of the project uses, those of the project before those of the IDE.
public class ProjectRunSettingsTest extends BasePlatformTestCase {

    private StauMetroConfig config;
    private RunSettings savedIde;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        config = StauMetroConfig.getInstance();
        savedIde = RunSettings.ide();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            setIde(savedIde);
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

    public void testWithoutTheFileTheSettingsOfTheIdeApply() {
        final RunSettings ide = new RunSettings(true, true, false, true);
        setIde(ide);

        assertNull(ProjectRunSettings.getInstance(getProject()).getShared());
        assertEquals(ide, RunSettings.ide());
        assertEquals(ide, RunSettings.effective(getProject()));
        assertEquals(ide, RunSettings.effective(null));
        assertNull(ProjectRunSettings.sharedOf(null));
    }

    // The four go together: an option the project leaves off is off, whatever the IDE says
    public void testTheSettingsOfTheProjectGoBeforeThoseOfTheIde() {
        setIde(new RunSettings(true, true, true, true));
        final RunSettings shared = new RunSettings(false, true, false, false);
        SharedRunSettings.share(getProject(), shared, getTestRootDisposable());

        assertEquals(shared, ProjectRunSettings.sharedOf(getProject()));
        assertEquals(shared, RunSettings.effective(getProject()));
        // the IDE keeps its own, which a run without a project uses
        assertEquals(new RunSettings(true, true, true, true), RunSettings.effective(null));

        ProjectRunSettings.getInstance(getProject()).setShared(null);
        assertEquals(new RunSettings(true, true, true, true), RunSettings.effective(getProject()));
    }

    public void testTheDefaultProjectSharesNothing() {
        assertFalse(ProjectRunSettings.isAvailable(ProjectManager.getInstance().getDefaultProject()));
        assertNull(ProjectRunSettings.sharedOf(ProjectManager.getInstance().getDefaultProject()));
    }

    public void testTheGradleScriptsAreMeasuredOnlyWithTheScripts() {
        assertFalse(new RunSettings(false, false, true, false).measuresGradleScripts());
        assertTrue(new RunSettings(false, true, true, false).measuresGradleScripts());
        assertFalse(new RunSettings(false, true, false, false).measuresGradleScripts());
    }

    // Every option, sorted by name, whatever their values: a diff shows the one that changed
    public void testTheXmlHoldsEveryOptionSortedByName() {
        assertEquals("""
                <state formatVersion="1">
                  <option name="includeGeneratedCode" value="true" />
                  <option name="measureGradleScripts" value="false" />
                  <option name="measureKotlinScripts" value="true" />
                  <option name="measureOtherKotlinPlatforms" value="false" />
                </state>""",
                JDOMUtil.writeElement(written(new RunSettings(true, true, false, false))));
    }

    public void testWithoutSharingTheStateIsEmptySoThatThePlatformDeletesTheFile() {
        final Element state = written(null);
        assertTrue(JDOMUtil.isEmpty(state));
        assertEquals(exactly(null), ProjectRunSettings.read(state, "test"));
    }

    public void testEverySettingReadsBackTheSame() {
        for (int bits = 0; bits < 16; bits++) {
            final RunSettings settings = new RunSettings((bits & 1) != 0, (bits & 2) != 0, (bits & 4) != 0,
                    (bits & 8) != 0);
            final Element written = written(settings);
            final ProjectRunSettings.Reading reading = ProjectRunSettings.read(written, "test");
            assertEquals(exactly(settings), reading);
            // the same text each time, so that saving again changes nothing
            assertEquals(JDOMUtil.writeElement(written),
                    JDOMUtil.writeElement(ProjectRunSettings.write(reading.settings(), reading.excluded())));
        }
    }

    // A file written by hand: a missing option is off, and so exact; a value that is not a boolean is off too, and an
    // unknown option, other content and a newer format are read as far as they can be, with a warning, and not exactly
    public void testAHandWrittenFile() {
        final List<String> warnings = new ArrayList<>();
        final List<ProjectRunSettings.Reading> read = new ArrayList<>();
        final List<String> errors = loggedErrors(() -> {
            read.add(reading("""
                    <component name="StauMetroRun">
                      <option name="measureKotlinScripts" value=" TRUE " />
                    </component>"""));
            read.add(reading("""
                    <component name="StauMetroRun" formatVersion="2">
                      <option name="includeGeneratedCode" value="yes" />
                      <option name="measureOtherKotlinPlatforms" value="true" />
                      <option name="measureEverything" value="true" />
                    </component>"""));
            read.add(reading("""
                    <component name="StauMetroRun" formatVersion="1" />"""));
            read.add(reading("""
                    <component name="StauMetroRun">
                      <settings generated="true" />
                    </component>"""));
        }, warnings);

        assertEmpty(errors);
        assertEquals(exactly(new RunSettings(false, true, false, false)), read.get(0));
        assertEquals(inexactly(new RunSettings(false, false, false, true)), read.get(1));
        // a file with no option shares every option off
        assertEquals(exactly(RunSettings.DEFAULT), read.get(2));
        // content that is not options shares none, but is no empty state either
        assertEquals(inexactly(null), read.get(3));
        assertEquals(warnings.toString(), 4, warnings.size());
        assertTrue(warnings.toString(), warnings.stream().anyMatch(warning -> warning.contains("format version 2")));
        assertTrue(warnings.toString(), warnings.stream().anyMatch(warning -> warning.contains("yes")));
        assertTrue(warnings.toString(), warnings.stream().anyMatch(warning -> warning.contains("measureEverything")));
        assertTrue(warnings.toString(), warnings.stream().anyMatch(warning -> warning.contains("neither options")));
    }

    private static Element written(RunSettings settings) {
        return ProjectRunSettings.write(settings, ExcludedCode.NONE);
    }

    private static ProjectRunSettings.Reading exactly(RunSettings settings) {
        return new ProjectRunSettings.Reading(settings, ExcludedCode.NONE, true);
    }

    private static ProjectRunSettings.Reading inexactly(RunSettings settings) {
        return new ProjectRunSettings.Reading(settings, ExcludedCode.NONE, false);
    }

    private static ProjectRunSettings.Reading reading(String xml) {
        try {
            return ProjectRunSettings.read(JDOMUtil.load(xml), "test");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // The component gives the platform back the state it read, as it was, until the options change here: saving the
    // project never rewrites a file written by hand
    public void testTheStateReadIsGivenBackUntilTheOptionsChange() throws Exception {
        final ProjectRunSettings store = new ProjectRunSettings(getProject());
        store.noStateLoaded();
        assertNull(store.getShared());
        assertTrue(JDOMUtil.isEmpty(store.getState()));

        final Element file = JDOMUtil.load("""
                <state>
                  <option name="measureKotlinScripts" value="true" />
                  <option name="includeGeneratedCode" value="false" />
                </state>""");
        store.loadState(file);
        assertEquals(new RunSettings(false, true, false, false), store.getShared());
        assertFalse(store.isReadOnly());
        assertEquals(JDOMUtil.writeElement(file), JDOMUtil.writeElement(store.getState()));

        store.setShared(new RunSettings(true, true, false, false));
        assertEquals(JDOMUtil.writeElement(written(new RunSettings(true, true, false, false))),
                JDOMUtil.writeElement(store.getState()));

        store.noStateLoaded();
        assertNull(store.getShared());
        assertTrue(JDOMUtil.isEmpty(store.getState()));
    }

    // A file not read exactly is never written or deleted, and its options are not changed here
    public void testAFileNotReadExactlyIsKeptAsItIs() throws Exception {
        final ProjectRunSettings store = new ProjectRunSettings(getProject());
        final List<Element> files = List.of(JDOMUtil.load("""
                <state formatVersion="2">
                  <option name="measureKotlinScripts" value="true" />
                  <option name="measureEverything" value="true" />
                </state>"""), JDOMUtil.load("""
                <state>
                  <settings generated="true" />
                </state>"""));
        loggedErrors(() -> {
            for (Element file : files) {
                store.loadState(file);
                assertTrue(store.isReadOnly());
                final RunSettings read = store.getShared();
                store.setShared(new RunSettings(true, true, true, true));
                store.setShared(null);
                assertEquals(read, store.getShared());
                assertEquals(JDOMUtil.writeElement(file), JDOMUtil.writeElement(store.getState()));
            }
        }, new ArrayList<>());
    }

    // A file changed on disk is read again and told, so that the editor of the project follows it, but only when the
    // options that apply change: the first reading, a reading with the same options, and a file that goes or comes
    // with the options of the IDE are not told
    public void testAChangeOnDiskIsToldWhenTheOptionsThatApplyChange() throws Exception {
        setIde(new RunSettings(false, true, false, false));
        final ProjectRunSettings store = new ProjectRunSettings(getProject());
        final List<String> told = new ArrayList<>();
        getProject().getMessageBus().connect(getTestRootDisposable())
                .subscribe(RunSettingsListener.TOPIC, () -> told.add("changed"));
        final Element file = JDOMUtil.load("""
                <state formatVersion="1">
                  <option name="measureOtherKotlinPlatforms" value="true" />
                </state>""");

        store.loadState(file);
        assertEmpty(told);
        store.loadState(file.clone());
        assertEmpty(told);
        // the same options in another layout
        store.loadState(JDOMUtil.load("""
                <state>
                  <option name="measureKotlinScripts" value="false" />
                  <option name="measureOtherKotlinPlatforms" value="true" />
                </state>"""));
        assertEmpty(told);
        store.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <option name="measureKotlinScripts" value="true" />
                </state>"""));
        assertEquals(List.of("changed"), told);
        // the file goes, and the options of the IDE, the same, apply
        store.noStateLoaded();
        assertEquals(List.of("changed"), told);
        assertNull(store.getShared());

        // so too for a change on the settings page
        store.setShared(new RunSettings(false, true, false, false));
        assertEquals(1, told.size());
        store.setShared(new RunSettings(true, false, false, false));
        assertEquals(2, told.size());
        store.setShared(null);
        assertEquals(3, told.size());
    }

    // An option given twice and an attribute this version does not know make the reading not exact, so that the file
    // is kept: written back, it would lose them
    public void testDuplicatesAndUnknownAttributesAreNotReadExactly() {
        final List<String> warnings = new ArrayList<>();
        final List<ProjectRunSettings.Reading> read = new ArrayList<>();
        final List<String> errors = loggedErrors(() -> {
            read.add(reading("""
                    <component name="StauMetroRun" formatVersion="1">
                      <option name="measureKotlinScripts" value="true" />
                      <option name="measureKotlinScripts" value="false" />
                    </component>"""));
            read.add(reading("""
                    <component name="StauMetroRun" formatVersion="1" scope="tests">
                      <option name="measureKotlinScripts" value="true" />
                    </component>"""));
            read.add(reading("""
                    <component name="StauMetroRun" formatVersion="1">
                      <option name="measureKotlinScripts" value="true" since="2027" />
                    </component>"""));
            read.add(reading("""
                    <component name="StauMetroRun" formatVersion="1">
                      <option name="measureKotlinScripts" value="true" />
                    </component>"""));
        }, warnings);

        assertEmpty(errors);
        assertEquals(inexactly(new RunSettings(false, false, false, false)), read.get(0));
        assertEquals(inexactly(new RunSettings(false, true, false, false)), read.get(1));
        assertEquals(inexactly(new RunSettings(false, true, false, false)), read.get(2));
        assertEquals(exactly(new RunSettings(false, true, false, false)), read.get(3));
        assertEquals(warnings.toString(), 3, warnings.size());
        assertTrue(warnings.toString(), warnings.get(0).contains("more than once"));
        assertTrue(warnings.toString(), warnings.get(1).contains("attribute scope"));
        assertTrue(warnings.toString(), warnings.get(2).contains("attribute since"));
    }

    private static final String LIST_AND_OPTIONS = """
            <state formatVersion="1">
              <exclude pattern="**/generated" />
              <exclude pattern="src/legacy" />
              <option name="includeGeneratedCode" value="false" />
              <option name="measureGradleScripts" value="false" />
              <option name="measureKotlinScripts" value="true" />
              <option name="measureOtherKotlinPlatforms" value="false" />
            </state>""";

    // Without the format version of the options: the versions before the list take a file that has it as one that shares
    // the four options off, and one with neither as a file that shares none, which they keep and warn of
    private static final String ONLY_THE_LIST = """
            <state>
              <exclude pattern="**/generated" />
              <exclude pattern="src/legacy" />
            </state>""";

    public void testTheListIsWrittenSortedWithTheOptionsOrAlone() {
        final ExcludedCode list = ExcludedCode.of(List.of("src/legacy", "**/generated", "src/legacy"));

        final RunSettings settings = new RunSettings(false, true, false, false);
        assertEquals(LIST_AND_OPTIONS, JDOMUtil.writeElement(ProjectRunSettings.write(settings, list)));
        assertEquals(new ProjectRunSettings.Reading(settings, list, true), reading(LIST_AND_OPTIONS));
        assertEquals(ONLY_THE_LIST, JDOMUtil.writeElement(ProjectRunSettings.write(null, list)));
        assertEquals(new ProjectRunSettings.Reading(null, list, true), reading(ONLY_THE_LIST));
    }

    // What is not known beside the list keeps the file as it is, and the list still applies
    public void testTheListOfAFileNotReadExactly() {
        final List<String> warnings = new ArrayList<>();
        final List<ProjectRunSettings.Reading> read = new ArrayList<>();
        final List<String> errors = loggedErrors(() -> {
            read.add(reading("""
                    <component name="StauMetroRun">
                      <exclude pattern="src/legacy" />
                      <include pattern="src/legacy/core" />
                    </component>"""));
            read.add(reading("""
                    <component name="StauMetroRun">
                      <exclude pattern="src/legacy" metrics="CBO" />
                      <exclude />
                    </component>"""));
        }, warnings);

        assertEmpty(errors);
        final ProjectRunSettings.Reading legacy =
                new ProjectRunSettings.Reading(null, ExcludedCode.of(List.of("src/legacy")), false);
        assertEquals(List.of(legacy, legacy), read);
        assertTrue(warnings.toString(), warnings.get(0).contains("elements other than options and excluded paths"));
        assertTrue(warnings.toString(), warnings.get(1).contains("attribute metrics"));
        assertTrue(warnings.toString(), warnings.get(2).contains("without a pattern"));
    }

    // A pattern that is wrong is the user's to correct: the file is read, keeps it and can be changed
    public void testAWrongPatternStaysInTheList() {
        final ProjectRunSettings.Reading reading = reading("""
                <component name="StauMetroRun">
                  <exclude pattern="/src/legacy" />
                  <exclude pattern="src/old" />
                </component>""");

        assertTrue(reading.exact());
        assertEquals(List.of("/src/legacy", "src/old"), reading.excluded().patterns());
        assertEquals(List.of("/src/legacy"), reading.excluded().invalid());
        assertTrue(reading.excluded().covers("src/old/A.java"));
    }

    // The options and the list change apart, and each change of the list is told
    public void testTheListChangesWithoutTheOptions() {
        final ProjectRunSettings store = new ProjectRunSettings(getProject());
        final List<String> told = new ArrayList<>();
        getProject().getMessageBus().connect(getTestRootDisposable())
                .subscribe(RunSettingsListener.TOPIC, () -> told.add("changed"));
        final ExcludedCode list = ExcludedCode.of(List.of("src/legacy", "**/generated"));
        store.noStateLoaded();

        store.setExcluded(list);
        assertNull("the options are not shared by excluding code", store.getShared());
        assertEquals(ONLY_THE_LIST, JDOMUtil.writeElement(store.getState()));
        assertEquals(1, told.size());

        store.setShared(new RunSettings(false, true, false, false));
        assertEquals(LIST_AND_OPTIONS, JDOMUtil.writeElement(store.getState()));
        assertEquals(2, told.size());
        store.setExcluded(ExcludedCode.of(List.of("**/generated", "src/legacy")));
        assertEquals("the same list", 2, told.size());

        store.setShared(null);
        assertEquals(ONLY_THE_LIST, JDOMUtil.writeElement(store.getState()));
        store.setExcluded(ExcludedCode.NONE);
        assertEquals(4, told.size());
        assertTrue("without either, the platform deletes the file", JDOMUtil.isEmpty(store.getState()));
    }
}
