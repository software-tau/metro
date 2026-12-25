package stau.metro.i18n;

import org.jetbrains.annotations.NotNull;

import java.text.NumberFormat;

/**
 * The number texts of the summary and the charts, in the language chosen for the plugin: counts, values, percentages
 * and changes.
 */
public final class NumberTexts {

    private static final double TOLERANCE = 1e-9;
    private static final int DEFAULT_DIGITS = 2;
    private static final int DEFAULT_PERCENT_DIGITS = 1;
    private static final int MAX_STEP_DIGITS = 6;
    private static final char NO_BREAK_SPACE = '\u00A0';

    private NumberTexts() {
    }

    /**
     * @return the value with up to two decimals, or as a percentage with up to one decimal ("12.5%", or "12,5 %" in
     * Spanish)
     */
    public static @NotNull String format(double value, boolean percent) {
        return format(value, percent, percent ? DEFAULT_PERCENT_DIGITS : DEFAULT_DIGITS);
    }

    /**
     * @return the count with up to two decimals, as {@code format(count, false)}
     */
    public static @NotNull String formatCount(double count) {
        return format(count, false);
    }

    /**
     * @return the value formatted as {@link #format(double, boolean)}, but with as many fraction digits as needed to
     * represent {@code step} exactly (e.g. a step of 0.025 needs 3), so round bin edges/ticks are not misleadingly
     * rounded; never fewer than the default digits, and capped at {@value #MAX_STEP_DIGITS}
     */
    public static @NotNull String format(double value, boolean percent, double step) {
        final int digits = Math.max(percent ? DEFAULT_PERCENT_DIGITS : DEFAULT_DIGITS, stepDigits(step, percent));
        return format(value, percent, digits);
    }

    /**
     * @return the change with its sign ("+3", "-2.5"); for percentages, in percentage points ("+5 pp")
     */
    public static @NotNull String formatDelta(double delta, boolean percent) {
        final int digits = percent ? DEFAULT_PERCENT_DIGITS : DEFAULT_DIGITS;
        final String number = numberFormat(digits).format(Math.abs(percent ? delta * 100 : delta));
        final String sign = delta > 0 ? "+" : delta < 0 ? "-" : "";
        return percent ? sign + number + " pp" : sign + number;
    }

    /**
     * For what a person reads: the files that a program reads have their own numbers, which do not depend on the
     * language.
     *
     * @return the number with the percent sign as the language of the plugin writes it: "12.5%" in English, and
     * "12,5 %" in Spanish, with a no-break space, as the percent format of Java for that language
     */
    public static @NotNull String percent(@NotNull String number) {
        final boolean spanish = StauLocale.SPANISH.getLanguage().equals(StauLocale.current().getLanguage());
        return spanish ? number + NO_BREAK_SPACE + '%' : number + '%';
    }

    private static String format(double value, boolean percent, int digits) {
        final String number = numberFormat(digits).format(percent ? value * 100 : value);
        return percent ? percent(number) : number;
    }

    /**
     * @return the fraction digits (capped at {@value #MAX_STEP_DIGITS}) needed to represent {@code step} exactly, as
     * it will be displayed (×100 for a percentage); 0 if {@code step} is not a positive, finite number
     */
    private static int stepDigits(double step, boolean percent) {
        final double magnitude = Math.abs(percent ? step * 100 : step);
        if (!(magnitude > 0) || Double.isInfinite(magnitude)) {
            return 0;
        }
        for (int digits = 0; digits <= MAX_STEP_DIGITS; digits++) {
            final double scaled = magnitude * Math.pow(10, digits);
            if (Math.abs(scaled - Math.rint(scaled)) < TOLERANCE * Math.max(1, scaled)) {
                return digits;
            }
        }
        return MAX_STEP_DIGITS;
    }

    private static NumberFormat numberFormat(int maxFractionDigits) {
        final NumberFormat format = NumberFormat.getNumberInstance(StauLocale.current());
        format.setMinimumFractionDigits(0);
        format.setMaximumFractionDigits(maxFractionDigits);
        return format;
    }
}
