package stau.metro.mcp;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.export.PsiSourceLocator;

/// A file or directory of the project that a tool is asked for, and its path in the answers: always relative to the
/// directory of the project.
///
/// @param relative the path, without a `/` at the start; empty for the directory of the project
record ProjectPath(@NotNull VirtualFile file, @NonNls @NotNull String relative) {

    /// Finds what the path says, also if it was created a moment ago by another program. Outside a read action, as it
    /// may read the disk.
    ///
    /// @param path relative to the directory of the project, or absolute and inside it
    /// @throws ToolError if it is not in the project
    static @NotNull ProjectPath find(@NotNull Project project, @NonNls @NotNull String path) {
        final VirtualFile root = PsiSourceLocator.directoryOf(project);
        if (root == null) {
            throw new ToolError("This project has no directory, so its files cannot be found by their path.");
        }
        final String relative = relativePath(root, FileUtil.toSystemIndependentName(path.strip()));
        if (relative == null) {
            throw new ToolError("'" + path + "' is outside the project. "
                    + "Give a path relative to the directory of the project.");
        }
        final VirtualFile file = relative.isEmpty() ? root
                : root.getFileSystem().refreshAndFindFileByPath(root.getPath() + '/' + relative);
        if (file == null || !VfsUtilCore.isAncestor(root, file, false)) {
            throw new ToolError("There is no '" + path + "' in the project. Give a path relative to the "
                    + "directory of the project, such as src/main/java/com/acme/Shop.java.");
        }
        return new ProjectPath(file, relative);
    }

    // null if it goes out of the directory
    private static @Nullable String relativePath(VirtualFile root, String path) {
        final String base = root.getPath();
        final String absolute = FileUtil.toCanonicalPath(FileUtil.isAbsolute(path) ? path : base + '/' + path, '/');
        if (absolute.equals(base)) {
            return "";
        }
        return absolute.startsWith(base + '/') ? absolute.substring(base.length() + 1) : null;
    }
}
