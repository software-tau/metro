package stau.metro.ui;

import org.junit.Test;
import stau.metro.testutil.Contrast;

import java.awt.Color;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class QuietColorTest {

    @Test
    public void blackOnWhiteHasTheUsualShareOfBoth() {
        assertEquals(new Color(102, 102, 102), QuietColor.of(Color.WHITE, Color.BLACK));
    }

    // Themes whose text is not black or white, where the usual share gives a gray that is hard to read
    @Test
    public void itCanBeReadInThemesWithASofterText() {
        assertReadable(Color.WHITE, new Color(51, 51, 51));
        assertReadable(new Color(238, 238, 238), new Color(51, 51, 51));
        assertReadable(new Color(0xFDF6E3), new Color(0x586E75));
        assertReadable(new Color(0x2B2B2B), new Color(0xBBBBBB));
        assertReadable(new Color(0x1E1F22), new Color(0xDFE1E5));
    }

    @Test
    public void itIsTheTextWhenNothingQuieterCanBeRead() {
        final Color text = new Color(150, 150, 150);
        assertEquals(text, QuietColor.of(Color.WHITE, text));
    }

    private static void assertReadable(Color background, Color text) {
        final Color quiet = QuietColor.of(background, text);
        assertTrue(quiet.toString(), Contrast.ratio(quiet, background) >= 4.5);
        assertTrue(quiet.toString(), Contrast.ratio(quiet, background) < Contrast.ratio(text, background));
    }
}
