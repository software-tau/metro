package stau.metro.cli;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static stau.metro.cli.MetricsCommandTest.command;
import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// MTR-165: `--update-baseline` writes `.idea/stau-metro-baseline.xml` as **Create Baseline from This Run** writes it in
/// the IDE, over copies of the sample project of [MetricsCommandTest].
public class UpdateBaselineCommandTest extends BasePlatformTestCase {

    private static final String FILE = Project.DIRECTORY_STORE_FOLDER + "/" + ProjectBaseline.FILE_NAME;
    // Branchy.grade (3, a warning) accepted at a lower value with a reason, a method of cyclomatic complexity 1 accepted
    // although within the thresholds, and a method that no longer exists
    private static final String ACCEPTANCES = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project version="4">
              <component name="StauMetroBaseline" formatVersion="1">
                <accepted element="demo.app.Branchy.grade(int)" metric="method.cc" value="2" reason="Known" />
                <accepted element="demo.core.Simple.twice(int)" metric="method.cc" value="5" />
                <accepted element="demo.gone.Old.run()" metric="method.cc" value="9" reason="Removed since" />
              </component>
            </project>
            """;

    private Path workDir;
    private Path project;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        workDir = FileUtil.createTempDirectory("stau-metro-update-baseline", null, false).toPath();
        project = copyOfTheSample(workDir.resolve("command"));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            FileUtil.delete(workDir.toFile());
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    // The same file, byte for byte, as Create Baseline from This Run gives for the same run in a copy of the project
    // with the same acceptances: the value of grade accepted again with its reason, the new error of knot accepted, the
    // acceptance of twice, now within the thresholds, removed, and the one of the method that is gone kept. The outputs
    // follow the file, and the next run passes even with warnings failing
    public void testWritesTheFileOfCreateBaselineFromThisRun() throws IOException {
        final Path ide = copyOfTheSample(workDir.resolve("ide"));
        for (Path copy : List.of(project, ide)) {
            Files.writeString(copy.resolve("app/src/demo/app/Tangled.java"), MetricsCommandTest.TANGLED);
            Files.writeString(copy.resolve(FILE), ACCEPTANCES);
        }
        final Path run = workDir.resolve("run.met");
        final Path summary = workDir.resolve("summary.md");

        final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                "--update-baseline", "--output", run.toString(), "--output", summary.toString());

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        final Path file = project.resolve(FILE);
        assertTrue(result.out(), result.out().contains("Baseline updated in " + file
                + ". Values beyond a threshold accepted: 2 \u00B7 acceptances in the file: 3"));
        assertTrue(result.out(), result.out().contains("Result: baseline updated (exit code 0)"));
        // not listed as failures: they are accepted
        assertFalse(result.out(), result.out().contains("knot"));
        final String written = Files.readString(file);
        assertTrue(written, written.contains(
                "<accepted element=\"demo.app.Branchy.grade(int)\" metric=\"method.cc\" value=\"3\" reason=\"Known\" />"));
        assertTrue(written, written.contains(
                "<accepted element=\"demo.app.Tangled.knot(int, int)\" metric=\"method.cc\" value=\"7\" />"));
        assertTrue(written, written.contains("<accepted element=\"demo.gone.Old.run()\" metric=\"method.cc\" value=\"9\" "
                + "reason=\"Removed since\" />"));
        assertFalse(written, written.contains("Simple"));
        final String markdown = Files.readString(summary);
        assertTrue(markdown, markdown.contains("stau-metro-baseline.xml was updated from this run (--update-baseline)"));
        assertTrue(markdown, markdown.contains("**No value fails.**"));
        assertTrue(markdown, markdown.contains("accepted, hidden: 2\n"));
        // the error of knot; the warning of grade would not fail anyway
        assertTrue(markdown, markdown.contains("stau-metro-baseline.xml accepts them, not listed: 1\n"));

        createBaselineInTheIde(ide, run, profile(ide));
        assertEquals(Files.readString(ide.resolve(FILE)), written);
        assertEquals(-1L, Files.mismatch(ide.resolve(FILE), file));

        final MetricsCommandTest.Result next = command(project.toString(), "--profile", profile(project),
                "--fail-on-warnings");
        assertEquals(next.toString(), ExitCode.OK, next.exitCode());
    }

    // Without values beyond a threshold and without acceptances left, the platform deletes the file, as in the IDE
    public void testAFileWithoutAcceptancesIsDeleted() throws IOException {
        final Path file = project.resolve(FILE);
        Files.writeString(file, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                    <accepted element="demo.core.Simple.twice(int)" metric="method.cc" value="5" />
                  </component>
                </project>
                """);

        final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                "--scope", "module:core", "--update-baseline");

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertFalse(Files.exists(file));
        assertTrue(result.out(), result.out().contains("no acceptance is left, so " + file + " does not exist"));
    }

    // Checked before the project opens: a read-only file in a read-only directory, and a read-only directory without
    // the file. The file is left as it was
    public void testAFileThatCannotBeWrittenIsAnError() throws IOException {
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        final Path ideaDirectory = project.resolve(Project.DIRECTORY_STORE_FOLDER);
        final Path file = project.resolve(FILE);
        Files.writeString(file, ACCEPTANCES);
        final Set<PosixFilePermission> directoryPermissions = Files.getPosixFilePermissions(ideaDirectory);
        final Set<PosixFilePermission> filePermissions = Files.getPosixFilePermissions(file);
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("r--r--r--"));
            Files.setPosixFilePermissions(ideaDirectory, PosixFilePermissions.fromString("r-xr-xr-x"));
            if (Files.isWritable(file) || Files.isWritable(ideaDirectory)) {
                // run by a user that writes anyway, such as root
                return;
            }

            final MetricsCommandTest.Result readOnly = command(project.toString(), "--profile", profile(project),
                    "--update-baseline");
            assertEquals(readOnly.toString(), ExitCode.ERROR, readOnly.exitCode());
            assertTrue(readOnly.err(), readOnly.err().contains(file + " cannot be written, so the baseline cannot be "
                    + "updated"));
            assertFalse(readOnly.err(), readOnly.err().contains("Opening the project"));
            assertEquals(ACCEPTANCES, Files.readString(file));

            Files.setPosixFilePermissions(ideaDirectory, directoryPermissions);
            Files.delete(file);
            Files.setPosixFilePermissions(ideaDirectory, PosixFilePermissions.fromString("r-xr-xr-x"));
            final MetricsCommandTest.Result noFile = command(project.toString(), "--profile", profile(project),
                    "--update-baseline");
            assertEquals(noFile.toString(), ExitCode.ERROR, noFile.exitCode());
            assertTrue(noFile.err(), noFile.err().contains(file.toString()));
            assertFalse(Files.exists(file));
        } finally {
            Files.setPosixFilePermissions(ideaDirectory, directoryPermissions);
            if (Files.exists(file)) {
                Files.setPosixFilePermissions(file, filePermissions);
            }
        }
    }

    // MTR-186: the usage of --update-baseline lists the exit code 4 that --fail-on-incomplete gives, as the table of
    // the exit codes does
    public void testTheUsageOfTheOptionMentionsExitCode4() {
        for (final var expected : Map.of(Locale.ENGLISH, "or 4 with --fail-on-incomplete",
                StauLocale.SPANISH, "o 4 con --fail-on-incomplete").entrySet()) {
            final String usage = StauLocale.withOverride(expected.getKey(), HeadlessRun::usage);
            assertTrue(usage, usage.contains(expected.getValue()));
        }
    }

    public void testCannotBeCombinedWithABaselineOrChangedFiles() {
        final MetricsCommandTest.Result withBaseline = command(project.toString(), "--update-baseline",
                "--baseline", workDir.resolve("baseline.met").toString());
        assertEquals(withBaseline.toString(), ExitCode.ERROR, withBaseline.exitCode());
        assertTrue(withBaseline.err(), withBaseline.err().contains("it cannot be combined with --baseline."));

        final MetricsCommandTest.Result changed = command(project.toString(), "--update-baseline",
                "--changed-since", "HEAD");
        assertEquals(changed.toString(), ExitCode.ERROR, changed.exitCode());
        assertTrue(changed.err(), changed.err().contains("it cannot be combined with --changed-since"));
        assertTrue(HeadlessRun.usage(), HeadlessRun.usage().contains("--update-baseline"));
        assertFalse(Files.exists(project.resolve(FILE)));
    }

    // With --fail-on-incomplete, a run where a metric failed leaves the file alone and ends with 4, and its summary
    // says so without judging the values (knot is an error); without the option, the file is written from the values
    // there are
    public void testAnIncompleteRunWithFailOnIncomplete() throws IOException {
        final String failing = MetricsCommandTest.profileWithAFailingMetric(workDir, getTestRootDisposable())
                .toString();
        Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), MetricsCommandTest.TANGLED);
        final Path file = project.resolve(FILE);
        final Path summary = workDir.resolve("summary.md");
        final MetricsCommandTest.Result[] results = new MetricsCommandTest.Result[2];
        final boolean[] writtenByTheStrictRun = new boolean[1];

        loggedErrors(() -> {
            results[0] = command(project.toString(), "--profile", failing, "--update-baseline",
                    "--fail-on-incomplete", "--output", summary.toString());
            writtenByTheStrictRun[0] = Files.exists(file);
            results[1] = command(project.toString(), "--profile", failing, "--update-baseline");
        }, new ArrayList<>());

        final MetricsCommandTest.Result strict = results[0];
        assertEquals(strict.toString(), ExitCode.INCOMPLETE, strict.exitCode());
        assertFalse(writtenByTheStrictRun[0]);
        assertTrue(strict.err(), strict.err().contains("The baseline of the project was not updated"));
        assertFalse(strict.out(), strict.out().contains("Baseline updated"));
        assertFalse(strict.out(), strict.out().contains("knot"));
        final String markdown = Files.readString(summary);
        assertTrue(markdown, markdown.contains("stau-metro-baseline.xml was not updated: a metric failed or is "
                + "partial, and --fail-on-incomplete was given (exit code 4).**\n"));
        assertFalse(markdown, markdown.contains("knot"));
        assertFalse(markdown, markdown.contains("No value fails"));
        final MetricsCommandTest.Result lenient = results[1];
        assertEquals(lenient.toString(), ExitCode.OK, lenient.exitCode());
        assertTrue(lenient.err(), lenient.err().contains("Always fails"));
        assertTrue(Files.readString(file), Files.readString(file).contains("demo.app.Branchy.grade(int)"));
        assertTrue(Files.readString(file), Files.readString(file).contains("demo.app.Tangled.knot(int, int)"));
    }

    // Create Baseline from This Run in the IDE, with the run the command measured: the copy is opened as a project of
    // its own, its acceptances are taken from the run, and the platform saves them
    private void createBaselineInTheIde(Path directory, Path run, String profileFile) {
        final MetricsRun snapshot = SnapshotFile.read(run.toFile()).run();
        assertNotNull(snapshot);
        final MetricsProfile profile = MetricsProfileRepository.getInstance().readProfile(Path.of(profileFile).toFile());
        assertNotNull(profile);
        final Disposable lifetime = Disposer.newDisposable();
        try {
            final Project opened = PlatformTestUtil.loadAndOpenProject(directory, lifetime);
            assertEquals(2, ProjectBaseline.getInstance(opened).createFrom(snapshot, profile));
            PlatformTestUtil.saveProject(opened, true);
        } finally {
            Disposer.dispose(lifetime);
        }
    }

    private static Path copyOfTheSample(Path parent) throws IOException {
        final Path copy = parent.resolve("sample");
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.toFile(), copy.toFile());
        return copy;
    }

    private static String profile(Path copy) {
        return copy.resolve("gate-profile.xml").toString();
    }
}
