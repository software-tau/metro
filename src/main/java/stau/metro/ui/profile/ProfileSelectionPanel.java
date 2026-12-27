package stau.metro.ui.profile;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.ScreenUtil;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.editor.EditorProfile;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.ui.help.HelpPane;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

/// Chooses the profile to calculate with: a list of the profiles, the button of the profiles dialog and, under them,
/// the description of the profile chosen. The description asks for a fixed width, so that a long one does not widen the
/// panel, and is as high as its text in the width it is shown in. Nor does a long profile widen it: the list asks for
/// the width of its longest one, the question of a prebuilt profile with its name, up to a fixed width, and takes less
/// when the dialog is narrower. It then cuts the profile chosen, and its popup still shows each one whole.
public final class ProfileSelectionPanel extends JPanel {

    private static final int DESCRIPTION_WIDTH = 420;
    /// The narrowest the list of profiles gets, and the widest it asks for, with which the dialog in English fits in
    /// the 782 points of its screenshot in the user help
    private static final int MINIMUM_PROFILES_WIDTH = 200;
    private static final int MAXIMUM_PROFILES_WIDTH = 545;

    private final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
    private final Project project;
    private final ComboBox<MetricsProfile> profiles;
    private final JEditorPane description = new JEditorPane();
    /// The profile that was selected when the panel was created: another one changes that of the editor too
    private final @Nullable MetricsProfile initial;
    /// The width the height of the description was measured in, 0 before the panel is laid out
    private int measuredWidth;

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
        initial = repository.getSelectedProfile(project);
        profiles.setSelectedItem(initial);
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
        // No mnemonic: that of the platform for the scope of the whole project may be the same letter
        final JBLabel label = new JBLabel(UIUtil.removeMnemonic(MetroBundle.message("ui.profile.picker-label")));
        label.setLabelFor(profiles);
        final JPanel row = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        row.add(label, BorderLayout.WEST);
        row.add(profiles, BorderLayout.CENTER);
        row.add(configure, BorderLayout.EAST);
        HelpPane.configure(description);
        description.setOpaque(false);
        // It explains the choice above it, and is not to be read before it
        description.setFont(JBFont.small());
        description.setForeground(UIUtil.getContextHelpForeground());
        add(row, BorderLayout.NORTH);
        add(description, BorderLayout.CENTER);
        showDescription(repository.getSelectedProfile(project));
        // Measured before the panel is laid out, in the fixed width, a description shown wider kept the height of more
        // lines than it has, and left a gap under it. Once it is shown it is measured in its width, again when the
        // width changes, and the dialog fits it the first time.
        description.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(final ComponentEvent event) {
                if (description.getWidth() > 0 && description.getWidth() != measuredWidth) {
                    final boolean first = measuredWidth == 0;
                    measureDescription();
                    revalidate();
                    if (first) {
                        fitWindow();
                    }
                }
            }
        });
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

    @TestOnly
    JEditorPane descriptionPane() {
        return description;
    }

    private void showDescription(final MetricsProfile profile) {
        final String html = profile == null ? "" : withEditorNote(profile, MetricHelpRenderer.profileDescription(profile));
        if (html.isEmpty()) {
            HelpPane.clear(description);
        } else {
            description.setText(html);
        }
        measureDescription();
        revalidate();
        fitWindow();
    }

    // Looking at the results of another profile once would otherwise change what the editor and the commit check report
    // without a word
    private String withEditorNote(final MetricsProfile profile, final String html) {
        if (profile.equals(initial) || !EditorProfile.wouldBe(project, profile)) {
            return html;
        }
        final String note = StringUtil.escapeXmlEntities(MetroBundle.message("ui.profile.editor-too"));
        return html.isEmpty() ? "<html>" + note + "</html>" : html.replace("</html>", "<br>" + note + "</html>");
    }

    // The height the text needs in the width it is shown in, or in the fixed width before the panel is laid out. The
    // pane is given that width to measure it and its size back, so that the measure is not taken for a new width.
    private void measureDescription() {
        final Dimension shown = description.getSize();
        measuredWidth = shown.width;
        description.setPreferredSize(null);
        description.setSize(measuredWidth > 0 ? measuredWidth : JBUI.scale(DESCRIPTION_WIDTH), Short.MAX_VALUE);
        description.setPreferredSize(
                new Dimension(JBUI.scale(DESCRIPTION_WIDTH), description.getPreferredSize().height));
        description.setSize(shown);
    }

    /// The height the content of the dialog lacks to show the panel whole, or, when negative, the height it has left
    /// over. The dialog of the scope puts its content in a scroll pane as high as that content was when the dialog was
    /// created, so a profile with a longer description than the one it opened with scrolled the content and left what
    /// is under the description out of view, and one with a shorter description left the room of the longer one as a
    /// gap above the list of profiles.
    int heightChange() {
        final JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
        return viewport == null ? 0 : viewport.getView().getPreferredSize().height - viewport.getHeight();
    }

    // The dialog grows by the height it lacks, kept in its screen, and gives back the height it has left over
    private void fitWindow() {
        final Window window = SwingUtilities.getWindowAncestor(this);
        final int change = heightChange();
        if (window == null || !window.isShowing() || change == 0) {
            return;
        }
        final Rectangle bounds = window.getBounds();
        bounds.height = Math.max(bounds.height + change, window.getMinimumSize().height);
        ScreenUtil.fitToScreen(bounds);
        window.setBounds(bounds);
    }
}
