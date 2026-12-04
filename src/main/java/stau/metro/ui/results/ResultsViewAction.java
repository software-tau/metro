package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

/// An action of the toolbar of the results, registered in plugin.xml by id so that it can have a keyboard shortcut and
/// be found with Find Action. It runs the toolbar action of the view in the selected tab of the tool window, and is
/// disabled when there is none. The toolbar actions hold the state of their view, so they cannot be registered
/// themselves; they are updated and run through [ActionUtil], since only the platform may call `update` and
/// `actionPerformed`.
public abstract class ResultsViewAction extends AnAction {

    private final String id;

    ResultsViewAction(@NonNls @NotNull String id) {
        this.id = id;
    }

    /// The toolbar action of the view that this action stands for.
    abstract @NotNull AnAction targetIn(@NotNull MetricsView view);

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action." + id + ".text"));
        presentation.setDescription(MetroBundle.message("action." + id + ".description"));
        final MetricsView view = selectedView(event);
        presentation.setEnabled(view != null);
        if (view != null) {
            ActionUtil.updateAction(targetIn(view), event);
        }
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsView view = selectedView(event);
        if (view != null) {
            ActionUtil.performAction(targetIn(view), event);
        }
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    private static @Nullable MetricsView selectedView(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        return project == null || project.isDisposed() ? null : MetricsView.selectedIn(project);
    }
}
