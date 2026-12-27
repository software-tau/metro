package stau.metro.ui;

import com.intellij.ui.JBColor;
import org.jetbrains.annotations.NotNull;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;

import java.awt.Color;

/// The colors that say how a value is against its thresholds, the same in the charts, the map, the Summary and the bars
/// of the current file, and their text for an SVG or a chart specification. Whoever paints with them also says it in
/// another way, as not everyone tells one from another.
public final class ChartColors {

    private static final JBColor INSIDE = new JBColor(0x6B8BA4, 0x6F8FA8);
    private static final JBColor WARNING = new JBColor(0xE0A030, 0xE0A030);
    // The amber of the bars has 2.2:1 against the light background: darker for the text and lines of a limit, which
    // need 4.5:1 as small text (5.2:1 on white, 4.9:1 on #F7F8FA)
    private static final JBColor WARNING_LINE = new JBColor(0x946200, 0xE0A030);
    private static final JBColor ERROR = new JBColor(0xD04040, 0xDB5C5C);

    private ChartColors() {
    }

    /// @return the color of a zone; values without thresholds use the color of "inside"
    public static @NotNull Color zone(@NotNull Severity zone) {
        return switch (zone) {
            case WARNING -> WARNING;
            case ERROR -> ERROR;
            case OK, NONE -> INSIDE;
        };
    }

    /// @return the color of the line of a threshold and of its text
    public static @NotNull Color limit(@NotNull Limit limit) {
        return limit.level() == ThresholdLevel.WARNING ? WARNING_LINE : ERROR;
    }

    /// @return "#RRGGBB" of the color in the current theme
    public static @NotNull String hex(@NotNull Color color) {
        return String.format("#%06X", color.getRGB() & 0xFFFFFF);
    }
}
