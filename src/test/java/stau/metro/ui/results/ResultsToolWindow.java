package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.RegisterToolWindowTask;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;

/**
 * The headless tool window manager of the tests does not create the tool windows declared in plugin.xml.
 */
public final class ResultsToolWindow {

    private ResultsToolWindow() {
    }

    public static void register(Project project) {
        final ToolWindowManager manager = ToolWindowManager.getInstance(project);
        if (manager.getToolWindow(MetricsView.TOOL_WINDOW_ID) == null) {
            final ToolWindow toolWindow = manager.registerToolWindow(
                    RegisterToolWindowTask.closable(MetricsView.TOOL_WINDOW_ID, AllIcons.Toolwindows.ToolWindowFind));
            new MetricsToolWindowFactory().init(toolWindow);
        }
    }
}
