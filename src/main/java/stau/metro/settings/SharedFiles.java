package stau.metro.settings;

import com.intellij.openapi.project.Project;
import com.intellij.util.PathUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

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
        return projectFile != null && projectFile.endsWith(PROJECT_FILE_EXTENSION) ? PathUtil.getFileName(projectFile)
                : Project.DIRECTORY_STORE_FOLDER + "/" + fileName;
    }
}
