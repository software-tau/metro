package stau.metro.frequency;

import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/// The commits that changed some files. A file without a count is missing.
///
/// @param commits  by file
/// @param problems why the files of a repository have no count, in plain text and in the language of the plugin; one
///                 for each repository that could not be counted
public record CommitCounts(@NotNull Map<VirtualFile, Integer> commits, @NotNull List<String> problems) {

    public CommitCounts {
        commits = Map.copyOf(commits);
        problems = List.copyOf(problems);
    }
}
