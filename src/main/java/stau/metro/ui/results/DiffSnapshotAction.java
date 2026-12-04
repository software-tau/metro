package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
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
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;

import java.io.File;
import java.util.Objects;

class DiffSnapshotAction extends DumbAwareAction {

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
    public void actionPerformed(@NotNull AnActionEvent event) {
        final FileChooserDescriptor descriptor = FileChooserDescriptorFactory.singleFile()
                .withTitle(MetroBundle.message("ui.snapshot.compare-action"))
                .withExtensionFilter(MetroBundle.message("snapshot.files.description"),
                        CreateSnapshotAction.SNAPSHOT_EXTENSION);
        final VirtualFile selected = FileChooser.chooseFile(descriptor, project, null);
        if (selected == null) {
            return;
        }
        final File file = VfsUtilCore.virtualToIoFile(selected);
        new Task.Backgroundable(project, MetroBundle.message("snapshot.read.progress")) {
            private MetricsRun snapshot = null;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                snapshot = SnapshotFile.read(file);
            }

            @Override
            public void onSuccess() {
                if (snapshot == null) {
                    Messages.showErrorDialog(project,
                            MetroBundle.message("snapshot.read.failed", file.getPath()),
                            MetroBundle.message("ui.snapshot.compare-action"));
                    return;
                }
                final MetricsRun current = view.getCurrentRun();
                view.reloadAsDiff(snapshot);
                warnIfOtherOrigin(current, snapshot);
            }
        }.queue();
    }

    // A warning, not a refusal: comparing another scope can be deliberate
    private void warnIfOtherOrigin(@Nullable MetricsRun current, @NotNull MetricsRun snapshot) {
        if (current == null || current.sameOriginAs(snapshot)) {
            return;
        }
        ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID,
                MessageType.WARNING, otherOriginMessage(current, snapshot));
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
