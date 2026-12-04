package stau.metro.metrics.psi;

import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiModificationTracker;
import org.jetbrains.annotations.Nullable;

/// Tells a computation when to drop the data it keeps about the file in progress (see [CurrentFileCache]): when the run
/// moves to another file, and also when PSI has changed since the data was kept. The read action of a file yields to
/// write actions, and the file is then processed again (from the metric that the write interrupted), as the same
/// `PsiFile` but maybe with other content; data kept before the write must not be reused. PSI cannot change inside a read action, so within one
/// attempt at a file the data is kept as long as the file is the same.
///
/// Asked from inside the read action, in the thread of the run. Not thread-safe.
public final class FileInProgress {

    private @Nullable PsiFile file = null;
    private long modificationCount = -1;

    /// Makes `file` the file in progress.
    ///
    /// @param file the file of the element asked about; `null` for an element without a file, which is a file of its
    ///             own and never sees PSI change
    /// @return whether the data kept so far must be dropped: `file` is not the file in progress, or PSI has changed
    ///         since it became it
    public boolean enter(@Nullable PsiFile file) {
        final long count = file == null ? modificationCount
                : PsiModificationTracker.getInstance(file.getProject()).getModificationCount();
        if (file == this.file && count == modificationCount) {
            return false;
        }
        this.file = file;
        modificationCount = count;
        return true;
    }
}
