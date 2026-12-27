package stau.metro.vcs;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.changes.ChangeListListener;
import org.jetbrains.annotations.NotNull;
import stau.metro.newcode.NewCode;

/// Looks again at which code is new when the IDE has read the changes of the project: after a commit, a rollback, a file
/// added... Registered in `stau.metro.vcs.xml`.
public final class ChangeListRefresh implements ChangeListListener {

    private final Project project;

    public ChangeListRefresh(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public void changeListUpdateDone() {
        NewCode.versionsChanged(project);
    }

    // The files that are ignored or not under version control are known later than the changes
    @Override
    public void unchangedFileStatusChanged(boolean upToDate) {
        UnversionedFiles.getInstance(project).setUpToDate(upToDate);
        NewCode.versionsChanged(project);
    }
}
