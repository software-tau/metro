package stau.metro.ui.profile;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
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
/// panel.
public final class ProfileSelectionPanel extends JPanel {

    private static final int DESCRIPTION_WIDTH = 420;

    private final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
    private final Project project;
    private final ComboBox<MetricsProfile> profiles;
    private final JEditorPane description = new JEditorPane();

    public ProfileSelectionPanel(final Project project) {
        super(new BorderLayout(0, JBUI.scale(6)));
        this.project = project;
        profiles = new ComboBox<>(repository.getProfiles(project));
        profiles.setRenderer(new ProfileListCellRenderer());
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
    }
}
