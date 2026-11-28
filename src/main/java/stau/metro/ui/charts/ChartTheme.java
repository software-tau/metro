package stau.metro.ui.charts;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;

import java.awt.*;
import java.util.Map;

import static stau.metro.ui.charts.SpecSupport.map;

/**
 * Colours and font of the charts for the current IDE theme.
 */
public final class ChartTheme {

    private static final JBColor INSIDE = new JBColor(0x6B8BA4, 0x6F8FA8);
    private static final JBColor WARNING = new JBColor(0xE0A030, 0xE0A030);
    // The amber of the bars has 2.2:1 against the light background: darker for the text and lines of a limit, which
    // need 4.5:1 as small text (5.2:1 on white, 4.9:1 on #F7F8FA)
    private static final JBColor WARNING_LINE = new JBColor(0x946200, 0xE0A030);
    private static final JBColor ERROR = new JBColor(0xD04040, 0xDB5C5C);
    private static final JBColor AXIS = new JBColor(0xC9CCD6, 0x6F737A);
    private static final JBColor GRID = new JBColor(0xEBECF0, 0x43454A);
    private static final JBColor TOOLTIP = new JBColor(0xFFFFFF, 0x3C3F41);
    private static final int TEXT_SIZE = 12;
    // The tones of the map, from the lowest to the highest value: the hue of "inside", with a luminance that goes
    // away from the background as the value grows
    private static final JBColor[] TONES = {
            new JBColor(0x91B1CC, 0x4F7191),
            new JBColor(0x7297B8, 0x668AAC),
            new JBColor(0x547EA2, 0x7FA3C5),
            new JBColor(0x38658C, 0x9BBCDA),
            new JBColor(0x1C4C75, 0xBCD6EE)};
    private static final JBColor NO_VALUE = new JBColor(0xA4A8AF, 0x60636A);

    private ChartTheme() {
    }

    /**
     * @return the colour of a zone; values without thresholds use the colour of "inside"
     */
    public static @NotNull Color color(@NotNull Severity zone) {
        return switch (zone) {
            case WARNING -> WARNING;
            case ERROR -> ERROR;
            case OK, NONE -> INSIDE;
        };
    }

    /**
     * @return the colour of a rectangle of the map; the zones are the colours of {@link #color(Severity)}
     */
    static @NotNull Color color(@NotNull MapFill fill) {
        return switch (fill) {
            case NO_VALUE -> NO_VALUE;
            case INSIDE -> color(Severity.OK);
            case WARNING -> color(Severity.WARNING);
            case ERROR -> color(Severity.ERROR);
            case Q1 -> TONES[0];
            case Q2 -> TONES[1];
            case Q3 -> TONES[2];
            case Q4 -> TONES[3];
            case Q5 -> TONES[4];
        };
    }

    /**
     * @return black or white, whichever has more contrast with the fill
     */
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

    public static @NotNull Color limitColor(@NotNull Limit limit) {
        return limit.level() == ThresholdLevel.WARNING ? WARNING_LINE : ERROR;
    }

    /**
     * @return "#RRGGBB" of the colour in the current theme
     */
    public static @NotNull String hex(@NotNull Color color) {
        return String.format("#%06X", color.getRGB() & 0xFFFFFF);
    }

    static @NotNull String zoneHex(@NotNull Severity zone) {
        return hex(color(zone));
    }

    static @NotNull String background() {
        return hex(UIUtil.getPanelBackground());
    }

    static @NotNull String foreground() {
        return hex(UIUtil.getLabelForeground());
    }

    static @NotNull String fontFamily() {
        return JBFont.label().getFamily();
    }

    /**
     * @return the lets-plot theme: IDE background, text colour and font, light grid and the legend at the bottom
     */
    static @NotNull Map<String, Object> letsPlotTheme() {
        final String background = background();
        final String foreground = foreground();
        final String axis = hex(AXIS);
        return map(
                "name", "minimal2",
                "legend_position", "bottom",
                "plot_background", map("fill", background, "color", background),
                "panel_background", map("fill", background, "color", background),
                "legend_background", map("fill", background, "color", background),
                "legend_key", map("fill", background, "color", background),
                "text", map("color", foreground, "family", fontFamily(), "size", TEXT_SIZE),
                "axis_text", map("color", foreground),
                "axis_title", map("color", foreground),
                "legend_text", map("color", foreground),
                "axis_line", map("color", axis),
                "axis_ticks", map("color", axis),
                "panel_grid", map("color", hex(GRID), "size", 0.5),
                "panel_grid_minor", map("blank", true),
                "tooltip", map("fill", hex(TOOLTIP), "color", axis),
                "tooltip_text", map("color", foreground),
                "axis_tooltip", map("blank", true));
    }
}
