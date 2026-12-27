package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.JBColor;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.ChartColors;

import java.awt.*;
import java.util.Map;

public class ChartThemeTest extends BasePlatformTestCase {

    @SuppressWarnings("unchecked")
    public void testLetsPlotThemeUsesTheIdeColoursAndFont() {
        final Map<String, Object> theme = ChartTheme.letsPlotTheme();

        assertEquals(ChartTheme.background(), ((Map<String, Object>) theme.get("plot_background")).get("fill"));
        final Map<String, Object> text = (Map<String, Object>) theme.get("text");
        assertEquals(ChartTheme.foreground(), text.get("color"));
        assertEquals(ChartTheme.fontFamily(), text.get("family"));
        assertEquals("bottom", theme.get("legend_position"));
    }

    private static double luminance(int rgb) {
        double result = 0;
        final double[] weights = {0.2126, 0.7152, 0.0722};
        for (int i = 0; i < 3; i++) {
            final double channel = ((rgb >> (16 - 8 * i)) & 0xFF) / 255.0;
            result += weights[i] * (channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4));
        }
        return result;
    }

    private static double contrast(Color color, int background) {
        return (luminance(background) + 0.05) / (luminance(color.getRGB() & 0xFFFFFF) + 0.05);
    }

    // G-12, R2-10: the label of a limit is small text, which needs 4.5:1 against the light backgrounds (white and the
    // panel grey #F7F8FA); the dark theme keeps its amber
    public void testTheWarningLimitIsReadableInTheLightTheme() {
        final Limit warning = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE);
        final boolean bright = JBColor.isBright();
        try {
            JBColor.setDark(false);
            for (int background : new int[]{0xFFFFFF, 0xF7F8FA}) {
                final double contrast = contrast(ChartColors.limit(warning), background);
                assertTrue(Integer.toHexString(background) + ": " + contrast, contrast >= 4.5);
            }
            JBColor.setDark(true);
            assertEquals(0xE0A030, ChartColors.limit(warning).getRGB() & 0xFFFFFF);
            assertEquals(0xE0A030, ChartColors.zone(Severity.WARNING).getRGB() & 0xFFFFFF);
        } finally {
            JBColor.setDark(!bright);
        }
    }

    private static int rgb(Color color) {
        return color.getRGB() & 0xFFFFFF;
    }
}
