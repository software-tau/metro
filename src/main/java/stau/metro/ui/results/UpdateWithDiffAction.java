package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;

class UpdateWithDiffAction extends RecalculateAction {

    UpdateWithDiffAction(MetricsView view, Project project) {
        super(view, project, MetroBundle.messagePointer("ui.rerun.diff-action"),
                MetroBundle.messagePointer("ui.rerun.diff-hint"), AllIcons.Actions.SwapPanels);
    }

    @Override
    protected void show(@NotNull MetricsRun run) {
        view.updateWithDiff(run);
    }
}
