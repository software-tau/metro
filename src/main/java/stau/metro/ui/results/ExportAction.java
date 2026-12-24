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
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.MetricLevel;
import stau.metro.export.CsvOptions;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.export.PsiSourceLocator;
import stau.metro.export.SourceLocator;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.AddedExtension;
import stau.metro.ui.ExportedFiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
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

    // Until the first results are shown there is nothing to export: the tables are still empty
    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setEnabled(view.hasShownResults());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final FileSaverDescriptor descriptor = new FileSaverDescriptor(
                MetroBundle.message("ui.export.action"), MetroBundle.message("ui.export.hint"));
        descriptor.withExtensionFilter(MetroBundle.message("export.files"), ExportFormat.filterExtensions());
        final String basePath = project.getBasePath();
        final VirtualFileWrapper target = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project)
                .save(basePath == null ? null : Path.of(basePath), suggestedFileName(project.getName()));
        if (target == null) {
            return;
        }
        final String chosen = target.getFile().getAbsolutePath();
        final String fileName = withExportExtension(chosen);
        if (AddedExtension.replacesAnotherFile(chosen, fileName) && Messages.showYesNoDialog(project,
                MetroBundle.message("ui.export.replace", fileName), MetroBundle.message("ui.export.replace.title"),
                Messages.getWarningIcon()) != Messages.YES) {
            return;
        }
        // The choices are asked for after the file, once its format is known; cancelling them cancels the export. For
        // a JSON file the dialog also asks which JSON: the export of the results, or the hot spots for
        // SonarQube or GitLab
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final ExportDialog dialog = new ExportDialog(project, ExportFormat.of(fileName), config.lastCsvOptions());
        if (!dialog.showAndGet()) {
            return;
        }
        final ExportFormat format = dialog.format();
        final ExportContent content = dialog.content();
        final CsvOptions csvOptions = format == ExportFormat.CSV ? dialog.options() : config.lastCsvOptions();
        if (format == ExportFormat.CSV) {
            config.rememberCsvOptions(csvOptions);
        }
        final Request request = Request.of(view, project, format, content, csvOptions);
        // Not cancellable: cancelling would skip onSuccess, and with it the dialog of a failure
        new Task.Backgroundable(project, MetroBundle.message("export.progress"), false) {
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
     * background, does not see the view change meanwhile. It is what the tables show: while they wait for an update
     * worked out off the EDT, the run and the profile of the rows they still show, not those of the update.
     *
     * @param profile    a copy of the profile of the results
     * @param acceptances the acceptances of the project: the Summary and the formats of issues leave their
     *                    values out
     * @param shownRows  the elements each table shows, whatever its filters hide: the rows of "only the rows shown"
     * @param locator    where the elements of the run are declared, for the formats of issues, relative to the
     *                   directory of the project
     * @param frequency  the commits of the hot spots that the Summary shows, for its part in JSON and HTML
     */
    record Request(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                   @NotNull Map<MetricLevel, List<String>> shownRows, @NotNull ExportFormat format,
                   @NotNull ExportContent content, @NotNull CsvOptions csvOptions,
                   @NotNull Acceptances acceptances, @NotNull SourceLocator locator,
                   @NotNull ChangeFrequency frequency) {

        static @NotNull Request of(@NotNull MetricsView view, @NotNull Project project, @NotNull ExportFormat format,
                                   @NotNull ExportContent content, @NotNull CsvOptions csvOptions) {
            // The action is enabled only once the tables show results, and they show results from then on
            final MetricsDisplay.Shown shown = Objects.requireNonNull(view.shown(), "Nothing shown to export");
            return new Request(shown.run(), shown.profile(), shown.rows(), format, content, csvOptions,
                    ProjectBaseline.acceptancesOf(project), PsiSourceLocator.of(project, shown.run()),
                    shown.frequency());
        }

        /** Picks the rows the tables show, if that is what is asked for, and writes the file */
        void writeTo(@NotNull String fileName) throws IOException {
            final MetricsRun toExport = content.runToExport(run, shownRows);
            // The acceptances as the Summary reads them, with the keys of the whole run
            format.exporter(toExport, profile, content, csvOptions, acceptances.withKeysOf(run, profile), locator,
                    frequency).export(fileName);
            // The file was written with java.nio: the Project view shows it only once the VFS knows it
            ExportedFiles.refresh(Path.of(fileName));
        }
    }

    /**
     * @return the file name with the extension of a supported format; CSV when it has none
     */
    static @NotNull String withExportExtension(@NotNull String fileName) {
        return ExportFormat.withExtension(withoutAddedExtension(fileName));
    }

    // The native save panel of macOS adds the first extension of the filter, `.csv`, to a name that ends in another:
    // `report.sarif` comes back as `report.sarif.csv`, which would be written as CSV without a word (MTR-109)
    private static @NotNull String withoutAddedExtension(@NotNull String fileName) {
        return AddedExtension.strip(fileName, ExportFormat.CSV.extension(), ExportFormat::hasExtension);
    }

    /**
     * @return the name the save dialog offers, after the project: `my-project-metrics.csv`
     */
    static @NotNull String suggestedFileName(@NotNull String projectName) {
        final String name = FileUtil.sanitizeFileName(projectName, false);
        return (name.isEmpty() ? "" : name + '-') + "metrics." + ExportFormat.CSV.extension();
    }
}
