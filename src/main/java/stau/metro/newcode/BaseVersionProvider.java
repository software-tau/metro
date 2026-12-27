package stau.metro.newcode;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// Tells since when the code of a file is new: since it left the main branch, or since the last commit. The
/// implementations are registered by optional descriptors that depend on the version control system; the first one that
/// answers counts. Whoever registers one tells [NewCode#versionsChanged(Project)] when its answers may be others.
public interface BaseVersionProvider {

    ExtensionPointName<BaseVersionProvider> EP_NAME = ExtensionPointName.create("stau.metro.baseVersionProvider");

    /// The version to compare the file with, or `null` if this provider has none for it, as for a file that is not under
    /// version control. It may run the system, so it is neither for the EDT nor for a read action.
    @Nullable BaseVersion baseOf(@NotNull Project project, @NotNull VirtualFile file);

    /// The version control system may have others now, so whatever was found out for several files at once has to be
    /// found out again. From any thread, and often: it only forgets.
    default void versionsChanged(@NotNull Project project) {
    }
}
