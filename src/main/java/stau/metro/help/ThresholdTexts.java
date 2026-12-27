package stau.metro.help;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.NumberTexts;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.thresholds.ThresholdResolver;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Plain-text threshold texts in the current plugin language: the thresholds of a metric, the limits of a profile
 * and the tooltip of a value cell.
 */
public final class ThresholdTexts {

    private static final int MAX_LIMIT_DECIMALS = 6;
    @NonNls
    private static final String NO_LIMITS = "—";

    private ThresholdTexts() {
    }

    /**
     * @return direction and effective thresholds, e.g. "Higher is worse · Warning > 12 (your profile) · Error > 20",
     * or null for a neutral metric without thresholds
     */
    public static @Nullable @Nls String effectiveThresholds(@NotNull MetricInstance instance) {
        return directionAndLimits(instance, false);
    }

    /**
     * The line of {@link #effectiveThresholds} for the help of the metric, which also says that a metric of the
     * catalog has no direction: "Informative: no good or bad direction". Only while the profile gives the metric no
     * threshold: with one, a value beyond it is marked, and the line is that of the header, the thresholds alone.
     *
     * @return null only for a metric outside the catalog without thresholds
     */
    public static @Nullable @Nls String helpThresholds(@NotNull MetricInstance instance) {
        return directionAndLimits(instance, true);
    }

    private static @Nullable @Nls String directionAndLimits(MetricInstance instance, boolean sayNeutral) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(instance.getMetric().getId());
        final Direction direction = concept == null ? Direction.NEUTRAL : concept.direction();
        final List<String> limits = limitTexts(instance);
        final List<String> parts = new ArrayList<>();
        if (direction != Direction.NEUTRAL || sayNeutral && concept != null && limits.isEmpty()) {
            parts.add(direction.displayName());
        }
        if (direction != Direction.NEUTRAL && limits.isEmpty()) {
            final boolean switchedOff = hasReference(instance.getMetric());
            parts.add(MetricHelpBundle.message(switchedOff ? "threshold.off" : "threshold.none"));
        }
        parts.addAll(limits);
        return parts.isEmpty() ? null : String.join(" · ", parts);
    }

    /**
     * @return the effective thresholds, e.g. "Warning > 12 (custom threshold) · Error > 20", or "—" if there are none
     */
    public static @NotNull @Nls String limitsSummary(@NotNull MetricInstance instance) {
        final List<String> limits = limitTexts(instance);
        return limits.isEmpty() ? NO_LIMITS : String.join(" · ", limits);
    }

    /**
     * Tooltip of a value cell: which limit it crosses and where the limit comes from, or which limits it respects.
     *
     * @return null when the metric has no thresholds
     */
    public static @Nullable @Nls String cellTooltip(@NotNull Metric metric, double value,
                                                    @NotNull Assessment assessment) {
        final Limit crossed = assessment.crossed();
        return switch (assessment.severity()) {
            case NONE -> null;
            case OK -> MetricHelpBundle.message("threshold.cell.ok", limitList(metric, assessment.limits()));
            case WARNING, ERROR -> {
                assert crossed != null;
                yield MetricHelpBundle.message(crossed.level() == ThresholdLevel.ERROR
                                ? "threshold.cell.error" : "threshold.cell.warning",
                        MetricValueFormat.formatInText(metric, value), crossed.side().operator(),
                        formatLimit(metric, crossed.value()), sourceText(crossed.source()));
            }
        };
    }

    /**
     * The value of an element and what its thresholds say of it, with the words of {@link #cellTooltip}: "23 > error
     * 20 · reference threshold", "4 · OK · warning > 10, error > 20", or the value alone when the metric has no
     * thresholds.
     */
    public static @NotNull @Nls String valueLine(@NotNull Metric metric, double value,
                                                 @NotNull Assessment assessment) {
        final String shown = MetricValueFormat.formatInText(metric, value);
        final String tooltip = cellTooltip(metric, value, assessment);
        if (tooltip == null) {
            return shown;
        }
        // the tooltip of a value beyond a threshold starts with the value; that of one within them does not have it
        return assessment.severity() == Severity.OK ? shown + " · " + tooltip : tooltip;
    }

    /**
     * The value of an element and what its thresholds say of it, in words: "184: beyond the error threshold (> 47)", "4:
     * not beyond any threshold (warning > 10, error > 20)", or the value alone when the metric has no thresholds.
     */
    public static @NotNull @Nls String valueSentence(@NotNull Metric metric, double value,
                                                     @NotNull Assessment assessment) {
        final String shown = MetricValueFormat.formatInText(metric, value);
        final Limit crossed = assessment.crossed();
        if (crossed != null) {
            return MetricHelpBundle.message(crossed.level() == ThresholdLevel.ERROR
                            ? "threshold.value.error" : "threshold.value.warning",
                    shown, crossed.side().operator(), formatLimit(metric, crossed.value()));
        }
        return assessment.limits().isEmpty() ? shown
                : MetricHelpBundle.message("threshold.value.ok", shown, limitList(metric, assessment.limits()));
    }

    // "warning > 10, error > 20"
    private static @Nls String limitList(Metric metric, List<Limit> limits) {
        return limits.stream().map(limit -> limit(metric, limit)).collect(Collectors.joining(", "));
    }

    /**
     * One threshold of the metric with its level: "warning > 10".
     */
    public static @NotNull @Nls String limit(@NotNull Metric metric, @NotNull Limit limit) {
        return MetricHelpBundle.message(
                limit.level() == ThresholdLevel.ERROR ? "threshold.limit.error" : "threshold.limit.warning",
                limit.side().operator(), formatLimit(metric, limit.value()));
    }

    private static List<String> limitTexts(MetricInstance instance) {
        final Metric metric = instance.getMetric();
        final List<String> texts = new ArrayList<>();
        for (Limit limit : ThresholdResolver.effectiveLimits(instance)) {
            final StringBuilder text = new StringBuilder(
                    limitText(limit.level(), limit.side().operator(), formatLimit(metric, limit.value())));
            if (limit.source() == Source.PROFILE) {
                text.append(" (").append(sourceText(Source.PROFILE)).append(')');
            }
            texts.add(text.toString());
        }
        return texts;
    }

    // e.g. "Warning > 10"
    private static @Nls String limitText(ThresholdLevel level, @NonNls String operator, String value) {
        return MetricHelpBundle.message(
                level == ThresholdLevel.ERROR ? "help.threshold.error" : "help.threshold.warning")
                + ' ' + operator + ' ' + value;
    }

    private static boolean hasReference(Metric metric) {
        for (Side side : Side.values()) {
            for (ThresholdLevel level : ThresholdLevel.values()) {
                if (ThresholdResolver.referenceValue(metric, side, level) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * @return a threshold value formatted like the values of its metric, keeping the decimals a custom limit may have
     */
    public static @NotNull String formatLimit(@NotNull Metric metric, double value) {
        final boolean ratio = metric.getAggregation() == Aggregation.RATIO;
        // Through BigDecimal, so that 0.07 is 7 % and not 7.000000000000001
        final BigDecimal shown = ratio ? BigDecimal.valueOf(value).movePointRight(2) : BigDecimal.valueOf(value);
        final int decimals = Math.min(MAX_LIMIT_DECIMALS, Math.max(0, shown.stripTrailingZeros().scale()));
        if (decimals <= 2) {
            // the average flag asks for two decimals on a metric shown as an integer: only when the limit has some
            return MetricValueFormat.formatInText(metric, value, value != Math.rint(value));
        }
        final NumberFormat format = NumberFormat.getNumberInstance(StauLocale.current());
        format.setMinimumFractionDigits(decimals);
        format.setMaximumFractionDigits(decimals);
        return ratio ? NumberTexts.percent(format.format(shown)) : format.format(shown);
    }

    private static String sourceText(Source source) {
        return MetricHelpBundle.message(source == Source.PROFILE
                ? "threshold.source.profile" : "threshold.source.reference");
    }
}
