package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;
import stau.metro.run.TimeStamp;
import stau.metro.ui.ExportedFiles;
import stau.metro.ui.WrittenFileNotice;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

class CreateSnapshotAction extends DumbAwareAction implements TooltipDescriptionProvider {

    private static final Logger LOG = Logger.getInstance(CreateSnapshotAction.class);
    @NonNls
    static final String SNAPSHOT_EXTENSION = "met";
    @NonNls
    private static final String DIRECTORY_PROPERTY = "stau.metro.snapshot.directory";

    private final MetricsView view;
    private final Project project;

    CreateSnapshotAction(MetricsView view, Project project) {
        super(MetroBundle.messagePointer("ui.snapshot.save-action"),
                MetroBundle.messagePointer("ui.snapshot.save-hint"), AllIcons.Actions.Dump);
        this.view = view;
        this.project = project;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        ToolbarPopupGroup.describe(event.getPresentation(), MetroBundle.message("ui.snapshot.save-hint"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsRun currentResults = view.getCurrentRun();
        final FileSaverDescriptor descriptor = new FileSaverDescriptor(
                MetroBundle.message("ui.snapshot.save-action"),
                MetroBundle.message("ui.snapshot.save-hint"), SNAPSHOT_EXTENSION);
        final VirtualFileWrapper target = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project)
                .save(directory(project), suggestedFileName(project.getName(), currentResults));
        if (target == null) {
            return;
        }
        @NonNls final String selected = target.getFile().getAbsolutePath();
        final String fileName =
                StringUtil.endsWithIgnoreCase(selected, '.' + SNAPSHOT_EXTENSION)
                        ? selected : selected + '.' + SNAPSHOT_EXTENSION;
        new Saving(project, currentResults, Path.of(fileName)).queue();
    }

    /// Writes the snapshot in the background and then says where it is, or that it could not be written. Not
    /// cancellable: cancelling would skip onSuccess, and with it the dialog of a failure.
    static final class Saving extends Task.Backgroundable {

        private final Project project;
        private final MetricsRun run;
        private final Path file;
        private @Nullable IOException failure = null;

        Saving(@NotNull Project project, @NotNull MetricsRun run, @NotNull Path file) {
            super(project, MetroBundle.message("snapshot.save.progress"), false);
            this.project = project;
            this.run = run;
            this.file = file;
        }

        @Override
        public void run(@NotNull ProgressIndicator indicator) {
            try {
                SnapshotFile.write(run, file.toString());
                ExportedFiles.refresh(file);
            } catch (IOException e) {
                failure = e;
            }
        }

        @Override
        public void onSuccess() {
            if (failure != null) {
                LOG.warn("Snapshot could not be written", failure);
                Messages.showErrorDialog(project,
                        MetroBundle.message("snapshot.save.failed", file,
                                Objects.toString(failure.getMessage(), failure.toString())),
                        MetroBundle.message("ui.snapshot.save-action"));
            } else {
                rememberDirectory(project, file);
                WrittenFileNotice.show(project, MetricsView.TOOL_WINDOW_ID, "snapshot.saved", file);
            }
        }
    }

    /// @return the name the save dialog offers, after the project and the moment of the run:
    /// `my-project-2026-12-24-1015.met`
    static @NotNull String suggestedFileName(@NotNull String projectName, @NotNull MetricsRun run) {
        final TimeStamp moment = run.getTimestamp() == null ? new TimeStamp() : run.getTimestamp();
        return ExportAction.namePrefix(projectName) + moment.toFileNameString() + '.' + SNAPSHOT_EXTENSION;
    }

    /// The directory where the dialogs of a snapshot start: the one of the last snapshot of the project saved or
    /// compared with, while it exists, otherwise that of the project; null for a project without one.
    static @Nullable Path directory(@NotNull Project project) {
        final String last = PropertiesComponent.getInstance(project).getValue(DIRECTORY_PROPERTY);
        if (last != null && Files.isDirectory(Path.of(last))) {
            return Path.of(last);
        }
        return project.getBasePath() == null ? null : Path.of(project.getBasePath());
    }

    /// @param file a snapshot of the project, whose directory [#directory] gives from now on
    static void rememberDirectory(@NotNull Project project, @NotNull Path file) {
        final Path directory = file.toAbsolutePath().getParent();
        if (directory != null) {
            PropertiesComponent.getInstance(project).setValue(DIRECTORY_PROPERTY, directory.toString());
        }
    }
}
