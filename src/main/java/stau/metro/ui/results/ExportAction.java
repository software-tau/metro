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
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.export.CsvOptions;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.export.PsiSourceLocator;
import stau.metro.export.SourceLocator;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.StauMetroConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
        descriptor.withExtensionFilter(MetroBundle.message("export.files"), ExportFormat.filterExtensions());
        final String basePath = project.getBasePath();
        final VirtualFileWrapper target = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project)
                .save(basePath == null ? null : Path.of(basePath), suggestedFileName(project.getName()));
        if (target == null) {
            return;
        }
        final String chosen = target.getFile().getAbsolutePath();
        final String fileName = withExportExtension(chosen);
        // The save dialog asked about replacing the file it was given, not the one the name was corrected to
        if (!fileName.equals(chosen) && Files.exists(Path.of(fileName)) && Messages.showYesNoDialog(project,
                MetroBundle.message("ui.export.replace", fileName), MetroBundle.message("ui.export.replace.title"),
                Messages.getWarningIcon()) != Messages.YES) {
            return;
        }
        // The choices are asked for after the file, once its format is known; cancelling them cancels the export. For
        // a JSON file the dialog also asks which JSON: the export of the results or the SonarQube issues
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
     * @param acceptances the acceptances of the project: the Summary leaves their values out, as SonarQube does, and
     *                   SARIF suppresses them
     * @param showAccepted whether the tables show the rows whose every warning is accepted
     * @param locator    where the elements of the run are declared, for SARIF and SonarQube, relative to the
     *                   directory of the project
     */
    record Request(@NotNull MetricsRun run, @NotNull MetricsProfile profile, @Nullable MetricsRun snapshot,
                   boolean onlyWarnings, @NotNull ExportFormat format, @NotNull ExportContent content,
                   @NotNull CsvOptions csvOptions, @NotNull Acceptances acceptances, boolean showAccepted,
                   @NotNull SourceLocator locator) {

        static @NotNull Request of(@NotNull MetricsView view, @NotNull Project project, @NotNull ExportFormat format,
                                   @NotNull ExportContent content, @NotNull CsvOptions csvOptions) {
            final MetricsRun run = view.getCurrentRun();
            return new Request(run, new MetricsProfile(view.getCurrentProfile()), view.getSnapshotRun(),
                    view.isShowOnlyWarnings(), format, content, csvOptions, ProjectBaseline.acceptancesOf(project),
                    view.isShowAccepted(), PsiSourceLocator.of(project, run));
        }

        /** Picks the rows the tables show, if that is what is asked for, and writes the file */
        void writeTo(@NotNull String fileName) throws IOException {
            final MetricsRun toExport = content.runToExport(run, profile, snapshot, onlyWarnings,
                    showAccepted ? Acceptances.NONE : acceptances);
            format.exporter(toExport, profile, content, csvOptions, acceptances, locator).export(fileName);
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
        final String added = '.' + ExportFormat.CSV.extension();
        if (StringUtil.endsWithIgnoreCase(fileName, added)) {
            final String typed = fileName.substring(0, fileName.length() - added.length());
            if (ExportFormat.hasExtension(typed)) {
                return typed;
            }
        }
        return fileName;
    }

    /**
     * @return the name the save dialog offers, after the project: `my-project-metrics.csv`
     */
    static @NotNull String suggestedFileName(@NotNull String projectName) {
        final String name = FileUtil.sanitizeFileName(projectName, false);
        return (name.isEmpty() ? "" : name + '-') + "metrics." + ExportFormat.CSV.extension();
    }
}
