package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;

/// Compare with Previous Run: compares the results with the latest run of the history of the project with the same
/// scope and profile made before them ([RunHistory#previousOf]), with no file to choose. The comparison is the one of
/// Compare with Snapshot, with its warnings about what was left out of the file.
final class CompareWithPreviousAction extends DumbAwareAction implements TooltipDescriptionProvider {

    private final MetricsView view;
    private final Project project;

    CompareWithPreviousAction(@NotNull MetricsView view, @NotNull Project project) {
        super(MetroBundle.messagePointer("ui.history.compare-action"),
                MetroBundle.messagePointer("ui.history.compare-hint"), AllIcons.Vcs.History);
        this.view = view;
        this.project = project;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        final MetricsRun current = view.getCurrentRun();
        final boolean dated = current != null && current.getTimestamp() != null;
        event.getPresentation().setEnabled(dated);
        ToolbarPopupGroup.describe(event.getPresentation(),
                MetroBundle.message(dated ? "ui.history.compare-hint" : "ui.history.compare-disabled"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsRun current = view.getCurrentRun();
        if (current == null) {
            return;
        }
        new PreviousRunComparison(view, project, current).queue();
    }

    /// Compares the run with the previous one of the history.
    static final class PreviousRunComparison extends RunComparison {

        PreviousRunComparison(@NotNull MetricsView view, @NotNull Project project, @NotNull MetricsRun current) {
            super(view, project, current, () -> RunHistory.getInstance(project).previousOf(current),
                    ComparisonNotice.Origin.PREVIOUS_RUN, MetroBundle.message("ui.history.compare-action"));
        }
    }
}
