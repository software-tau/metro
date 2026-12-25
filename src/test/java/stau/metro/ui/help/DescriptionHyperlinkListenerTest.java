package stau.metro.ui.help;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;

import javax.swing.event.HyperlinkEvent;
import java.util.ArrayList;
import java.util.List;

public class DescriptionHyperlinkListenerTest extends BasePlatformTestCase {

    private final List<Metric> shown = new ArrayList<>();

    private void activate(String target) {
        new DescriptionHyperlinkListener(shown::add).hyperlinkUpdate(
                new HyperlinkEvent(this, HyperlinkEvent.EventType.ACTIVATED, null, target));
    }

    // U16: a malformed link of the catalog is logged as a warning, not reported as an IDE error
    public void testMalformedLinkIsOnlyLogged() {
        activate("not a link");

        assertEmpty(shown);
    }

    public void testALinkToAMetricIsGivenToWhoeverShowsTheDescription() {
        activate("metric:" + MethodMetrics.LINES_OF_CODE.getId());

        assertEquals(List.of(MethodMetrics.LINES_OF_CODE), shown);
    }

    // As a Kotlin metric while the Kotlin plugin is disabled: nothing happens, and it is no error of the IDE
    public void testALinkToAMetricThatIsNotRegisteredDoesNothing() {
        activate("metric:no.such.metric");
        activate("metric:");

        assertEmpty(shown);
    }

    public void testALinkIsOnlyFollowedWhenActivated() {
        new DescriptionHyperlinkListener(shown::add).hyperlinkUpdate(new HyperlinkEvent(this,
                HyperlinkEvent.EventType.ENTERED, null, "metric:" + MethodMetrics.LINES_OF_CODE.getId()));

        assertEmpty(shown);
    }

    // Neither a web link nor one to a metric: logged, and no metric is shown
    public void testALinkOfAnotherSchemeShowsNoMetric() {
        activate("ftp://example.com/metrics");

        assertEmpty(shown);
    }
}
