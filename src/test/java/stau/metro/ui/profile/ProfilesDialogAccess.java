package stau.metro.ui.profile;

import stau.metro.profile.MetricsProfile;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/// Test-side access to the package-private controls of [MetricsConfigurationDialog] for the tests of other packages.
public final class ProfilesDialogAccess {

    private ProfilesDialogAccess() {
    }

    /// Chooses the profile in the list of the dialog, as the user does.
    public static void choose(MetricsConfigurationDialog dialog, MetricsProfile profile) {
        dialog.profilesDropdown().setSelectedItem(profile);
    }

    /// Changes the profile shown, which cannot be a built-in one, and presses Apply.
    public static void toggleTheFirstGroupAndApply(MetricsConfigurationDialog dialog) {
        dialog.metricsTree().setSelectionRow(0);
        dialog.metricsTree().toggleSelectedNodes();
        assertTrue(dialog.isApplyEnabled());
        dialog.clickApply();
        assertFalse(dialog.isApplyEnabled());
    }
}
