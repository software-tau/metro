package stau.metro.breakdown;

import com.intellij.openapi.project.Project;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.CycleView.Step;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.metrics.dependency.DependencyCycles.ClassUse;
import stau.metro.metrics.dependency.DependencyCycles.Node;
import stau.metro.run.RowKeys;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import java.awt.*;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The content of [CyclePopup]: a cycle of the element, a step for each dependency (`Order → Cart`), with the lines of code
/// that make it or, between packages, the classes. A click, Enter or F4 goes to the code. Below them, the other elements
/// of the group, collapsed: choosing one shows how it and the element depend on each other instead of the shortest cycle.
///
/// The steps are open when they all fit without scrolling; otherwise they are closed, so that the cycle is seen whole.
final class CyclePanel extends DetailTreePanel {

    /// The node of the tree with the other elements of the group
    private record Others(int count) {
    }

    private static final String ARROW = " → ";

    private final CycleRequest request;
    private final Map<Node, String> names;
    private final JBLabel summary = literal(new JBLabel());
    private final ActionLink back = new ActionLink(MetroBundle.message("cycle.back"),
            (ActionListener) event -> load(null));

    CyclePanel(@NotNull Project project, @NotNull CycleView view, @NotNull Window window) {
        super(project, window);
        this.request = view.request();
        names = CycleView.namesOf(request);
        add(header(), BorderLayout.NORTH);
        add(footer(back, request.about()), BorderLayout.SOUTH);
        show(view);
    }

    private JComponent header() {
        final List<JComponent> texts = new ArrayList<>();
        texts.add(note(request.element().isEmpty() ? MetroBundle.message("map.default.package") : request.element()));
        if (!RowKeys.plain(request.element()).equals(request.place().node().name())) {
            texts.add(note(MetroBundle.message("cycle.nested", names.get(request.place().node()))));
        }
        summary.setBorder(JBUI.Borders.emptyTop(4));
        texts.add(summary);
        return header(texts);
    }

    private void show(CycleView view) {
        summary.setText(summaryOf(view));
        back.setVisible(view.through() != null);
        final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        final List<TreeNode> steps = new ArrayList<>();
        int rows = 0;
        for (final Step step : view.steps()) {
            final DefaultMutableTreeNode node = new DefaultMutableTreeNode(step);
            final List<?> children = step.lines() != null ? step.lines() : step.dependency().uses();
            children.forEach(child -> node.add(new DefaultMutableTreeNode(child, false)));
            root.add(node);
            steps.add(node);
            rows += 1 + children.size();
        }
        if (!view.others().isEmpty()) {
            final DefaultMutableTreeNode others = new DefaultMutableTreeNode(new Others(view.others().size()));
            view.others().forEach(other -> others.add(new DefaultMutableTreeNode(other, false)));
            root.add(others);
            rows++;
        }
        show(root, rows <= MAX_ROWS ? steps : List.of(), MetroBundle.message("breakdown.title",
                request.metric().getDisplayName(), MetricValueFormat.format(request.metric(), request.value())) + ". "
                + summary.getText());
    }

    private @Nls String summaryOf(CycleView view) {
        final Node start = request.place().node();
        if (view.through() != null) {
            return MetroBundle.message("cycle.summary.through", names.get(start), names.get(view.through()));
        }
        final int size = request.place().group().nodes().size();
        final int steps = view.steps().size();
        if (steps == size) {
            return MetroBundle.message(request.ofPackages() ? "cycle.summary.all.packages" : "cycle.summary.all.classes",
                    NumberTexts.format(size, false), size);
        }
        return MetroBundle.message(
                request.ofPackages() ? "cycle.summary.shortest.packages" : "cycle.summary.shortest.classes",
                NumberTexts.format(steps, false), NumberTexts.format(size, false));
    }

    // Shows how the element and another one depend on each other, or its shortest cycle again
    private void load(@Nullable Node through) {
        read(CyclePanel.class, () -> CycleView.read(project, request, through), view -> {
            show(view);
            window.fit();
            // the row that was chosen can be far below the first step
            tree().scrollRectToVisible(new Rectangle(0, 0, 1, 1));
            tree().requestFocusInWindow();
        });
    }

    @Override
    boolean follow(@Nullable Object row) {
        switch (row) {
            case CodeLine line -> goTo(line, MetroBundle.message("cycle.changed"));
            case ClassUse use -> read(CyclePanel.class, () -> CycleView.linesOf(project, use), lines -> {
                if (lines.isEmpty()) {
                    say(MetroBundle.message("cycle.changed"));
                } else {
                    goTo(lines.getFirst(), MetroBundle.message("cycle.changed"));
                }
            });
            case Node other -> load(other);
            case null, default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    void append(@NotNull RowText text, @Nullable Object row) {
        switch (row) {
            case Step step -> {
                text.append(names.get(step.dependency().from()) + ARROW + names.get(step.dependency().to()));
                text.muted("  " + detailOf(step));
            }
            case CodeLine line -> {
                text.number(line);
                text.append(line.code());
            }
            case ClassUse use -> text.append(names.get(use.from()) + ARROW + names.get(use.to()));
            case Others others -> {
                text.append(MetroBundle.message(request.ofPackages() ? "cycle.others.packages" : "cycle.others.classes",
                        others.count(), NumberTexts.format(others.count(), false)));
                text.muted("  " + MetroBundle.message(request.ofPackages() ? "cycle.others.packages.hint"
                        : "cycle.others.classes.hint"));
            }
            case Node other -> {
                text.append(names.get(other));
                if (!request.ofPackages() && !names.get(other).equals(other.name())) {
                    text.muted("  " + CycleView.packageOf(other));
                }
            }
            case null, default -> {
            }
        }
    }

    private @Nls String detailOf(Step step) {
        if (step.lines() == null) {
            final int uses = step.dependency().uses().size();
            return MetroBundle.message("cycle.step.classes", uses, NumberTexts.format(uses, false));
        }
        return step.lines().isEmpty() ? MetroBundle.message("cycle.step.gone")
                : MetroBundle.message("cycle.step.lines", step.lines().size(),
                        NumberTexts.format(step.lines().size(), false));
    }
}
