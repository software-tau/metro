package stau.metro.ui.results;

import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.SnapshotFile;
import stau.metro.run.SnapshotReading;
import stau.metro.settings.StauMetroConfigurable;

import java.util.List;
import java.util.function.Supplier;

/// Reads an earlier run of the history in the background and then compares the run the action started from with it, if
/// the view still shows that run: after a Recalculate it shows another one, and a closed tab shows none. Then nothing
/// is shown, not even that there was no earlier run.
class RunComparison extends Task.Backgroundable {

    private final MetricsView view;
    private final Project project;
    private final MetricsRun current;
    private final Supplier<RunHistory.@Nullable Entry> choice;
    private final ComparisonNotice.Origin origin;
    private final @Nls String action;
    private @Nullable RunHistory.Entry earlier = null;
    private @Nullable SnapshotReading reading = null;

    /// @param choice finds the run to compare with, off the EDT; it gives null when there is none
    /// @param origin what the view says of that run while the comparison is on
    /// @param action the name of the action, for its messages
    RunComparison(@NotNull MetricsView view, @NotNull Project project, @NotNull MetricsRun current,
                  @NotNull Supplier<RunHistory.@Nullable Entry> choice, @NotNull ComparisonNotice.Origin origin,
                  @NotNull @Nls String action) {
        super(project, MetroBundle.message("history.read.progress"));
        this.view = view;
        this.project = project;
        this.current = current;
        this.choice = choice;
        this.origin = origin;
        this.action = action;
    }

    @Override
    public void run(@NotNull ProgressIndicator indicator) {
        earlier = choice.get();
        if (earlier != null) {
            reading = SnapshotFile.read(earlier.file().toFile());
        }
    }

    @Override
    public void onSuccess() {
        if (project.isDisposed() || !view.stillShows(current)) {
            return;
        }
        if (earlier == null || reading == null) {
            tellThereIsNone(project);
            return;
        }
        final MetricsRun snapshot = reading.run();
        if (snapshot == null) {
            Messages.showErrorDialog(project,
                    DiffSnapshotAction.failureMessage(reading, earlier.file().toString(), "history.read.failed"),
                    action);
            return;
        }
        view.reloadAsDiff(snapshot, origin);
        final List<String> lines = DiffSnapshotAction.readingMessages(reading);
        if (!lines.isEmpty()) {
            ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID,
                    MessageType.WARNING, String.join("<br>", lines));
        }
    }

    /// Says that the history has no earlier run of the scope and the profile, and what it depends on.
    static void tellThereIsNone(@NotNull Project project) {
        ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO,
                MetroBundle.message("history.previous.none"), null, StauMetroConfigurable.linkListener(project));
    }
}
