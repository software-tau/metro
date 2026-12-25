package stau.metro.ui.charts;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.AddedExtension;
import stau.metro.ui.ExportedFiles;
import stau.metro.ui.WrittenFileNotice;
import stau.metro.ui.results.MetricsView;

import javax.swing.JComponent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Export Chart... of the dialogs with charts: asks for a PNG or SVG file, writes the chart to it in the background and
 * says where it is.
 */
final class ChartFiles {

    private static final Logger LOG = Logger.getInstance(ChartFiles.class);

    private ChartFiles() {
    }

    /**
     * Writes a chart to the file that the user chooses.
     *
     * @param parent the content of the dialog of the chart, for the dialogs and the notice of the export
     * @param hint   what the save dialog says it writes
     * @param name   the name of the file until the user says otherwise, without its extension
     */
    static void export(@NotNull Project project, @NotNull JComponent parent, @NotNull ChartExport export,
                       @NotNull @Nls String hint, @NotNull String name) {
        final FileSaverDescriptor descriptor =
                new FileSaverDescriptor(MetroBundle.message("charts.export.title"), hint);
        descriptor.withExtensionFilter(MetroBundle.message("charts.export.files"),
                ChartExport.Format.PNG.extension(), ChartExport.Format.SVG.extension());
        final VirtualFileWrapper target = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, parent)
                .save(startDirectory(project), name);
        if (target == null) {
            return;
        }
        final String chosen = target.getFile().getAbsolutePath();
        final String fileName = ChartExport.Format.withExtension(chosen);
        if (AddedExtension.replacesAnotherFile(chosen, fileName) && Messages.showYesNoDialog(parent,
                MetroBundle.message("ui.export.replace", fileName), MetroBundle.message("ui.export.replace.title"),
                Messages.getWarningIcon()) != Messages.YES) {
            return;
        }
        // What needs Swing is done here; encoding and writing are left to the background
        final ChartExport.Ready ready;
        try {
            ready = export.prepare(ChartExport.Format.of(fileName));
        } catch (IOException e) {
            showFailure(parent, Path.of(fileName), e);
            return;
        }
        writeInBackground(project, parent, ready, Path.of(fileName));
    }

    /// Writes the chart and tells the VFS about the file, as the background task of the export does
    static void writeAndRefresh(@NotNull ChartExport.Ready ready, @NotNull Path file) throws IOException {
        ready.writeTo(file);
        ExportedFiles.refresh(file);
    }

    /**
     * Encodes and writes the chart in a background task, so that a large map or a PNG at twice the size does not
     * freeze the IDE, then refreshes the file in the VFS so that the Project view shows it. A notice over the dialog
     * says where the file is; a failure is shown as a dialog. The task cannot be cancelled: cancelling would drop both
     * and leave a half written export.
     */
    static void writeInBackground(@NotNull Project project, @NotNull JComponent parent,
                                  @NotNull ChartExport.Ready ready, @NotNull Path file) {
        new Task.Backgroundable(project, MetroBundle.message("charts.export.progress"), false) {
            private IOException failure = null;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    writeAndRefresh(ready, file);
                } catch (IOException e) {
                    failure = e;
                }
            }

            @Override
            public void onSuccess() {
                if (failure != null) {
                    showFailure(parent, file, failure);
                } else {
                    WrittenFileNotice.showOver(parent, project, MetricsView.TOOL_WINDOW_ID, "charts.export.done",
                            file);
                }
            }
        }.queue();
    }

    private static void showFailure(@NotNull JComponent parent, @NotNull Path file, @NotNull IOException failure) {
        LOG.warn("Stau Metro could not export the chart to " + file, failure);
        Messages.showErrorDialog(parent, MetroBundle.message("charts.export.failed", file,
                Objects.toString(failure.getMessage(), failure.toString())),
                MetroBundle.message("charts.export.title"));
    }

    // The directory of the project, where the save dialog of Export Results opens too; the dialog decides without it
    private static @Nullable Path startDirectory(@NotNull Project project) {
        final String basePath = project.getBasePath();
        return basePath == null ? null : Path.of(basePath);
    }

    /**
     * @param chart what the chart is of, in lower case
     * @return the name a file has until the user says otherwise: the abbreviation of the metric and the chart
     */
    static @NotNull String defaultFileName(@NotNull Metric metric, @NotNull @NonNls String chart) {
        final String name = metric.getAbbreviation() + '-' + chart;
        return name.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("^_|_(?=-)", "");
    }
}
