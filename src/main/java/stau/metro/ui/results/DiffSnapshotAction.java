package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;
import stau.metro.run.SnapshotReading;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

class DiffSnapshotAction extends DumbAwareAction implements TooltipDescriptionProvider {

    private static final int MAX_LISTED = 6;

    private final MetricsView view;
    private final Project project;

    DiffSnapshotAction(MetricsView view, Project project) {
        super(MetroBundle.messagePointer("ui.snapshot.compare-action"),
                MetroBundle.messagePointer("ui.snapshot.compare-hint"), AllIcons.Actions.Diff);
        this.view = view;
        this.project = project;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        ToolbarPopupGroup.describe(event.getPresentation(), MetroBundle.message("ui.snapshot.compare-hint"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final FileChooserDescriptor descriptor = FileChooserDescriptorFactory.singleFile()
                .withTitle(MetroBundle.message("ui.snapshot.compare-action"))
                .withExtensionFilter(MetroBundle.message("snapshot.files.description"),
                        CreateSnapshotAction.SNAPSHOT_EXTENSION);
        // Where the last snapshot was saved
        final Path directory = CreateSnapshotAction.directory(project);
        final VirtualFile selected = FileChooser.chooseFile(descriptor, project,
                directory == null ? null : LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory));
        if (selected == null) {
            return;
        }
        final File file = VfsUtilCore.virtualToIoFile(selected);
        CreateSnapshotAction.rememberDirectory(project, file.toPath());
        new SnapshotComparison(view, project, view.getCurrentRun(), file).queue();
    }

    /// Reads the snapshot file in the background and then compares the run shown when it was chosen with it, if the
    /// view still shows that run: after a Recalculate it shows another one, and a closed tab shows none. Then nothing is
    /// shown, not even that the file could not be read.
    static final class SnapshotComparison extends Task.Backgroundable {

        private final MetricsView view;
        private final Project project;
        private final @Nullable MetricsRun current;
        private final File file;
        private @Nullable SnapshotReading reading = null;

        SnapshotComparison(@NotNull MetricsView view, @NotNull Project project, @Nullable MetricsRun current,
                           @NotNull File file) {
            super(project, MetroBundle.message("snapshot.read.progress"));
            this.view = view;
            this.project = project;
            this.current = current;
            this.file = file;
        }

        @Override
        public void run(@NotNull ProgressIndicator indicator) {
            reading = SnapshotFile.read(file);
        }

        @Override
        public void onSuccess() {
            if (project.isDisposed() || reading == null || !view.stillShows(current)) {
                return;
            }
            final MetricsRun snapshot = reading.run();
            if (snapshot == null) {
                Messages.showErrorDialog(project, failureMessage(reading, file.getPath(), "snapshot.read.failed"),
                        MetroBundle.message("ui.snapshot.compare-action"));
                return;
            }
            view.reloadAsDiff(snapshot, ComparisonNotice.Origin.snapshot(file.getName()));
            warn(project, current, snapshot, reading);
        }
    }

    // One balloon for all the warnings. They are warnings, not refusals: the comparison is shown anyway, and
    // comparing another scope can be deliberate
    private static void warn(@NotNull Project project, @Nullable MetricsRun current, @NotNull MetricsRun snapshot,
                             @NotNull SnapshotReading reading) {
        final List<String> lines = new ArrayList<>(readingMessages(reading));
        if (current != null && hasOtherOrigin(current, snapshot)) {
            lines.add(otherOriginMessage(current, snapshot));
        }
        if (snapshot.isPartial()) {
            lines.add(partialSnapshotMessage(snapshot));
        }
        if (!lines.isEmpty()) {
            ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID,
                    MessageType.WARNING, String.join("<br>", lines));
        }
    }

    /// Why the file could not be compared with. The dialog reads HTML: the path is of any file and the format comes
    /// from the snapshot file, so they are escaped.
    ///
    /// @param unreadable the text for a file that cannot be read, which says what to do: that depends on whether the
    ///                   user chose the file or it is of the history
    static @Nls String failureMessage(@NotNull SnapshotReading reading, @NotNull String path,
                                      @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String unreadable) {
        return reading.failure() == SnapshotReading.Failure.UNSUPPORTED_FORMAT
                ? MetroBundle.message("snapshot.read.unsupported-format", escaped(path), escaped(reading.format()),
                SnapshotFile.FORMAT)
                : MetroBundle.message(unreadable, escaped(path));
    }

    /// What was left out of the snapshot, one line per kind; none if nothing was. The balloon reads HTML, and the
    /// ids come from the file, so they are escaped.
    static @NotNull List<String> readingMessages(@NotNull SnapshotReading reading) {
        final List<String> lines = new ArrayList<>(3);
        if (!reading.unknownMetrics().isEmpty()) {
            lines.add(MetroBundle.message("snapshot.reading.unknown-metrics",
                    idList(reading.unknownMetrics().stream().map(StringUtil::escapeXmlEntities).toList())));
        }
        if (reading.unidentifiedMetrics() > 0) {
            lines.add(MetroBundle.message("snapshot.reading.unidentified-metrics", reading.unidentifiedMetrics()));
        }
        if (!reading.discardedValues().isEmpty()) {
            lines.add(MetroBundle.message("snapshot.reading.discarded-values",
                    idList(reading.discardedValues().entrySet().stream()
                            .map(entry -> StringUtil.escapeXmlEntities(entry.getKey()) + " (" + entry.getValue() + ")")
                            .toList())));
        }
        return lines;
    }

    // The first few, then how many more
    private static String idList(List<String> entries) {
        final String shown = String.join(", ", entries.subList(0, Math.min(entries.size(), MAX_LISTED)));
        return entries.size() <= MAX_LISTED ? shown
                : shown + MetroBundle.message("snapshot.reading.and-more", entries.size() - MAX_LISTED);
    }

    /// Whether the snapshot measured another project or scope than the run ([MetricsRun#sameOriginAs]). A run of the
    /// files changed since a reference is compared with a snapshot of the scope they changed within too, and a run of
    /// a scope with a snapshot of the files changed within it ([MetricsRun#hasComparableOrigin]), as the CI command
    /// compares them with its baseline: such a snapshot is said to be partial instead ([#partialSnapshotMessage]).
    static boolean hasOtherOrigin(@NotNull MetricsRun current, @NotNull MetricsRun snapshot) {
        return !current.hasComparableOrigin(snapshot);
    }

    /// That a snapshot of the files changed since a reference ([MetricsRun#isPartial]) covers only those files, as the
    /// notice above the results says. The balloon reads HTML: the reference comes from the snapshot file, so it is
    /// escaped.
    static @Nls String partialSnapshotMessage(@NotNull MetricsRun snapshot) {
        return MetroBundle.message("snapshot.changed-files.coverage", escaped(snapshot.getChangedSince()));
    }

    // The balloon reads HTML: the names come from the snapshot file, so they are escaped
    static @Nls String otherOriginMessage(@NotNull MetricsRun current, @NotNull MetricsRun snapshot) {
        return MetroBundle.message("snapshot.other.origin",
                escaped(snapshot.getScopeName()), escaped(snapshot.getProjectName()),
                escaped(current.getScopeName()), escaped(current.getProjectName()));
    }

    private static String escaped(@Nullable String name) {
        return StringUtil.escapeXmlEntities(Objects.toString(name, "?"));
    }
}
