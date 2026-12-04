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
import stau.metro.export.CSVExporter;
import stau.metro.export.Exporter;
import stau.metro.export.HtmlExporter;
import stau.metro.export.XMLExporter;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.StauMetroConfig;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

class ExportAction extends DumbAwareAction {

    private static final Logger LOG = Logger.getInstance(ExportAction.class);
    @NonNls
    private static final String CSV = "csv";
    @NonNls
    private static final String XML = "xml";
    @NonNls
    private static final String HTML = "html";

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
        final MetricsRun currentResults = view.getCurrentRun();
        final FileSaverDescriptor descriptor = new FileSaverDescriptor(
                MetroBundle.message("ui.export.action"), MetroBundle.message("ui.export.hint"));
        descriptor.withExtensionFilter(MetroBundle.message("export.files"), CSV, XML, HTML);
        final VirtualFileWrapper target =
                FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project).save((Path) null, null);
        if (target == null) {
            return;
        }
        final String fileName = withExportExtension(target.getFile().getAbsolutePath());
        final Exporter exporter;
        if (isCsv(fileName)) {
            // The options are asked for after the file, once it is known to be a CSV; cancelling them cancels the export
            final StauMetroConfig config = StauMetroConfig.getInstance();
            final CsvExportDialog dialog = new CsvExportDialog(project, config.lastCsvOptions());
            if (!dialog.showAndGet()) {
                return;
            }
            config.rememberCsvOptions(dialog.options());
            exporter = new CSVExporter(currentResults, dialog.options());
        } else {
            exporter = exporterFor(fileName, currentResults, view.getCurrentProfile());
        }
        new Task.Backgroundable(project, MetroBundle.message("export.progress")) {
            private IOException failure = null;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    exporter.export(fileName);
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
     * @return the exporter of the format the extension of the file names: XML, HTML, or CSV for any other
     */
    static @NotNull Exporter exporterFor(@NotNull String fileName, @NotNull MetricsRun run,
                                         @NotNull MetricsProfile profile) {
        if (StringUtil.endsWithIgnoreCase(fileName, '.' + XML)) {
            return new XMLExporter(run);
        }
        return StringUtil.endsWithIgnoreCase(fileName, '.' + HTML)
                ? new HtmlExporter(run, profile) : new CSVExporter(run);
    }

    private static boolean isCsv(@NotNull String fileName) {
        return !StringUtil.endsWithIgnoreCase(fileName, '.' + XML)
                && !StringUtil.endsWithIgnoreCase(fileName, '.' + HTML);
    }

    /**
     * @return the file name with the extension of a supported format; CSV when it has none
     */
    static @NotNull String withExportExtension(@NotNull String fileName) {
        return StringUtil.endsWithIgnoreCase(fileName, '.' + CSV) || StringUtil.endsWithIgnoreCase(fileName, '.' + XML)
                || StringUtil.endsWithIgnoreCase(fileName, '.' + HTML)
                ? fileName : fileName + '.' + CSV;
    }
}
