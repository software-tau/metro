package stau.metro.git;

import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryChangeListener;
import org.jetbrains.annotations.NotNull;
import stau.metro.newcode.NewCode;

/// Looks again at which code is new when a repository changes: another branch, a commit, a merge... Registered in
/// `stau.metro.git.xml`.
public final class GitRefresh implements GitRepositoryChangeListener {

    @Override
    public void repositoryChanged(@NotNull GitRepository repository) {
        NewCode.versionsChanged(repository.getProject());
    }
}
