package stau.metro.ui.results;

import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.io.NioFiles;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;
import stau.metro.run.TimeStamp;
import stau.metro.testutil.ShownBalloons;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.Languages.english;

/// CMP-05: saving a snapshot proposes a name and a directory, and says where the file is.
public class CreateSnapshotActionTest extends BasePlatformTestCase {

    private Path directory;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        directory = Files.createTempDirectory("snapshots");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            NioFiles.deleteRecursively(directory);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private static MetricsRun sampleRun() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 3.0);
        return run;
    }

    public void testTheNameHasTheProjectAndTheMomentOfTheRun() {
        final MetricsRun run = sampleRun();
        final String moment = run.getTimestamp().toFileNameString();

        assertTrue(moment, moment.matches("\\d{4}-\\d{2}-\\d{2}-\\d{4}"));
        assertEquals("shop-" + moment + ".met", CreateSnapshotAction.suggestedFileName("shop", run));
        assertEquals(moment + ".met", CreateSnapshotAction.suggestedFileName("", run));
        assertFalse(CreateSnapshotAction.suggestedFileName("a/b:c", run).contains("/"));
        // A run without a date has the current one
        assertTrue(CreateSnapshotAction.suggestedFileName("shop", new MetricsRun())
                .matches("shop-\\d{4}-\\d{2}-\\d{2}-\\d{4}\\.met"));
    }

    public void testTheNextSnapshotStartsInTheDirectoryOfTheLastOne() throws Exception {
        CreateSnapshotAction.rememberDirectory(getProject(), directory.resolve("shop.met"));
        assertEquals(directory, CreateSnapshotAction.directory(getProject()));

        // One that is gone is no place to start in
        NioFiles.deleteRecursively(directory);
        assertEquals(getProject().getBasePath() == null ? null : Path.of(getProject().getBasePath()),
                CreateSnapshotAction.directory(getProject()));
    }

    public void testSavingSaysWhereTheSnapshotIsAndRemembersItsDirectory() throws Exception {
        final ShownBalloons balloons = ShownBalloons.of(getProject(), getTestRootDisposable());
        final Path file = directory.resolve("shop.met");
        final CreateSnapshotAction.Saving saving = new CreateSnapshotAction.Saving(getProject(), sampleRun(), file);

        saving.run(new EmptyProgressIndicator());
        english(saving::onSuccess);

        assertNotNull(SnapshotFile.read(file.toFile()).run());
        assertEquals(List.of(MetricsView.TOOL_WINDOW_ID), balloons.toolWindows());
        assertTrue(balloons.texts().get(0), balloons.texts().get(0).startsWith("Snapshot saved in "));
        assertTrue(balloons.texts().get(0), balloons.texts().get(0).contains("shop.met"));
        assertEquals(directory, CreateSnapshotAction.directory(getProject()));
    }

    public void testASnapshotThatCannotBeWrittenSaysOnlyWhy() {
        final ShownBalloons balloons = ShownBalloons.of(getProject(), getTestRootDisposable());
        final Path file = directory.resolve("missing").resolve("shop.met");
        final CreateSnapshotAction.Saving saving = new CreateSnapshotAction.Saving(getProject(), sampleRun(), file);
        final List<String> messages = new ArrayList<>();
        TestDialogManager.setTestDialog(message -> {
            messages.add(message);
            return 0;
        }, getTestRootDisposable());

        saving.run(new EmptyProgressIndicator());
        saving.onSuccess();

        assertEquals(1, messages.size());
        assertTrue(messages.get(0), messages.get(0).contains(FileUtil.toSystemDependentName(file.toString())));
        assertEquals(List.of(), balloons.texts());
    }
}
