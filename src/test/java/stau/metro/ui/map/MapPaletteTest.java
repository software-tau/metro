package stau.metro.ui.map;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.JBColor;
import stau.metro.thresholds.Severity;
import stau.metro.ui.ChartColors;

import java.awt.Color;
import java.util.HashSet;
import java.util.Set;

public class MapPaletteTest extends BasePlatformTestCase {

    private static final MapFill[] TONES =
            {MapFill.STEP_1, MapFill.STEP_2, MapFill.STEP_3, MapFill.STEP_4, MapFill.STEP_5};

    private static int rgb(Color color) {
        return color.getRGB() & 0xFFFFFF;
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
        return (luminance(background) + 0.05) / (luminance(rgb(color)) + 0.05);
    }

    public void testWhatIsBeyondAThresholdHasTheColorsOfTheCharts() {
        assertEquals(ChartColors.zone(Severity.WARNING), MapPalette.color(MapFill.WARNING));
        assertEquals(ChartColors.zone(Severity.ERROR), MapPalette.color(MapFill.ERROR));
    }

    public void testOnlyWhatHasNoValueHasAnOutline() {
        for (MapFill fill : MapFill.values()) {
            assertEquals(fill.name(), fill == MapFill.NO_VALUE, MapPalette.outline(fill) != null);
        }
    }

    public void testTheTonesOfTheMapGrowWithTheValue() {
        final boolean bright = JBColor.isBright();
        try {
            JBColor.setDark(false);
            for (int i = 1; i < TONES.length; i++) {
                assertTrue(TONES[i] + " is darker", luminance(rgb(MapPalette.color(TONES[i])))
                        < luminance(rgb(MapPalette.color(TONES[i - 1]))));
            }
            JBColor.setDark(true);
            for (int i = 1; i < TONES.length; i++) {
                assertTrue(TONES[i] + " is lighter", luminance(rgb(MapPalette.color(TONES[i])))
                        > luminance(rgb(MapPalette.color(TONES[i - 1]))));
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
                final Set<Integer> colors = new HashSet<>();
                for (MapFill fill : MapFill.values()) {
                    colors.add(rgb(MapPalette.color(fill)));
                }
                assertEquals("dark " + dark, MapFill.values().length, colors.size());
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
                    final Color color = MapPalette.color(fill);
                    final double ratio = contrast(MapPalette.textOn(color), rgb(color));
                    final double contrast = Math.max(ratio, 1 / ratio);
                    assertTrue(fill + " dark " + dark + ": " + contrast, contrast >= 4.5);
                }
            }
        } finally {
            JBColor.setDark(!bright);
        }
    }
}
