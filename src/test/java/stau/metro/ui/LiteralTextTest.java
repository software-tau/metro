package stau.metro.ui;

import junit.framework.TestCase;
import stau.metro.testutil.Tooltips;

import javax.swing.JLabel;
import java.util.List;

public class LiteralTextTest extends TestCase {

    private static final String IMAGE = "legacy <T> & co <img src='x.png'>";

    public void testTheHtmlShowsTheTextAsItIs() {
        for (String text : List.of("LAA 10.00% < warning 33.00%", "demo.Config.<init>(java.util.List<String>)", IMAGE,
                "<html>a <b>reason</b></html>", "a &lt; b")) {
            final String html = LiteralText.html(text);
            assertTrue(html, html.startsWith("<html>"));
            assertEquals(text, Tooltips.shown(html));
        }
        assertFalse(LiteralText.html(IMAGE), LiteralText.html(IMAGE).contains("<img"));
    }

    public void testEachTextIsALine() {
        assertEquals("<html>a &lt; b<br>c</html>", LiteralText.html(List.of("a < b", "c")));
        assertEquals("a < b\nc", Tooltips.shown(LiteralText.html(List.of("a < b", "c"))));
    }

    // A screen reader reads the description, or the tooltip when there is none: with its tags and its entities
    public void testAComponentIsDescribedWithThePlainText() {
        final JLabel label = new JLabel();
        LiteralText.setToolTip(label, "a < b");
        assertEquals("<html>a &lt; b</html>", label.getToolTipText());
        assertEquals("a < b", label.getAccessibleContext().getAccessibleDescription());

        LiteralText.setToolTip(label, List.of("a < b", IMAGE));
        assertEquals("a < b\n" + IMAGE, Tooltips.shown(label.getToolTipText()));
        assertEquals("a < b; " + IMAGE, label.getAccessibleContext().getAccessibleDescription());
    }

    // The renderers are the same component for every cell
    public void testAComponentLosesTheTooltipAndTheDescriptionOfTheTextBefore() {
        final JLabel label = new JLabel();
        LiteralText.setToolTip(label, "a < b");
        LiteralText.setToolTip(label, (String) null);
        assertNull(label.getToolTipText());
        assertNull(label.getAccessibleContext().getAccessibleDescription());

        LiteralText.setToolTip(label, "a < b");
        LiteralText.setToolTip(label, List.of());
        assertNull(label.getToolTipText());
        assertNull(label.getAccessibleContext().getAccessibleDescription());
    }
}
