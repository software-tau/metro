package stau.metro.breakdown;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/// The Show What Adds Up items of the menus of the results: none for a metric that is not told in parts.
public final class BreakdownItems {

    private BreakdownItems() {
    }

    /// The item of a cell of the table of a level.
    ///
    /// @param element    the key of the row in the results
    /// @param thresholds gives a metric as the profile of the results has it
    public static @NotNull List<AnAction> ofCell(@NotNull Project project, @NotNull MetricsResult results,
                                                 @NotNull String element, @NotNull Metric metric,
                                                 @NotNull Function<Metric, MetricInstance> thresholds) {
        final Double value = results.getValueForMetric(metric, element);
        if (value == null || !MetricBreakdown.supports(metric)) {
            return List.of();
        }
        return List.of(new Item(MetroBundle.message("breakdown.action"), BreakdownRequest.of(project, metric,
                () -> results.getElementForMeasuredObject(element), thresholds).showing(value)));
    }

    /// The item of a hot spot: of the metric that it is for, or a submenu if several of its values are told in parts.
    ///
    /// @param element finds the element of the hot spot, in a background thread
    /// @param about   opens the help of the metric of one of its values
    public static @NotNull List<AnAction> ofHotSpot(@NotNull HotSpot hotSpot, @NotNull Supplier<?> element,
                                                    @NotNull Consumer<Crossing> about) {
        final List<Crossing> crossings = hotSpot.crossings().stream()
                .filter(crossing -> MetricBreakdown.supports(crossing.metric())).toList();
        if (crossings.size() == 1) {
            return List.of(itemOf(MetroBundle.message("breakdown.action.metric",
                    crossings.getFirst().metric().getDisplayName()), crossings.getFirst(), element, about));
        }
        if (crossings.isEmpty()) {
            return List.of();
        }
        final DefaultActionGroup metrics = new DefaultActionGroup();
        metrics.setPopup(true);
        metrics.getTemplatePresentation().setText(MetroBundle.message("breakdown.action"));
        for (final Crossing crossing : crossings) {
            metrics.add(itemOf(crossing.metric().getDisplayName(), crossing, element, about));
        }
        return List.of(metrics);
    }

    private static AnAction itemOf(@Nls String text, Crossing crossing, Supplier<?> element, Consumer<Crossing> about) {
        return new Item(text, new BreakdownRequest(crossing.metric(), element, crossing.value(),
                breakdown -> about.accept(crossing)));
    }

    // It opens the popup next to the selected row
    private static final class Item extends DumbAwareAction {

        private final BreakdownRequest request;

        Item(@Nls String text, BreakdownRequest request) {
            super();
            this.request = request;
            // The names of metrics are not mnemonics
            getTemplatePresentation().setText(text, false);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.BGT;
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            if (e.getProject() != null) {
                BreakdownPopup.show(e.getProject(), request,
                        JBPopupFactory.getInstance().guessBestPopupLocation(e.getDataContext()));
            }
        }
    }
}
