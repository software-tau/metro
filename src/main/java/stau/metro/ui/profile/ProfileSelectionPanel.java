package stau.metro.ui.profile;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.ScreenUtil;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.TestOnly;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.ui.help.HelpPane;

import javax.swing.*;
import java.awt.*;

/// Chooses the profile to calculate with: a list of the profiles, the button of the profiles dialog and, under them,
/// the description of the profile chosen. The description wraps in a fixed width, so that a long one does not widen the
/// panel. Nor does a long profile: the list asks for the width of its longest one, the question of a prebuilt profile
/// with its name, up to a fixed width, and takes less when the dialog is narrower. It then cuts the profile chosen, and
/// its popup still shows each one whole.
public final class ProfileSelectionPanel extends JPanel {

    private static final int DESCRIPTION_WIDTH = 420;
    /// The narrowest the list of profiles gets, and the widest it asks for, with which the dialog in English fits in
    /// the 782 points of its screenshot in the user help
    private static final int MINIMUM_PROFILES_WIDTH = 200;
    private static final int MAXIMUM_PROFILES_WIDTH = 600;

    private final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
    private final Project project;
    private final ComboBox<MetricsProfile> profiles;
    private final JEditorPane description = new JEditorPane();

    public ProfileSelectionPanel(final Project project) {
        super(new BorderLayout(0, JBUI.scale(6)));
        this.project = project;
        // The list was as wide as its longest profile, and the dialog with it: a longer question of a prebuilt profile,
        // or its translation, made the dialog wider
        profiles = new ComboBox<>(repository.getProfiles(project)) {
            @Override
            public Dimension getPreferredSize() {
                final Dimension size = super.getPreferredSize();
                size.width = Math.min(size.width, JBUI.scale(MAXIMUM_PROFILES_WIDTH));
                return size;
            }
        };
        profiles.setRenderer(new ProfileListCellRenderer());
        // That width was its minimum width too, and with it that of the panel: a dialog narrower than the longest
        // profile cut the list, the button and the description on the right
        profiles.setUsePreferredSizeAsMinimum(false);
        profiles.setMinimumSize(
                new Dimension(JBUI.scale(MINIMUM_PROFILES_WIDTH), profiles.getPreferredSize().height));
        profiles.setSelectedItem(repository.getSelectedProfile(project));
        profiles.addActionListener(event -> {
            if (profiles.getSelectedItem() instanceof MetricsProfile profile) {
                repository.setSelectedProfile(profile);
                showDescription(profile);
            }
        });
        final JButton configure = new JButton(MetroBundle.message("ui.profile.manage"));
        configure.addActionListener(event -> {
            new MetricsConfigurationDialog(project, repository).showAndGet();
            profilesDialogClosed();
        });
        final JPanel row = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        row.add(profiles, BorderLayout.CENTER);
        row.add(configure, BorderLayout.EAST);
        HelpPane.configure(description);
        description.setOpaque(false);
        add(row, BorderLayout.NORTH);
        add(description, BorderLayout.CENTER);
        showDescription(repository.getSelectedProfile(project));
    }

    // OK or Cancel: profiles were created, deleted or replaced meanwhile (Cancel puts the edited ones back as new
    // objects), so the list and the selection are read again from the repository
    void profilesDialogClosed() {
        profiles.setModel(new DefaultComboBoxModel<>(repository.getProfiles(project)));
        final MetricsProfile selected = repository.getSelectedProfile(project);
        profiles.setSelectedItem(selected);
        showDescription(selected);
    }

    @TestOnly
    ComboBox<MetricsProfile> profilesCombo() {
        return profiles;
    }

    private void showDescription(final MetricsProfile profile) {
        final String html = profile == null ? "" : MetricHelpRenderer.profileDescription(profile);
        if (html.isEmpty()) {
            HelpPane.clear(description);
        } else {
            description.setText(html);
        }
        // The height the text needs in the width it is given
        description.setPreferredSize(null);
        description.setSize(JBUI.scale(DESCRIPTION_WIDTH), Short.MAX_VALUE);
        description.setPreferredSize(
                new Dimension(JBUI.scale(DESCRIPTION_WIDTH), description.getPreferredSize().height));
        revalidate();
        growWindow();
    }

    /// The height the content of the dialog lacks to show the panel whole. The dialog of the scope puts its content in
    /// a scroll pane as high as that content was when the dialog was created, so a profile with a longer description
    /// than the one it opened with scrolled the content and left what is under the description out of view.
    int heightLacking() {
        final JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
        return viewport == null ? 0
                : Math.max(0, viewport.getView().getPreferredSize().height - viewport.getHeight());
    }

    // The dialog grows by the height it lacks, kept in its screen, and never shrinks: a shorter description leaves
    // the room it had
    private void growWindow() {
        final Window window = SwingUtilities.getWindowAncestor(this);
        final int lacking = heightLacking();
        if (window == null || !window.isShowing() || lacking == 0) {
            return;
        }
        final Rectangle bounds = window.getBounds();
        bounds.height += lacking;
        ScreenUtil.fitToScreen(bounds);
        window.setBounds(bounds);
    }
}
