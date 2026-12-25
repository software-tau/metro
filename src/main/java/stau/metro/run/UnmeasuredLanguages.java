package stau.metro.run;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.settings.RunSettings;

import java.util.Collection;
import java.util.List;

/// Whether a project has files of a language that the plugin measures only through an optional language support
/// ([LanguageSupport]) and that no support registered now could measure: Kotlin files with the Kotlin plugin disabled.
/// A run then lacks their elements though they exist ([MetricsRun#hasUnmeasuredLanguage]).
public final class UnmeasuredLanguages {

    private static final @NonNls String SCRIPT_EXTENSION = "kts";
    // The extensions of Kotlin, measured only with the Kotlin plugin, through the Kotlin language support
    private static final @NonNls List<String> EXTENSIONS = List.of("kt", SCRIPT_EXTENSION);
    private static final @NonNls String GRADLE_SCRIPT = ".gradle.kts";

    private UnmeasuredLanguages() {
    }

    /// Whether Kotlin files may be what a run that measured no file lacks: no language support is registered now, as
    /// with the Kotlin plugin disabled, and the run does not know that there were none
    /// ([MetricsRun#hasUnmeasuredLanguage]).
    public static boolean mayLackKotlin(@NotNull MetricsRun run) {
        return run.hasUnmeasuredLanguage() && LanguageSupport.EXTENSION_POINT_NAME.getExtensionList().isEmpty();
    }

    /// Whether a file of the content of the project has one of those extensions and no support may handle it
    /// ([LanguageSupport#mayHandle]). Reads the file name index, so it is called in a smart-mode read action.
    static boolean inProject(@NotNull Project project) {
        final List<LanguageSupport> supports = LanguageSupport.EXTENSION_POINT_NAME.getExtensionList();
        final GlobalSearchScope scope = GlobalSearchScope.projectScope(project);
        for (String extension : EXTENSIONS) {
            for (VirtualFile file : FilenameIndex.getAllFilesByExt(project, extension, scope)) {
                ProgressManager.checkCanceled();
                if (isUnsupported(file, supports)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Whether one of the files is of the content of the project, has one of those extensions and no support may handle
    /// it. A script counts only when the settings measure it: any other would be left out with its support too. Called
    /// in a smart-mode read action.
    static boolean among(@NotNull Project project, @NotNull Collection<? extends VirtualFile> files) {
        final List<LanguageSupport> supports = LanguageSupport.EXTENSION_POINT_NAME.getExtensionList();
        final GlobalSearchScope scope = GlobalSearchScope.projectScope(project);
        final RunSettings settings = RunSettings.effective(project);
        return files.stream().anyMatch(file -> hasOneOfTheExtensions(file) && file.isValid()
                && scope.contains(file) && isMeasuredWithItsSupport(file, settings) && isUnsupported(file, supports));
    }

    // A file such as LICENSE has none, and a list made with List.of refuses to look for null
    private static boolean hasOneOfTheExtensions(VirtualFile file) {
        final String extension = file.getExtension();
        return extension != null && EXTENSIONS.contains(extension);
    }

    private static boolean isMeasuredWithItsSupport(VirtualFile file, RunSettings settings) {
        if (!SCRIPT_EXTENSION.equals(file.getExtension())) {
            return true;
        }
        return file.getName().endsWith(GRADLE_SCRIPT)
                ? settings.measuresGradleScripts() : settings.measureKotlinScripts();
    }

    private static boolean isUnsupported(VirtualFile file, List<LanguageSupport> supports) {
        return supports.stream().noneMatch(support -> support.mayHandle(file));
    }
}
