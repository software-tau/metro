package stau.metro.vcs;

import com.intellij.diff.util.Side;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.FileStatus;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ChangeListChange;
import com.intellij.openapi.vcs.changes.ContentRevision;
import com.intellij.openapi.vcs.changes.CurrentContentRevision;
import com.intellij.openapi.vcs.ex.PartialLocalLineStatusTracker;
import com.intellij.openapi.vcs.impl.PartialChangesUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.ChangedText;
import stau.metro.changes.SourceNames;
import stau.metro.changes.UnreadableChangeException;

import java.util.List;

/// The two versions of the text of a change of the version control system. Reading the one before may run the system, so
/// it is neither for the EDT nor for a read action.
final class ChangedTexts {

    private ChangedTexts() {
    }

    /// The change as it is in the working copy, or `null` if it is not of a Java or Kotlin file.
    ///
    /// @throws UnreadableChangeException if the content before the change cannot be read
    static @Nullable ChangedText inWorkingCopy(@NotNull Change change) {
        return of(change, null);
    }

    /// The change as a commit takes it: some of its lines may be left out of the commit, in the editor or in the staging
    /// area.
    ///
    /// @throws UnreadableChangeException if the content before the change, or the one of the commit, cannot be read
    static @Nullable ChangedText inCommit(@NotNull Project project, @NotNull Change change) {
        final ContentRevision after = change.getAfterRevision();
        if (after == null || !SourceNames.contains(after.getFile().getName())) {
            return of(change, null);
        }
        return of(change, after instanceof CurrentContentRevision ? partOf(project, change) : contentOf(after));
    }

    private static @Nullable ChangedText of(Change change, @Nullable String committed) {
        final FilePath was = change.getBeforeRevision() == null ? null : change.getBeforeRevision().getFile();
        final FilePath is = change.getAfterRevision() == null ? null : change.getAfterRevision().getFile();
        final boolean measured = is != null && SourceNames.contains(is.getName());
        final boolean known = was != null && SourceNames.contains(was.getName());
        final VirtualFile file = measured ? fileOf(is) : null;
        if (file != null && change.getFileStatus() == FileStatus.MERGED_WITH_CONFLICTS) {
            return ChangedText.inConflict(file);
        }
        // a file that is gone since the IDE read the changes, or that is no longer of a language that is measured, is
        // as good as deleted
        return file == null && !known ? null : new ChangedText(file, known ? was.getName() : is.getName(),
                known ? contentOf(change.getBeforeRevision()) : null, file == null ? null : committed);
    }

    // The IDE may not know yet of a file that another program has just written, and to take it for deleted would be to
    // say nothing of it
    static @Nullable VirtualFile fileOf(@NotNull FilePath path) {
        final VirtualFile known = path.getVirtualFile();
        return known != null ? known : LocalFileSystem.getInstance().refreshAndFindFileByPath(path.getPath());
    }

    /// The content with the ends of line of the IDE.
    static @NotNull String contentOf(@NotNull ContentRevision revision) {
        final String name = revision.getFile().getName();
        try {
            final String content = revision.getContent();
            if (content == null) {
                throw new UnreadableChangeException(name, null);
            }
            return StringUtil.convertLineSeparators(content);
        } catch (VcsException e) {
            throw new UnreadableChangeException(name, e);
        }
    }

    // What the commit takes of the file, when some of its changes are left out of it or are in another changelist;
    // null when it takes the whole file
    private static @Nullable String partOf(Project project, Change change) {
        return ReadAction.computeBlocking(() -> {
            final PartialLocalLineStatusTracker lines = PartialChangesUtil.getPartialTracker(project, change);
            return lines == null || !lines.hasPartialChangesToCommit() ? null
                    // the version before with the lines of the commit put in it
                    : lines.getChangesToBeCommitted(Side.LEFT, change instanceof ChangeListChange inList
                    ? List.of(inList.getChangeListId()) : lines.getAffectedChangeListsIds(), true);
        });
    }
}
