package stau.metro.ui.results;

import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.testFramework.PlatformTestUtil;

/**
 * The results window works out what it shows off the EDT and shows it later, in the EDT (see {@link MetricsDisplay}):
 * the tests wait for it before they look at the tabs.
 */
public final class ResultsUpdates {

    private ResultsUpdates() {
    }

    /** In the EDT: waits until the updates asked for so far are shown, or were cancelled by a newer one. */
    public static void waitForShown() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
    }
}
