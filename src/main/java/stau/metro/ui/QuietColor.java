package stau.metro.ui;

import com.intellij.ui.ColorUtil;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;

/// The color of a text that is quieter than the main one of its row, but that is to be read too. The gray that the
/// platform gives to its hints has not enough contrast for that in some themes.
public final class QuietColor {

    /// How much of the color of the text it has, the rest being of the background.
    private static final double SHARE = 0.6;
    private static final double STEP = 0.05;
    /// The least contrast of a text, as WCAG asks for in its level AA.
    private static final double LEAST_CONTRAST = 4.5;

    private QuietColor() {
    }

    /// @return a color between both, nearer that of the text in the themes where the usual one would be hard to read;
    ///         the color of the text when nothing quieter can be read
    public static @NotNull Color of(@NotNull Color background, @NotNull Color text) {
        for (double share = SHARE; share < 1; share += STEP) {
            final Color quiet = ColorUtil.mix(background, text, share);
            if (ColorUtil.getContrast(quiet, background) >= LEAST_CONTRAST) {
                return quiet;
            }
        }
        return text;
    }
}
