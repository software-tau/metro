package stau.metro.ui.results;

import com.intellij.ui.AutoScrollToSourceHandler;
import org.jetbrains.annotations.NotNull;
import stau.metro.settings.StauMetroConfig;

import java.awt.*;

/**
 * Autoscroll to source (the toolbar toggle) for the results tables and the Summary. The platform handler brings the
 * click, the arrow keys, the delay and the focus check; the navigation is the plugin's: without the focus, and also to
 * packages, which the platform's source-only navigation would skip.
 */
final class ResultsAutoscroll extends AutoScrollToSourceHandler {

    @Override
    protected boolean isAutoScrollMode() {
        return StauMetroConfig.getInstance().isAutoscroll();
    }

    @Override
    protected void setAutoScrollMode(boolean state) {
        StauMetroConfig.getInstance().setAutoscroll(state);
    }

    @Override
    protected void scrollToSource(@NotNull Component component) {
        // A selection the table restored after sorting or refreshing is not the user's: it opens nothing
        if (component instanceof NavigatableTable table && !table.isSelectionRestored()) {
            table.openLeadRow(false);
        }
    }
}
