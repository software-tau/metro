package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

/// Next Hot Spot and Previous Hot Spot, registered in plugin.xml by id so that they have a keyboard shortcut and are
/// found with Find Action. They go through the hot spots of the Summary of the selected tab of the results, in the
/// order it lists them, round at the ends, and open the one they select, as a double click on its row does; they are
/// disabled when that tab shows no view or its Summary lists no hot spots.
///
/// Dumb-aware, as the Next Occurrence and Previous Occurrence of the IDE are: they open the element as a double click
/// on its row does, through its smart pointer and its file position, which need no index.
public abstract class HotSpotNavigationAction extends AnAction implements DumbAware {

    private final String id;
    private final boolean next;

    HotSpotNavigationAction(@NonNls @NotNull String id, boolean next) {
        this.id = id;
        this.next = next;
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action." + id + ".text"));
        presentation.setDescription(MetroBundle.message("action." + id + ".description"));
        final MetricsView view = selectedView(event);
        presentation.setEnabled(view != null && view.hasHotSpots());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsView view = selectedView(event);
        if (view != null) {
            view.goToHotSpot(next);
        }
    }

    // The rows of the Summary are Swing state
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    private static @Nullable MetricsView selectedView(@NotNull AnActionEvent event) {
        final Project project = event.getProject();
        return project == null || project.isDisposed() ? null : MetricsView.selectedIn(project);
    }
}
