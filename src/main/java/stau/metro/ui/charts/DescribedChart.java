package stau.metro.ui.charts;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/// A chart with its text for a screen reader, which finds nothing in a drawing: what the chart is of and, as its
/// description, the thresholds and what the tooltip of each bar or point says.
final class DescribedChart extends JPanel {

    // Nobody listens to more: the sentences beside the chart say the most important of it
    private static final int MOST_TIPS = 40;

    private DescribedChart(@NotNull JComponent chart, @NotNull @Nls String name, @NotNull @Nls String description) {
        super(new BorderLayout());
        setOpaque(false);
        add(chart, BorderLayout.CENTER);
        getAccessibleContext().setAccessibleName(name);
        getAccessibleContext().setAccessibleDescription(description);
    }

    /// @param name   what the chart is of
    /// @param render draws the specification
    /// @return the chart, or the text with the reason when it cannot be drawn
    static @NotNull JComponent of(@NotNull @Nls String name, @NotNull Map<String, Object> spec,
                                  @NotNull Function<Map<String, Object>, JComponent> render) {
        final String description = describe(spec);      // before lets-plot has the specification
        final JComponent chart = render.apply(spec);
        return chart instanceof JLabel ? chart : new DescribedChart(chart, name, description);
    }

    /// @return the labels of the thresholds and the tooltips of the specification, each one once
    static @NotNull @Nls String describe(@NotNull Map<String, Object> spec) {
        final Set<String> labels = new LinkedHashSet<>();
        final Set<String> tips = new LinkedHashSet<>();
        addTips(spec, tips);
        for (Object layer : (List<?>) spec.get("layers")) {
            final Map<?, ?> parts = (Map<?, ?>) layer;
            if (parts.get("label") instanceof String label) {
                labels.add(label);
            }
            addTips(parts, tips);
        }
        if (tips.size() <= MOST_TIPS) {
            labels.addAll(tips);
        }
        return String.join(". ", labels);
    }

    // A layer has its data, or takes them from the plot
    private static void addTips(Map<?, ?> part, Set<String> tips) {
        if (part.get("data") instanceof Map<?, ?> data && data.get("tip") instanceof List<?> column) {
            column.forEach(tip -> tips.add(tip.toString()));
        }
    }

    // An image: macOS leaves a panel out of what a screen reader finds
    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJPanel() {
                @Override
                public AccessibleRole getAccessibleRole() {
                    return AccessibleRole.ICON;
                }
            };
        }
        return accessibleContext;
    }
}
