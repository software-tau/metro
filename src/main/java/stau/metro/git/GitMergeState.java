package stau.metro.git;

import com.intellij.dvcs.repo.Repository;
import com.intellij.openapi.project.Project;
import com.intellij.vcsUtil.VcsUtil;
import git4idea.repo.GitRepositoryManager;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.changes.MergeState;

import java.util.Collection;

/// Whether the repository of some file is in the middle of a merge, which its next commit concludes.
public final class GitMergeState implements MergeState {

    @Override
    public boolean isMerging(@NotNull Project project, @NotNull Collection<@NonNls String> paths) {
        final GitRepositoryManager repositories = GitRepositoryManager.getInstance(project);
        return paths.stream().map(path -> repositories.getRepositoryForFileQuick(VcsUtil.getFilePath(path, false)))
                .anyMatch(repository -> repository != null && repository.getState() == Repository.State.MERGING);
    }
}
