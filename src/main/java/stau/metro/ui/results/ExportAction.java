package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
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
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import stau.metro.ui.WrittenFileNotice;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

class ExportAction extends DumbAwareAction implements TooltipDescriptionProvider {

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
        final boolean shown = view.hasShownResults();
        event.getPresentation().setEnabled(shown);
        event.getPresentation().setDescription(MetroBundle.message(shown ? "ui.export.hint" : "ui.export.disabled"));
    }

    // The format and its choices first, then the file, whose name has the extension of the format; cancelling either
    // dialog cancels the export
    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final ExportDialog dialog = new ExportDialog(project, config.lastExportFormat(), config.lastCsvOptions(),
                view.hasDiffOverlay());
        if (view.showsFilteredSummary()) {
            dialog.setRowsOfSummary();
        }
        if (!dialog.showAndGet()) {
            return;
        }
        final ExportFormat chosenFormat = dialog.format();
        final FileSaverDescriptor descriptor = new FileSaverDescriptor(
                MetroBundle.message("ui.export.action"), MetroBundle.message("ui.export.hint"));
        descriptor.withExtensionFilter(MetroBundle.message("export.files", chosenFormat.fileType()),
                chosenFormat.filterExtension());
        final String basePath = project.getBasePath();
        final VirtualFileWrapper selected = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project)
                .save(basePath == null ? null : Path.of(basePath),
                        suggestedFileName(project.getName(), chosenFormat));
        if (selected == null) {
            return;
        }
        final String chosen = selected.getFile().getAbsolutePath();
        final Target target = Target.of(chosen, chosenFormat);
        final String fileName = target.fileName();
        if (AddedExtension.replacesAnotherFile(chosen, fileName) && Messages.showYesNoDialog(project,
                MetroBundle.message("ui.export.replace", fileName), MetroBundle.message("ui.export.replace.title"),
                Messages.getWarningIcon()) != Messages.YES) {
            return;
        }
        final ExportFormat format = target.format();
        config.rememberExportFormat(format);
        final CsvOptions csvOptions = chosenFormat == ExportFormat.CSV ? dialog.options() : config.lastCsvOptions();
        if (chosenFormat == ExportFormat.CSV) {
            config.rememberCsvOptions(csvOptions);
        }
        new Writing(project, Request.of(view, project, format, dialog.content(format), csvOptions), fileName).queue();
    }

    /// Writes the file in the background and then says where it is, or that it could not be written. Not cancellable:
    /// cancelling would skip onSuccess, and with it the dialog of a failure.
    static final class Writing extends Task.Backgroundable {

        private final Project project;
        private final Request request;
        private final String fileName;
        private @Nullable IOException failure = null;

        Writing(@NotNull Project project, @NotNull Request request, @NotNull String fileName) {
            super(project, MetroBundle.message("export.progress"), false);
            this.project = project;
            this.request = request;
            this.fileName = fileName;
        }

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
            } else {
                WrittenFileNotice.show(project, MetricsView.TOOL_WINDOW_ID, "export.done", Path.of(fileName));
            }
        }
    }

    /// The file an export writes and its format.
    ///
    /// @param fileName the name the save dialog returned, with the extension of the format
    /// @param format   the format chosen in the list, or the one that another known extension typed in the save dialog
    ///                 names
    record Target(@NotNull String fileName, @NotNull ExportFormat format) {

        /// @param chosen the name the save dialog returned
        static @NotNull Target of(@NotNull String chosen, @NotNull ExportFormat format) {
            // The native save panel of macOS adds the extension of the filter, such as `.csv`, to a name that ends in
            // another: `report.sarif` comes back as `report.sarif.csv` (MTR-109)
            final String fileName =
                    AddedExtension.strip(chosen, format.filterExtension(), ExportFormat::hasExtension);
            if (!ExportFormat.hasExtension(fileName)) {
                return new Target(fileName + '.' + format.extension(), format);
            }
            final ExportFormat named = ExportFormat.of(fileName);
            // `.json` does not say which of the formats of JSON files it is: the one chosen
            return new Target(fileName, named == ExportFormat.JSON && format.isJson() ? format : named);
        }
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
            final ExportContent ofView = content == ExportContent.SHOWN_ROWS && view.showsFilteredSummary()
                    ? ExportContent.SHOWN_HOT_SPOTS : content;
            return new Request(shown.run(), shown.profile(), shown.rows(), format, ofView, csvOptions,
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
     * @return the name the save dialog offers, after the project: `my-project-metrics.csv`
     */
    static @NotNull String suggestedFileName(@NotNull String projectName, @NotNull ExportFormat format) {
        return namePrefix(projectName) + "metrics." + format.extension();
    }

    /// The start of a file name after the project: `my-project-`, or nothing for a project without a name that a file
    /// can have.
    static @NotNull String namePrefix(@NotNull String projectName) {
        final String name = FileUtil.sanitizeFileName(projectName, false);
        return name.isEmpty() ? "" : name + '-';
    }
}
