package stau.metro.settings;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.SystemInfoRt;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

/// The list of code of a project that is not measured, as `src/legacy` or `**/generated`: paths from the project
/// directory, whose language [PathPattern] describes. A project keeps it in `.idea/stau-metro-run.xml`
/// ([ProjectRunSettings]), for the IDE as for the CI command.
///
/// What it covers is as generated code left out: it has no rows and adds nothing to its package, its module, its file
/// type or the project, and has no hints nor problems in the editor. The rest of the code keeps its values: a class
/// that uses one of the list still depends on it.
///
/// Immutable, and compiled once. A text of the list that is not a pattern ([#problemOf]) covers nothing and stays in
/// the list, where the settings page and the results show it; the CI command does not measure with one.
public final class ExcludedCode {

    /// The list of a project that measures all its code.
    public static final ExcludedCode NONE = new ExcludedCode(List.of());

    // A text of the list as written, compiled; null for one that is not a pattern
    private record Entry(@NotNull String text, @Nullable PathPattern pattern) {

        private boolean covers(String[] path) {
            return pattern != null && pattern.covers(path);
        }

        private boolean isOf(String[] path) {
            return pattern != null && pattern.isOf(path);
        }
    }

    // Sorted by text, each once
    private final List<Entry> entries;

    private ExcludedCode(List<Entry> entries) {
        this.entries = entries;
    }

    /// @param patterns the texts, in any order; a text more than once counts once
    public static @NotNull ExcludedCode of(@NotNull Collection<String> patterns) {
        return patterns.isEmpty() ? NONE : new ExcludedCode(new TreeSet<>(patterns).stream()
                .map(text -> new Entry(text, PathPattern.problemOf(text) == null ? PathPattern.of(text) : null))
                .toList());
    }

    /// The list of the project as it is now; [#NONE] without a project. From any thread.
    public static @NotNull ExcludedCode of(@Nullable Project project) {
        return ProjectRunSettings.isAvailable(project) ? ProjectRunSettings.getInstance(project).getExcluded() : NONE;
    }

    /// Whether the list of the project leaves the file or directory out. From any thread.
    public static boolean contains(@NotNull Project project, @NotNull VirtualFile file) {
        final ExcludedCode excluded = of(project);
        if (excluded.isEmpty()) {
            return false;
        }
        final String path = pathOf(project, file);
        return path != null && excluded.covers(path);
    }

    /// The path of the file as the list has it: from the project directory, with `..` for what is outside it.
    ///
    /// @return `null` for the project directory and those that contain it, or without a way from it (another drive)
    public static @Nullable @NonNls String pathOf(@NotNull Project project, @NotNull VirtualFile file) {
        final String base = project.getBasePath();
        if (base == null) {
            return null;
        }
        final String path = file.getPath();
        // Nearly all the files, and asked for each one several times in a run
        if (path.length() > base.length() + 1 && path.charAt(base.length()) == '/' && path.startsWith(base)) {
            return path.substring(base.length() + 1);
        }
        final String relative = relativePath(base, path);
        // The build tool may give the content roots without the symbolic links of the path the project was opened with
        final VirtualFile directory = LocalFileSystem.getInstance().findFileByPathIfCached(base);
        final String real = directory == null ? null : directory.getCanonicalPath();
        final String fromReal = real == null || real.equals(base) ? null : relativePath(real, path);
        return fromReal != null && (relative == null || fromReal.length() < relative.length()) ? fromReal : relative;
    }

    /// The path of the file as an entry of the list that says just it, `null` when there can be none: for the project
    /// directory, those that contain it, and the few names that mean something else in a pattern.
    public static @Nullable @NonNls String entryFor(@NotNull Project project, @NotNull VirtualFile file) {
        final String path = pathOf(project, file);
        return path != null && of(List.of(path)).covers(path) ? path : null;
    }

    static @Nullable String relativePath(@NotNull String base, @NotNull String path) {
        final String[] from = PathPattern.split(base);
        final String[] to = PathPattern.split(path);
        int common = 0;
        while (common < from.length && common < to.length && isSameName(from[common], to[common])) {
            common++;
        }
        // The first name of an absolute path is empty, or the drive
        if (common == 0 || common == to.length) {
            return null;
        }
        return Stream.concat(Stream.generate(() -> PathPattern.PARENT).limit(from.length - common),
                Stream.of(to).skip(common)).reduce((one, other) -> one + PathPattern.SEPARATOR + other).orElseThrow();
    }

    // The project directory is of this machine, and may be written as its file system allows; the rest of the path never
    private static boolean isSameName(String one, String other) {
        return SystemInfoRt.isFileSystemCaseSensitive ? one.equals(other) : one.equalsIgnoreCase(other);
    }

    /// Why a text is not a pattern of the list, in the language of the plugin; `null` if it is one.
    public static @Nullable @Nls String problemOf(@NotNull String text) {
        final PathPattern.Problem problem = PathPattern.problemOf(text);
        return problem == null ? null : problem.message();
    }

    /// The texts of the list as written, those that are not patterns too: sorted, each once.
    public @NotNull List<String> patterns() {
        return entries.stream().map(Entry::text).toList();
    }

    /// The texts of the list that are not patterns ([#problemOf]), which cover nothing.
    public @NotNull List<String> invalid() {
        return entries.stream().filter(entry -> entry.pattern() == null).map(Entry::text).toList();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /// Whether every text of the other list is in this one, so that this one covers all that the other does.
    public boolean includes(@NotNull ExcludedCode other) {
        return patterns().containsAll(other.patterns());
    }

    /// Whether the list covers the file or directory: itself, or a directory that contains it.
    ///
    /// @param path its path from the project directory ([#pathOf])
    public boolean covers(@NotNull String path) {
        final String[] names = PathPattern.split(path);
        for (Entry entry : entries) {
            if (entry.covers(names)) {
                return true;
            }
        }
        return false;
    }

    /// The patterns of the list that cover the file or directory ([#covers]), as written.
    public @NotNull List<String> covering(@NotNull String path) {
        final String[] names = PathPattern.split(path);
        return entries.stream().filter(entry -> entry.covers(names)).map(Entry::text).toList();
    }

    /// This list with the texts too.
    public @NotNull ExcludedCode with(@NotNull Collection<String> added) {
        return of(Stream.concat(patterns().stream(), added.stream()).toList());
    }

    /// This list without the patterns that say just these files and directories. Another pattern may still cover them.
    ///
    /// @param paths their paths from the project directory ([#pathOf])
    public @NotNull ExcludedCode without(@NotNull Collection<String> paths) {
        final List<String[]> names = paths.stream().map(PathPattern::split).toList();
        return of(entries.stream().filter(entry -> names.stream().noneMatch(entry::isOf)).map(Entry::text).toList());
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ExcludedCode list && patterns().equals(list.patterns());
    }

    @Override
    public int hashCode() {
        return patterns().hashCode();
    }

    @Override
    public String toString() {
        return patterns().toString();
    }
}
