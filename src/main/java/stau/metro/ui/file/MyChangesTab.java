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
import stau.metro.changes.ChangedText;
import stau.metro.changes.ChangesReport;
import stau.metro.changes.LocalChangesProvider;
import stau.metro.editor.FileMetricsListener;
import stau.metro.i18n.MetroBundle;

import java.util.List;
import java.util.function.Consumer;

/// The tab My Changes of the tool window: what the changes that are not committed yet did to the metrics
/// ([MyChangesPanel]). It is there once somebody asks for it, one at most, after that of the current file, and can be
/// closed.
public final class MyChangesTab {

    private static final @NonNls String TOOL_WINDOW_ID = "StauMetro";

    private MyChangesTab() {
    }

    /// Whether the project is under a version control system that tells its changes. Cheap, and safe to call in the EDT.
    public static boolean isAvailable(@NotNull Project project) {
        return MyChangesPanel.available(project) != null;
    }

    /// Opens the tab and compares the changes of the working copy ([LocalChangesProvider]). In the EDT.
    public static void check(@NotNull Project project) {
        open(project, MyChangesPanel::checkWorkingCopy);
    }

    /// Opens the tab with a comparison that is made already. In the EDT.
    ///
    /// @param changes what was compared, to do it again when the thresholds or the accepted values change
    public static void show(@NotNull Project project, @NotNull List<ChangedText> changes,
                            @NotNull ChangesReport report) {
        open(project, panel -> panel.show(changes, report));
    }

    private static void open(Project project, Consumer<MyChangesPanel> with) {
        final ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID);
        if (toolWindow != null) {
            openIn(toolWindow, with);
        }
    }

    /// Opens the tab in the tool window, or selects the one that it has, and does that with it.
    static void openIn(@NotNull ToolWindow toolWindow, @NotNull Consumer<MyChangesPanel> with) {
        toolWindow.setAvailable(true);
        toolWindow.activate(() -> {
            final ContentManager contents = toolWindow.getContentManager();
            Content tab = find(contents);
            if (tab == null) {
                tab = newTab(toolWindow.getProject());
                contents.addContent(tab, afterTheCurrentFile(contents));
            }
            with.accept((MyChangesPanel) tab.getComponent());
            contents.setSelectedContent(tab, true);
        });
    }

    private static Content newTab(Project project) {
        final MyChangesPanel panel = new MyChangesPanel(project);
        final Content content = ContentFactory.getInstance().createContent(panel, null, false);
        name(content);
        content.setCloseable(true);
        content.setDisposer(panel);
        content.setPreferredFocusedComponent(panel::getPreferredFocus);
        // the language of the plugin is among what it tells
        project.getMessageBus().connect(panel).subscribe(FileMetricsListener.TOPIC, () -> name(content));
        return content;
    }

    private static void name(Content content) {
        content.setDisplayName(MetroBundle.message("changes.tab"));
        content.setDescription(MetroBundle.message("changes.tab.description"));
    }

    private static int afterTheCurrentFile(ContentManager contents) {
        final Content currentFile = CurrentFileTab.find(contents);
        return currentFile == null ? 0 : contents.getIndexOfContent(currentFile) + 1;
    }

    /// Whether the content is this tab, and not one with results.
    public static boolean isIn(@NotNull Content content) {
        return content.getComponent() instanceof MyChangesPanel;
    }

    /// The tab, or `null` if it is not open.
    static @Nullable Content find(@NotNull ContentManager contents) {
        for (final Content content : contents.getContents()) {
            if (isIn(content)) {
                return content;
            }
        }
        return null;
    }
}
