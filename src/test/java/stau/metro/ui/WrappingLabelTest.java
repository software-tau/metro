package stau.metro.ui;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;

/// A sentence that does not fit on one line wraps to the width of its label instead of setting the minimum width of
/// its window: the threshold preview without a run and the lines above the charts.
public class WrappingLabelTest extends BasePlatformTestCase {

    private static final String SENTENCE = "No results to preview on: calculate metrics and edit the thresholds from"
            + " the results to see how many elements they flag.";

    public void testItAsksForTheWidthOfItsLongestWordOnly() {
        final WrappingLabel label = new WrappingLabel(SENTENCE, true);
        final int oneLine = new JLabel(SENTENCE).getPreferredSize().width;
        final int longestWord = new JLabel("thresholds").getPreferredSize().width;

        assertTrue(label.getMinimumSize().width + " < " + oneLine, label.getMinimumSize().width < oneLine / 4);
        assertTrue(label.getMinimumSize().width + " >= " + longestWord, label.getMinimumSize().width >= longestWord);
        assertEquals(label.getMinimumSize().width, label.getPreferredSize().width);
        assertEquals(SENTENCE, label.getPlainText());
    }

    /// In a column of lines, as above the charts, the label is laid out again at the height of its lines once its
    /// width is known
    public void testInAColumnTheLabelTakesTheHeightOfItsLines() {
        final JPanel column = new JPanel();
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        final WrappingLabel label = new WrappingLabel(SENTENCE, false);
        column.add(label);
        final int oneLine = label.getPreferredSize().height;
        column.setSize(new JLabel(SENTENCE).getPreferredSize().width / 3, 400);
        // the first layout gives the width; the label asks for a second one (its revalidate, which here, outside a
        // window, only reaches the column by hand), which takes its lines
        column.doLayout();
        column.invalidate();
        column.doLayout();

        assertTrue(label.getHeight() + " > 2 x " + oneLine, label.getHeight() > 2 * oneLine);
    }

    public void testANarrowLabelIsTallerByItsLines() {
        final WrappingLabel label = new WrappingLabel(SENTENCE, false);
        label.setSize(new JLabel(SENTENCE).getPreferredSize().width + 20, 100);
        final int wide = label.getPreferredSize().height;
        label.setSize(new JLabel(SENTENCE).getPreferredSize().width / 3, 100);
        final int narrow = label.getPreferredSize().height;

        assertTrue(narrow + " > 2 x " + wide, narrow > 2 * wide);
        assertEquals(Integer.MAX_VALUE, label.getMaximumSize().width);
    }
}
