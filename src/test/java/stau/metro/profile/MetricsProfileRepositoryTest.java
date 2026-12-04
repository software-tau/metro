package stau.metro.profile;

import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.StauLocale;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Profiles;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;
import stau.metro.thresholds.ThresholdResolver;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public class MetricsProfileRepositoryTest extends BasePlatformTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile originalSelection;
    private MetricsProfile prebuilt;
    private MetricsProfile copy;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
        prebuilt = Arrays.stream(repository.getProfiles()).filter(MetricsProfile::isPrebuilt).findFirst().orElseThrow();
        repository.setSelectedProfile(prebuilt);
        copy = repository.duplicateSelectedProfile(repository.generateNewProfileName("test copy"));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            repository.deleteProfile(copy);
            repository.setSelectedProfile(originalSelection);
        } finally {
            super.tearDown();
        }
    }

    public void testPersistProfileRejectsPrebuiltProfile() throws IOException {
        try {
            MetricsProfileRepository.persistProfile(prebuilt);
            fail("A prebuilt profile must not be persisted");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("read-only"));
        }
    }

    public void testPersistProfileStillSavesUserProfile() throws IOException {
        MetricsProfileRepository.persistProfile(copy);

        assertTrue(MetricsProfileRepository.profileFile(copy.getName()).exists());
    }

    public void testDuplicatedProfileDoesNotShareMetricInstances() {
        final MetricInstance inCopy = copy.getMetricInstances().get(0);
        final MetricInstance inPrebuilt = prebuilt.getMetricInstance(inCopy.getMetric());
        assertNotNull(inPrebuilt);
        final ThresholdSetting original = inPrebuilt.getThreshold(Side.ABOVE, ThresholdLevel.WARNING);

        inCopy.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(42));

        assertEquals(original, inPrebuilt.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    public void testReloadFromStorageDiscardsChangesOfSelectedProfile() {
        assertSame(copy, repository.getSelectedProfile());
        final MetricInstance instance = copy.getMetricInstances().get(0);
        final boolean enabled = instance.isEnabled();
        instance.setEnabled(!enabled);

        repository.reloadProfileFromStorage(copy);

        final MetricsProfile selected = repository.getSelectedProfile();
        assertNotNull(selected);
        final MetricInstance reloametricInstance = selected.getMetricInstance(instance.getMetric());
        assertNotNull(reloametricInstance);
        assertEquals(enabled, reloametricInstance.isEnabled());
    }

    public void testReloadReportsAFileThatCannotBeRead() throws IOException {
        final File blocker = MetricsProfileRepository.profileFile(copy.getName());
        FileUtil.delete(blocker);
        Files.createDirectories(blocker.toPath());
        Files.writeString(blocker.toPath().resolve("inside.txt"), "x");
        try {
            assertFalse(repository.reloadProfileFromStorage(copy));
            assertSame(copy, repository.getProfileByName(copy.getName()));
            assertTrue(repository.reloadProfileFromStorage(prebuilt));
        } finally {
            FileUtil.delete(blocker);
        }
    }

    public void testIsStoredFollowsDeletionAndReload() {
        assertTrue(repository.isStored(copy));
        assertTrue(repository.isStored(prebuilt));

        repository.reloadProfileFromStorage(copy);

        assertFalse(repository.isStored(copy));
        assertTrue(repository.isStored(repository.getProfileByName(copy.getName())));
        assertFalse(repository.isStored(new MetricsProfile("never saved", List.of())));
    }

    public void testPrebuiltProfilesFromSeveralProvidersAreMergedById() {
        final MetricsProfile linesOfCode = Profiles.prebuilt("lines-of-code");
        // Default, Java and Kotlin providers all contribute to this profile
        for (String metricId : List.of("project.loc", "class.loc", "project.kotlin-lines")) {
            final MetricInstance instance = linesOfCode.getMetricInstance(metricId);
            assertNotNull(metricId, instance);
            assertTrue(metricId, instance.isEnabled());
        }
        assertEquals(1, Arrays.stream(repository.getProfiles())
                .filter(profile -> "lines-of-code".equals(profile.getPrebuiltId()))
                .count());
    }

    public void testPrebuiltProfileNameFollowsPluginLanguage() {
        final MetricsProfile complexity = Profiles.prebuilt("complexity");
        assertEquals("Complexity metrics", StauLocale.withOverride(Locale.ENGLISH, complexity::getName));
        assertEquals("Métricas de complejidad", StauLocale.withOverride(StauLocale.SPANISH, complexity::getName));
    }

    public void testSelectionAndLayoutSurviveLanguageChange() {
        final MetricsProfile complexity = Profiles.prebuilt("complexity");
        repository.setSelectedProfile(complexity);
        final StauMetroConfig config = StauMetroConfig.getInstance();
        assertEquals("complexity", config.getSelectedProfile());
        assertTrue(config.isSelectedProfilePrebuilt());
        final MetricDisplaySpecification english =
                StauLocale.withOverride(Locale.ENGLISH, () -> config.getDisplaySpecification(complexity));
        final MetricDisplaySpecification spanish =
                StauLocale.withOverride(StauLocale.SPANISH, () -> config.getDisplaySpecification(complexity));
        assertSame(english, spanish);
    }

    // The layout of a user profile named like the id of a prebuilt one is its own, and deleting it leaves the other
    public void testUserProfileNamedLikePrebuiltIdKeepsItsOwnLayout() throws IOException {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final MetricsProfile complexity = Profiles.prebuilt("complexity");
        final MetricDisplaySpecification prebuiltLayout = config.getDisplaySpecification(complexity);
        final MetricTableSpecification table = prebuiltLayout.getSpecification(MetricLevel.METHOD);
        table.setColumnOrder(List.of("@element", "method.cc"));
        final MetricsProfile user = repository.createEmptyProfile("complexity");
        try {
            final MetricDisplaySpecification userLayout = config.getDisplaySpecification(user);
            assertNotSame(prebuiltLayout, userLayout);
            userLayout.getSpecification(MetricLevel.METHOD).setColumnOrder(List.of("@element"));
        } finally {
            repository.deleteProfile(user);
        }
        assertSame(prebuiltLayout, config.getDisplaySpecification(complexity));
        assertEquals(List.of("@element", "method.cc"),
                config.getDisplaySpecification(complexity).getSpecification(MetricLevel.METHOD).getColumnOrder());
    }

    public void testUserProfileNamedLikeTranslatedPrebuiltStaysDistinct() throws IOException {
        final String spanishName =
                StauLocale.withOverride(StauLocale.SPANISH, () -> Profiles.prebuilt("complexity").getName());
        final MetricsProfile user = repository.createEmptyProfile(spanishName);
        try {
            StauLocale.withOverride(StauLocale.SPANISH, () -> {
                assertEquals(2, Arrays.stream(repository.getProfiles())
                        .filter(profile -> profile.getName().equals(spanishName))
                        .count());
                repository.setSelectedProfile(user);
                final StauMetroConfig config = StauMetroConfig.getInstance();
                assertFalse(config.isSelectedProfilePrebuilt());
                assertEquals(spanishName, config.getSelectedProfile());
                return null;
            });
        } finally {
            repository.deleteProfile(user);
        }
    }

    public void testReloadingPrebuiltProfileIgnoresUserProfileWithSameName() throws IOException {
        final MetricsProfile complexity = Profiles.prebuilt("complexity");
        final String spanishName = StauLocale.withOverride(StauLocale.SPANISH, complexity::getName);
        final MetricsProfile user = repository.createEmptyProfile(spanishName);
        try {
            StauLocale.withOverride(StauLocale.SPANISH, () -> {
                repository.setSelectedProfile(complexity);
                repository.reloadProfileFromStorage(complexity);
                assertSame(complexity, repository.getSelectedProfile());
                assertSame(user, repository.getProfileByName(spanishName));
                return null;
            });
        } finally {
            repository.deleteProfile(user);
        }
    }

    public void testDeleteThatCannotRemoveTheFileKeepsTheProfile() throws IOException {
        final MetricsProfile user = repository.createEmptyProfile(repository.generateNewProfileName("undeletable"));
        repository.setSelectedProfile(user);
        final File blocker = MetricsProfileRepository.profileFile(user.getName());
        FileUtil.delete(blocker);
        Files.createDirectories(blocker.toPath());
        Files.writeString(blocker.toPath().resolve("inside.txt"), "x");
        try {
            try {
                repository.deleteProfile(user);
                fail("the failed delete must be reported");
            } catch (IOException expected) {
                // reported
            }
            assertSame(user, repository.getProfileByName(user.getName()));
            assertSame(user, repository.getSelectedProfile());
        } finally {
            FileUtil.delete(blocker);
            repository.deleteProfile(user);
        }
    }

    public void testPrebuiltProfilesInheritEveryThreshold() {
        for (MetricsProfile profile : repository.getProfiles()) {
            if (!profile.isPrebuilt()) {
                continue;
            }
            for (MetricInstance instance : profile.getMetricInstances()) {
                for (Side side : Side.values()) {
                    for (ThresholdLevel level : ThresholdLevel.values()) {
                        assertEquals(profile.getPrebuiltId() + " " + instance, ThresholdSetting.INHERIT,
                                instance.getThreshold(side, level));
                    }
                }
            }
        }
        final MetricInstance cyclomatic = Profiles.prebuilt("complexity").getMetricInstance("method.cc");
        assertNotNull(cyclomatic);
        assertEquals(List.of(new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
                        new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE)),
                ThresholdResolver.effectiveLimits(cyclomatic));
    }

    public void testQuickHealthCheckIsTheInitialSelection() {
        final MetricsProfile quick = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final MetricsProfile complexity = Profiles.prebuilt("complexity");
        final Map<String, MetricsProfile> prebuilt = new LinkedHashMap<>();
        prebuilt.put("complexity", complexity);
        prebuilt.put(PrebuiltMetricProfile.QUICK_HEALTH_CHECK, quick);
        final Map<String, MetricsProfile> user = Map.of("mine", copy);

        assertSame(quick, MetricsProfileRepository.chooseInitialProfile("", false, user, prebuilt));
        assertSame(quick, MetricsProfileRepository.chooseInitialProfile("gone", false, user, prebuilt));
        assertSame(complexity, MetricsProfileRepository.chooseInitialProfile("complexity", true, user, prebuilt));
        assertSame(copy, MetricsProfileRepository.chooseInitialProfile("mine", false, user, prebuilt));
        assertSame(complexity, MetricsProfileRepository.chooseInitialProfile("", false, user,
                Map.of("complexity", complexity)));
    }

    public void testPrebuiltProfilesComeFirstInQuestionOrder() {
        final MetricsProfile[] profiles = repository.getProfiles();
        final List<String> prebuiltIds = Arrays.stream(profiles)
                .map(MetricsProfile::getPrebuiltId)
                .filter(Objects::nonNull)
                .toList();
        final List<String> expected = PrebuiltMetricProfile.DISPLAY_ORDER.stream()
                .filter(prebuiltIds::contains)
                .toList();
        assertEquals(expected, prebuiltIds.subList(0, expected.size()));
        boolean seenUserProfile = false;
        for (MetricsProfile profile : profiles) {
            if (!profile.isPrebuilt()) {
                seenUserProfile = true;
            } else {
                assertFalse(profile.getName(), seenUserProfile);
            }
        }
    }

    public void testProfileNameThatCannotBeAFileNameIsRejected() throws IOException {
        assertFalse(ProfileNames.isValid(""));
        assertFalse(ProfileNames.isValid("  "));
        assertFalse(ProfileNames.isValid("a/b"));
        assertFalse(ProfileNames.isValid("size: \"big\""));
        assertFalse(ProfileNames.isValid("a\tb"));
        // Reserved on Windows, with or without extension, and names ending in a dot or a space
        assertFalse(ProfileNames.isValid("CON"));
        assertFalse(ProfileNames.isValid("con.txt"));
        assertFalse(ProfileNames.isValid("Lpt1"));
        assertFalse(ProfileNames.isValid("aux.x.y"));
        assertFalse(ProfileNames.isValid("mine."));
        assertFalse(ProfileNames.isValid("mine "));
        assertTrue(ProfileNames.isValid("Size & complexity (2)"));
        assertTrue(ProfileNames.isValid("Console"));
        assertTrue(ProfileNames.isValid("COM10"));
        try {
            repository.createEmptyProfile("a/b");
            fail("a profile whose name contains a path separator was created");
        } catch (IllegalArgumentException expected) {
            assertNull(repository.getProfileByName("a/b"));
        }
    }

    public void testProfileNameDifferingOnlyInCaseIsADuplicate() throws IOException {
        // macOS and Windows file systems would map both names to the same file
        final String upperCase = copy.getName().toUpperCase(Locale.ROOT);
        assertTrue(repository.profileExists(upperCase));
        try {
            repository.createEmptyProfile(upperCase);
            fail("a profile differing only in case was created");
        } catch (IllegalArgumentException expected) {
            assertNull(repository.getProfileByName(upperCase));
        }
    }

    public void testProfileThatCannotBeSavedIsNotCreated() throws IOException {
        final String name = repository.generateNewProfileName("unsaved");
        final File blocker = MetricsProfileRepository.profileFile(name);
        Files.createDirectories(blocker.toPath());
        Files.writeString(blocker.toPath().resolve("inside.txt"), "x");
        try {
            assertThrows(IOException.class, () -> repository.createEmptyProfile(name));

            assertFalse(repository.profileExists(name));
            assertSame(copy, repository.getSelectedProfile());
        } finally {
            FileUtil.delete(blocker);
        }
    }
}
