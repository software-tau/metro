package stau.metro.breakdown;

import com.intellij.openapi.application.ReadAction;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/// Helpers of the tests of the breakdowns.
public final class BreakdownTestSupport {

    private BreakdownTestSupport() {
    }

    /// Runs the work in a thread of the pool and in a read action, as the popup does, and waits for it on the EDT: the
    /// Kotlin Analysis API refuses the EDT.
    public static <T> T inBackground(@NotNull Supplier<T> work) {
        return PlatformTestUtil.waitForFuture(CompletableFuture.supplyAsync(
                () -> ReadAction.computeBlocking(work::get), AppExecutorUtil.getAppExecutorService()), 60_000);
    }
}
