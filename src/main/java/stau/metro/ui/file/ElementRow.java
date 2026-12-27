package stau.metro.ui.file;

import com.intellij.ui.ColorUtil;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.editor.MeasuredElement;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Severity;

import javax.swing.Icon;
import javax.swing.JList;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/// How the lists of elements draw a row: an icon that says how bad the element is, the element with its own icon, and
/// what there is to say of it, beside the name or under it.
final class ElementRow extends JPanel {

    /// How much of the color of the text there is in that of what explains a row; the rest is of the background.
    private static final double QUIET_SHARE = 0.6;

    private final boolean twoLines;
    private final JBLabel mark = new JBLabel();
    private final JBLabel name = new JBLabel();
    private final JBLabel said = new JBLabel();

    /// @param twoLines whether what is said goes under the name
    ElementRow(boolean twoLines) {
        super(new BorderLayout(JBUI.scale(6), 0));
        this.twoLines = twoLines;
        final JPanel texts = new JPanel(new BorderLayout(JBUI.scale(12), 0));
        texts.setOpaque(false);
        texts.add(name, BorderLayout.CENTER);
        texts.add(said, twoLines ? BorderLayout.SOUTH : BorderLayout.EAST);
        add(mark, BorderLayout.WEST);
        add(texts, BorderLayout.CENTER);
        setBorder(JBUI.Borders.empty(twoLines ? 3 : 2, 8));
        mark.setVerticalAlignment(twoLines ? JBLabel.TOP : JBLabel.CENTER);
    }

    /// Draws a row of the list.
    ///
    /// @param how     the icon at the start of the row
    /// @param inWords what that icon says, for who does not see it; an empty text if it says nothing
    /// @param element what the row is of: its icon tells a class from its constructor, and so does the accessible name
    /// @param text    the name of the element in the list
    /// @param more    what is said of it, or `null`
    /// @param indent  how far from the start of the row its name goes, before the scale
    void show(@NotNull JList<?> list, boolean selected, @NotNull Icon how, @NotNull @Nls String inWords,
              @NotNull MeasuredElement element, @NotNull @Nls String text, @Nullable @Nls String more, int indent) {
        final boolean active = list.hasFocus();
        setBackground(selected ? UIUtil.getListSelectionBackground(active) : list.getBackground());
        mark.setIcon(how);
        name.setBorder(JBUI.Borders.emptyLeft(indent));
        name.setIcon(element.icon());
        name.setText(text);
        name.setForeground(UIUtil.getListForeground(selected, active));
        said.setVisible(more != null);
        said.setText(more);
        said.setBorder(JBUI.Borders.emptyLeft(twoLines ? 20 + indent : 0));
        said.setForeground(quiet(list, selected));
        getAccessibleContext().setAccessibleName(
                Stream.of(text, LevelNames.shortName(element.level()), inWords, more == null ? "" : more)
                        .filter(part -> !part.isEmpty()).collect(Collectors.joining(", ")));
    }

    /// The color of what explains a row of a list, such as why it is there or a threshold: quieter than the name, but
    /// easier to read than the help texts; the same as the name in the selected row, which is the one being read.
    static @NotNull Color quiet(@NotNull JList<?> list, boolean selected) {
        final Color text = UIUtil.getListForeground(selected, list.hasFocus());
        return selected ? text : ColorUtil.mix(list.getBackground(), text, QUIET_SHARE);
    }

    /// Says less of the element if its name does not fit beside what is said; the accessible name keeps all of it.
    ///
    /// @param width of the list, in pixels
    void fit(int width, @NotNull @Nls String shorter) {
        if (!twoLines && getPreferredSize().width > width) {
            said.setText(shorter);
        }
    }

    /// What the icon of a severity says; an empty text for one without an icon.
    static @NotNull @Nls String inWords(@NotNull Severity severity) {
        return switch (severity) {
            case ERROR -> MetroBundle.message("summary.severity.error");
            case WARNING -> MetroBundle.message("summary.severity.warning");
            case OK, NONE -> "";
        };
    }
}
