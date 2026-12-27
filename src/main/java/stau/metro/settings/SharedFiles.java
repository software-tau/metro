package stau.metro.settings;

import com.intellij.openapi.project.Project;
import com.intellij.util.PathUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/// The files of a project that its team shares, as the texts name them, which often ask to commit them.
public final class SharedFiles {

    @NonNls
    private static final String PROJECT_FILE_EXTENSION = ".ipr";

    private SharedFiles() {
    }

    /// @param fileName the name of the file in `.idea`
    /// @return the path from the directory of the project, as `.idea/stau-metro-run.xml`; for a project stored in a
    /// file, which keeps everything there, the name of that file
    public static @NotNull @NonNls String pathOf(@Nullable Project project, @NotNull @NonNls String fileName) {
        final String projectFile = project == null ? null : project.getProjectFilePath();
        return projectFile != null && isStoredInFile(project) ? PathUtil.getFileName(projectFile)
                : Project.DIRECTORY_STORE_FOLDER + "/" + fileName;
    }

    /// Whether the project is stored in a file, which keeps all its settings, and not in the directory `.idea`.
    public static boolean isStoredInFile(@NotNull Project project) {
        final String projectFile = project.getProjectFilePath();
        return projectFile != null && projectFile.endsWith(PROJECT_FILE_EXTENSION);
    }

    /// Whether a file is one that a whole project is stored in.
    static boolean isProjectFile(@NotNull Path file) {
        return file.toString().endsWith(PROJECT_FILE_EXTENSION);
    }

    /// A shared file on disk, whether it is there or not, or `null` for the default project; for a project stored in a
    /// file, that file.
    ///
    /// @param fileName its name in `.idea`
    public static @Nullable Path fileOf(@NotNull Project project, @NotNull @NonNls String fileName) {
        final String projectFile = project.getProjectFilePath();
        if (projectFile == null) {
            return null;
        }
        final Path path = Path.of(projectFile);
        return isProjectFile(path) ? path : path.resolveSibling(fileName);
    }

    /// The directory of the project, which has the `.idea` directory or the file that it is stored in, or `null` for
    /// the default project.
    public static @Nullable Path directoryOf(@NotNull Project project) {
        final String projectFile = project.getProjectFilePath();
        final Path parent = projectFile == null ? null : Path.of(projectFile).getParent();
        return parent == null || isStoredInFile(project) ? parent : parent.getParent();
    }
}
