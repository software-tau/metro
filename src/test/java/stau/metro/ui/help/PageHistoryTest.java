package stau.metro.ui.help;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PageHistoryTest {

    private final PageHistory<String> history = new PageHistory<>();

    @Test
    public void aWindowThatShowedOnePageHasNowhereToGo() {
        assertFalse(history.canGoBack());
        assertFalse(history.canGoForward());
    }

    @Test
    public void backAndForwardGoThroughThePagesInTheOrderTheyWereShown() {
        history.leave("a");
        history.leave("b");

        assertEquals("b", history.goBack("c"));
        assertEquals("a", history.goBack("b"));
        assertFalse(history.canGoBack());

        assertEquals("b", history.goForward("a"));
        assertEquals("c", history.goForward("b"));
        assertFalse(history.canGoForward());
        assertTrue(history.canGoBack());
    }

    // A page comes back as it was given when the reader left it, the last time
    @Test
    public void aPageComesBackAsTheReaderLeftItLast() {
        history.leave("a, at its start");

        assertEquals("a, at its start", history.goBack("b"));
        assertEquals("b", history.goForward("a, at its end"));

        assertEquals("a, at its end", history.goBack("b"));
    }

    @Test
    public void aPageOpenedAfterGoingBackDropsTheOnesForward() {
        history.leave("a");
        history.leave("b");
        history.goBack("c");

        history.leave("b");

        assertFalse(history.canGoForward());
        assertEquals("b", history.goBack("d"));
        assertEquals("a", history.goBack("b"));
    }
}
