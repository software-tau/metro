package stau.metro.ui.charts;

import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.thresholds.Severity;
import stau.metro.ui.ChartColors;

import java.awt.*;
import java.util.Map;

import static stau.metro.ui.ChartColors.hex;
import static stau.metro.ui.charts.SpecSupport.map;

/**
 * Colors and font of the lets-plot charts for the current IDE theme; those of the zones are {@link ChartColors}.
 */
public final class ChartTheme {

    private static final JBColor AXIS = new JBColor(0xC9CCD6, 0x6F737A);
    private static final JBColor GRID = new JBColor(0xDFE1E5, 0x43454A);
    private static final JBColor TOOLTIP = new JBColor(0xFFFFFF, 0x3C3F41);
    private static final int TEXT_SIZE = 12;

    private ChartTheme() {
    }

    static @NotNull String zoneHex(@NotNull Severity zone) {
        return hex(ChartColors.zone(zone));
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
                "axis_title", map("color", foreground, "size", TEXT_SIZE),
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
