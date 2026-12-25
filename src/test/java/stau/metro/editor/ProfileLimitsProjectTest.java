package stau.metro.editor;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.testutil.Profiles;

/// The inspection names a project profile apart from an IDE profile of the same name, and finds it in the project of
/// the file.
public class ProfileLimitsProjectTest extends BasePlatformTestCase {

    public void testAProjectProfileHasAKeyOfItsOwn() throws Exception {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile original = repository.getSelectedProfile();
        final MetricsProfile ide = repository.createEmptyProfile("limits test");
        final MetricsProfile shared = repository.createEmptyProfile("limits test", getProject());
        final MetricsProfile quick = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        repository.setSelectedProfile(quick);
        try {
            assertEquals("limits test", ProfileLimits.keyOf(ide));
            assertEquals("project:limits test", ProfileLimits.keyOf(shared));
            assertSame(ide, ProfileLimits.find("limits test", getProject()));
            assertSame(shared, ProfileLimits.find("project:limits test", getProject()));
            // without the project, or in a project without it, the last used profile
            assertSame(quick, ProfileLimits.find("project:limits test", null));
            assertSame(quick, ProfileLimits.find("project:gone", getProject()));

            repository.setSelectedProfile(shared);
            // with nothing for the editor to judge, the Quick health check stands for it; by its key it is used as it is
            assertSame(quick, ProfileLimits.find(ProfileLimits.LAST_USED, getProject()));
            assertSame(shared, ProfileLimits.find("project:limits test", getProject()));
            final MetricInstance complexity = shared.getMetricInstance("method.cc");
            complexity.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(5));
            assertSame("disabled", quick, ProfileLimits.find(ProfileLimits.LAST_USED, getProject()));
            complexity.setEnabled(true);
            assertSame(shared, ProfileLimits.find(ProfileLimits.LAST_USED, getProject()));
        } finally {
            repository.deleteProfile(shared);
            repository.deleteProfile(ide);
            repository.setSelectedProfile(original);
        }
    }
}
