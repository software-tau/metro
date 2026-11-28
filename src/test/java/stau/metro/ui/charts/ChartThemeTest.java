package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.JBColor;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import java.awt.*;
import java.util.Map;

public class ChartThemeTest extends BasePlatformTestCase {

    public void testHex() {
        assertEquals("#0A0B0C", ChartTheme.hex(new Color(10, 11, 12)));
    }

    public void testZoneColoursAreThemeAware() {
        assertTrue(ChartTheme.color(Severity.WARNING) instanceof JBColor);
        assertEquals(ChartTheme.color(Severity.OK), ChartTheme.color(Severity.NONE));
        assertNotSame(ChartTheme.color(Severity.WARNING), ChartTheme.color(Severity.ERROR));
    }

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
                final double contrast = contrast(ChartTheme.limitColor(warning), background);
                assertTrue(Integer.toHexString(background) + ": " + contrast, contrast >= 4.5);
            }
            JBColor.setDark(true);
            assertEquals(0xE0A030, ChartTheme.limitColor(warning).getRGB() & 0xFFFFFF);
            assertEquals(0xE0A030, ChartTheme.color(Severity.WARNING).getRGB() & 0xFFFFFF);
        } finally {
            JBColor.setDark(!bright);
        }
    }

    public void testTheZonesOfTheMapAreTheColoursOfTheOtherCharts() {
        assertEquals(ChartTheme.color(Severity.OK), ChartTheme.color(MapFill.INSIDE));
        assertEquals(ChartTheme.color(Severity.WARNING), ChartTheme.color(MapFill.WARNING));
        assertEquals(ChartTheme.color(Severity.ERROR), ChartTheme.color(MapFill.ERROR));
    }

    private static final MapFill[] TONES = {MapFill.Q1, MapFill.Q2, MapFill.Q3, MapFill.Q4, MapFill.Q5};

    private static int rgb(Color color) {
        return color.getRGB() & 0xFFFFFF;
    }

    public void testTheTonesOfTheMapGrowWithTheValue() {
        final boolean bright = JBColor.isBright();
        try {
            JBColor.setDark(false);
            for (int i = 1; i < TONES.length; i++) {
                assertTrue(TONES[i] + " is darker", luminance(rgb(ChartTheme.color(TONES[i])))
                        < luminance(rgb(ChartTheme.color(TONES[i - 1]))));
            }
            JBColor.setDark(true);
            for (int i = 1; i < TONES.length; i++) {
                assertTrue(TONES[i] + " is lighter", luminance(rgb(ChartTheme.color(TONES[i])))
                        > luminance(rgb(ChartTheme.color(TONES[i - 1]))));
            }
        } finally {
            JBColor.setDark(!bright);
        }
    }

    public void testTheFillsOfTheMapAreAllDifferent() {
        final boolean bright = JBColor.isBright();
        try {
            for (boolean dark : new boolean[]{false, true}) {
                JBColor.setDark(dark);
                final java.util.Set<Integer> colours = new java.util.HashSet<>();
                for (MapFill fill : MapFill.values()) {
                    colours.add(rgb(ChartTheme.color(fill)));
                }
                assertEquals("dark " + dark, MapFill.values().length, colours.size());
            }
        } finally {
            JBColor.setDark(!bright);
        }
    }

    public void testTextOnAFillIsReadable() {
        final boolean bright = JBColor.isBright();
        try {
            for (boolean dark : new boolean[]{false, true}) {
                JBColor.setDark(dark);
                for (MapFill fill : MapFill.values()) {
                    final Color colour = ChartTheme.color(fill);
                    final double ratio = contrast(ChartTheme.textOn(colour), rgb(colour));
                    final double contrast = Math.max(ratio, 1 / ratio);
                    assertTrue(fill + " dark " + dark + ": " + contrast, contrast >= 4.5);
                }
            }
        } finally {
            JBColor.setDark(!bright);
        }
    }
}
