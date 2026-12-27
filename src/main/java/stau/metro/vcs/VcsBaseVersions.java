package stau.metro.vcs;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.impl.LoadTextUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ChangeListManager;
import com.intellij.openapi.vcs.changes.ContentRevision;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.newcode.BaseVersion;
import stau.metro.newcode.BaseVersionProvider;

import java.util.List;
import java.util.function.Supplier;

/// The version of the last commit, from what the IDE knows of the changes with any version control system. A file without
/// changes has it on disk, so only its edits that are not saved are new.
public final class VcsBaseVersions implements BaseVersionProvider {

    // what it tells of the version is the same whatever the file
    private record LastCommit(@NotNull Object id, @NotNull Supplier<@Nullable String> source) implements BaseVersion {

        @Override
        public @Nullable String branch() {
            return null;
        }

        @Override
        public @Nullable String text() {
            return source.get();
        }
    }

    @Override
    public @Nullable BaseVersion baseOf(@NotNull Project project, @NotNull VirtualFile file) {
        final ChangeListManager lists = ChangeListManager.getInstance(project);
        if (ProjectLevelVcsManager.getInstance(project).getVcsFor(file) == null || lists.isIgnoredFile(file)) {
            return null;
        }
        final Change change = lists.getChange(file);
        if (change == null && !lists.isUnversioned(file)) {
            return new LastCommit(file.getModificationStamp(),
                    () -> ReadAction.computeBlocking(() -> LoadTextUtil.loadText(file).toString()));
        }
        final ContentRevision before = change == null ? null : change.getBeforeRevision();
        return before == null ? new LastCommit("new", () -> null)
                : new LastCommit(List.of(before.getRevisionNumber().asString(), before.getFile().getPath()),
                () -> ChangedTexts.contentOf(before));
    }
}
