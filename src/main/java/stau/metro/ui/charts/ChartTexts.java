package stau.metro.ui.charts;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

/**
 * Texts shared by the charts: the measured elements, axis titles, zones and threshold labels.
 */
public final class ChartTexts {

    private ChartTexts() {
    }

    /**
     * @return the measured elements in plural, used as axis title and table header ("Methods")
     */
    public static @NotNull @Nls String elements(@NotNull MetricLevel level) {
        return switch (level) {
            case METHOD -> MetroBundle.message("charts.axis.elements.method");
            case CLASS -> MetroBundle.message("charts.axis.elements.class");
            case INTERFACE -> MetroBundle.message("charts.axis.elements.interface");
            case PACKAGE -> MetroBundle.message("charts.axis.elements.package");
            case MODULE -> MetroBundle.message("charts.axis.elements.module");
            case FILE_TYPE -> MetroBundle.message("charts.axis.elements.file.type");
            case PROJECT -> MetroBundle.message("charts.axis.elements.project");
        };
    }

    /**
     * @return the name of the metric followed by its abbreviation, which is never translated
     */
    public static @NotNull @Nls String axisTitle(@NotNull Metric metric) {
        return MetroBundle.message("charts.axis.metric", metric.getDisplayName(), metric.getAbbreviation());
    }

    /**
     * @return a value of the metric; at its saturation, more than it, as the results table shows it (">10⁹")
     */
    static @NotNull @Nls String value(@NotNull Metric metric, double value) {
        return isSaturated(metric, value) ? MetricValueFormat.format(metric, value)
                : NumberTexts.format(value, metric.getAggregation() == Aggregation.RATIO);
    }

    /**
     * @return whether the value is the one the metric saturates at, which stands for any greater one: a change from or
     * to it is not known
     */
    static boolean isSaturated(@NotNull Metric metric, double value) {
        final Double saturation = metric.getSaturation();
        return saturation != null && value >= saturation;
    }

    public static @NotNull @Nls String zone(@NotNull Severity zone) {
        return switch (zone) {
            case OK -> MetroBundle.message("charts.zone.ok");
            case WARNING -> MetroBundle.message("charts.zone.warning");
            case ERROR -> MetroBundle.message("charts.zone.error");
            case NONE -> "";
        };
    }

    public static @NotNull @Nls String zoneChange(@NotNull Severity from, @NotNull Severity to) {
        return MetroBundle.message("charts.zone.change", zone(from), zone(to));
    }

    /**
     * @return the zone a value beyond the threshold is in, "Warning" or "Error"
     */
    static @NotNull @Nls String level(@NotNull Limit limit) {
        return zone(limit.level() == ThresholdLevel.WARNING ? Severity.WARNING : Severity.ERROR);
    }

    /**
     * @return the label of a threshold line, e.g. "Warning > 10 (reference)"
     */
    public static @NotNull @Nls String limit(@NotNull Limit limit, boolean percent) {
        final String source = limit.source() == Source.REFERENCE
                ? MetroBundle.message("charts.source.reference")
                : MetroBundle.message("charts.source.profile");
        return MetroBundle.message("charts.limit", level(limit), limit.side().operator(),
                NumberTexts.format(limit.value(), percent, limit.value()), source);
    }
}
