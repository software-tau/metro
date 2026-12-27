package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;

/// Finds where the element of a row is declared, for the exports of the hot spots as issues. [PsiSourceLocator] reads
/// it from the code of the project; a test gives the places by hand.
@FunctionalInterface
public interface SourceLocator {

    /// A locator that finds nothing: every hot spot is left out of an issues export.
    SourceLocator NONE = (level, element) -> null;

    /// @param element the name of the row, as the results have it
    /// @return where the element is declared, or `null` when it has no file of its own (a package, a module, a file
    /// type or the project), its file is outside the root of the project, or it can no longer be found
    @Nullable SourceLocation locate(@NotNull MetricLevel level, @NotNull String element);

    /// The directory that the paths of the locations are relative to, from the root of its Git repository, with `/`
    /// between the directories: `services/shop` for a project in that subdirectory. For the readers that look for the
    /// files from the root of the repository and take no other base (GitHub and GitLab). Empty when the directory is the
    /// root of a repository or is in none, and here. It can look for the repository on disk each time.
    default @NonNls @NotNull String directoryInRepository() {
        return "";
    }

    /// The path of a location from the root of the repository.
    ///
    /// @param directoryInRepository what [#directoryInRepository] gives; empty for the path as it is
    static @NonNls @NotNull String pathInRepository(@NotNull @NonNls String directoryInRepository,
                                                    @NotNull SourceLocation location) {
        return directoryInRepository.isEmpty() ? location.path() : directoryInRepository + "/" + location.path();
    }
}
