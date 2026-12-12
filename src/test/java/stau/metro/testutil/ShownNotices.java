package stau.metro.testutil;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/// The text of the labels a component shows: those visible within it, in the selected tab of each tabbed pane they
/// are in. What a user reads there, unlike a tooltip.
public final class ShownNotices {

    private ShownNotices() {
    }

    /// The plain text of the labels shown within `root` whose text contains `fragment`, one per line, empty when none.
    public static @NotNull String shownText(@NotNull Component root, @NotNull String fragment) {
        final List<String> shown = new ArrayList<>();
        collect(root, root, fragment, shown);
        return String.join("\n", shown);
    }

    /// The same for every tab of each tabbed pane within `root` in turn: the text shown with each one selected. Fails
    /// when `root` has no tabbed pane.
    public static @NotNull List<String> shownTextInEveryTab(@NotNull JComponent root, @NotNull String fragment) {
        final List<JTabbedPane> panes = com.intellij.util.ui.UIUtil.findComponentsOfType(root, JTabbedPane.class);
        if (panes.isEmpty()) {
            // what is checked of each tab would hold of none
            throw new AssertionError("No tabs within " + root);
        }
        final List<String> texts = new ArrayList<>();
        for (JTabbedPane tabs : panes) {
            final int selected = tabs.getSelectedIndex();
            for (int index = 0; index < tabs.getTabCount(); index++) {
                tabs.setSelectedIndex(index);
                texts.add(shownText(root, fragment));
            }
            tabs.setSelectedIndex(selected);
        }
        return texts;
    }

    private static void collect(Component root, Component component, String fragment, List<String> shown) {
        if (component instanceof JLabel label && label.getText() != null && isShown(root, label)) {
            // One line per <br>, which removing the tags would join with a space
            final String text = StringUtil.unescapeXmlEntities(StringUtil.join(
                    label.getText().split("<br>"), line -> StringUtil.removeHtmlTags(line, false), "\n"));
            if (text.contains(fragment)) {
                shown.add(text);
            }
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                collect(root, child, fragment, shown);
            }
        }
    }

    // Visible up to the root, and in the selected tab of each tabbed pane on the way
    private static boolean isShown(Component root, Component component) {
        for (Component current = component; current != null; current = current.getParent()) {
            if (!current.isVisible()) {
                return false;
            }
            if (current.getParent() instanceof JTabbedPane tabs && tabs.getSelectedComponent() != current) {
                return false;
            }
            if (current == root) {
                return true;
            }
        }
        return false;
    }
}
