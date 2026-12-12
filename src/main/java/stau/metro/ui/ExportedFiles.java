package stau.metro.ui;

import com.intellij.openapi.vfs.VfsUtil;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/// Tells the virtual file system of the IDE about a file that an export wrote with `java.nio`, which it does not
/// watch: until the next refresh the file would not appear in the Project view, and a file that was replaced would
/// keep its old content in the VFS and in an editor that has it open.
public final class ExportedFiles {

    private ExportedFiles() {
    }

    /// Finds the file in the virtual file system, which makes a new file appear, and marks it dirty, so that a file
    /// that was replaced is reloaded. The reloading is asynchronous: it does not wait for the refresh, nor depend on
    /// the modality of the dialog that is open. Call it outside a read action.
    ///
    /// @param file the file the export wrote
    public static void refresh(@NotNull Path file) {
        VfsUtil.markDirtyAndRefresh(true, false, false, file.toAbsolutePath().toFile());
    }
}
