package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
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
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;
import stau.metro.ui.ExportedFiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

class CreateSnapshotAction extends DumbAwareAction {

    private static final Logger LOG = Logger.getInstance(CreateSnapshotAction.class);
    @NonNls
    static final String SNAPSHOT_EXTENSION = "met";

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
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsRun currentResults = view.getCurrentRun();
        final FileSaverDescriptor descriptor = new FileSaverDescriptor(
                MetroBundle.message("ui.snapshot.save-action"),
                MetroBundle.message("ui.snapshot.save-hint"), SNAPSHOT_EXTENSION);
        final VirtualFileWrapper target =
                FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project).save((Path) null, null);
        if (target == null) {
            return;
        }
        @NonNls final String selected = target.getFile().getAbsolutePath();
        final String fileName =
                StringUtil.endsWithIgnoreCase(selected, '.' + SNAPSHOT_EXTENSION)
                        ? selected : selected + '.' + SNAPSHOT_EXTENSION;
        // Not cancellable: cancelling would skip onSuccess, and with it the dialog of a failure
        new Task.Backgroundable(project, MetroBundle.message("snapshot.save.progress"), false) {
            private IOException failure = null;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    SnapshotFile.write(currentResults, fileName);
                    ExportedFiles.refresh(Path.of(fileName));
                } catch (IOException e) {
                    failure = e;
                }
            }

            @Override
            public void onSuccess() {
                if (failure != null) {
                    LOG.warn("Snapshot could not be written", failure);
                    Messages.showErrorDialog(project,
                            MetroBundle.message("snapshot.save.failed", fileName,
                                    Objects.toString(failure.getMessage(), failure.toString())),
                            MetroBundle.message("ui.snapshot.save-action"));
                }
            }
        }.queue();
    }
}
