package stau.metro.export;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/// The address of a file of the project and a line of it in a repository hosted online, for the cells of the summary in
/// Markdown: the base, up to the commit (`https://github.com/org/repo/blob/<sha>`), the path of the file from the root
/// of the repository, and `#L<line>`. The path of a [SourceLocation] is relative to the project directory, which may be
/// a directory of the repository, so the path of the project in it goes first.
///
/// The address is percent-encoded, so that a space, a parenthesis or a non-ASCII letter in a path or in the base does
/// not end the link in Markdown.
public final class FileLinks {

    @NonNls
    private static final String DOT_GIT = ".git";
    // The characters that need no encoding in a path (RFC 3986, unreserved), besides the separator
    private static final String UNRESERVED = "-._~";
    // What a base given by the user may hold that ends or breaks the destination of a Markdown link
    private static final String BASE_UNSAFE = " ()<>\\|`\"";

    private final String base;
    private final String prefix;

    /// @param base       the address up to the commit, such as `https://github.com/org/repo/blob/0123abc`; a final
    ///                   `/` is dropped
    /// @param projectDir the path of the project directory from the root of the repository, with `/` between the
    ///                   directories; empty when the project is the repository
    public FileLinks(@NotNull String base, @NotNull String projectDir) {
        this.base = encodeBase(base);
        final String trimmed = projectDir.replaceAll("^/+|/+$", "");
        prefix = trimmed.isEmpty() ? "" : encodePath(trimmed) + '/';
    }

    /// @param base       the address up to the commit, or `null` for no links
    /// @param projectDir the project directory
    /// @return the links of the files of the project, or `null` when there is no base or the project is not in a Git
    ///         working tree: the directory itself or the nearest one above it with a `.git` (a directory, or a file in
    ///         a linked worktree or a submodule), as the CI command finds the repository of `--changed-since`
    public static @Nullable FileLinks of(@Nullable String base, @NotNull Path projectDir) {
        // The search for .git mirrors GitChangedFilesProvider.rootOf: the Git plugin is optional, so this class, which
        // the command uses with or without it, cannot call that one
        if (base == null) {
            return null;
        }
        final Path directory;
        try {
            directory = projectDir.toRealPath();
        } catch (IOException e) {
            return null;
        }
        for (Path path = directory; path != null; path = path.getParent()) {
            if (Files.exists(path.resolve(DOT_GIT))) {
                final StringBuilder relative = new StringBuilder();
                for (Path name : path.relativize(directory)) {
                    if (!name.toString().isEmpty()) {
                        relative.append(relative.isEmpty() ? "" : "/").append(name);
                    }
                }
                return new FileLinks(base, relative.toString());
            }
        }
        return null;
    }

    /// @return the address of the line where the element is declared
    public @NotNull String url(@NotNull SourceLocation location) {
        return base + '/' + prefix + encodePath(location.path()) + "#L" + location.startLine();
    }

    private static String encodeBase(String base) {
        final String trimmed = base.replaceAll("/+$", "");
        final StringBuilder encoded = new StringBuilder(trimmed.length());
        for (char c : trimmed.toCharArray()) {
            if (BASE_UNSAFE.indexOf(c) >= 0) {
                encoded.append(String.format("%%%02X", (int) c));
            } else {
                encoded.append(c);
            }
        }
        return encoded.toString();
    }

    private static String encodePath(String path) {
        final StringBuilder encoded = new StringBuilder(path.length() + 8);
        for (byte b : path.getBytes(StandardCharsets.UTF_8)) {
            final char c = (char) (b & 0xFF);
            if (c < 0x80 && (Character.isLetterOrDigit(c) || UNRESERVED.indexOf(c) >= 0 || c == '/')) {
                encoded.append(c);
            } else {
                encoded.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return encoded.toString();
    }
}
