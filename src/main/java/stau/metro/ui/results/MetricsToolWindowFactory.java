package stau.metro.ui.results;

import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.content.ContentManagerEvent;
import com.intellij.ui.content.ContentManagerListener;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/**
 * The results tool window, declared in plugin.xml. Its contents are the results of each calculation, added by
 * {@link MetricsView}; it is available only while it has some.
 */
public final class MetricsToolWindowFactory implements ToolWindowFactory, DumbAware {

    @Override
    public void init(@NotNull ToolWindow toolWindow) {
        toolWindow.setStripeTitle(MetroBundle.message("toolwindow.title"));
        toolWindow.setTitle(MetroBundle.message("toolwindow.title"));
        toolWindow.setToHideOnEmptyContent(true);
        // Unlike the old ContentManagerWatcher there is no split/unsplit guard: the plugin never splits contents
        toolWindow.getContentManager().addContentManagerListener(new ContentManagerListener() {
            @Override
            public void contentAdded(@NotNull ContentManagerEvent event) {
                toolWindow.setAvailable(true);
            }

            @Override
            public void contentRemoved(@NotNull ContentManagerEvent event) {
                if (toolWindow.getContentManager().getContentCount() == 0) {
                    toolWindow.setAvailable(false);
                }
            }
        });
    }

    @Override
    public boolean shouldBeAvailable(@NotNull Project project) {
        // Until the first calculation
        return false;
    }

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        // Each calculation adds its own content
    }
}
