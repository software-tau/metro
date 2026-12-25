package stau.metro.ui.charts;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;

import java.util.ArrayList;
import java.util.List;

/**
 * The tabs of the charts dialog, each answering one question.
 */
public enum ChartKind {
    DISTRIBUTION, CUMULATIVE, CONCENTRATION, CHANGES, MAP;

    /**
     * Recursive metrics have no distribution (a package includes its subpackages); only counts have a concentration;
     * only the levels whose elements have code (methods, classes and interfaces) have a map, which goes last.
     */
    public static @NotNull List<ChartKind> available(@NotNull Metric metric, boolean hasSnapshot) {
        final List<ChartKind> kinds = new ArrayList<>(5);
        if (!metric.isRecursive()) {
            kinds.add(DISTRIBUTION);
            kinds.add(CUMULATIVE);
        }
        if (metric.getAggregation() == Aggregation.SUM && !metric.isRecursive()) {
            kinds.add(CONCENTRATION);
        }
        if (hasSnapshot) {
            kinds.add(CHANGES);
        }
        final MetricLevel level = metric.getLevel();
        if (level == MetricLevel.METHOD || level == MetricLevel.CLASS || level == MetricLevel.INTERFACE) {
            kinds.add(MAP);
        }
        return List.copyOf(kinds);
    }

    public static @NotNull ChartKind initial(@NotNull List<ChartKind> kinds) {
        return kinds.contains(CHANGES) ? CHANGES : kinds.get(0);
    }

    /// The question that the tab answers, for its tooltip.
    public @NotNull @Nls String question() {
        return switch (this) {
            case DISTRIBUTION -> MetroBundle.message("charts.tab.distribution.hint");
            case CUMULATIVE -> MetroBundle.message("charts.tab.cumulative.hint");
            case CONCENTRATION -> MetroBundle.message("charts.tab.concentration.hint");
            case CHANGES -> MetroBundle.message("charts.tab.changes.hint");
            case MAP -> MetroBundle.message("charts.tab.map.hint");
        };
    }

    public @NotNull @Nls String title() {
        return switch (this) {
            case DISTRIBUTION -> MetroBundle.message("charts.tab.distribution");
            case CUMULATIVE -> MetroBundle.message("charts.tab.cumulative");
            case CONCENTRATION -> MetroBundle.message("charts.tab.concentration");
            case CHANGES -> MetroBundle.message("charts.tab.changes");
            case MAP -> MetroBundle.message("charts.tab.map");
        };
    }
}
