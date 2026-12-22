package stau.metro.ui.results;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.ThrowableRunnable;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The results window works out what it shows off the EDT and shows it later, in the EDT (see {@link MetricsDisplay}):
 * the tests wait for it before they look at the tabs.
 */
public final class ResultsUpdates {

    private ResultsUpdates() {
    }

    /** In the EDT: waits until the updates asked for so far are shown, or were cancelled by a newer one. */
    public static void waitForShown() {
        PlatformTestUtil.waitWithEventsDispatching("The results are not shown yet",
                () -> !BackgroundWork.isAnyInCourse(), 30);
        // The hot spots that the Project view marks follow the results in a read action
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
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
