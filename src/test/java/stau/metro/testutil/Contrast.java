package stau.metro.testutil;

import java.awt.Color;

/// The contrast between two colors, as WCAG measures it: 4.5 for a text that can be read, 3 for an icon.
public final class Contrast {

    private Contrast() {
    }

    /// The ratio, from 1 to 21, whichever is the lighter one.
    public static double ratio(Color first, Color second) {
        final double a = luminance(first);
        final double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
    }

    private static double linear(int channel) {
        final double c = channel / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
