package stau.metro.vcs;

import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.checkin.CommitProblem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/// Gives the tests of other packages what the commit check says ([CommitMetricsCheck]).
public final class CommitChecks {

    private CommitChecks() {
    }

    public static @Nullable CommitProblem check(@NotNull Project project, @NotNull List<Change> changes,
                                                @NotNull ProgressIndicator progress) {
        return new CommitMetricsCheck(project).check(changes, progress, CommitMetricsCheck.LIMIT);
    }
}
