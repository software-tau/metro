package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.border.EmptyBorder;
import java.awt.Component;
import java.awt.Dimension;

/// The counts of the Summary and its filters share a line when both fit, as it is one more row for the hot spots.
public class SideBySideTest extends BasePlatformTestCase {

    private static WrappingRow row(int... widths) {
        final WrappingRow row = new WrappingRow();
        for (final int width : widths) {
            row.add(Box.createRigidArea(new Dimension(width, 20)));
        }
        return row;
    }

    private static SideBySide laidOut(WrappingRow first, WrappingRow second, int width) {
        final SideBySide both = new SideBySide(first, second);
        both.setSize(width, 100);
        both.doLayout();
        return both;
    }

    private static int middle(JComponent row) {
        final Component component = row.getComponent(0);
        row.doLayout();
        return row.getY() + component.getY() + component.getHeight() / 2;
    }

    public void testBothAreInOneLineWhenTheyFit() {
        final WrappingRow counts = row(100, 100);
        final WrappingRow filters = row(80, 80);
        final int needed = counts.unwrappedWidth() + filters.unwrappedWidth();

        SideBySide both = laidOut(counts, filters, needed);
        assertEquals(1, both.countRows());
        final int oneLine = both.getPreferredSize().height;
        assertEquals("the filters go up to the end", needed, filters.getX() + filters.getWidth());

        both = laidOut(counts, filters, needed - 1);
        assertEquals(2, both.countRows());
        assertEquals(0, filters.getX());
        assertTrue(both.getPreferredSize().height > oneLine);
    }

    public void testANarrowWindowWrapsEach() {
        assertEquals(4, laidOut(row(100, 100), row(100, 100), 130).countRows());
    }

    public void testTheTextsOfBothAreAtTheSameHeight() {
        final WrappingRow counts = row(100);
        counts.setBorder(new EmptyBorder(6, 8, 2, 8));
        final WrappingRow filters = row(100);
        filters.setBorder(new EmptyBorder(2, 4, 4, 0));
        laidOut(counts, filters, 600);
        assertEquals(middle(counts), middle(filters));
    }

    // Without hot spots there are no filters
    public void testAHiddenRowTakesNoPlace() {
        final WrappingRow filters = row(100);
        filters.setVisible(false);
        final SideBySide both = laidOut(row(100), filters, 600);
        assertEquals(1, both.countRows());
        assertEquals(laidOut(row(100), row(100), 600).getPreferredSize().height, both.getPreferredSize().height);
    }
}
