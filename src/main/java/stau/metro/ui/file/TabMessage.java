package stau.metro.ui.file;

import com.intellij.ui.components.ActionLink;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ui.WrappingLabel;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.border.Border;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;

/// What a tab says while it has nothing to show: a sentence in the middle and, under it, a link that may help. One of them
/// takes the keyboard focus, so that who opens the tab with the keyboard is in it and a screen reader reads the sentence.
class TabMessage extends JPanel {

    private static final Border NO_FOCUS = JBUI.Borders.empty(1);

    private @Nullable String text = null;
    private JComponent focused = this;

    TabMessage() {
        super(new GridBagLayout());
    }

    /// Says a sentence.
    ///
    /// @param link what goes under it, or `null`
    final void show(@NotNull @Nls String said, @Nullable ActionLink link) {
        text = said;
        final JPanel lines = new JPanel();
        lines.setLayout(new BoxLayout(lines, BoxLayout.Y_AXIS));
        lines.setOpaque(false);
        final WrappingLabel sentence = sentence(said);
        lines.add(sentence);
        focused = sentence;
        if (link != null) {
            link.setAlignmentX(Component.CENTER_ALIGNMENT);
            link.getAccessibleContext().setAccessibleDescription(said);
            lines.add(Box.createVerticalStrut(JBUI.scale(6)));
            lines.add(link);
            focused = link;
        }
        final GridBagConstraints whole = new GridBagConstraints();
        whole.weightx = 1;
        whole.fill = GridBagConstraints.HORIZONTAL;
        whole.insets = JBUI.insets(12);
        removeAll();
        add(lines, whole);
        revalidate();
        repaint();
    }

    private static WrappingLabel sentence(@Nls String said) {
        final WrappingLabel label = new WrappingLabel(said, true);
        label.setForeground(UIUtil.getContextHelpForeground());
        label.setAlignmentX(Component.CENTER_ALIGNMENT);
        label.setFocusable(true);
        // its text is the markup that wraps it
        label.getAccessibleContext().setAccessibleName(said);
        label.setBorder(NO_FOCUS);
        label.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent event) {
                label.setBorder(JBUI.Borders.customLine(JBUI.CurrentTheme.Focus.focusColor(), 1));
            }

            @Override
            public void focusLost(FocusEvent event) {
                label.setBorder(NO_FOCUS);
            }
        });
        return label;
    }

    /// What gets the focus with the tab: the link, which is described with the sentence, or else the sentence.
    final @NotNull JComponent getPreferredFocus() {
        return focused;
    }

    /// The sentence shown.
    final @Nullable String getText() {
        return text;
    }
}
