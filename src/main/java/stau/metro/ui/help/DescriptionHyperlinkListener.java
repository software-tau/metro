package stau.metro.ui.help;

import com.intellij.ide.BrowserUtil;
import com.intellij.openapi.diagnostic.Logger;

import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/// Opens in the browser the web links of a metric description. A link of the catalog that is malformed, or is not a web
/// link, is logged as a warning: it is data of the catalog, not a failure of the IDE.
public class DescriptionHyperlinkListener implements HyperlinkListener {

    private static final Logger LOG = Logger.getInstance(DescriptionHyperlinkListener.class);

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
