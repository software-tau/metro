package stau.metro.sharing;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/// The rule that makes Git ignore a file, as `git check-ignore -v` names it.
///
/// @param source  the file with the rule: a `.gitignore`, the `.git/info/exclude` of a repository or the file that
///                `core.excludesFile` names, which is of the user and not of the project
/// @param line    its line there, from 1
/// @param pattern the pattern, without the spaces that Git leaves out at the end of the line
public record IgnoreRule(@NotNull Path source, int line, @NotNull @NonNls String pattern) {

    /// The name of the files with rules that are shared with the code they are next to.
    static final @NonNls String GITIGNORE = ".gitignore";

    /// Whether the rule is shared with the repository, in a `.gitignore`; the others are only of this computer.
    public boolean isShared() {
        return GITIGNORE.equals(source.getFileName().toString());
    }
}
