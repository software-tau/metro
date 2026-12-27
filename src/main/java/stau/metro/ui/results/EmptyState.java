package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.content.ContentManager;
import com.intellij.ui.content.ContentManagerEvent;
import com.intellij.ui.content.ContentManagerListener;
import org.jetbrains.annotations.NotNull;
import stau.metro.editor.FileMetricsListener;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.file.CurrentFileTab;
import stau.metro.ui.file.MyChangesTab;

/// Keeps a tab with an [EmptyResultsPanel], Project, in a tool window for as long as it has no results: it goes when the
/// first ones arrive and comes back when the last ones are closed. The tab of the current file ([CurrentFileTab]), which
/// is always there, and that of the changes ([MyChangesTab]) have nothing to do with it.
final class EmptyState implements ContentManagerListener {

    private final ToolWindow toolWindow;
    private final ContentManager contents;
    // whether the tab that is being closed was the selected one
    private boolean closingSelected = false;

    private EmptyState(@NotNull ToolWindow toolWindow) {
        this.toolWindow = toolWindow;
        this.contents = toolWindow.getContentManager();
    }

    static void keepIn(@NotNull ToolWindow toolWindow) {
        final EmptyState state = new EmptyState(toolWindow);
        state.contents.addContentManagerListener(state);
        Disposer.register(toolWindow.getDisposable(), () -> state.contents.removeContentManagerListener(state));
        state.showIfEmpty(true);
    }

    static boolean isEmptyState(@NotNull Content content) {
        return content.getComponent() instanceof EmptyResultsPanel;
    }

    /// Whether the content is the results of a calculation, and neither this tab nor those of the current file and of the
    /// changes.
    static boolean isResults(@NotNull Content content) {
        return !isEmptyState(content) && !CurrentFileTab.isIn(content) && !MyChangesTab.isIn(content);
    }

    /// Whether the content manager has a tab with results.
    static boolean hasResults(@NotNull ContentManager contents) {
        for (final Content content : contents.getContents()) {
            if (isResults(content)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void contentAdded(@NotNull ContentManagerEvent event) {
        if (!isResults(event.getContent())) {
            return;
        }
        for (final Content content : contents.getContents()) {
            if (isEmptyState(content)) {
                contents.removeContent(content, true);
            }
        }
    }

    @Override
    public void contentRemoveQuery(@NotNull ContentManagerEvent event) {
        closingSelected = contents.isSelected(event.getContent());
    }

    @Override
    public void contentRemoved(@NotNull ContentManagerEvent event) {
        if (isResults(event.getContent())) {
            showIfEmpty(closingSelected);
        }
    }

    // Selected when the tool window opens, as it is what helps most before the first calculation, and in the place of
    // the results that it comes back after
    private void showIfEmpty(boolean select) {
        if (toolWindow.isDisposed() || hasResults(contents)) {
            return;
        }
        final Disposable lifetime = Disposer.newDisposable("Stau Metro without results");
        final EmptyResultsPanel panel = new EmptyResultsPanel(toolWindow.getProject(), lifetime);
        final Content content = ContentFactory.getInstance()
                .createContent(panel, MetroBundle.message("toolwindow.project"), false);
        content.setCloseable(false);
        content.setDisposer(lifetime);
        content.setPreferredFocusedComponent(panel::getMeasureButton);
        // the language of the plugin is among what it tells
        toolWindow.getProject().getMessageBus().connect(lifetime).subscribe(FileMetricsListener.TOPIC,
                () -> content.setDisplayName(MetroBundle.message("toolwindow.project")));
        contents.addContent(content);
        if (select) {
            contents.setSelectedContent(content);
        }
    }
}
