package stau.metro.ui.help;

import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.help.MetricLinks;

import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.function.Consumer;

/// Follows the links of a metric description: a web link opens in the browser, and a link to another metric
/// (`metric:class.dependencies`, see [MetricLinks]) is given to whoever shows the description. A link to a metric
/// that is not registered does nothing. A link of the catalog that is malformed, or is neither of the two, is logged as
/// a warning: it is data of the catalog, not a failure of the IDE.
public class DescriptionHyperlinkListener implements HyperlinkListener {

    private static final Logger LOG = Logger.getInstance(DescriptionHyperlinkListener.class);

    private final Consumer<Metric> showMetric;

    /// @param showMetric shows the help of the metric that a link names
    public DescriptionHyperlinkListener(@NotNull final Consumer<Metric> showMetric) {
        this.showMetric = showMetric;
    }

    @Override
    public void hyperlinkUpdate(final HyperlinkEvent event) {
        if (event.getEventType() != HyperlinkEvent.EventType.ACTIVATED) {
            return;
        }
        final String target = event.getURL() != null ? event.getURL().toString() : event.getDescription();
        if (target == null) {
            LOG.warn("Link without a target in a metric description");
            return;
        }
        if (MetricLinks.metricId(target) != null) {
            final Metric metric = MetricLinks.target(target);
            if (metric == null) {
                // As a Kotlin metric while the Kotlin plugin is disabled
                LOG.debug("No metric for the link of a metric description: " + target);
            } else {
                showMetric.accept(metric);
            }
            return;
        }
        try {
            final URI uri = new URI(target);
            final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (scheme.equals("http") || scheme.equals("https")) {
                BrowserUtil.browse(uri);
            } else {
                LOG.warn("Not a web link in a metric description: " + target);
            }
        } catch (URISyntaxException e) {
            LOG.warn("Malformed link in a metric description: " + target);
        }
    }
}
