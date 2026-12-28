package stau.metro.run;

import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.time.ZonedDateTime;
import java.util.concurrent.TimeUnit;

/// Which files have changed after a run began.
public class RunStartTest extends BasePlatformTestCase {

    private static MetricsRun run(ZonedDateTime end, Long startedAt) {
        final MetricsRun run = new MetricsRun();
        run.setTimestamp(new TimeStamp(end));
        run.setStartedAt(startedAt);
        return run;
    }

    public void testTheStartIsBeforeTheEnd() {
        final long started = System.nanoTime() - TimeUnit.MINUTES.toNanos(5);
        final ZonedDateTime now = ZonedDateTime.now();
        final long millisAgo = now.toInstant().toEpochMilli() - RunStart.of(run(now, started)).millis();
        assertEquals(TimeUnit.MINUTES.toMillis(5), millisAgo, TimeUnit.SECONDS.toMillis(30));
        // the clock of the start stopped while the computer slept
        final ZonedDateTime yesterday = now.minusDays(1);
        assertEquals(yesterday.toInstant().toEpochMilli(), RunStart.of(run(yesterday, started)).millis());
    }

    public void testAFileWrittenAfterTheStartHasChanged() throws Exception {
        final VirtualFile file = myFixture.addFileToProject("A.java", "class A {}").getVirtualFile();
        final RunStart start = new RunStart(file.getTimeStamp());
        assertFalse(start.isBeforeChangeOf(file));
        WriteAction.runAndWait(() -> file.setBinaryContent(new byte[0], -1, start.millis() + 1));
        assertTrue(start.isBeforeChangeOf(file));
    }

    public void testAFileEditedAndNotSavedHasChanged() {
        final VirtualFile file = myFixture.configureByText("A.java", "class A {}").getVirtualFile();
        final RunStart start = new RunStart(file.getTimeStamp());
        assertFalse(start.isBeforeChangeOf(file));
        myFixture.type("// an edit\n");
        assertTrue(start.isBeforeChangeOf(file));
    }

    public void testWithoutAStartNothingHasChanged() {
        final VirtualFile file = myFixture.configureByText("A.java", "class A {}").getVirtualFile();
        myFixture.type("// an edit\n");
        assertFalse(RunStart.of(run(ZonedDateTime.now().minusDays(1), null)).isBeforeChangeOf(file));
        assertFalse(RunStart.of(new MetricsRun()).isBeforeChangeOf(file));
    }
}
