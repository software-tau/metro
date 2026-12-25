package stau.metro.cli;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.LanguageSupport;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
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
    // The heading of what --prune-baseline removed, before the count
    private static final String PRUNED = "Acceptances of missing elements removed";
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
        assertTrue(result.out(), result.out().contains("Project baseline updated in " + file
                + ". Values beyond a threshold accepted: 2 \u00B7 acceptances in the file: 3"));
        assertTrue(result.out(), result.out().contains("Result: project baseline updated (exit code 0)"));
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
        assertTrue(result.out(), result.out().contains("Project baseline updated. No value is beyond a threshold and "
                + "no acceptance is left, so " + file + " does not exist."));
    }

    // The entries that could not be read stay in the file, so it is not said that there is none
    public void testAFileWithoutAcceptancesKeepsTheEntriesThatCouldNotBeRead() throws IOException {
        final Path file = project.resolve(FILE);
        final String unreadable = "<accepted element=\"demo.core.Simple.half(int)\" metric=\"method.cc\" value=\"many\" />";
        Files.writeString(file, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                    <accepted element="demo.core.Simple.twice(int)" metric="method.cc" value="5" />
                    %s
                  </component>
                </project>
                """.formatted(unreadable));

        final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                "--scope", "module:core", "--update-baseline");

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        final String written = Files.readString(file);
        assertTrue(written, written.contains(unreadable));
        assertFalse(written, written.contains("Simple.twice"));
        assertTrue(result.out(), result.out().contains("Project baseline updated. No value is beyond a threshold and "
                + "no acceptance is left in " + file + "."));
    }

    // A run of a module does not know that another one has a class of the same name: what it accepts is written as a
    // run of the whole project names it, in place of what was accepted under the name alone, and both find it
    public void testTheValuesOfAModuleAreWrittenWithTheKeysOfTheProject() throws IOException {
        final Path file = project.resolve(FILE);
        Files.writeString(file, ACCEPTANCES);
        final Path namesake = project.resolve("core/src/demo/app/Branchy.java");
        Files.createDirectories(namesake.getParent());
        Files.copy(project.resolve("app/src/demo/app/Branchy.java"), namesake);

        final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                "--scope", "module:app", "--update-baseline");

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        final String written = Files.readString(file);
        assertTrue(written, written.contains("<accepted element=\"demo.app.Branchy.grade(int) [app]\" "
                + "metric=\"method.cc\" value=\"3\" reason=\"Known\" />"));
        assertFalse(written, written.contains("\"demo.app.Branchy.grade(int)\""));

        final MetricsCommandTest.Result module = command(project.toString(), "--profile", profile(project),
                "--scope", "module:app", "--fail-on-warnings");
        assertEquals(module.toString(), ExitCode.OK, module.exitCode());
        final MetricsCommandTest.Result whole = command(project.toString(), "--profile", profile(project),
                "--fail-on-warnings");
        assertEquals(whole.toString(), ExitCode.THRESHOLD_EXCEEDED, whole.exitCode());
        assertTrue(whole.out(), whole.out().contains("demo.app.Branchy.grade(int) [core]"));
        assertFalse(whole.out(), whole.out().contains("demo.app.Branchy.grade(int) [app]"));
    }

    // Compared with a snapshot of the module, the run keeps the name alone that the element has in it, and what the
    // project accepted of the element under its own key, with the module as core has the class too, counts all the
    // same: its value, now beyond a threshold, does not fail
    public void testWhatTheProjectAcceptedCountsInAModuleComparedWithItsSnapshot() throws IOException {
        final Path branchy = project.resolve("app/src/demo/app/Branchy.java");
        final String branches = Files.readString(branchy);
        final Path namesake = project.resolve("core/src/demo/app/Branchy.java");
        Files.createDirectories(namesake.getParent());
        Files.writeString(namesake, branches);
        Files.writeString(branchy, """
                package demo.app;

                public class Branchy {
                    int grade(int mark) {
                        return mark;
                    }
                }
                """);
        final Path snapshot = workDir.resolve("module.met");
        final MetricsCommandTest.Result before = command(project.toString(), "--profile", profile(project),
                "--scope", "module:app", "--output", snapshot.toString());
        assertEquals(before.toString(), ExitCode.OK, before.exitCode());
        Files.writeString(branchy, branches);

        for (String module : List.of("core", "app")) {
            Files.writeString(project.resolve(FILE), ACCEPTANCES.replace(
                    "\"demo.app.Branchy.grade(int)\" metric=\"method.cc\" value=\"2\"",
                    "\"demo.app.Branchy.grade(int) [" + module + "]\" metric=\"method.cc\" value=\"3\""));

            final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                    "--scope", "module:app", "--baseline", snapshot.toString(), "--fail-on-warnings");

            assertEquals(module + ": " + result,
                    module.equals("app") ? ExitCode.OK : ExitCode.WORSE_THAN_BASELINE, result.exitCode());
        }
    }

    // Writing a newer format in this one would lose what this version does not know
    public void testAFileOfANewerFormatIsAnErrorAndStaysAsItWas() throws IOException {
        final Path file = project.resolve(FILE);
        final String newer = ACCEPTANCES.replace("formatVersion=\"1\"", "formatVersion=\"2\"");
        Files.writeString(file, newer);

        final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                "--update-baseline");

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains(ProjectBaseline.FILE_NAME + " has a format"));
        assertEquals(newer, Files.readString(file));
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
            assertTrue(readOnly.err(), readOnly.err().contains(file + " cannot be written, so the project baseline "
                    + "cannot be updated. Check the permissions of the file and of its directory."));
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
        assertTrue(withBaseline.err(), withBaseline.err().startsWith("--update-baseline cannot be combined with "
                + "--baseline. It accepts the values of the run in the project baseline, "
                + ".idea/stau-metro-baseline.xml, instead of comparing them with a snapshot."));

        final MetricsCommandTest.Result changed = command(project.toString(), "--update-baseline",
                "--changed-since", "HEAD");
        assertEquals(changed.toString(), ExitCode.ERROR, changed.exitCode());
        assertTrue(changed.err(), changed.err().startsWith("--update-baseline cannot be combined with "
                + "--changed-since. With --changed-since, the values of packages, modules, file types and the project "
                + "cover only the changed files, and --update-baseline needs a run of the whole scope."));
        assertTrue(HeadlessRun.usage(), HeadlessRun.usage().contains("--update-baseline"));
        assertFalse(Files.exists(project.resolve(FILE)));
    }

    // The option takes no file. One given without a project directory is read as the project: when it is there and is
    // named as a snapshot or as the project baseline, the error is that of a file given to the option, before anything
    // opens. Without the option, or with another file or one that is not there, it is no project directory
    public void testAFileWhereTheProjectDirectoryGoes() throws IOException {
        final Path file = project.resolve(FILE);
        Files.writeString(file, ACCEPTANCES);
        final Path snapshot = workDir.resolve("main.met");
        Files.writeString(snapshot, "");

        for (Path given : List.of(file, snapshot)) {
            final MetricsCommandTest.Result result = command("--update-baseline", given.toString());
            assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
            assertEquals("--update-baseline takes no value, so " + given + " is one argument too many. It always "
                    + "writes the project baseline, .idea/stau-metro-baseline.xml. To compare with a snapshot, give "
                    + "the .met file to --compare-with." + System.lineSeparator() + HeadlessRun.result(ExitCode.ERROR)
                    + System.lineSeparator(), result.err());
        }
        assertEquals(ACCEPTANCES, Files.readString(file));
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH,
                () -> command(file.toString(), "--update-baseline").err());
        assertTrue(spanish, spanish.startsWith("--update-baseline no lleva valor, así que " + file + " sobra. "
                + "Siempre escribe la línea base del proyecto, .idea/stau-metro-baseline.xml."));

        for (List<String> args : List.of(List.of(file.toString()),
                List.of("--update-baseline", project.resolve("README.md").toString()),
                List.of("--update-baseline", workDir.resolve("none.met").toString()))) {
            final MetricsCommandTest.Result result = command(args.toArray(String[]::new));
            assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
            assertTrue(result.err(), result.err().startsWith("The project directory " + args.get(args.size() - 1)
                    + " does not exist or is not a directory."));
        }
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
        assertTrue(strict.err(), strict.err().contains("The project baseline was not updated. With "
                + "--fail-on-incomplete, a run where a metric failed or is partial does not update it."));
        assertFalse(strict.out(), strict.out().contains("baseline updated"));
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

    // MTR-185: acceptances of the method and the class that are gone, of a metric the profile does not calculate, and
    // of an element that is there
    private static final String WITH_MISSING = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project version="4">
              <component name="StauMetroBaseline" formatVersion="1">
                <accepted element="demo.app.Branchy" metric="class.wmc" value="9" />
                <accepted element="demo.app.Branchy.grade(int)" metric="method.cc" value="3" reason="Known" />
                <accepted element="demo.gone.Old" metric="class.wmc" value="40" />
                <accepted element="demo.gone.Old.run()" metric="method.cc" value="9" reason="Removed since" />
                <accepted element="demo.gone.Old.run()" metric="method.nbd" value="6" />
              </component>
            </project>
            """;

    // MTR-185: with --prune-baseline, the acceptances of the elements the run of the whole project does not find are
    // removed, for the metrics it calculated (class.wmc too, though it has no thresholds); without it they stay
    public void testPruneBaselineRemovesTheAcceptancesOfMissingElements() throws IOException {
        shareSettings(project);
        final Path file = project.resolve(FILE);
        Files.writeString(file, WITH_MISSING);

        final MetricsCommandTest.Result kept = command(project.toString(), "--profile", profile(project),
                "--update-baseline");
        assertEquals(kept.toString(), ExitCode.OK, kept.exitCode());
        assertTrue(Files.readString(file), Files.readString(file).contains("demo.gone.Old"));
        assertFalse(kept.out(), kept.out().contains(PRUNED));

        final MetricsCommandTest.Result pruned = command(project.toString(), "--profile", profile(project),
                "--update-baseline", "--prune-baseline");

        assertEquals(pruned.toString(), ExitCode.OK, pruned.exitCode());
        assertTrue(pruned.out(), pruned.out().contains(PRUNED + ": 2"));
        assertTrue(pruned.out(), pruned.out().contains("acceptances in the file: 3"));
        // which, by metric and element
        assertTrue(pruned.out(), pruned.out().contains("removed: 2\n  class.wmc demo.gone.Old\n"
                + "  method.cc demo.gone.Old.run()\n"));
        assertFalse(pruned.err(), pruned.err().contains("were not removed"));
        final String written = Files.readString(file);
        assertTrue(written, written.contains(
                "<accepted element=\"demo.app.Branchy\" metric=\"class.wmc\" value=\"9\" />"));
        assertTrue(written, written.contains("<accepted element=\"demo.app.Branchy.grade(int)\" metric=\"method.cc\" "
                + "value=\"3\" reason=\"Known\" />"));
        // a metric the profile does not calculate says nothing about the element
        assertTrue(written, written.contains("<accepted element=\"demo.gone.Old.run()\" metric=\"method.nbd\" "
                + "value=\"6\" />"));
        assertFalse(written, written.contains("metric=\"method.cc\" value=\"9\""));
        assertFalse(written, written.contains("demo.gone.Old\" metric"));
    }

    // MTR-185: when nothing is missing the file is left byte for byte as it was
    public void testPruneBaselineWithNothingMissingLeavesTheFileAsItWas() throws IOException {
        shareSettings(project);
        Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), MetricsCommandTest.TANGLED);
        final MetricsCommandTest.Result first = command(project.toString(), "--profile", profile(project),
                "--update-baseline");
        assertEquals(first.toString(), ExitCode.OK, first.exitCode());
        final Path file = project.resolve(FILE);
        final byte[] before = Files.readAllBytes(file);

        final MetricsCommandTest.Result pruned = command(project.toString(), "--profile", profile(project),
                "--update-baseline", "--prune-baseline");

        assertEquals(pruned.toString(), ExitCode.OK, pruned.exitCode());
        assertTrue(pruned.out(), pruned.out().contains(PRUNED + ": 0"));
        assertTrue(Arrays.equals(before, Files.readAllBytes(file)));
    }

    // MTR-185: a metric that failed leaves the elements of its level unknown, so their acceptances stay; with
    // --fail-on-incomplete the file is not written at all
    public void testPruneBaselineKeepsTheLevelOfAFailedMetric() throws IOException {
        final String failing = MetricsCommandTest.profileWithAFailingMetric(workDir, getTestRootDisposable())
                .toString();
        shareSettings(project);
        final Path file = project.resolve(FILE);
        Files.writeString(file, ACCEPTANCES);
        final MetricsCommandTest.Result[] results = new MetricsCommandTest.Result[2];
        final String[] afterTheStrictRun = new String[1];

        loggedErrors(() -> {
            results[0] = command(project.toString(), "--profile", failing, "--update-baseline", "--prune-baseline",
                    "--fail-on-incomplete");
            try {
                afterTheStrictRun[0] = Files.readString(file);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            results[1] = command(project.toString(), "--profile", failing, "--update-baseline", "--prune-baseline");
        }, new ArrayList<>());

        assertEquals(results[0].toString(), ExitCode.INCOMPLETE, results[0].exitCode());
        assertEquals(ACCEPTANCES, afterTheStrictRun[0]);
        assertEquals(results[1].toString(), ExitCode.OK, results[1].exitCode());
        assertTrue(results[1].out(), results[1].out().contains(PRUNED + ": 0"));
        assertTrue(Files.readString(file), Files.readString(file).contains("demo.gone.Old.run()"));
    }

    // MTR-185: without measurement settings that the project shares, those of the IDE the command runs in decided what
    // was measured, which may not be what the acceptances were made with: the baseline is updated, nothing is pruned,
    // and the standard error says why
    public void testPruneBaselineNeedsSharedMeasurementSettings() throws IOException {
        final Path file = project.resolve(FILE);
        Files.writeString(file, WITH_MISSING);

        final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                "--update-baseline", "--prune-baseline");

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertTrue(result.err(), result.err().contains("The acceptances of missing elements were not removed "
                + "(--prune-baseline): the project does not share its measurement options in "
                + ".idea/stau-metro-run.xml, so the options of this IDE decided what the run measured."));
        // what to do about it: the setting that shares them, by its name
        assertTrue(result.err(), result.err().contains("To share them, open the Stau Metro settings, check \"Share "
                + "the measurement options with the project\" on the Project page and commit the file."));
        assertTrue(result.out(), result.out().contains("Project baseline updated in"));
        assertFalse(result.out(), result.out().contains(PRUNED));
        assertTrue(Files.readString(file), Files.readString(file).contains("demo.gone.Old"));
    }

    // MTR-185: shared settings that this version did not read exactly may not be what the run measured
    public void testPruneBaselineWithSettingsNotReadExactly() throws IOException {
        Files.writeString(project.resolve(".idea/stau-metro-run.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroRun" formatVersion="2">
                    <option name="includeGeneratedCode" value="false" />
                    <option name="measureEverything" value="true" />
                  </component>
                </project>
                """);
        final Path file = project.resolve(FILE);
        Files.writeString(file, WITH_MISSING);

        final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                "--update-baseline", "--prune-baseline");

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertTrue(result.err(), result.err().contains("were not removed (--prune-baseline): this version did not "
                + "read exactly the measurement options that the project shares"));
        assertFalse(result.out(), result.out().contains(PRUNED));
        assertTrue(Files.readString(file), Files.readString(file).contains("demo.gone.Old"));
    }

    // MTR-185: Kotlin files without the Kotlin support, as with the Kotlin plugin disabled, are not measured while
    // the Java ones are: their elements would look missing, so nothing is pruned
    public void testPruneBaselineWithFilesOfALanguageItCannotMeasure() throws IOException {
        shareSettings(project);
        Files.writeString(project.resolve("app/src/demo/app/Extra.kt"), "package demo.app\n\nclass Extra\n");
        final Path file = project.resolve(FILE);
        Files.writeString(file, WITH_MISSING);
        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(), getTestRootDisposable());

        final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                "--update-baseline", "--prune-baseline");

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertTrue(result.err(), result.err().contains("were not removed (--prune-baseline): the project has files "
                + "of a language this run could not measure"));
        assertTrue(Files.readString(file), Files.readString(file).contains("demo.gone.Old"));
    }

    // MTR-185: at most 50 removed acceptances are listed, the rest counted
    public void testTheRemovedAcceptancesAreListedUpTo50() throws IOException {
        shareSettings(project);
        final StringBuilder accepted = new StringBuilder();
        for (int i = 0; i < 52; i++) {
            accepted.append(String.format(Locale.ROOT,
                    "    <accepted element=\"demo.gone.Old.m%02d()\" metric=\"method.cc\" value=\"9\" />\n", i));
        }
        Files.writeString(project.resolve(FILE), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                """ + accepted + """
                  </component>
                </project>
                """);

        final MetricsCommandTest.Result result = command(project.toString(), "--profile", profile(project),
                "--update-baseline", "--prune-baseline");

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertTrue(result.out(), result.out().contains("removed: 52\n  method.cc demo.gone.Old.m00()\n"));
        assertTrue(result.out(), result.out().contains("  method.cc demo.gone.Old.m49()\n  … and 2 more\n"));
        assertFalse(result.out(), result.out().contains("m50()"));
    }

    // MTR-185: only with --update-baseline, and over the whole project: usage errors, before the project opens, that
    // leave the file alone
    public void testPruneBaselineNeedsAnUpdateOfTheWholeProject() throws IOException {
        final Path file = project.resolve(FILE);
        Files.writeString(file, ACCEPTANCES);

        final MetricsCommandTest.Result alone = command(project.toString(), "--prune-baseline");
        assertEquals(alone.toString(), ExitCode.ERROR, alone.exitCode());
        assertTrue(alone.err(), alone.err().startsWith("--prune-baseline needs --update-baseline, which writes the "
                + "project baseline that it removes acceptances from. Add --update-baseline to the command."));

        final MetricsCommandTest.Result module = command(project.toString(), "--update-baseline",
                "--prune-baseline", "--scope", "module:core");
        assertEquals(module.toString(), ExitCode.ERROR, module.exitCode());
        assertTrue(module.err(), module.err().startsWith("--prune-baseline cannot be combined with --scope "
                + "module:core. It needs a run of the whole project, because an element outside the scope is not "
                + "missing."));
        assertFalse(module.err(), module.err().contains("Opening the project"));

        final MetricsCommandTest.Result changed = command(project.toString(), "--update-baseline",
                "--prune-baseline", "--changed-since", "HEAD");
        assertEquals(changed.toString(), ExitCode.ERROR, changed.exitCode());
        assertEquals(ACCEPTANCES, Files.readString(file));
    }

    // MTR-185: the usage of the option, in both languages
    public void testTheUsageOfPruneBaseline() {
        for (final var expected : Map.of(Locale.ENGLISH, "--prune-baseline",
                StauLocale.SPANISH, "--prune-baseline").entrySet()) {
            final String usage = StauLocale.withOverride(expected.getKey(), HeadlessRun::usage);
            assertTrue(usage, usage.contains(expected.getValue()));
        }
        final String english = StauLocale.withOverride(Locale.ENGLISH, HeadlessRun::usage);
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH, HeadlessRun::usage);
        assertTrue(english, english.contains("of the whole project"));
        assertTrue(spanish, spanish.contains("del proyecto entero"));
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

    // MTR-185: the project shares its measurement settings, all off, as the IDE writes them
    private static void shareSettings(Path copy) throws IOException {
        Files.writeString(copy.resolve(".idea/stau-metro-run.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroRun" formatVersion="1">
                    <option name="includeGeneratedCode" value="false" />
                    <option name="measureGradleScripts" value="false" />
                    <option name="measureKotlinScripts" value="false" />
                    <option name="measureOtherKotlinPlatforms" value="false" />
                  </component>
                </project>
                """);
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
