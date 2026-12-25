package stau.metro.ui.results;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.concurrent.TimeUnit;

public class ResultsUpdatesTest extends BasePlatformTestCase {

    // As what was left for the end of the indexing: it asks for an update only when the wait dispatches its event
    public void testWaitsForAnUpdateThatAWaitingEventAsksFor() {
        final boolean[] shown = {false};
        ApplicationManager.getApplication().invokeLater(() -> BackgroundWork.submit(getProject(), null,
                ModalityState.nonModal(), () -> {
                    TimeUnit.MILLISECONDS.sleep(200);
                    return true;
                }, result -> shown[0] = result), ModalityState.nonModal());

        ResultsUpdates.waitForShown();

        assertTrue(shown[0]);
    }
}
