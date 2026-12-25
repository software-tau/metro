package stau.metro.run;

import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/// The history of the runs of a project: saving, the limit, and which run is the previous one.
public class RunHistoryTest extends BasePlatformTestCase {

    private static final ZonedDateTime START = ZonedDateTime.of(2026, 12, 4, 10, 0, 0, 0, ZoneId.of("Europe/Madrid"));
    private static final String SCOPE = "directory:src/main/java";
    private static final String PROFILE = "user:Mine";

    private Path directory;
    private final AtomicBoolean enabled = new AtomicBoolean(true);
    private final AtomicInteger limit = new AtomicInteger(20);
    private RunHistory history;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        directory = FileUtil.createTempDirectory("history", null, true).toPath().resolve("project");
        history = RunHistory.inDirectory(directory, enabled::get, limit::get);
    }

    /// A run of the minute (and millisecond) after the start, with the scope and the profile given by their keys
    private static MetricsRun run(int minute, int millis, @Nullable String scopeKey, @Nullable String profileKey) {
        final MetricsRun run = new MetricsRun();
        run.setTimestamp(new TimeStamp(START.plusMinutes(minute).plusNanos(millis * 1_000_000L)));
        run.setProfileName("Mine");
        run.setProfileKey(profileKey);
        run.setScopeName("Directory 'java'");
        run.setScopeKey(scopeKey);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.m()", minute);
        return run;
    }

    private static MetricsRun run(int minute) {
        return run(minute, 0, SCOPE, PROFILE);
    }

    private List<Path> files() {
        return entryFiles(history.entries());
    }

    public void testSavingWritesTheRunAsASnapshotUnderTheDirectory() throws IOException {
        final Path file = history.save(run(1));

        assertNotNull(file);
        assertEquals(directory, file.getParent());
        assertEquals("20261204-090100-000.met", file.getFileName().toString());
        assertEquals(List.of(file), files());
        final MetricsRun read = SnapshotFile.read(file.toFile()).run();
        assertNotNull(read);
        assertEquals(PROFILE, read.getProfileKey());
        assertEquals(SCOPE, read.getScopeKey());
        assertEquals(1.0, read.getResults(MetricLevel.METHOD)
                .getValueForMetric(registered(), "A.m()"));
    }

    // MTR-178: a run reopened from the history is still partial if it measured only the files changed since a reference
    public void testARunOfChangedFilesIsPartialOnceReadFromTheHistory() throws IOException {
        final Path partial = history.save(run(1, 0, "changed:origin/main:project", PROFILE));
        final Path full = history.save(run(2));

        assertNotNull(partial);
        assertNotNull(full);
        assertTrue(SnapshotFile.read(partial.toFile()).run().isPartial());
        assertFalse(SnapshotFile.read(full.toFile()).run().isPartial());
    }

    public void testWithSavingOffNothingIsWritten() throws IOException {
        enabled.set(false);

        assertNull(history.save(run(1)));

        assertFalse(Files.exists(directory));
        assertEmpty(history.entries());
    }

    public void testTheLimitDeletesTheOldestRuns() throws IOException {
        limit.set(3);
        for (int minute = 1; minute <= 5; minute++) {
            history.save(run(minute));
        }

        assertEquals(List.of("20261204-090300-000.met", "20261204-090400-000.met", "20261204-090500-000.met"),
                files().stream().map(file -> file.getFileName().toString()).toList());
    }

    public void testALowerLimitAppliesAtTheNextSave() throws IOException {
        for (int minute = 1; minute <= 4; minute++) {
            history.save(run(minute));
        }
        limit.set(2);
        assertEquals(4, history.entries().size());

        history.save(run(5));

        assertEquals(2, history.entries().size());
        assertEquals(RunHistory.momentOf(run(5).getTimestamp()), history.entries().get(1).moment());
    }

    public void testFilesThatAreNotRunsAreLeftAlone() throws IOException {
        Files.createDirectories(directory);
        final Path other = Files.writeString(directory.resolve("notes.txt"), "kept");
        limit.set(1);

        history.save(run(1));
        history.save(run(2));

        assertEquals(1, history.entries().size());
        assertTrue(Files.exists(other));
    }

    public void testThePreviousRunIsTheLatestEarlierOneOfTheSameScopeAndProfile() throws IOException {
        final Path first = history.save(run(1));
        history.save(run(2, 0, "directory:src/test/java", PROFILE));
        history.save(run(3, 0, SCOPE, "builtin:quick-health-check"));
        final MetricsRun current = run(4);
        history.save(current);
        history.save(run(5));

        final RunHistory.Entry previous = history.previousOf(current);

        assertNotNull(previous);
        assertEquals(first, previous.file());
    }

    public void testTheRunItselfIsNeverItsPreviousRun() throws IOException {
        final MetricsRun current = run(1);
        history.save(current);

        assertNull(history.previousOf(current));
    }

    // The time stamp of a file is to the second: the name of the file tells two runs of the same second apart
    public void testTwoRunsInTheSameSecondAreToldApart() throws IOException {
        final Path first = history.save(run(1, 100, SCOPE, PROFILE));
        final MetricsRun second = run(1, 900, SCOPE, PROFILE);
        history.save(second);

        final RunHistory.Entry previous = history.previousOf(second);

        assertNotNull(previous);
        assertEquals(first, previous.file());
    }

    public void testTwoRunsOfTheSameMillisecondBothStay() throws IOException {
        final Path first = history.save(run(1));
        final Path second = history.save(run(1));

        assertNotNull(second);
        assertFalse(first.equals(second));
        assertEquals(List.of(first, second), files());
    }

    // A prebuilt profile has a translated name: its key, not its name, tells whether it is the same
    public void testTheProfileIsToldByItsKeyAndNotByItsName() throws IOException {
        final MetricsRun english = run(1, 0, SCOPE, "builtin:quick-health-check");
        english.setProfileName("Quick health check");
        history.save(english);
        final MetricsRun spanish = run(2, 0, SCOPE, "builtin:quick-health-check");
        spanish.setProfileName("Revisión rápida");

        final RunHistory.Entry previous = history.previousOf(spanish);

        assertNotNull(previous);
        assertEquals(RunHistory.momentOf(english.getTimestamp()), previous.moment());
    }

    // A run of a scope without a key, or of a version without the keys, is told by the names
    public void testWithoutKeysTheNamesDecide() throws IOException {
        history.save(run(1, 0, null, null));
        final MetricsRun other = run(2, 0, null, null);
        other.setScopeName("Module 'app'");
        history.save(other);

        final RunHistory.Entry previous = history.previousOf(run(3, 0, null, null));

        assertNotNull(previous);
        assertEquals(RunHistory.momentOf(run(1).getTimestamp()), previous.moment());
        assertNull(history.previousOf(run(0, 0, null, null)));
    }

    public void testTheSeriesHasTheRunsOfTheSameScopeAndProfileOldestFirst() throws IOException {
        final Path first = history.save(run(1));
        history.save(run(2, 0, "module:app", PROFILE));
        final Path third = history.save(run(3));

        assertEquals(List.of(first, third), history.seriesOf(run(4)).stream().map(RunHistory.Entry::file).toList());
    }

    // The thresholds of a built-in profile are edited in a copy, which the run shown passes to
    public void testARunPassesToTheSeriesOfAnotherProfile() throws IOException {
        final String builtIn = "builtin:quick-health-check";
        final Path first = history.save(run(1, 0, SCOPE, builtIn));
        final MetricsRun shown = run(2, 0, SCOPE, builtIn);
        final Path second = history.save(shown);
        final MetricsRun renamed = shown.withProfile(new MetricsProfile("Mine", List.of()));

        assertEquals(second, history.changeProfile(shown, renamed));

        assertEquals(List.of(first, second), files());
        assertEquals(List.of(first), entryFiles(history.seriesOf(shown)));
        assertEquals(List.of(second), entryFiles(history.seriesOf(renamed)));
        final RunHistory.Entry previous = history.previousOf(run(3));
        assertNotNull(previous);
        assertEquals(second, previous.file());
        final MetricsRun read = SnapshotFile.read(second.toFile()).run();
        assertNotNull(read);
        assertEquals("Mine", read.getProfileName());
        assertEquals(2.0, read.getResults(MetricLevel.METHOD).getValueForMetric(registered(), "A.m()"));
    }

    public void testOnlyTheFileOfTheRunPassesToAnotherProfile() throws IOException {
        final MetricsProfile other = new MetricsProfile("Other", List.of());
        final MetricsRun shown = run(1);

        // the history does not have the run
        assertNull(history.changeProfile(shown, shown.withProfile(other)));
        assertEmpty(files());

        // the file with the moment of the run is of another one, of the same millisecond
        final Path another = history.save(run(1, 0, "module:app", PROFILE));
        assertNull(history.changeProfile(shown, shown.withProfile(other)));
        assertEquals(PROFILE, SnapshotFile.readHeader(another).getProfileKey());

        // no run is saved any more
        final MetricsRun saved = run(2);
        final Path file = history.save(saved);
        enabled.set(false);
        assertNull(history.changeProfile(saved, saved.withProfile(other)));
        assertEquals(PROFILE, SnapshotFile.readHeader(file).getProfileKey());
    }

    private static List<Path> entryFiles(List<RunHistory.Entry> entries) {
        return entries.stream().map(RunHistory.Entry::file).toList();
    }

    public void testTheSnapshotOfARunWithAProfileKeepsItsKey() throws IOException {
        final MetricsProfile profile = MetricsProfileRepository.getInstance().getSelectedProfile();
        final MetricsRun run = run(1);
        run.setProfileKey(MetricsRun.profileKeyOf(profile));

        final MetricsRun header = SnapshotFile.readHeader(history.save(run));

        assertNotNull(header);
        assertEquals(MetricsRun.profileKeyOf(profile), header.getProfileKey());
        assertEquals("Mine", header.getProfileName());
        assertEquals(SCOPE, header.getScopeKey());
        assertTrue(header.getMetrics().isEmpty());
    }

    public void testTheHistoryOfAProjectIsInTheSystemDirectoryOfTheIde() {
        final Path projectDirectory = RunHistory.directoryOf(getProject());

        assertTrue(projectDirectory.toString(), projectDirectory.startsWith(PathManager.getSystemDir()));
        assertEquals(getProject().getLocationHash(), projectDirectory.getFileName().toString());
        assertEquals(projectDirectory, RunHistory.getInstance(getProject()).getDirectory());
    }

    private static stau.metro.core.Metric registered() {
        final stau.metro.core.Metric metric =
                MetricsProfileRepository.getInstance().getMetric(MethodMetrics.LINES_OF_CODE.getId());
        assertNotNull(metric);
        return metric;
    }
}
