package stau.metro.ui.profile;

import com.intellij.openapi.ui.ComboBox;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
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

    // A long question of a prebuilt profile, or its translation, does not widen the dialog: the list of profiles asks
    // for the width of its longest profile only up to a fixed width, the same in every language, and its popup still
    // shows each profile whole
    public void testALongProfileDoesNotWidenThePanel() {
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                final ComboBox<MetricsProfile> list = new ProfileSelectionPanel(getProject()).profilesCombo();
                assertEquals(locale + ": the list", JBUI.scale(600), list.getPreferredSize().width);
                assertTrue(locale + ": the popup is " + list.getMinimumPopupWidth() + " px",
                        list.getMinimumPopupWidth() > JBUI.scale(600));
                return null;
            });
        }
    }

    // The width the list of profiles asks for is not the least it takes: a dialog narrower than that does not cut the
    // panel on the right
    public void testThePanelCanBeNarrowerThanItsListOfProfiles() {
        final ProfileSelectionPanel panel = new ProfileSelectionPanel(getProject());
        final int narrowest = panel.getMinimumSize().width;
        assertTrue("the panel takes at least " + narrowest + " px", narrowest < JBUI.scale(480));
        assertTrue(panel.getPreferredSize().width + " px", panel.getPreferredSize().width > JBUI.scale(600));
    }

    // The dialog of the scope keeps its content in a scroll pane as high as the content was when it opened: with a
    // profile of a longer description the panel says how much height the dialog lacks, which the dialog grows by
    // instead of scrolling its content and leaving what is under the description out of view
    public void testALongerDescriptionSaysTheHeightTheDialogLacks() {
        final MetricsProfile[] byHeight = Arrays.stream(repository.getProfiles())
                .filter(MetricsProfile::isPrebuilt)
                .sorted(Comparator.comparingInt(profile -> {
                    repository.setSelectedProfile(profile);
                    return new ProfileSelectionPanel(getProject()).getPreferredSize().height;
                }))
                .toArray(MetricsProfile[]::new);
        final MetricsProfile shortest = byHeight[0];
        final MetricsProfile longest = byHeight[byHeight.length - 1];
        repository.setSelectedProfile(shortest);
        final ProfileSelectionPanel panel = new ProfileSelectionPanel(getProject());
        assertEquals(0, panel.heightLacking());
        final int opened = panel.getPreferredSize().height;
        final JBScrollPane content = new JBScrollPane(panel);
        content.setBorder(null);
        content.setSize(panel.getPreferredSize());
        content.doLayout();
        assertEquals(0, panel.heightLacking());

        panel.profilesCombo().setSelectedItem(longest);

        final int grown = panel.getPreferredSize().height;
        assertTrue(longest.getName() + ": " + grown + " px, " + shortest.getName() + ": " + opened + " px",
                grown > opened);
        assertEquals(grown - opened, panel.heightLacking());

        panel.profilesCombo().setSelectedItem(shortest);
        assertEquals(0, panel.heightLacking());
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
