package stau.metro.profile;

import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ThrowableRunnable;
import com.intellij.util.xmlb.XmlSerializer;
import org.jdom.Element;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.StauLocale;
import stau.metro.settings.SharedFiles;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Profiles;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

public class ProjectProfilesTest extends BasePlatformTestCase {

    private static final String CYCLOMATIC = "method.cc";
    private static final String CLASS_LINES = "class.loc";

    private MetricsProfileRepository repository;
    private ProjectProfiles store;
    private MetricsProfile originalSelection;
    private final List<String> ideProfiles = new ArrayList<>();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        store = ProjectProfiles.getInstance(getProject());
        originalSelection = repository.getSelectedProfile();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            store.loadState(new Element("state"));   // also a file that is not changed here
            for (MetricsProfile profile : store.getProfiles()) {
                repository.deleteProfile(profile);
            }
            for (String name : ideProfiles) {
                final MetricsProfile profile = repository.getProfileByName(name);
                if (profile != null) {
                    repository.deleteProfile(profile);
                }
            }
            repository.setSelectedProfile(originalSelection);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private MetricsProfile projectProfile(String name) throws IOException {
        return repository.createEmptyProfile(name, getProject());
    }

    private MetricsProfile ideProfile(String name) throws IOException {
        ideProfiles.add(name);
        return repository.createEmptyProfile(name);
    }

    private static void setWarningAbove(MetricsProfile profile, String metricId, double value) {
        final MetricInstance instance = profile.getMetricInstance(metricId);
        assertNotNull(metricId, instance);
        instance.setEnabled(true);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(value));
    }

    private String stateText() {
        return JDOMUtil.write(store.getState());
    }

    private static Element element(String xml) throws Exception {
        return JDOMUtil.load(xml);
    }

    public void testAProjectProfileIsListedAfterTheIdeProfilesWithItsOrigin() throws IOException {
        final MetricsProfile ide = ideProfile("project test ide");
        final MetricsProfile shared = projectProfile("project test shared");

        final List<MetricsProfile> all = Arrays.asList(repository.getProfiles(getProject()));
        assertTrue(all.indexOf(ide) < all.indexOf(shared));
        assertEquals(all.size() - 1, all.indexOf(shared));
        assertFalse(Arrays.asList(repository.getProfiles()).contains(shared));
        assertEquals(ProfileOrigin.PROJECT, shared.getOrigin());
        assertEquals(ProfileOrigin.IDE, ide.getOrigin());
        assertEquals(ProfileOrigin.PREBUILT, Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK).getOrigin());
        assertTrue(shared.isProjectProfile());
        assertTrue(repository.isStored(shared));
        assertSame(shared, repository.getSelectedProfile(getProject()));
    }

    // The file is meant for diffs: version, profiles by name, metrics by id, only what differs from a new metric
    public void testTheStateHasTheSavedProfilesSortedAndWithoutTheDefaultMetrics() throws IOException {
        final MetricsProfile second = projectProfile("b project test");
        final MetricsProfile first = projectProfile("A project test");
        setWarningAbove(second, CYCLOMATIC, 10);
        setWarningAbove(second, CLASS_LINES, 300);
        second.getMetricInstance(CYCLOMATIC).setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        MetricsProfileRepository.persistProfile(second);

        final Element state = store.getState();
        assertEquals("1", state.getAttributeValue("formatVersion"));
        final List<Element> profiles = state.getChildren("METRICS_PROFILE");
        assertEquals(List.of("A project test", "b project test"),
                profiles.stream().map(profile -> profile.getAttributeValue("name")).toList());
        assertEmpty(profiles.get(0).getChildren());
        final List<Element> metrics = profiles.get(1).getChildren("METRIC");
        assertEquals(List.of(CLASS_LINES, CYCLOMATIC),
                metrics.stream().map(metric -> metric.getAttributeValue("metricId")).toList());
        assertEquals("<METRIC metricId=\"method.cc\" enabled=\"true\" warnAbove=\"10.0\" errorAbove=\"off\" />",
                JDOMUtil.write(metrics.get(1)));
        assertNotNull(first);
    }

    public void testTheStateDoesNotDependOnTheLanguageOfThePlugin() throws IOException {
        final MetricsProfile profile = projectProfile("project test language");
        for (MetricInstance instance : profile.getMetricInstances()) {
            instance.setEnabled(true);
        }
        MetricsProfileRepository.persistProfile(profile);
        final String english = StauLocale.withOverride(Locale.ENGLISH, () -> {
            try {
                MetricsProfileRepository.persistProfile(profile);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            return stateText();
        });
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH, () -> {
            try {
                MetricsProfileRepository.persistProfile(profile);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            return stateText();
        });

        assertEquals(english, spanish);
        assertEquals(english, stateText());
    }

    // A background save of the platform must not write what the profile dialog may still cancel
    public void testEditsNotSavedAreNotInTheState() throws IOException {
        final MetricsProfile profile = projectProfile("project test pending");
        final String saved = stateText();

        setWarningAbove(profile, CYCLOMATIC, 7);

        assertEquals(saved, stateText());
        assertTrue(repository.reloadProfileFromStorage(profile));
        final MetricsProfile reloaded = store.getProfile("project test pending");
        assertNotSame(profile, reloaded);
        assertFalse(reloaded.getMetricInstance(CYCLOMATIC).isEnabled());
        assertSame(reloaded, repository.getSelectedProfile(getProject()));
    }

    public void testTheProfilesAreReadFromTheState() throws Exception {
        store.loadState(element("""
                <component name="StauMetroProfiles" formatVersion="1">
                  <METRICS_PROFILE name="project test team">
                    <METRIC metricId="method.cc" enabled="true" warnAbove="10.0" errorAbove="20.0" />
                  </METRICS_PROFILE>
                </component>"""));

        final MetricsProfile team = store.getProfile("project test team");
        assertNotNull(team);
        assertTrue(team.isProjectProfile());
        final MetricInstance cyclomatic = team.getMetricInstance(CYCLOMATIC);
        assertTrue(cyclomatic.isEnabled());
        assertEquals(new ThresholdSetting.Custom(10), cyclomatic.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertEquals(new ThresholdSetting.Custom(20), cyclomatic.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
        // every metric is there, the ones the file does not list disabled
        final MetricInstance lines = team.getMetricInstance(CLASS_LINES);
        assertNotNull(lines);
        assertFalse(lines.isEnabled());
        assertTrue(Arrays.asList(repository.getProfiles(getProject())).contains(team));
    }

    // The file changes on disk (a pull) while the profiles are in use: they are built again
    public void testLoadingTheStateAgainReplacesTheProfilesInUse() throws Exception {
        final MetricsProfile before = projectProfile("project test pulled");
        repository.setSelectedProfile(before);

        store.loadState(element("""
                <component name="StauMetroProfiles" formatVersion="1">
                  <METRICS_PROFILE name="project test pulled">
                    <METRIC metricId="method.cc" enabled="true" />
                  </METRICS_PROFILE>
                </component>"""));

        final MetricsProfile after = store.getProfile("project test pulled");
        assertNotSame(before, after);
        assertTrue(after.getMetricInstance(CYCLOMATIC).isEnabled());
        assertSame(after, repository.getSelectedProfile(getProject()));
        assertFalse(repository.isStored(before));
    }

    // Kotlin metrics without the Kotlin plugin, or metrics of a newer version, survive a save
    public void testMetricsNoProviderOffersAreKeptWhenTheProfileIsSaved() throws Exception {
        store.loadState(element("""
                <component name="StauMetroProfiles" formatVersion="1">
                  <METRICS_PROFILE name="project test unknown">
                    <METRIC metricId="zz.unknown-metric" enabled="true" warnAbove="3.0" />
                    <METRIC metricId="method.cc" enabled="true" />
                  </METRICS_PROFILE>
                </component>"""));
        final MetricsProfile profile = store.getProfile("project test unknown");
        assertNull(profile.getMetricInstance("zz.unknown-metric"));

        setWarningAbove(profile, CLASS_LINES, 100);
        MetricsProfileRepository.persistProfile(profile);

        final List<Element> metrics = store.getState().getChildren("METRICS_PROFILE").getFirst().getChildren("METRIC");
        assertEquals(List.of(CLASS_LINES, CYCLOMATIC, "zz.unknown-metric"),
                metrics.stream().map(metric -> metric.getAttributeValue("metricId")).toList());
        assertEquals("<METRIC metricId=\"zz.unknown-metric\" enabled=\"true\" warnAbove=\"3.0\" />",
                JDOMUtil.write(metrics.get(2)));
    }

    public void testProfilesWithAnInvalidOrRepeatedNameAreNotRead() throws Exception {
        final Element state = element("""
                <component name="StauMetroProfiles" formatVersion="1">
                  <METRICS_PROFILE name="project test Twice" />
                  <METRICS_PROFILE name="project test twice" />
                  <METRICS_PROFILE name="a/b" />
                  <METRICS_PROFILE />
                </component>""");
        final List<String> warnings = new ArrayList<>();

        assertEmpty(loggedErrors(() -> store.loadState(state), warnings));

        assertEquals(List.of("project test Twice"), store.getProfiles().stream().map(MetricsProfile::getName).toList());
        assertEquals(warnings.toString(), 3, warnings.size());
    }

    // What is not read as a profile stays in the file when another profile is saved or deleted
    public void testWhatIsNotReadIsWrittenBack() throws Exception {
        final Element state = element("""
                <component name="StauMetroProfiles" formatVersion="1">
                  <METRICS_PROFILE name="project test Twice" />
                  <METRICS_PROFILE name="project test twice"><METRIC metricId="method.cc" enabled="true" /></METRICS_PROFILE>
                  <METRICS_PROFILE name="a/b" />
                  <group name="parsers" />
                </component>""");
        store.loadState(state);
        assertEquals("as it was read until a profile changes", JDOMUtil.write(state), stateText());

        final MetricsProfile added = projectProfile("project test added");
        final String unread = """
                  <METRICS_PROFILE name="project test twice">
                    <METRIC metricId="method.cc" enabled="true" />
                  </METRICS_PROFILE>
                  <METRICS_PROFILE name="a/b" />
                  <group name="parsers" />
                </state>""";
        assertEquals("""
                <state formatVersion="1">
                  <METRICS_PROFILE name="project test Twice" />
                  <METRICS_PROFILE name="project test added" />
                """ + unread, stateText());

        repository.deleteProfile(added);
        repository.deleteProfile(store.getProfile("project test Twice"));
        assertEquals("<state formatVersion=\"1\">\n" + unread, stateText());
    }

    public void testANewerFormatIsReadAsFarAsPossible() throws Exception {
        final Element state = element("""
                <component name="StauMetroProfiles" formatVersion="2">
                  <METRICS_PROFILE name="project test newer"><METRIC metricId="method.cc" enabled="true" /></METRICS_PROFILE>
                </component>""");
        final List<String> warnings = new ArrayList<>();

        assertEmpty(loggedErrors(() -> store.loadState(state), warnings));

        assertTrue(store.getProfile("project test newer").getMetricInstance(CYCLOMATIC).isEnabled());
        assertEquals(warnings.toString(), 1, warnings.size());
    }

    // Writing a newer format in this one would lose what this version does not know
    public void testANewerFormatIsNeverWritten() throws Exception {
        final Element state = element("""
                <component name="StauMetroProfiles" formatVersion="2">
                  <METRICS_PROFILE name="project test newer" owner="core" />
                </component>""");
        store.loadState(state);
        final MetricsProfile profile = store.getProfile("project test newer");

        for (ThrowableRunnable<IOException> change : List.<ThrowableRunnable<IOException>>of(
                () -> MetricsProfileRepository.persistProfile(profile),
                () -> repository.deleteProfile(profile),
                () -> projectProfile("project test other"))) {
            try {
                change.run();
                fail("The file was changed");
            } catch (IOException e) {
                assertTrue(e.getMessage(), e.getMessage().contains(
                        SharedFiles.pathOf(getProject(), ProjectProfiles.FILE_NAME)));
            }
        }

        assertSame(profile, store.getProfile("project test newer"));
        assertNull(store.getProfile("project test other"));
        assertEquals(JDOMUtil.write(state), stateText());
    }

    public void testWithoutProfilesTheStateIsEmpty() throws IOException {
        final MetricsProfile profile = projectProfile("project test deleted");
        assertFalse(JDOMUtil.isEmpty(store.getState()));

        repository.deleteProfile(profile);

        assertTrue(JDOMUtil.isEmpty(store.getState()));
        assertNull(store.getProfile("project test deleted"));
        assertFalse(repository.isStored(profile));
        assertNotSame(profile, repository.getSelectedProfile(getProject()));
    }

    // An IDE profile and a project profile of the same name: two profiles, each found as itself
    public void testAnIdeAndAProjectProfileMayHaveTheSameName() throws IOException {
        final MetricsProfile ide = ideProfile("project test same");
        final MetricsProfile shared = projectProfile("project test same");
        setWarningAbove(shared, CYCLOMATIC, 5);
        MetricsProfileRepository.persistProfile(shared);

        assertFalse(ide.equals(shared));
        assertTrue(Arrays.asList(repository.getProfiles(getProject())).containsAll(List.of(ide, shared)));
        assertSame(ide, repository.getProfileByName("project test same"));
        assertSame(ide, repository.currentVersionOf(ide));
        assertSame(shared, repository.currentVersionOf(shared));
        assertTrue(repository.profileExists("PROJECT TEST SAME"));
        assertTrue(repository.profileExists("PROJECT TEST SAME", getProject()));
        assertEquals("project test same (2)", repository.generateNewProfileName("project test same", getProject()));

        final StauMetroConfig config = StauMetroConfig.getInstance();
        assertNotSame(config.getDisplaySpecification(ide), config.getDisplaySpecification(shared));
        final String layouts = JDOMUtil.write(XmlSerializer.serialize(config.getState()));
        assertTrue(layouts, layouts.contains("<profile name=\"user:project test same\">"));
        assertTrue(layouts, layouts.contains("<profile name=\"project:project test same\">"));

        repository.setSelectedProfile(shared);
        assertTrue(config.isSelectedProfileInProject());
        assertSame(shared, repository.getSelectedProfile(getProject()));
        repository.setSelectedProfile(ide);
        assertFalse(config.isSelectedProfileInProject());
        assertSame(ide, repository.getSelectedProfile(getProject()));

        repository.deleteProfile(ide);
        assertSame(shared, store.getProfile("project test same"));
        assertTrue(repository.isStored(shared));
    }

    // Closing the project and opening it again: the settings still name the project profile
    public void testTheSelectionOfAProjectProfileIsFoundAgainByName() throws IOException {
        final MetricsProfile shared = projectProfile("project test reopened");
        repository.setSelectedProfile(shared);

        repository.projectClosed(store);

        // without the project, the profile chosen when nothing is stored
        assertSame(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK), repository.getSelectedProfile());
        assertSame(shared, repository.getSelectedProfile(getProject()));
        assertSame(shared, repository.getSelectedProfile());
    }

    // A dialog of another project that is cancelled while the one of the selected profile is closed: the settings still
    // name it
    public void testRestoringTheSelectionOfAClosedProjectLeavesItToBeFoundAgain() throws IOException {
        final MetricsProfile shared = projectProfile("project test closed");
        repository.projectClosed(store);
        final MetricsProfileRepository.Selection before = repository.currentSelection();
        assertNull(before.profile());

        repository.setSelectedProfile(Profiles.prebuilt("complexity"));
        repository.restoreSelection(before);

        assertSame(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK), repository.getSelectedProfile());
        assertSame(shared, repository.getSelectedProfile(getProject()));
        // nothing was chosen: the profile that the project found again stays
        repository.restoreSelection(before);
        assertSame(shared, repository.getSelectedProfile());
    }

    public void testAProfileIsCopiedBetweenTheIdeAndTheProject() throws IOException {
        final MetricsProfile ide = ideProfile("project test from ide");
        setWarningAbove(ide, CYCLOMATIC, 12);
        MetricsProfileRepository.persistProfile(ide);

        final MetricsProfile shared = repository.duplicateProfile(ide, "project test from ide", getProject());

        assertTrue(shared.isProjectProfile());
        assertNotSame(ide.getMetricInstance(CYCLOMATIC), shared.getMetricInstance(CYCLOMATIC));
        assertEquals(new ThresholdSetting.Custom(12),
                shared.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertTrue(stateText(), stateText().contains("warnAbove=\"12.0\""));

        ideProfiles.add("project test back");
        final MetricsProfile back = repository.duplicateProfile(shared, "project test back", null);

        assertEquals(ProfileOrigin.IDE, back.getOrigin());
        assertTrue(MetricsProfileRepository.profileFile("project test back").exists());
        assertEquals(new ThresholdSetting.Custom(12),
                back.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    public void testANameTakenInTheProjectIsRefused() throws IOException {
        projectProfile("project test taken");
        try {
            projectProfile("PROJECT TEST TAKEN");
            fail("Two project profiles must not differ only in case");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("exists already"));
        }
    }
}
