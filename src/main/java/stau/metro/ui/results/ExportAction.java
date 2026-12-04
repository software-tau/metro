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
import com.intellij.openapi.vfs.VirtualFileWrapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.export.CsvOptions;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.StauMetroConfig;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;

class ExportAction extends DumbAwareAction {

    private static final Logger LOG = Logger.getInstance(ExportAction.class);
    private final MetricsView view;
    private final Project project;

    ExportAction(MetricsView view, Project project) {
        super(MetroBundle.messagePointer("ui.export.action"),
                MetroBundle.messagePointer("ui.export.hint"), AllIcons.ToolbarDecorator.Export);
        this.view = view;
        this.project = project;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final FileSaverDescriptor descriptor = new FileSaverDescriptor(
                MetroBundle.message("ui.export.action"), MetroBundle.message("ui.export.hint"));
        descriptor.withExtensionFilter(MetroBundle.message("export.files"),
                Arrays.stream(ExportFormat.values()).map(ExportFormat::extension).toArray(String[]::new));
        final VirtualFileWrapper target =
                FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project).save((Path) null, null);
        if (target == null) {
            return;
        }
        final String fileName = withExportExtension(target.getFile().getAbsolutePath());
        final ExportFormat format = ExportFormat.of(fileName);
        // The choices are asked for after the file, once its format is known; cancelling them cancels the export
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final ExportDialog dialog = new ExportDialog(project, format, config.lastCsvOptions());
        if (!dialog.showAndGet()) {
            return;
        }
        final ExportContent content = dialog.content();
        final CsvOptions csvOptions = format == ExportFormat.CSV ? dialog.options() : config.lastCsvOptions();
        if (format == ExportFormat.CSV) {
            config.rememberCsvOptions(csvOptions);
        }
        final Request request = Request.of(view, format, content, csvOptions);
        new Task.Backgroundable(project, MetroBundle.message("export.progress")) {
            private IOException failure = null;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    request.writeTo(fileName);
                } catch (IOException e) {
                    failure = e;
                }
            }

            @Override
            public void onSuccess() {
                if (failure != null) {
                    LOG.warn("Metrics export to file failed", failure);
                    Messages.showErrorDialog(project,
                            MetroBundle.message("export.failed", fileName,
                                    Objects.toString(failure.getMessage(), failure.toString())),
                            MetroBundle.message("ui.export.action"));
                }
            }
        }.queue();
    }

    /**
     * What to write, taken from the view when the user confirms, in the EDT, so that the export, which runs in the
     * background, does not see the view change meanwhile.
     *
     * @param profile    a copy of the profile of the results
     * @param snapshot   the run the results are compared with, or null
     * @param onlyWarnings whether the tables show only the rows that exceed a threshold
     */
    record Request(@NotNull MetricsRun run, @NotNull MetricsProfile profile, @Nullable MetricsRun snapshot,
                   boolean onlyWarnings, @NotNull ExportFormat format, @NotNull ExportContent content,
                   @NotNull CsvOptions csvOptions) {

        static @NotNull Request of(@NotNull MetricsView view, @NotNull ExportFormat format,
                                   @NotNull ExportContent content, @NotNull CsvOptions csvOptions) {
            return new Request(view.getCurrentRun(), new MetricsProfile(view.getCurrentProfile()),
                    view.getSnapshotRun(), view.isShowOnlyWarnings(), format, content, csvOptions);
        }

        /** Picks the rows the tables show, if that is what is asked for, and writes the file */
        void writeTo(@NotNull String fileName) throws IOException {
            final MetricsRun toExport = content.runToExport(run, profile, snapshot, onlyWarnings);
            format.exporter(toExport, profile, content, csvOptions).export(fileName);
        }
    }

    /**
     * @return the file name with the extension of a supported format; CSV when it has none
     */
    static @NotNull String withExportExtension(@NotNull String fileName) {
        return ExportFormat.withExtension(fileName);
    }
}
