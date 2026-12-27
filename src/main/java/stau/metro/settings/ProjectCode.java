package stau.metro.settings;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/// The Java and Kotlin files of a project that a run may measure, told by their name and place, without reading them:
/// what can be excluded from the metrics ([ExcludedCode]) and what each path of that list covers. Generated code is
/// among them, whatever the measurement options say. In a read action, off the EDT.
public final class ProjectCode {

    // The files looked at in a directory to tell whether it has code; with more of them and no code yet, it may have
    private static final int MAX_LOOKED_AT = 5_000;

    private ProjectCode() {
    }

    /// Whether the file is one of them, or the directory has some.
    public static boolean isIn(@NotNull Project project, @NotNull VirtualFile file) {
        final ProjectFileIndex index = ProjectFileIndex.getInstance(project);
        final RunSettings settings = RunSettings.effective(project);
        if (!file.isDirectory()) {
            return isCode(index, settings, file);
        }
        final int[] lookedAt = {0};
        // false when a file ended it
        return !index.iterateContentUnderDirectory(file, each -> {
            ProgressManager.checkCanceled();
            return each.isDirectory() || !isCode(index, settings, each) && ++lookedAt[0] < MAX_LOOKED_AT;
        });
    }

    /// How much of the code a longer list of excluded code would leave out.
    ///
    /// @param now  how many files the list leaves out now
    /// @param then how many the longer one would
    /// @param all  how many there are
    public record LeftOut(int now, int then, int all) {

        /// Whether it is more than half of what is still measured.
        public boolean isMost() {
            return 2 * (then - now) > all - now;
        }
    }

    /// What the project would leave out if it excluded these paths too. It needs the indexes.
    ///
    /// @param added their entries of the list ([ExcludedCode#entryFor])
    public static @NotNull LeftOut leftOutWith(@NotNull Project project, @NotNull Collection<String> added) {
        final List<String> all = paths(project);
        final ExcludedCode now = ExcludedCode.of(project);
        final ExcludedCode then = now.with(added);
        return new LeftOut((int) all.stream().filter(now::covers).count(),
                (int) all.stream().filter(then::covers).count(), all.size());
    }

    /// The paths of all of them, as the list has them ([ExcludedCode#pathOf]). It needs the indexes.
    static @NotNull List<String> paths(@NotNull Project project) {
        final ProjectFileIndex index = ProjectFileIndex.getInstance(project);
        final RunSettings settings = RunSettings.effective(project);
        final List<String> paths = new ArrayList<>();
        for (String extension : RunSettings.EXTENSIONS) {
            for (VirtualFile file : FilenameIndex.getAllFilesByExt(project, extension,
                    GlobalSearchScope.projectScope(project))) {
                ProgressManager.checkCanceled();
                final String path = isCode(index, settings, file) ? ExcludedCode.pathOf(project, file) : null;
                if (path != null) {
                    paths.add(path);
                }
            }
        }
        return paths;
    }

    // The scripts are measured wherever they are; the rest, in the source roots
    private static boolean isCode(ProjectFileIndex index, RunSettings settings, VirtualFile file) {
        return settings.measures(file.getName()) && index.isInContent(file)
                && (index.isInSourceContent(file) || RunSettings.isScript(file.getName()));
    }
}
