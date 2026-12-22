package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

/// Where an element is declared in the sources, for the exports of the hot spots as issues (SARIF, SonarQube and
/// GitLab Code Quality).
///
/// @param path      the file, relative to the root of the project, with `/` between the directories and no leading `/`
/// @param startLine the first line of the declaration, from 1, without the comment that documents it
/// @param endLine   the last line of the declaration, from 1; never before the first
public record SourceLocation(@NonNls @NotNull String path, int startLine, int endLine) {

    public SourceLocation {
        if (path.isEmpty() || path.startsWith("/")) {
            throw new IllegalArgumentException("Not a path relative to the project root: " + path);
        }
        if (startLine < 1 || endLine < startLine) {
            throw new IllegalArgumentException("Not a range of lines: " + startLine + "-" + endLine);
        }
    }
}
