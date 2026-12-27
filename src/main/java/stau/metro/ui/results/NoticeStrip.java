package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.ui.popup.IconButton;
import com.intellij.ui.InplaceButton;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.ui.LiteralText;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

/// A notice above the results: a strip as wide as them, with the icon and the color of what it says, its text and, after
/// it, the links that do something about it. It is one line when all of it fits, as every line is a row less of results;
/// otherwise the text wraps and the links go below it.
///
/// It is there while it has something to say, unless the [NoticeStack] that it is in shows another one first.
final class NoticeStrip extends JPanel {

    private final JBLabel icon = new JBLabel();
    private final WrappingText text = new WrappingText();
    private final WrappingRow row = new WrappingRow();
    private final List<ActionLink> links = new ArrayList<>();
    private final JPanel atEnd = new JPanel(new FlowLayout(FlowLayout.TRAILING, JBUI.scale(8), 0));
    private final ActionLink others = new ActionLink("", (ActionListener) event -> toggleOthers());
    private @Nullable InplaceButton close = null;
    private @Nullable NoticeStack stack = null;
    private List<String> lines = List.of();
    private boolean warning = false;

    NoticeStrip() {
        super(new BorderLayout(JBUI.scale(6), 0));
        icon.setVerticalAlignment(SwingConstants.TOP);
        text.setForeground(JBUI.CurrentTheme.Banner.FOREGROUND);
        row.setOpaque(false);
        row.add(text);
        atEnd.setOpaque(false);
        others.setVisible(false);
        alsoWithEnter(others);
        atEnd.add(others);
        atEnd.setVisible(false);
        add(icon, BorderLayout.WEST);
        add(row, BorderLayout.CENTER);
        add(atEnd, BorderLayout.EAST);
        setVisible(false);
    }

    /// Adds a link after the text, without a text of its own yet.
    @NotNull ActionLink addLink(@NotNull Runnable action) {
        final ActionLink link = new ActionLink("", (ActionListener) event -> action.run());
        alsoWithEnter(link);
        links.add(link);
        row.addTogether(links);
        return link;
    }

    void removeLinks() {
        links.forEach(row::remove);
        links.clear();
        row.addTogether(links);
    }

    /// Adds a button at the end that closes the notice, also with Enter and Space.
    void setClose(@NotNull Runnable action) {
        if (close != null) {
            atEnd.remove(close);
        }
        final InplaceButton button = new InplaceButton(new IconButton(MetroBundle.message("notice.close"),
                AllIcons.Actions.Close, AllIcons.Actions.CloseHovered), event -> action.run());
        button.setFocusable(true);
        followWith(button, KeyEvent.VK_ENTER, action);
        followWith(button, KeyEvent.VK_SPACE, action);
        atEnd.add(button);
        atEnd.setVisible(true);
        close = button;
    }

    /// A link has only Space of its own.
    static void alsoWithEnter(@NotNull ActionLink link) {
        followWith(link, KeyEvent.VK_ENTER, link::doClick);
    }

    private static void followWith(JComponent focused, int key, Runnable action) {
        focused.registerKeyboardAction(event -> action.run(), KeyStroke.getKeyStroke(key, 0), JComponent.WHEN_FOCUSED);
    }

    /// Says something, in place of what it said.
    ///
    /// @param warning whether the results are not what they seem for it, and not only something to know
    /// @param said    its lines, in plain text
    void say(boolean warning, @NotNull List<String> said) {
        this.warning = warning;
        lines = List.copyOf(said);
        icon.setIcon(warning ? AllIcons.General.Warning : AllIcons.General.Information);
        text.setText(LiteralText.html(lines));
        text.getAccessibleContext().setAccessibleName(String.join(" ", lines));
        setBackground(warning ? JBUI.CurrentTheme.Banner.WARNING_BACKGROUND : JBUI.CurrentTheme.Banner.INFO_BACKGROUND);
        setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(warning
                ? JBUI.CurrentTheme.Banner.WARNING_BORDER_COLOR : JBUI.CurrentTheme.Banner.INFO_BORDER_COLOR),
                JBUI.Borders.empty(4, 8, 4, 0)));
        arrange();
    }

    /// Has nothing to say any more.
    void beSilent() {
        lines = List.of();
        arrange();
    }

    private void arrange() {
        if (stack == null) {
            setVisible(hasToSay());
        } else {
            stack.arrange();
        }
        revalidate();
        repaint();
    }

    /// Whether it has something to say, although others may go first.
    boolean hasToSay() {
        return !lines.isEmpty();
    }

    boolean isWarning() {
        return warning;
    }

    /// What it says, in plain text; empty when it has nothing to say.
    @NotNull List<String> lines() {
        return lines;
    }

    @NotNull List<ActionLink> links() {
        return List.copyOf(links);
    }

    @Nullable InplaceButton closeButton() {
        return close;
    }

    void setStack(@NotNull NoticeStack stack) {
        this.stack = stack;
    }

    private void toggleOthers() {
        if (stack != null) {
            stack.toggle();
        }
    }

    /// Says, at its end, how many notices there are after it.
    ///
    /// @param hidden the others; none takes the link away
    /// @param shown  whether they are shown now, and the link hides them again
    void showOthers(@NotNull List<NoticeStrip> hidden, boolean shown) {
        others.setVisible(!hidden.isEmpty());
        // Without anything in it, its gaps would take the width that lets the notice be one line
        atEnd.setVisible(close != null || others.isVisible());
        if (hidden.isEmpty()) {
            return;
        }
        others.setText(shown ? MetroBundle.message("notice.others.hide")
                : MetroBundle.message("notice.others", NumberTexts.formatCount(hidden.size())));
        // One of them may matter more than its number tells
        others.setIcon(!shown && hidden.stream().anyMatch(NoticeStrip::isWarning) ? AllIcons.General.Warning : null);
        LiteralText.setToolTip(others, shown ? List.of()
                : hidden.stream().flatMap(strip -> strip.lines().stream()).toList());
    }

    @NotNull ActionLink othersLink() {
        return others;
    }
}
