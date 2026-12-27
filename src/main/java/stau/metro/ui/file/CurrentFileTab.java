package stau.metro.ui.file;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.content.ContentManager;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.editor.FileMetricsListener;
import stau.metro.i18n.MetroBundle;

/// The tab Current File of the tool window: the first one, always there and with no button to close it, whatever results
/// come and go after it. It shows the metrics of the file of the selected editor while it is edited.
public final class CurrentFileTab {

    private static final @NonNls String TOOL_WINDOW_ID = "StauMetro";

    private CurrentFileTab() {
    }

    /// Puts the tab in the tool window, before the others.
    public static void addTo(@NotNull ToolWindow toolWindow) {
        final CurrentFilePanel panel = new CurrentFilePanel(toolWindow.getProject());
        final Content content = ContentFactory.getInstance().createContent(panel, null, false);
        name(content);
        content.setCloseable(false);
        content.setDisposer(panel);
        content.setPreferredFocusedComponent(panel::getPreferredFocus);
        toolWindow.getContentManager().addContent(content, 0);
        // the language of the plugin is among what it tells
        toolWindow.getProject().getMessageBus().connect(panel)
                .subscribe(FileMetricsListener.TOPIC, () -> name(content));
    }

    private static void name(Content content) {
        content.setDisplayName(MetroBundle.message("file.tab"));
        content.setDescription(MetroBundle.message("file.tab.description"));
    }

    /// Whether the content is this tab, and not one with results.
    public static boolean isIn(@NotNull Content content) {
        return content.getComponent() instanceof CurrentFilePanel;
    }

    /// Opens the tool window on this tab.
    public static void open(@NotNull Project project) {
        final ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID);
        if (toolWindow != null) {
            // a file outside the sources can be open in a project without any
            toolWindow.setAvailable(true);
            toolWindow.activate(() -> select(toolWindow.getContentManager()));
        }
    }

    private static void select(ContentManager contents) {
        final Content tab = find(contents);
        if (tab != null) {
            contents.setSelectedContent(tab, true);
        }
    }

    /// The tab, or `null` before the tool window has its contents.
    static @Nullable Content find(@NotNull ContentManager contents) {
        for (final Content content : contents.getContents()) {
            if (isIn(content)) {
                return content;
            }
        }
        return null;
    }
}
