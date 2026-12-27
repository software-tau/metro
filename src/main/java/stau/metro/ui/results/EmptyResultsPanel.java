package stau.metro.ui.results;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.AnimatedIcon;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.messages.MessageBusConnection;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.editor.FileMetricsListener;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.RunningScopes;
import stau.metro.settings.StauMetroConfigurable;
import stau.metro.ui.MeasureProject;
import stau.metro.ui.UserHelp;
import stau.metro.ui.WrappingLabel;
import stau.metro.ui.profile.ProfileListCellRenderer;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.event.ActionListener;

/// What the tool window shows while it has no results: what the plugin does, one button that measures the whole project
/// with nothing to choose, and links to choose what to measure, to the user help and to the settings. It says what the
/// button measures and with which profile, by the question that the profile answers. While something is being measured it
/// says so, as the results open in its place.
final class EmptyResultsPanel extends JPanel {

    @NonNls
    static final String CALCULATE_ACTION_ID = "StauMetro.CalculateMetrics";

    /// The lines do not get longer than this in a wide tool window.
    private static final int MAXIMUM_WIDTH = 560;
    private static final int MARGIN = 16;

    private final Project project;
    private final JPanel column = new JPanel(new GridBagLayout());
    private final JButton measure = new JButton();

    /// @param lifetime ends with the tab
    EmptyResultsPanel(@NotNull Project project, @NotNull Disposable lifetime) {
        super(null);
        this.project = project;
        measure.putClientProperty(DarculaButtonUI.DEFAULT_STYLE_KEY, true);
        measure.addActionListener(event -> MeasureProject.start(project, this));
        add(column);
        fill();
        final MessageBusConnection bus = project.getMessageBus().connect(lifetime);
        bus.subscribe(RunningScopes.TOPIC, this::fillInEdt);
        // another profile or language
        bus.subscribe(FileMetricsListener.TOPIC, this::fillInEdt);
    }

    @NotNull JButton getMeasureButton() {
        return measure;
    }

    private void fillInEdt() {
        if (ApplicationManager.getApplication().isDispatchThread()) {
            fill();
        } else {
            ApplicationManager.getApplication().invokeLater(this::fill, ModalityState.any(), project.getDisposed());
        }
    }

    // The texts are those of now: the profile, the language and whether something is being measured change
    private void fill() {
        final boolean focused = measure.hasFocus();
        column.removeAll();
        final JBLabel title = new JBLabel(MetroBundle.message("toolwindow.empty.title"));
        title.setFont(JBFont.h3().asBold());
        addLine(centred(title), 0);
        addLine(new WrappingLabel(MetroBundle.message("toolwindow.empty.text"), true), 4);
        if (RunningScopes.getInstance(project).isAnyRunning()) {
            final JBLabel running = new JBLabel(MetroBundle.message("toolwindow.empty.running"),
                    AnimatedIcon.Default.INSTANCE, JBLabel.LEADING);
            addLine(centred(running), 14);
        } else {
            measure.setText(MeasureProject.text());
            addLine(centred(measure, link(MetroBundle.message("toolwindow.empty.choose"), event -> calculate())), 10);
            addLine(small(new WrappingLabel(whatIsMeasured(
                    MetricsProfileRepository.getInstance().getSelectedProfile(project)), true)), 4);
        }
        addLine(centred(small(link(MetroBundle.message("toolwindow.empty.help"),
                        event -> BrowserUtil.browse(UserHelp.frontPage()))),
                small(link(MetroBundle.message("toolwindow.empty.settings"), event -> ShowSettingsUtil.getInstance()
                        .showSettingsDialog(project, StauMetroConfigurable.class)))), 12);
        if (focused) {
            measure.requestFocusInWindow();
        }
        revalidate();
        repaint();
    }

    /// What the button measures and with what: the profile by its question, which says more to a newcomer than its name.
    static @NotNull @Nls String whatIsMeasured(@Nullable MetricsProfile profile) {
        if (profile == null) {
            return MetroBundle.message("toolwindow.empty.measures.no-profile");
        }
        final String question = profile.isPrebuilt()
                ? MetricHelpBundle.find("profile." + profile.getPrebuiltId() + ".question") : null;
        return question == null
                ? MetroBundle.message("toolwindow.empty.measures", ProfileListCellRenderer.nameAndKind(profile))
                : MetroBundle.message("toolwindow.empty.measures.question", profile.getName(), question);
    }

    private static ActionLink link(@Nls String text, ActionListener work) {
        return new ActionLink(text, work);
    }

    private static <T extends JComponent> T small(T component) {
        component.setFont(JBFont.small());
        if (component instanceof WrappingLabel) {
            component.setForeground(UIUtil.getContextHelpForeground());
        }
        return component;
    }

    // Without room for all of them in a line, the last ones go under it
    private static JComponent centred(JComponent... components) {
        final JPanel line = new JPanel(new WrappingRow());
        line.setOpaque(false);
        for (final JComponent component : components) {
            line.add(component);
        }
        return line;
    }

    private void addLine(JComponent line, int gap) {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = JBUI.insetsTop(gap);
        column.add(line, constraints);
    }

    /// The column in the middle, or at the top without room for all of it, so that what is lost is the end.
    @Override
    public void doLayout() {
        final int width = Math.max(0, Math.min(JBUI.scale(MAXIMUM_WIDTH), getWidth() - 2 * JBUI.scale(MARGIN)));
        // the height of the lines that wrap is known once they have their width
        column.setSize(width, Math.max(1, column.getHeight()));
        column.doLayout();
        final int height = column.getPreferredSize().height;
        column.setBounds((getWidth() - width) / 2, Math.max(JBUI.scale(8), (getHeight() - height) / 2), width, height);
    }

    // While the IDE indexes the action is disabled, and the platform runs a disabled action without a word: the link
    // says why nothing opens
    void calculate() {
        if (DumbService.isDumb(project)) {
            ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO,
                    MetroBundle.message("toolwindow.empty.indexing"));
            return;
        }
        final AnAction action = ActionManager.getInstance().getAction(CALCULATE_ACTION_ID);
        if (action != null) {
            ActionManager.getInstance().tryToExecute(action, null, this, ActionPlaces.TOOLWINDOW_CONTENT, true);
        }
    }

    /// Components one after another and centred, as many in each line as fit in the width of their container.
    private static final class WrappingRow extends FlowLayout {

        WrappingRow() {
            super(FlowLayout.CENTER, JBUI.scale(12), JBUI.scale(2));
        }

        @Override
        public Dimension preferredLayoutSize(Container line) {
            final Dimension size = super.preferredLayoutSize(line);
            final int width = line.getWidth();
            if (width <= 0 || size.width <= width) {
                return size;
            }
            int height = getVgap();
            int used = 0;
            int highest = 0;
            for (final Component component : line.getComponents()) {
                final Dimension each = component.getPreferredSize();
                if (used > 0 && used + getHgap() + each.width + 2 * getHgap() > width) {
                    height += highest + getVgap();
                    used = 0;
                    highest = 0;
                }
                used += (used > 0 ? getHgap() : 0) + each.width;
                highest = Math.max(highest, each.height);
            }
            return new Dimension(width, height + highest + getVgap());
        }
    }
}
