package stau.metro.ui.profile;

import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.testutil.Profiles;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public class ProfileEditSessionTest extends BasePlatformTestCase {

    private static final String CYCLOMATIC = "method.cc";

    private MetricsProfileRepository repository;
    private MetricsProfile originalSelection;
    private MetricsProfile quickHealthCheck;
    private final List<MetricsProfile> created = new ArrayList<>();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
        quickHealthCheck = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        repository.setSelectedProfile(quickHealthCheck);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            for (MetricsProfile profile : created) {
                if (repository.profileExists(profile.getName())) {
                    FileUtil.delete(MetricsProfileRepository.profileFile(profile.getName()));
                    repository.deleteProfile(profile);
                }
            }
            repository.setSelectedProfile(originalSelection);
        } finally {
            super.tearDown();
        }
    }

    private MetricsProfile newProfile(String base) throws IOException {
        repository.setSelectedProfile(quickHealthCheck);
        final MetricsProfile profile = repository.duplicateSelectedProfile(repository.generateNewProfileName(base));
        created.add(profile);
        repository.setSelectedProfile(quickHealthCheck);
        return profile;
    }

    private static void turnOffTheCyclomaticWarning(MetricsProfile profile) {
        profile.getMetricInstance(CYCLOMATIC).setThreshold(Side.ABOVE, ThresholdLevel.WARNING, ThresholdSetting.OFF);
    }

    private static ThresholdSetting cyclomaticWarning(MetricsProfile profile) {
        return profile.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING);
    }

    private static File blockTheFileOf(MetricsProfile profile) throws IOException {
        final File blocker = MetricsProfileRepository.profileFile(profile.getName());
        FileUtil.delete(blocker);
        Files.createDirectories(blocker.toPath());
        Files.writeString(blocker.toPath().resolve("inside.txt"), "x");
        return blocker;
    }

    public void testNothingIsModifiedAtFirst() {
        final ProfileEditSession session = new ProfileEditSession(repository);

        assertFalse(session.hasModifications());
        assertTrue(session.modifiedProfiles().isEmpty());
        assertNull(session.saveModified());
    }

    public void testMarkingTheSameProfileTwiceKeepsOneAndNullIsIgnored() throws IOException {
        final MetricsProfile first = newProfile("session mark");
        final ProfileEditSession session = new ProfileEditSession(repository);

        session.markModified(first);
        session.markModified(first);
        session.markModified(null);

        assertEquals(List.of(first), session.modifiedProfiles());
    }

    public void testSavingFailsOnTheSecondOfThreeProfilesAndKeepsTheRest() throws IOException {
        final MetricsProfile first = newProfile("session save a");
        final MetricsProfile second = newProfile("session save b");
        final MetricsProfile third = newProfile("session save c");
        final ProfileEditSession session = new ProfileEditSession(repository);
        for (MetricsProfile profile : List.of(first, second, third)) {
            turnOffTheCyclomaticWarning(profile);
            session.markModified(profile);
        }
        final File blocker = blockTheFileOf(second);
        try {
            final ProfileEditSession.SaveFailure failure = session.saveModified();

            assertNotNull(failure);
            assertSame(second, failure.profile());
            assertNotNull(failure.cause());
            assertEquals(List.of(second, third), session.modifiedProfiles());
            assertTrue(session.hasModifications());
        } finally {
            FileUtil.delete(blocker);
        }

        assertNull(session.saveModified());
        assertFalse(session.hasModifications());
    }

    public void testRevertReloadsTheFileWhenItCanBeRead() throws IOException {
        final MetricsProfile profile = newProfile("session revert");
        final ProfileEditSession session = new ProfileEditSession(repository);
        turnOffTheCyclomaticWarning(profile);
        session.markModified(profile);

        session.revert();

        assertFalse(session.hasModifications());
        assertEquals(ThresholdSetting.INHERIT, cyclomaticWarning(repository.getProfileByName(profile.getName())));
    }

    public void testRevertWithoutAReadableFileRestoresWhatWasLastSaved() throws IOException {
        final MetricsProfile profile = newProfile("session revert lost");
        final ProfileEditSession session = new ProfileEditSession(repository);
        turnOffTheCyclomaticWarning(profile);
        session.markModified(profile);
        assertNull(session.saveModified());
        profile.getMetricInstance(CYCLOMATIC)
                .setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(7));
        session.markModified(profile);
        final File blocker = blockTheFileOf(profile);
        try {
            session.revert();

            assertSame(profile, repository.getProfileByName(profile.getName()));
            assertEquals(ThresholdSetting.OFF, cyclomaticWarning(profile));
            assertFalse(session.hasModifications());
        } finally {
            FileUtil.delete(blocker);
        }
    }

    public void testRevertSelectsTheProfileSelectedWhenTheSessionBegan() throws IOException {
        final MetricsProfile profile = newProfile("session select");
        final ProfileEditSession session = new ProfileEditSession(repository);
        repository.setSelectedProfile(profile);

        session.revert();

        assertSame(quickHealthCheck, repository.getSelectedProfile());
    }

    public void testAppliedMakesTheCurrentSelectionTheOneRevertSelects() throws IOException {
        final MetricsProfile profile = newProfile("session applied");
        final ProfileEditSession session = new ProfileEditSession(repository);
        repository.setSelectedProfile(profile);

        session.applied();
        repository.setSelectedProfile(quickHealthCheck);
        session.revert();

        assertEquals(profile.getName(), repository.getSelectedProfile().getName());
    }

    public void testADeletedProfileIsNoLongerModified() throws IOException {
        final MetricsProfile profile = newProfile("session deleted");
        final ProfileEditSession session = new ProfileEditSession(repository);
        session.markModified(profile);

        session.profileDeleted(profile);

        assertFalse(session.hasModifications());
    }

    public void testACreatedProfileIsRestoredToItsStateWhenCreated() throws IOException {
        final ProfileEditSession session = new ProfileEditSession(repository);
        final MetricsProfile profile = newProfile("session created");
        session.profileCreated(profile);
        turnOffTheCyclomaticWarning(profile);
        session.markModified(profile);
        final File blocker = blockTheFileOf(profile);
        try {
            session.revert();

            assertEquals(ThresholdSetting.INHERIT, cyclomaticWarning(profile));
        } finally {
            FileUtil.delete(blocker);
        }
    }

    public void testOtherOwnerOf() throws IOException {
        final MetricsProfile first = newProfile("session owner a");
        final MetricsProfile second = newProfile("session owner b");
        final ProfileEditSession session = new ProfileEditSession(repository);
        final MetricInstance ofFirst = first.getMetricInstance(CYCLOMATIC);
        final MetricInstance ofSecond = second.getMetricInstance(CYCLOMATIC);

        assertNull("nothing is modified yet", session.otherOwnerOf(ofFirst, second));

        session.markModified(first);
        session.markModified(second);

        assertEquals(first.getName(), session.otherOwnerOf(ofFirst, second));
        assertNull("the owner is the shown profile", session.otherOwnerOf(ofFirst, first));
        assertEquals(second.getName(), session.otherOwnerOf(ofSecond, null));
        assertNull("an instance of no modified profile",
                session.otherOwnerOf(quickHealthCheck.getMetricInstance(CYCLOMATIC), second));
    }
}
