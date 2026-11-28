package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;

class UpdateMetricsViewAction extends RecalculateAction {

    UpdateMetricsViewAction(MetricsView view, Project project) {
        super(view, project, MetroBundle.messagePointer("ui.rerun.plain-action"),
                MetroBundle.messagePointer("ui.rerun.plain-hint"), AllIcons.Actions.Refresh);
    }

    @Override
    protected void show(@NotNull MetricsRun run) {
        view.update(run);
    }
}
