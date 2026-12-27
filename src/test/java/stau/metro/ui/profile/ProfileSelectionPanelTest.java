package stau.metro.ui.profile;

import com.intellij.openapi.ui.ComboBox;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import stau.metro.editor.ThresholdInspection;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.Profiles;
import stau.metro.ui.help.HelpPane;
import stau.metro.ui.help.ShownExplanation;

import javax.swing.JEditorPane;
import javax.swing.JLabel;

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
                assertEquals(locale + ": the list", JBUI.scale(545), list.getPreferredSize().width);
                assertTrue(locale + ": the popup is " + list.getMinimumPopupWidth() + " px",
                        list.getMinimumPopupWidth() > JBUI.scale(545));
                return null;
            });
        }
    }

    // A screen reader reads the label as the name of the list, which has none of its own
    public void testTheListOfProfilesHasALabel() {
        StauLocale.withOverride(Locale.ENGLISH, () -> assertLabelled("Profile:"));
        StauLocale.withOverride(StauLocale.SPANISH, () -> assertLabelled("Perfil:"));
    }

    private Void assertLabelled(String text) {
        final ProfileSelectionPanel panel = new ProfileSelectionPanel(getProject());
        final JLabel label = UIUtil.findComponentsOfType(panel, JLabel.class).stream()
                .filter(candidate -> candidate.getLabelFor() == panel.profilesCombo()).findFirst().orElseThrow();
        assertEquals(text, label.getText());
        assertEquals(text, panel.profilesCombo().getAccessibleContext().getAccessibleName());
        return null;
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
    // instead of scrolling its content and leaving what is under the description out of view, and back on a shorter
    // one how much it has left over, which the dialog gives back instead of leaving a gap above the list of profiles
    public void testTheDescriptionSaysTheHeightTheDialogLacksOrHasLeftOver() {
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
        assertEquals(0, panel.heightChange());
        final int opened = panel.getPreferredSize().height;
        final JBScrollPane content = new JBScrollPane(panel);
        content.setBorder(null);
        content.setSize(panel.getPreferredSize());
        content.doLayout();
        assertEquals(0, panel.heightChange());

        panel.profilesCombo().setSelectedItem(longest);

        final int grown = panel.getPreferredSize().height;
        assertTrue(longest.getName() + ": " + grown + " px, " + shortest.getName() + ": " + opened + " px",
                grown > opened);
        assertEquals(grown - opened, panel.heightChange());

        // The dialog grew by that height
        content.setSize(panel.getPreferredSize());
        content.doLayout();
        assertEquals(0, panel.heightChange());

        panel.profilesCombo().setSelectedItem(shortest);

        final int shrunk = panel.getPreferredSize().height;
        assertTrue(shortest.getName() + ": " + shrunk + " px, " + longest.getName() + ": " + grown + " px",
                shrunk < grown);
        assertEquals(shrunk - grown, panel.heightChange());
    }

    // Measured in the fixed width it asks for, a description shown wider kept the height of more lines than it has and
    // left a gap under it: once laid out, it is as high as its text in the width it is shown in
    public void testTheDescriptionIsAsHighAsItsTextInTheWidthItIsShownIn() {
        final MetricsProfile longest = Arrays.stream(repository.getProfiles())
                .filter(MetricsProfile::isPrebuilt)
                .max(Comparator.comparingInt(profile -> {
                    repository.setSelectedProfile(profile);
                    return new ProfileSelectionPanel(getProject()).getPreferredSize().height;
                }))
                .orElseThrow();
        repository.setSelectedProfile(longest);
        final ProfileSelectionPanel panel = new ProfileSelectionPanel(getProject());
        final JEditorPane description = panel.descriptionPane();
        final int inTheFixedWidth = description.getPreferredSize().height;

        panel.setSize(JBUI.scale(1000), panel.getPreferredSize().height);
        panel.doLayout();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();

        final int shown = description.getWidth();
        final int inTheWidthShown = description.getPreferredSize().height;
        assertTrue(inTheWidthShown + " px in " + shown + " px, " + inTheFixedWidth + " px in the fixed width",
                inTheWidthShown < inTheFixedWidth);
        final JEditorPane text = new JEditorPane();
        HelpPane.configure(text);
        text.setFont(description.getFont());
        text.setText(MetricHelpRenderer.profileDescription(longest));
        text.setSize(shown, Short.MAX_VALUE);
        assertEquals(text.getPreferredSize().height, inTheWidthShown);
        assertEquals(JBUI.scale(420), description.getPreferredSize().width);
    }

    // The rules of the design smells are the details of their profile, which the profiles dialog shows
    // (MetricsConfigurationHelpTest): too long for the lines under the list
    public void testTheDescriptionUnderTheListHasNoDetailsOfTheProfile() {
        repository.setSelectedProfile(Profiles.prebuilt("design-smells"));

        final String text = StauLocale.withOverride(Locale.ENGLISH,
                () -> ShownExplanation.plainText(new ProfileSelectionPanel(getProject()).descriptionPane()));

        assertTrue(text, text.contains("Manual type dispatch"));
        assertTrue(text, text.contains("When to use: "));
        assertFalse(text, text.contains("ATFD above 5"));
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

    // Looking at another profile once changes what the editor and the commit check report: it says so before, but not of
    // the one they use already, nor of one without anything for the editor, nor when the inspection has its own
    public void testItSaysWhenTheEditorWillUseTheProfileToo() {
        repository.setSelectedProfile(Profiles.prebuilt("quick-health-check"));
        final String said = "The editor and the check of your changes will also use the thresholds of this profile.";
        final ThresholdInspection inspection = new ThresholdInspection();
        myFixture.enableInspections(inspection);
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final ProfileSelectionPanel panel = new ProfileSelectionPanel(getProject());
            assertFalse(ShownExplanation.plainText(panel.descriptionPane()).contains(said));
            panel.profilesCombo().setSelectedItem(Profiles.prebuilt("design-smells"));
            assertTrue(ShownExplanation.plainText(panel.descriptionPane()).contains(said));
            panel.profilesCombo().setSelectedItem(Profiles.prebuilt("dependencies"));
            assertFalse(ShownExplanation.plainText(panel.descriptionPane()).contains(said));

            inspection.profile = "prebuilt:complexity";
            panel.profilesCombo().setSelectedItem(Profiles.prebuilt("design-smells"));
            assertFalse(ShownExplanation.plainText(panel.descriptionPane()).contains(said));
            return null;
        });
    }
}
