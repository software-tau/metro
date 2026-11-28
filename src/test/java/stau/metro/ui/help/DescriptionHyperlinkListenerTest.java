package stau.metro.ui.help;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import javax.swing.event.HyperlinkEvent;

public class DescriptionHyperlinkListenerTest extends BasePlatformTestCase {

    // U16: a malformed link of the catalog is logged as a warning, not reported as an IDE error
    public void testMalformedLinkIsOnlyLogged() {
        new DescriptionHyperlinkListener().hyperlinkUpdate(
                new HyperlinkEvent(this, HyperlinkEvent.EventType.ACTIVATED, null, "not a link"));
    }
}
