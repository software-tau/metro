package stau.metro.ui.map;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Rectangle;

public class BarLayoutTest extends BasePlatformTestCase {

    private static Component box(int width, int height) {
        final JLabel box = new JLabel();
        box.setPreferredSize(new Dimension(width, height));
        return box;
    }

    private static JPanel bar(int width, Component left, Component middle, Component right) {
        final JPanel bar = new JPanel(new BarLayout(left, middle, right));
        for (Component component : new Component[]{left, middle, right}) {
            if (component != null) {
                bar.add(component);
            }
        }
        final JPanel parent = new JPanel(null);
        parent.add(bar);
        parent.setSize(width, 500);
        bar.setSize(width, bar.getPreferredSize().height);
        bar.doLayout();
        return bar;
    }

    public void testInAWideBarTheThreeAreInOneRow() {
        final Component left = box(200, 30);
        final Component middle = box(300, 20);
        final Component right = box(50, 24);
        final JPanel bar = bar(900, left, middle, right);
        assertEquals(30, bar.getHeight());
        assertEquals(new Rectangle(0, 0, 200, 30), left.getBounds());
        assertEquals(212, middle.getX());
        assertEquals(5, middle.getY());
        assertEquals(new Rectangle(850, 3, 50, 24), right.getBounds());
    }

    public void testInANarrowBarTheMiddleGoesBelow() {
        final Component left = box(200, 30);
        final Component middle = box(300, 20);
        final Component right = box(50, 24);
        final JPanel bar = bar(320, left, middle, right);
        assertEquals(50, bar.getHeight());
        assertEquals(new Rectangle(0, 30, 320, 20), middle.getBounds());
        assertEquals(270, right.getX());
    }

    public void testAnEmptyMiddleTakesNoRow() {
        final JPanel bar = bar(100, box(80, 30), box(0, 0), box(50, 24));
        assertEquals(30, bar.getHeight());
    }

    public void testWithoutALeftTheMiddleStartsTheRow() {
        final Component middle = box(300, 20);
        final Component right = box(200, 24);
        bar(900, null, middle, right);
        assertEquals(0, middle.getX());
        assertEquals(688, middle.getWidth());
    }
}
