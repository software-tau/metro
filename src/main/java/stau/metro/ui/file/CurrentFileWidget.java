package stau.metro.ui.file;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.IconLoader;
import com.intellij.openapi.wm.CustomStatusBarWidget;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.ui.ClickListener;
import com.intellij.ui.RowIcon;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.EmptyIcon;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.MeasuredElement;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.thresholds.Severity;
import stau.metro.ui.LiteralText;

import javax.swing.Icon;
import javax.swing.JComponent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// How many elements of the file of the selected editor are beyond a threshold, in the status bar, with the icon of the
/// worst severity; how many have errors and how many warnings, and the worst element, in the tooltip; and the tab of the
/// file with a click. The icon of the plugin goes first, so that the number is not taken for that of the problems which
/// the IDE finds in the file. Only for the files that have values: for the others it is not there. While the file is
/// edited, or another one is read, it keeps the last number, so that it does not flicker.
final class CurrentFileWidget implements CustomStatusBarWidget, LiveFile.Follower {

    private static final Icon PLUGIN = IconLoader.getIcon("/icons/metrics.svg", CurrentFileWidget.class);
    // Between the icon of the plugin and that of the severity
    private static final int GAP = 3;

    private final Project project;
    private final JBLabel label = new JBLabel(PLUGIN);

    CurrentFileWidget(@NotNull Project project) {
        this.project = project;
        label.setFont(JBUI.CurrentTheme.StatusBar.font());
        label.setForeground(JBUI.CurrentTheme.StatusBar.Widget.FOREGROUND);
        label.setVisible(false);
        // the platform clicks it for the keyboard too
        new ClickListener() {
            @Override
            public boolean onClick(@NotNull MouseEvent event, int clickCount) {
                CurrentFileTab.open(project);
                return true;
            }
        }.installOn(label);
    }

    @Override
    public @NotNull @NonNls String ID() {
        return CurrentFileWidgetFactory.ID;
    }

    @Override
    public @NotNull JComponent getComponent() {
        return label;
    }

    @Override
    public void install(@NotNull StatusBar statusBar) {
        LiveFile.getInstance(project).follow(this);
    }

    @Override
    public void dispose() {
        if (!project.isDisposed()) {
            LiveFile.getInstance(project).leave(this);
        }
    }

    @Override
    public void fileChanged(@NotNull FileState state) {
        final FileMetrics metrics = state.metrics();
        label.setVisible(metrics == null ? state.isOfSource() : state.hasElements() && metrics.hasThresholds());
        if (metrics != null) {
            label.setIcon(iconOf(FileTexts.severity(metrics)));
            label.setText(NumberTexts.formatCount(FileTexts.beyond(metrics)));
            final String severities = FileTexts.severities(metrics);
            describe(tooltip(state), severities == null ? 1 : 2);
        } else if (state.isOfSource()) {
            label.setIcon(PLUGIN);
            label.setText("");
            describe(List.of(Objects.requireNonNull(FileTexts.message(state))), 1);
        }
    }

    private static Icon iconOf(Severity severity) {
        return severity.isProblem() ? new RowIcon(PLUGIN, EmptyIcon.create(GAP), ElementList.iconOf(severity)) : PLUGIN;
    }

    // The first lines say what the label shows, and are its name too
    private void describe(List<String> lines, int shown) {
        LiteralText.setToolTip(label, lines);
        label.getAccessibleContext().setAccessibleName(
                MetroBundle.message("file.widget.accessible", String.join(". ", lines.subList(0, shown))));
    }

    /// "Shop.java: 3 of 42 elements beyond a threshold", how many of them with errors, the worst of them and what a click
    /// does.
    ///
    /// @param state one with values
    static @NotNull List<String> tooltip(@NotNull FileState state) {
        final List<String> lines = new ArrayList<>();
        final FileMetrics metrics = Objects.requireNonNull(state.metrics());
        lines.add(MetroBundle.message("file.widget.summary", Objects.requireNonNull(state.file()).getName(),
                FileTexts.summary(state)));
        final String severities = FileTexts.severities(metrics);
        if (severities != null) {
            lines.add(severities);
        }
        final String newCode = FileTexts.newCode(state);
        if (newCode != null) {
            lines.add(newCode);
        }
        metrics.elements().stream().filter(element -> element.severity().isProblem())
                .min(MeasuredElement.WORST_FIRST)
                .ifPresent(worst -> lines.add(MetroBundle.message("file.widget.worst",
                        FileTexts.nameInFile(worst, null), FileTexts.worstAndMore(worst))));
        lines.add(MetroBundle.message("file.widget.click"));
        return lines;
    }
}
