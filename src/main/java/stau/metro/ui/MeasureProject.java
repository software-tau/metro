package stau.metro.ui;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.RunningScopes;

import javax.swing.JComponent;

/// Measure Whole Project from a button or a link of the tool window: it runs the action registered by id, and says why
/// when it cannot, as the platform runs a disabled action without a word.
public final class MeasureProject {

    public static final @NonNls String ACTION_ID = "StauMetro.MeasureProject";

    private static final @NonNls String TOOL_WINDOW_ID = "StauMetro";

    private MeasureProject() {
    }

    /// The name of the action, in the language of the plugin.
    public static @NotNull @Nls String text() {
        return MetroBundle.message("action.StauMetro.MeasureProject.text");
    }

    /// @param from the component of the tool window that asks for it
    public static void start(@NotNull Project project, @NotNull JComponent from) {
        if (RunningScopes.getInstance(project).isRunningWholeProject()) {
            ToolWindowManager.getInstance(project).notifyByBalloon(TOOL_WINDOW_ID, MessageType.INFO,
                    MetroBundle.message("measure.already-running"));
            return;
        }
        final AnAction action = ActionManager.getInstance().getAction(ACTION_ID);
        if (action != null) {
            ActionManager.getInstance().tryToExecute(action, null, from, ActionPlaces.TOOLWINDOW_CONTENT, true);
        }
    }
}
