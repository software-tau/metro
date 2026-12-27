package stau.metro.ui;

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
import stau.metro.i18n.MetroBundle;

import javax.swing.JComponent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/// Writes an image to a file for the user: Export Chart... of the dialogs with charts and Export Map... of the results.
/// Asks for a PNG or SVG file, writes the image to it in the background and says where it is.
///
/// @param toolWindowId the tool window that says it once the parent is no longer shown
/// @param parent       what shows the image, for the dialogs and the notice of the export
public record ImageFiles(@NotNull Project project, @NonNls @NotNull String toolWindowId, @NotNull JComponent parent) {

    private static final Logger LOG = Logger.getInstance(ImageFiles.class);

    /// Writes an image to the file that the user chooses.
    ///
    /// @param title the title of the dialogs, the name of the action
    /// @param hint  what the save dialog says it writes
    /// @param name  the name of the file until the user says otherwise, without its extension ([#nameOf])
    public void export(@NotNull ImageExport export, @NotNull @Nls String title, @NotNull @Nls String hint,
                       @NotNull String name) {
        final FileSaverDescriptor descriptor = new FileSaverDescriptor(title, hint);
        descriptor.withExtensionFilter(MetroBundle.message("image.export.files"),
                ImageExport.Format.PNG.extension(), ImageExport.Format.SVG.extension());
        final VirtualFileWrapper target = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, parent)
                .save(startDirectory(), name);
        if (target == null) {
            return;
        }
        final String chosen = target.getFile().getAbsolutePath();
        final String fileName = ImageExport.Format.withExtension(chosen);
        if (AddedExtension.replacesAnotherFile(chosen, fileName) && Messages.showYesNoDialog(parent,
                MetroBundle.message("ui.export.replace", fileName), MetroBundle.message("ui.export.replace.title"),
                Messages.getWarningIcon()) != Messages.YES) {
            return;
        }
        // What needs Swing is done here; encoding and writing are left to the background
        final ImageExport.Ready ready;
        try {
            ready = export.prepare(ImageExport.Format.of(fileName));
        } catch (IOException e) {
            showFailure(title, Path.of(fileName), e);
            return;
        }
        writeInBackground(ready, title, Path.of(fileName));
    }

    /// Writes the image and tells the VFS about the file, as the background task of the export does
    public static void writeAndRefresh(@NotNull ImageExport.Ready ready, @NotNull Path file) throws IOException {
        ready.writeTo(file);
        ExportedFiles.refresh(file);
    }

    /// Encodes and writes the image in a background task, so that a large map or a PNG at twice the size does not
    /// freeze the IDE, then refreshes the file in the VFS so that the Project view shows it. A notice over the parent
    /// says where the file is; a failure is shown as a dialog. The task cannot be cancelled: cancelling would drop both
    /// and leave a half written export.
    public void writeInBackground(@NotNull ImageExport.Ready ready, @NotNull @Nls String title, @NotNull Path file) {
        new Task.Backgroundable(project, MetroBundle.message("image.export.progress"), false) {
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
                    showFailure(title, file, failure);
                } else {
                    WrittenFileNotice.showOver(parent, project, toolWindowId, "image.export.done", file);
                }
            }
        }.queue();
    }

    private void showFailure(@Nls String title, Path file, IOException failure) {
        LOG.warn("Stau Metro could not export an image to " + file, failure);
        Messages.showErrorDialog(parent, MetroBundle.message("image.export.failed", file,
                Objects.toString(failure.getMessage(), failure.toString())), title);
    }

    // The directory of the project, where the save dialog of Export Results opens too; the dialog decides without it
    private @Nullable Path startDirectory() {
        final String basePath = project.getBasePath();
        return basePath == null ? null : Path.of(basePath);
    }

    /// @param subject what the image is of, as the abbreviation of a metric
    /// @param kind    which image of it, in lower case
    /// @return the name a file has until the user says otherwise: both, without what a file name cannot have
    public static @NotNull String nameOf(@NotNull @NonNls String subject, @NotNull @NonNls String kind) {
        return (subject + '-' + kind).replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("^_|_(?=-)", "");
    }
}
