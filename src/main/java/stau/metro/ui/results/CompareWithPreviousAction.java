package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.SnapshotFile;
import stau.metro.run.SnapshotReading;
import stau.metro.settings.StauMetroConfigurable;

import java.util.List;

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
        event.getPresentation().setDescription(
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

    /// Reads the previous run of the history in the background and then compares the run the action started from
    /// with it, if the view still shows that run: after a Recalculate it shows another one, with another previous run,
    /// and a closed tab shows none. Then nothing is shown, not even that there was no previous run.
    static final class PreviousRunComparison extends Task.Backgroundable {

        private final MetricsView view;
        private final Project project;
        private final MetricsRun current;
        private @Nullable RunHistory.Entry previous = null;
        private @Nullable SnapshotReading reading = null;

        PreviousRunComparison(@NotNull MetricsView view, @NotNull Project project, @NotNull MetricsRun current) {
            super(project, MetroBundle.message("history.read.progress"));
            this.view = view;
            this.project = project;
            this.current = current;
        }

        @Override
        public void run(@NotNull ProgressIndicator indicator) {
            previous = RunHistory.getInstance(project).previousOf(current);
            if (previous != null) {
                reading = SnapshotFile.read(previous.file().toFile());
            }
        }

        @Override
        public void onSuccess() {
            if (project.isDisposed() || !view.stillShows(current)) {
                return;
            }
            if (previous == null || reading == null) {
                ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID,
                        MessageType.INFO, MetroBundle.message("history.previous.none"), null,
                        StauMetroConfigurable.linkListener(project));
                return;
            }
            final MetricsRun snapshot = reading.run();
            if (snapshot == null) {
                Messages.showErrorDialog(project,
                        DiffSnapshotAction.failureMessage(reading, previous.file().toString(), "history.read.failed"),
                        MetroBundle.message("ui.history.compare-action"));
                return;
            }
            view.reloadAsDiff(snapshot, ComparisonNotice.Origin.PREVIOUS_RUN);
            final List<String> lines = DiffSnapshotAction.readingMessages(reading);
            if (!lines.isEmpty()) {
                ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID,
                        MessageType.WARNING, String.join("<br>", lines));
            }
        }
    }
}
