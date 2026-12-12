package stau.metro.run;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;

import java.util.List;

/// Whether a project has files of a language that the plugin measures only through an optional language support
/// ([LanguageSupport]) and that no support registered now could measure: Kotlin files with the Kotlin plugin disabled.
/// A run then lacks their elements though they exist ([MetricsRun#hasUnmeasuredLanguage]).
final class UnmeasuredLanguages {

    // The extensions of Kotlin, measured only with the Kotlin plugin, through the Kotlin language support
    private static final @NonNls List<String> EXTENSIONS = List.of("kt", "kts");

    private UnmeasuredLanguages() {
    }

    /// Whether a file of the content of the project has one of those extensions and no support may handle it
    /// ([LanguageSupport#mayHandle]). Reads the file name index, so it is called in a smart-mode read action.
    static boolean inProject(@NotNull Project project) {
        final List<LanguageSupport> supports = LanguageSupport.EXTENSION_POINT_NAME.getExtensionList();
        final GlobalSearchScope scope = GlobalSearchScope.projectScope(project);
        for (String extension : EXTENSIONS) {
            for (VirtualFile file : FilenameIndex.getAllFilesByExt(project, extension, scope)) {
                ProgressManager.checkCanceled();
                if (supports.stream().noneMatch(support -> support.mayHandle(file))) {
                    return true;
                }
            }
        }
        return false;
    }
}
