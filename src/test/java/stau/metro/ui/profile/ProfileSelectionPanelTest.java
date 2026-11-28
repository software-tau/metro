package stau.metro.ui.profile;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

public class ProfileSelectionPanelTest extends BasePlatformTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile originalSelection;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            repository.setSelectedProfile(originalSelection);
        } finally {
            super.tearDown();
        }
    }

    private int preferredWidth(MetricsProfile selected) {
        repository.setSelectedProfile(selected);
        return new ProfileSelectionPanel(getProject()).getPreferredSize().width;
    }

    public void testProfileDescriptionWrapsInsteadOfWideningThePanel() throws IOException {
        final MetricsProfile user = repository.createEmptyProfile(repository.generateNewProfileName("width test"));
        try {
            for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
                StauLocale.withOverride(locale, () -> {
                    final int withoutDescription = preferredWidth(user);
                    for (MetricsProfile profile : repository.getProfiles()) {
                        if (profile.isPrebuilt()) {
                            final int width = preferredWidth(profile);
                            assertTrue(locale + " " + profile.getName() + ": " + width + " px, "
                                            + withoutDescription + " px without description",
                                    width <= withoutDescription * 1.3);
                        }
                    }
                    return null;
                });
            }
        } finally {
            repository.deleteProfile(user);
        }
    }

    // The profiles dialog creates and deletes at once and Cancel replaces edited profiles: whatever the result, the
    // combo must show the selection of the repository, which is what the analysis uses
    public void testTheComboFollowsTheRepositoryWhenTheProfilesDialogCloses() throws IOException {
        final MetricsProfile user = repository.createEmptyProfile(repository.generateNewProfileName("combo test"));
        final ProfileSelectionPanel panel = new ProfileSelectionPanel(getProject());
        assertSame(user, panel.profilesCombo().getSelectedItem());

        repository.deleteProfile(user);
        panel.profilesDialogClosed();

        final MetricsProfile selected = repository.getSelectedProfile();
        assertNotNull(selected);
        assertSame(selected, panel.profilesCombo().getSelectedItem());
        for (int i = 0; i < panel.profilesCombo().getItemCount(); i++) {
            assertNotSame(user, panel.profilesCombo().getItemAt(i));
        }
        assertEquals(repository.getProfiles().length, panel.profilesCombo().getItemCount());
    }
}
