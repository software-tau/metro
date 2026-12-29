package stau.metro.breakdown;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Ref;
import com.intellij.ui.UiInterceptors;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.popup.AbstractPopup;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/// What a click or an action shows in a popup with a tree ([DetailTreePanel]): a dependency cycle ([CyclePopup]) or the
/// groups of a value ([MetricGroups]), as the reader sees it.
///
/// @param title the title of the popup: the metric and its value
/// @param notes the texts above the tree: the element and what the rows are
/// @param rows  every row, open or not, with two spaces before it for each one that it is below of
/// @param open  how many rows are seen without opening any
/// @param links the links below, those that are seen
public record ShownTree(@NotNull String title, @NotNull List<String> notes, @NotNull List<String> rows, int open,
                         @NotNull List<String> links) {

    /// @return the popup that the action opens; `null` when it opens none
    public static @Nullable ShownTree of(@NotNull Runnable action) {
        return of(action, panel -> {
        });
    }

    /// @param reader what the reader does in the popup before it is read
    static @Nullable ShownTree of(@NotNull Runnable action, @NotNull Consumer<DetailTreePanel> reader) {
        final Ref<ShownTree> shown = new Ref<>();
        final Disposable scope = Disposer.newDisposable();
        UiInterceptors.registerPossible(scope, new UiInterceptors.UiInterceptor<>(AbstractPopup.class) {
            @Override
            protected void doIntercept(@NotNull AbstractPopup popup) {
                shown.set(read(popup, reader));
            }
        });
        try {
            action.run();
            ShownBreakdown.waitForPopup();
        } finally {
            Disposer.dispose(scope);
        }
        return shown.get();
    }

    private static ShownTree read(AbstractPopup popup, Consumer<DetailTreePanel> reader) {
        final String title = UIUtil.findComponentOfType(popup.getTitle(), JLabel.class).getText();
        final DetailTreePanel panel = UIUtil.findComponentOfType(popup.getContent(), DetailTreePanel.class);
        reader.accept(panel);
        final ShownTree shown = new ShownTree(title, notesOf(panel), rowsOf(panel), panel.tree().getRowCount(),
                UIUtil.findComponentsOfType(panel, ActionLink.class).stream().filter(JComponent::isVisible)
                        .map(ActionLink::getText).toList());
        Disposer.dispose(popup);
        return shown;
    }

    static List<String> notesOf(DetailTreePanel panel) {
        return UIUtil.findComponentsOfType(panel, JLabel.class).stream().map(JLabel::getText).toList();
    }

    static List<String> rowsOf(DetailTreePanel panel) {
        final List<String> rows = new ArrayList<>();
        addRows(rows, panel, (TreeNode) panel.tree().getModel().getRoot(), "");
        return rows;
    }

    private static void addRows(List<String> rows, DetailTreePanel panel, TreeNode node, String indentation) {
        for (final TreeNode below : Collections.list(node.children())) {
            rows.add(indentation + textOf(panel, below));
            addRows(rows, panel, below, indentation + "  ");
        }
    }

    static String textOf(DetailTreePanel panel, TreeNode node) {
        return panel.textOf(((DefaultMutableTreeNode) node).getUserObject());
    }
}
