package stau.metro.vcs;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.util.TimeoutUtil;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;

/// Whether the IDE knows now which files are not under version control. It looks for them on its own, after the changes,
/// and only tells when it starts and when it ends ([ChangeListRefresh]).
@Service(Service.Level.PROJECT)
final class UnversionedFiles {

    private static final int LOOK_AGAIN_MS = 50;

    private volatile boolean upToDate = true;

    static @NotNull UnversionedFiles getInstance(@NotNull Project project) {
        return project.getService(UnversionedFiles.class);
    }

    void setUpToDate(boolean upToDate) {
        this.upToDate = upToDate;
    }

    /// Waits until they are known, at most for a time: better to miss one than to wait for ever. In a background thread,
    /// once the changes are known.
    void await(@NotNull Duration limit) {
        final long end = System.nanoTime() + limit.toNanos();
        do {
            // also the first time: that it has started is told a moment after the changes are known
            ProgressManager.checkCanceled();
            TimeoutUtil.sleep(LOOK_AGAIN_MS);
        } while (!upToDate && System.nanoTime() < end);
    }
}
