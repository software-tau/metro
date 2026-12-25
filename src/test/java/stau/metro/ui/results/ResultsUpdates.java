package stau.metro.ui.results;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.ThrowableRunnable;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The results window works out what it shows off the EDT and shows it later, in the EDT (see {@link MetricsDisplay}):
 * the tests wait for it before they look at the tabs.
 */
public final class ResultsUpdates {

    private ResultsUpdates() {
    }

    /**
     * In the EDT: waits until the updates asked for so far are shown, or were cancelled by a newer one, with those that
     * the events waiting in the queue ask for.
     */
    public static void waitForShown() {
        do {
            PlatformTestUtil.waitWithEventsDispatching("The results are not shown yet",
                    () -> !BackgroundWork.isAnyInCourse(), 30);
            // The hot spots that the Project view marks follow the results in a read action
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            // One of those events may have asked for an update: what waited for the end of the indexing does
        } while (BackgroundWork.isAnyInCourse());
    }

    /**
     * In the EDT, while the IDE is still indexing: what is to be done when it ends
     * ({@link DumbService#runWhenSmart}) runs in an event of its own, some time after the IDE is smart. Ask for this
     * wait after the actions that left something, and run it once the indexing ended.
     *
     * @return what waits until all that was left before is done, and shown
     */
    static @NotNull Runnable afterIndexing(@NotNull Project project) {
        final AtomicBoolean done = new AtomicBoolean();
        // They run in the order they were left
        DumbService.getInstance(project).runWhenSmart(() -> done.set(true));
        return () -> {
            PlatformTestUtil.waitWithEventsDispatching("What waited for the indexing is not done yet", done::get, 30);
            waitForShown();
        };
    }

    /**
     * In the EDT: runs the action on a background thread and waits for it, without dispatching the events it queues
     * for the EDT, so the caller can check that nothing was shown yet. A failure of the action fails the caller.
     */
    public static void offTheEdt(ThrowableRunnable<? extends Exception> action) {
        try {
            ApplicationManager.getApplication().executeOnPooledThread(() -> {
                action.run();
                return null;
            }).get(10, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw new AssertionError("Failed off the EDT", e.getCause());
        } catch (InterruptedException | TimeoutException e) {
            throw new AssertionError(e);
        }
    }

    /** In the EDT: shows what notices from other threads asked for, after {@link #offTheEdt}. */
    public static void waitForNoticesShown() {
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        waitForShown();
    }
}
