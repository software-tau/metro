package stau.metro.breakdown;

import com.intellij.openapi.project.Project;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.MetricGroups.Row;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// The content of [BreakdownPopup] for a value that is told in groups ([MetricGroups]): a row for each group, open if
/// they all fit without scrolling.
final class GroupsPanel extends DetailTreePanel {

    /// What a row has below it while the code is being read
    private enum Reading { READING }

    /// What a row has below it if its code has gone
    private enum Gone { GONE }

    GroupsPanel(@NotNull Project project, @NotNull MetricGroups groups, @NotNull BreakdownRequest request,
                @NotNull Window window) {
        super(project, window);
        final String value = MetricValueFormat.format(groups.metric(), (double) groups.value());
        final List<JComponent> texts = new ArrayList<>(List.of(note(groups.name())));
        if (request.shown() != null && request.shown() != groups.value()) {
            texts.add(literal(new JBLabel(MetroBundle.message("breakdown.changed",
                    MetricValueFormat.format(groups.metric(), request.shown())))));
        }
        if (groups.summary() != null) {
            final JComponent summary = literal(new JBLabel(groups.summary()));
            summary.setBorder(JBUI.Borders.emptyTop(4));
            texts.add(summary);
        }
        add(header(texts), BorderLayout.NORTH);
        add(footer(null, () -> request.about().accept(groups)), BorderLayout.SOUTH);

        final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        groups.rows().forEach(row -> root.add(nodeOf(row)));
        final int rows = groups.rows().stream().mapToInt(row -> 1 + row.rows().size()).sum();
        final List<? extends TreeNode> opened = rows <= MAX_ROWS || groups.rows().size() == 1
                ? Collections.list(root.children()).stream().filter(node -> !node.isLeaf()).toList() : List.of();
        show(root, opened, MetroBundle.message("breakdown.list", groups.metric().getDisplayName(), value));
    }

    private static DefaultMutableTreeNode nodeOf(Row row) {
        final DefaultMutableTreeNode node = new DefaultMutableTreeNode(row);
        row.rows().forEach(below -> node.add(nodeOf(below)));
        if (row.later() != null) {
            node.add(new DefaultMutableTreeNode(Reading.READING, false));
        }
        return node;
    }

    // Reads what is below the row the first time that it is opened
    @Override
    void opened(@NotNull DefaultMutableTreeNode node) {
        if (!(node.getUserObject() instanceof Row row) || row.later() == null
                || ((DefaultMutableTreeNode) node.getFirstChild()).getUserObject() != Reading.READING) {
            return;
        }
        read(row, () -> row.later().get(), rows -> {
            node.removeAllChildren();
            if (rows.isEmpty()) {
                node.add(new DefaultMutableTreeNode(Gone.GONE, false));
            }
            rows.forEach(below -> node.add(nodeOf(below)));
            model().nodeStructureChanged(node);
            for (final TreeNode below : Collections.list(node.children())) {
                if (!below.isLeaf()) {
                    tree().expandPath(new TreePath(model().getPathToRoot(below)));
                }
            }
            grow();
        });
    }

    @Override
    boolean follow(@Nullable Object row) {
        if (row instanceof Row shown && shown.place() != null) {
            goTo(shown.place(), MetroBundle.message("groups.changed"));
            return true;
        }
        return false;
    }

    @Override
    void append(@NotNull RowText text, @Nullable Object row) {
        switch (row) {
            case Row shown -> {
                if (shown.place() != null) {
                    text.number(shown.place());
                }
                text.append(shown.text());
                if (!shown.note().isEmpty()) {
                    text.muted("  " + shown.note());
                }
            }
            case Reading ignored -> text.muted(MetroBundle.message("groups.reading"));
            case Gone ignored -> text.muted(MetroBundle.message("groups.changed"));
            case null, default -> {
            }
        }
    }
}
