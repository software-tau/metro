package stau.metro.help;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.catalog.Thresholds;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;
import stau.metro.thresholds.ThresholdResolver;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;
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
     * @return e.g. "Higher is worse · Warning > 10 · Error > 20" in plain text, or null for neutral metrics
     */
    public static @Nullable @Nls String directionAndThresholds(@NotNull Metric metric,
                                                               @NotNull MetricConcept concept,
                                                               @NotNull DoubleFunction<String> format) {
        if (concept.direction() == Direction.NEUTRAL) {
            return null;
        }
        final StringBuilder line = new StringBuilder(concept.direction().displayName());
        final Thresholds thresholds = concept.thresholdsFor(metric.getId());
        if (thresholds != null) {
            @NonNls final String operator = concept.direction() == Direction.HIGHER_IS_WORSE ? ">" : "<";
            if (thresholds.warn() != null) {
                line.append(" · ")
                        .append(limitText(ThresholdLevel.WARNING, operator, format.apply(thresholds.warn())));
            }
            if (thresholds.error() != null) {
                line.append(" · ").append(limitText(ThresholdLevel.ERROR, operator, format.apply(thresholds.error())));
            }
        }
        return line.toString();
    }

    /**
     * @return direction and effective thresholds, e.g. "Higher is worse · Warning > 12 (your profile) · Error > 20",
     * or null for a neutral metric without thresholds
     */
    public static @Nullable @Nls String effectiveThresholds(@NotNull MetricInstance instance) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(instance.getMetric().getId());
        final Direction direction = concept == null ? Direction.NEUTRAL : concept.direction();
        final List<String> limits = limitTexts(instance);
        if (direction == Direction.NEUTRAL && limits.isEmpty()) {
            return null;
        }
        final List<String> parts = new ArrayList<>();
        if (direction != Direction.NEUTRAL) {
            parts.add(direction.displayName());
        }
        if (limits.isEmpty()) {
            final boolean switchedOff = hasReference(instance.getMetric());
            parts.add(MetricHelpBundle.message(switchedOff ? "threshold.off" : "threshold.none"));
        }
        parts.addAll(limits);
        return String.join(" · ", parts);
    }

    /**
     * @return the effective thresholds, e.g. "Warning > 12 (your profile) · Error > 20", or "—" if there are none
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
            case OK -> MetricHelpBundle.message("threshold.cell.ok", assessment.limits().stream()
                    .map(limit -> MetricHelpBundle.message(limit.level() == ThresholdLevel.ERROR
                                    ? "threshold.limit.error" : "threshold.limit.warning",
                            limit.side().operator(), formatLimit(metric, limit.value())))
                    .collect(Collectors.joining(", ")));
            case WARNING, ERROR -> {
                assert crossed != null;
                yield MetricHelpBundle.message(crossed.level() == ThresholdLevel.ERROR
                                ? "threshold.cell.error" : "threshold.cell.warning",
                        MetricValueFormat.format(metric, value), crossed.side().operator(),
                        formatLimit(metric, crossed.value()), sourceText(crossed.source()));
            }
        };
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
            return MetricValueFormat.format(metric, value, value != Math.rint(value));
        }
        final NumberFormat format = NumberFormat.getNumberInstance(StauLocale.current());
        format.setMinimumFractionDigits(decimals);
        format.setMaximumFractionDigits(decimals);
        return format.format(shown) + (ratio ? "%" : "");
    }

    private static String sourceText(Source source) {
        return MetricHelpBundle.message(source == Source.PROFILE
                ? "threshold.source.profile" : "threshold.source.reference");
    }
}
