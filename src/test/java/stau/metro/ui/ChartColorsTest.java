package stau.metro.ui;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.JBColor;
import stau.metro.thresholds.Severity;

import java.awt.Color;

public class ChartColorsTest extends BasePlatformTestCase {

    public void testHex() {
        assertEquals("#0A0B0C", ChartColors.hex(new Color(10, 11, 12)));
    }

    public void testTheZonesFollowTheTheme() {
        assertTrue(ChartColors.zone(Severity.WARNING) instanceof JBColor);
        assertEquals(ChartColors.zone(Severity.OK), ChartColors.zone(Severity.NONE));
        assertNotSame(ChartColors.zone(Severity.WARNING), ChartColors.zone(Severity.ERROR));
    }
}
