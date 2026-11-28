package stau.metro.testutil;

import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.util.Arrays;

/// Looking up and selecting the profiles of the [MetricsProfileRepository], for the tests that need a real one.
public final class Profiles {

    private Profiles() {
    }

    /// @param id the id of a prebuilt profile, as in [stau.metro.core.PrebuiltMetricProfile]
    public static MetricsProfile prebuilt(String id) {
        return Arrays.stream(MetricsProfileRepository.getInstance().getProfiles())
                .filter(profile -> id.equals(profile.getPrebuiltId()))
                .findFirst()
                .orElseThrow();
    }

    /// Runs `action` with `profile` as the selected profile, and restores the previous selection afterwards.
    public static void withSelected(MetricsProfile profile, Runnable action) {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile original = repository.getSelectedProfile();
        repository.setSelectedProfile(profile);
        try {
            action.run();
        } finally {
            repository.setSelectedProfile(original);
        }
    }
}
