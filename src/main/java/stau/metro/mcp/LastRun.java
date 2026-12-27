package stau.metro.mcp;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.util.ProgressIndicatorUtils;
import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/// The hot spots of the last run of the project that finished in the IDE ([LastRunListener]), for the tools of an
/// assistant. Nothing is kept from one session of the IDE to the next.
@Service(Service.Level.PROJECT)
final class LastRun {

    // Being found, or found; the run is held by this task only, until it ends
    private volatile @Nullable Future<RunHotSpots> last = null;

    static @NotNull LastRun getInstance(@NotNull Project project) {
        return project.getService(LastRun.class);
    }

    void finished(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        last = CompletableFuture.supplyAsync(() -> RunHotSpots.of(run, profile),
                AppExecutorUtil.getAppExecutorService());
    }

    /// The hot spots, once they are found; `null` if there has been no run. Off the EDT.
    ///
    /// @throws ProcessCanceledException if the call is cancelled meanwhile
    @Nullable RunHotSpots get() {
        final Future<RunHotSpots> current = last;
        return current == null ? null : ProgressIndicatorUtils.awaitWithCheckCanceled(current);
    }
}
