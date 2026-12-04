package stau.metro.ui.results;

import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.content.ContentManager;
import com.intellij.ui.content.ContentManagerEvent;
import com.intellij.ui.content.ContentManagerListener;
import org.jetbrains.annotations.NotNull;

/// Keeps one tab with an [EmptyResultsPanel] in a tool window for as long as it has no other tab: it goes when the
/// first results arrive and comes back when the last ones are closed.
final class EmptyState implements ContentManagerListener {

    private final ToolWindow toolWindow;
    private final ContentManager contents;

    private EmptyState(@NotNull ToolWindow toolWindow) {
        this.toolWindow = toolWindow;
        this.contents = toolWindow.getContentManager();
    }

    static void keepIn(@NotNull ToolWindow toolWindow) {
        final EmptyState state = new EmptyState(toolWindow);
        state.contents.addContentManagerListener(state);
        Disposer.register(toolWindow.getDisposable(), () -> state.contents.removeContentManagerListener(state));
        state.showIfEmpty();
    }

    static boolean isEmptyState(@NotNull Content content) {
        return content.getComponent() instanceof EmptyResultsPanel;
    }

    /// Whether the content manager has a tab with results.
    static boolean hasResults(@NotNull ContentManager contents) {
        for (final Content content : contents.getContents()) {
            if (!isEmptyState(content)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void contentAdded(@NotNull ContentManagerEvent event) {
        if (isEmptyState(event.getContent())) {
            return;
        }
        for (final Content content : contents.getContents()) {
            if (isEmptyState(content)) {
                contents.removeContent(content, true);
            }
        }
    }

    @Override
    public void contentRemoved(@NotNull ContentManagerEvent event) {
        if (!isEmptyState(event.getContent())) {
            showIfEmpty();
        }
    }

    private void showIfEmpty() {
        if (toolWindow.isDisposed() || contents.getContentCount() > 0) {
            return;
        }
        // No name: the tool window is the only title the tab needs
        final Content content = ContentFactory.getInstance().createContent(new EmptyResultsPanel(), "", false);
        content.setCloseable(false);
        contents.addContent(content);
    }
}
