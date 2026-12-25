package stau.metro.ui.help;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;

import javax.accessibility.AccessibleHyperlink;
import javax.accessibility.AccessibleHypertext;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.Highlighter;
import java.util.ArrayList;
import java.util.List;

/// The links of a help followed without a mouse: with the keyboard and by a screen reader.
public class HelpEditorPaneTest extends BasePlatformTestCase {

    private static final Metric LINES = MethodMetrics.LINES_OF_CODE;
    private static final Metric CYCLOMATIC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final String WEB = "https://example.com/metrics";

    private HelpEditorPane pane;
    private final List<String> followed = new ArrayList<>();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        pane = new HelpEditorPane();
        HelpPane.configureWithMargin(pane);
        HelpPane.show("<html><body><h2>Title</h2><p>See <a href=\"metric:" + LINES.getId() + "\">Lines</a> and "
                + "<a href=\"metric:" + CYCLOMATIC.getId() + "\">Cyclomatic</a>.</p><p>From <a href=\"" + WEB
                + "\">the web</a>. The end.</p></body></html>", pane);
        pane.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
                followed.add(event.getDescription());
            }
        });
    }

    private boolean press(String key) {
        return PressedKey.in(pane, key);
    }

    // The text with a frame around it, that of the link the caret is at; null without one
    private String framed() throws Exception {
        final Highlighter.Highlight[] highlights = pane.getHighlighter().getHighlights();
        assertTrue(highlights.length + " frames", highlights.length <= 1);
        return highlights.length == 0 ? null : pane.getDocument().getText(highlights[0].getStartOffset(),
                highlights[0].getEndOffset() - highlights[0].getStartOffset());
    }

    public void testTabGoesFromLinkToLinkAndThenOutOfThePane() throws Exception {
        assertNull(framed());

        assertTrue(press("TAB"));
        assertEquals("Lines", framed());
        assertTrue(press("TAB"));
        assertEquals("Cyclomatic", framed());
        assertTrue(press("TAB"));
        assertEquals("the web", framed());

        assertFalse(press("TAB"));
        assertEquals("the web", framed());
    }

    public void testShiftTabGoesBackFromLinkToLinkAndThenOutOfThePane() throws Exception {
        pane.setCaretPosition(pane.getDocument().getLength());

        assertTrue(press("shift TAB"));
        assertEquals("the web", framed());
        assertTrue(press("shift TAB"));
        assertEquals("Cyclomatic", framed());
        assertTrue(press("shift TAB"));
        assertEquals("Lines", framed());

        assertFalse(press("shift TAB"));
    }

    public void testEnterAndSpaceFollowTheLinkTheCaretIsAt() {
        press("TAB");
        assertTrue(press("ENTER"));
        press("TAB");
        assertTrue(press("SPACE"));
        press("TAB");
        assertTrue(press("ENTER"));

        assertEquals(List.of("metric:" + LINES.getId(), "metric:" + CYCLOMATIC.getId(), WEB), followed);
    }

    // Enter is then for the default button of the window
    public void testAtNoLinkEnterAndSpaceAreNotTaken() {
        assertFalse(press("ENTER"));
        assertFalse(press("SPACE"));

        press("TAB");
        pane.moveCaretPosition(pane.getCaretPosition() + 2);
        assertFalse(press("ENTER"));

        assertEmpty(followed);
    }

    public void testAPaneWithoutLinksTakesNoKey() throws Exception {
        press("TAB");

        HelpPane.show("<html><body><p>No links</p></body></html>", pane);

        assertNull(framed());
        assertFalse(press("TAB"));
        assertFalse(press("shift TAB"));
        assertFalse(press("ENTER"));
    }

    // Swing gives the accessible links of a pane, but only runs those with a URL: one to a metric has none
    public void testAScreenReaderHasTheNameAndTheActionOfEveryLink() {
        final AccessibleHypertext text = (AccessibleHypertext) pane.getAccessibleContext().getAccessibleText();
        assertEquals(3, text.getLinkCount());
        final List<String> names = new ArrayList<>();
        final List<Object> targets = new ArrayList<>();
        for (int index = 0; index < text.getLinkCount(); index++) {
            final AccessibleHyperlink link = text.getLink(index);
            names.add(link.getAccessibleActionDescription(0));
            targets.add(link.getAccessibleActionObject(0));
            assertEquals(1, link.getAccessibleActionCount());
            assertEquals(index, text.getLinkIndex(link.getStartIndex()));
            assertTrue(link.doAccessibleAction(0));
            assertFalse(link.doAccessibleAction(1));
        }

        assertEquals(List.of("Lines", "Cyclomatic", "the web"), names);
        assertEquals(List.of("metric:" + LINES.getId(), "metric:" + CYCLOMATIC.getId(), WEB), targets);
        assertEquals(targets, followed);
        assertNull(text.getLink(3));
    }

    // A link of the text shown before does nothing
    public void testALinkOfAnEarlierTextIsNotFollowed() {
        final AccessibleHyperlink link =
                ((AccessibleHypertext) pane.getAccessibleContext().getAccessibleText()).getLink(0);

        HelpPane.show("<html><body><p>Another text</p></body></html>", pane);

        assertFalse(link.isValid());
        assertFalse(link.doAccessibleAction(0));
        assertEmpty(followed);
    }

    public void testThePaneHasOneAccessibleContext() {
        assertSame(pane.getAccessibleContext(), pane.getAccessibleContext());
    }
}
