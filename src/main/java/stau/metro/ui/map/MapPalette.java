package stau.metro.ui.map;

import com.intellij.ui.JBColor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.thresholds.Severity;
import stau.metro.ui.ChartColors;

import java.awt.Color;

/// The colors of the rectangles of the map in the current theme. What is beyond a threshold has the colors of the
/// charts. What is not is most of a map, so it is softer than in the charts, for the problems to stand out. The steps
/// of a scale are of one hue, and go away from the background as the value grows. What has no value is not filled, only
/// outlined, so that it is not taken for a low value.
final class MapPalette {

    private static final JBColor INSIDE = new JBColor(0xC3CDD7, 0x4A5866);
    private static final JBColor[] STEPS = {
            new JBColor(0x91B1CC, 0x4F7191),
            new JBColor(0x7297B8, 0x668AAC),
            new JBColor(0x547EA2, 0x7FA3C5),
            new JBColor(0x38658C, 0x9BBCDA),
            new JBColor(0x1C4C75, 0xBCD6EE)};
    private static final JBColor NO_VALUE = new JBColor(0xEFF0F3, 0x34363A);
    private static final JBColor NO_VALUE_OUTLINE = new JBColor(0xB8BBC2, 0x5A5D63);

    private MapPalette() {
    }

    static @NotNull Color color(@NotNull MapFill fill) {
        return switch (fill) {
            case NO_VALUE -> NO_VALUE;
            case INSIDE -> INSIDE;
            case WARNING -> ChartColors.zone(Severity.WARNING);
            case ERROR -> ChartColors.zone(Severity.ERROR);
            case STEP_1 -> STEPS[0];
            case STEP_2 -> STEPS[1];
            case STEP_3 -> STEPS[2];
            case STEP_4 -> STEPS[3];
            case STEP_5 -> STEPS[4];
        };
    }

    /// @return the color of the line around a rectangle of the fill, null for one without a line
    static @Nullable Color outline(@NotNull MapFill fill) {
        return fill == MapFill.NO_VALUE ? NO_VALUE_OUTLINE : null;
    }

    /// @return black or white, whichever has more contrast with the fill
    static @NotNull Color textOn(@NotNull Color fill) {
        final double luminance = luminance(fill);
        // contrast with black: (L + 0.05) / 0.05; with white: 1.05 / (L + 0.05)
        return (luminance + 0.05) * (luminance + 0.05) >= 0.05 * 1.05 ? Color.BLACK : Color.WHITE;
    }

    /// The relative luminance of WCAG 2
    private static double luminance(Color color) {
        final double[] weights = {0.2126, 0.7152, 0.0722};
        final int[] channels = {color.getRed(), color.getGreen(), color.getBlue()};
        double result = 0;
        for (int i = 0; i < 3; i++) {
            final double channel = channels[i] / 255.0;
            result += weights[i] * (channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4));
        }
        return result;
    }
}
