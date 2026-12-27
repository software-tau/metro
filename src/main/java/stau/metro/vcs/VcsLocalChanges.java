package stau.metro.vcs;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.util.ProgressIndicatorUtils;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.VcsRoot;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ChangeListManager;
import com.intellij.openapi.vcs.changes.ContentRevision;
import com.intellij.openapi.vcs.changes.VcsDirtyScopeManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.ChangedText;
import stau.metro.changes.LocalChangesProvider;
import stau.metro.changes.SourceNames;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/// The changes that the IDE knows of the working copy, with any version control system: those of every changelist and
/// every root of the project, and the files that are not under version control yet.
public final class VcsLocalChanges implements LocalChangesProvider {

    // A large repository takes long, and the user can cancel
    private static final Duration UNVERSIONED_LIMIT = Duration.ofMinutes(1);

    @Override
    public boolean isAvailable(@NotNull Project project) {
        return !project.isDisposed() && ProjectLevelVcsManager.getInstance(project).hasActiveVcss();
    }

    @Override
    public @NotNull List<ChangedText> changes(@NotNull Project project) {
        final ChangeListManager lists = upToDateLists(project);
        final List<ChangedText> texts = new ArrayList<>();
        final Set<VirtualFile> files = new LinkedHashSet<>();
        for (final Change change : lists.getAllChanges()) {
            ProgressManager.checkCanceled();
            final ChangedText text = ChangedTexts.inWorkingCopy(change);
            // a file with lines in several changelists can come once for each
            if (text != null && (text.file() == null || files.add(text.file()))) {
                texts.add(text);
            }
        }
        for (final VirtualFile file : unversioned(lists)) {
            if (files.add(file)) {
                texts.add(new ChangedText(file, file.getName(), null, null));
            }
        }
        return texts;
    }

    @Override
    public @NotNull Set<VirtualFile> changedFiles(@NotNull Project project) {
        final ChangeListManager lists = upToDateLists(project);
        final Set<VirtualFile> files = new HashSet<>(unversioned(lists));
        for (final Change change : lists.getAllChanges()) {
            ProgressManager.checkCanceled();
            final ContentRevision now = change.getAfterRevision();
            final VirtualFile file = now != null && SourceNames.contains(now.getFile().getName())
                    ? ChangedTexts.fileOf(now.getFile()) : null;
            if (file != null) {
                files.add(file);
            }
        }
        return files;
    }

    private static ChangeListManager upToDateLists(Project project) {
        final ChangeListManager lists = ChangeListManager.getInstance(project);
        refreshFiles(project);
        waitForUpdate(project, lists);
        UnversionedFiles.getInstance(project).await(UNVERSIONED_LIMIT);
        return lists;
    }

    // Another program may have just written some, as an assistant in a terminal
    private static void refreshFiles(Project project) {
        final List<VirtualFile> roots = Arrays.stream(ProjectLevelVcsManager.getInstance(project).getAllVcsRoots())
                .map(VcsRoot::getPath).toList();
        final CompletableFuture<Void> refreshed = new CompletableFuture<>();
        LocalFileSystem.getInstance().refreshFiles(roots, true, true, () -> refreshed.complete(null));
        ProgressIndicatorUtils.awaitWithCheckCanceled(refreshed);
    }

    // The IDE looks for the changes in the background, among the files that it saw change, and sees it a moment later:
    // what was saved just now would not be among them. So it looks at all of them
    private static void waitForUpdate(Project project, ChangeListManager lists) {
        VcsDirtyScopeManager.getInstance(project).markEverythingDirty();
        final CompletableFuture<Void> updated = new CompletableFuture<>();
        lists.invokeAfterUpdate(false, () -> updated.complete(null));
        ProgressIndicatorUtils.awaitWithCheckCanceled(updated);
    }

    // The source files that are not under version control: some systems tell the directory and not its files
    private static List<VirtualFile> unversioned(ChangeListManager lists) {
        final List<VirtualFile> found = new ArrayList<>();
        for (final FilePath path : lists.getUnversionedFilesPaths()) {
            final @Nullable VirtualFile file = ChangedTexts.fileOf(path);
            if (file != null) {
                VfsUtilCore.iterateChildrenRecursively(file, each -> !lists.isIgnoredFile(each), each -> {
                    ProgressManager.checkCanceled();
                    if (!each.isDirectory() && SourceNames.contains(each.getName())) {
                        found.add(each);
                    }
                    return true;
                });
            }
        }
        return found;
    }
}
