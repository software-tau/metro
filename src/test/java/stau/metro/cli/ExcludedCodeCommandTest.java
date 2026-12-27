package stau.metro.cli;

import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static stau.metro.cli.MetricsCommandTest.TANGLED;
import static stau.metro.cli.MetricsCommandTest.command;

/// The headless command over a project that excludes code from the metrics in `.idea/stau-metro-run.xml`, a copy of the
/// sample project of [MetricsCommandTest] with a method beyond the error threshold in `app/src/demo/app/Tangled.java`.
public class ExcludedCodeCommandTest extends BasePlatformTestCase {

    private static final String TANGLED_FILE = "app/src/demo/app/Tangled.java";

    private Path workDir;
    private Path project;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        workDir = FileUtil.createTempDirectory("stau-metro-excluded", null, false).toPath();
        project = workDir.resolve("sample");
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.toFile(), project.toFile());
        write(TANGLED_FILE, TANGLED);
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

    public void testTheExcludedCodeIsNotMeasuredAndTheCommandSaysSo() throws IOException {
        final MetricsCommandTest.Result whole = measure();
        assertEquals(whole.toString(), ExitCode.THRESHOLD_EXCEEDED, whole.exitCode());
        assertFalse(whole.toString(), whole.toString().contains("excludes"));

        exclude("**/Tangled.java");
        final Path markdown = workDir.resolve("summary.md");
        final Path snapshot = workDir.resolve("metrics.met");
        final MetricsCommandTest.Result result = measure("--output", markdown.toString(),
                "--output", snapshot.toString());

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertTrue(result.err(), result.err().contains(
                "Code that the project excludes from the metrics: **/Tangled.java"));
        // a file with only the list shares no options
        assertTrue(result.err(), result.err().contains("Measurement options of the IDE, as the project shares none"));
        assertTrue(result.out(), result.out().contains(
                "Java and Kotlin files not measured because .idea/stau-metro-run.xml excludes them: 1"));
        assertTrue(Files.readString(markdown), Files.readString(markdown).contains(
                "Java and Kotlin files not measured because the project excludes them from the metrics: 1"));
        final MetricsRun written = SnapshotFile.readHeader(snapshot);
        assertNotNull(written);
        assertEquals(1, written.getExcludedFiles());
    }

    // A gate over it would pass without checking anything
    public void testAScopeOfOnlyExcludedCodeIsAnErrorThatSaysWhy() throws IOException {
        exclude("app");

        final MetricsCommandTest.Result module = measure("--scope", "module:app");
        assertEquals(module.toString(), ExitCode.ERROR, module.exitCode());
        assertTrue(module.err(), module.err().contains("There is nothing to measure in"));
        assertTrue(module.err(), module.err().contains("because the project excludes its code from the metrics. "
                + "Java and Kotlin files excluded: 2. The list is in .idea/stau-metro-run.xml."));

        final MetricsCommandTest.Result directory = measure("--scope", "directory:app/src/demo");
        assertEquals(directory.toString(), ExitCode.ERROR, directory.exitCode());
        assertTrue(directory.err(), directory.err().contains("Java and Kotlin files excluded: 2."));

        final MetricsCommandTest.Result rest = measure("--scope", "module:core");
        assertEquals(rest.toString(), ExitCode.OK, rest.exitCode());
        assertFalse(rest.out(), rest.out().contains("not measured because"));
    }

    // The run would measure what the project meant to exclude, and pass or fail for it
    public void testAnEntryThatIsNotAPathIsAnError() throws IOException {
        exclude("app/src", "/opt/legacy");

        final MetricsCommandTest.Result result = measure();

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains("The list of excluded code in .idea/stau-metro-run.xml has an "
                + "entry that is not a path, \"/opt/legacy\""));
        assertTrue(result.out(), result.out().isBlank());
    }

    // The run would measure the excluded code, report the accepted values or use another profile, and pass or fail
    // for it
    public void testASharedFileThatCannotBeReadIsAnErrorThatNamesIt() throws IOException {
        for (final String name : List.of("stau-metro-run.xml", "stau-metro-baseline.xml", "stau-metro-profiles.xml")) {
            final String text = """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <project version="4">
                    <<<<<<< HEAD
                    =======
                    >>>>>>> other
                    </project>
                    """;
            write(".idea/" + name, text);

            final MetricsCommandTest.Result result = measure();

            assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
            assertTrue(result.err(), result.err().contains(Path.of(".idea", name) + " cannot be read, because it has a "
                    + "merge conflict that is not resolved. Resolve the conflict in the file. The command stops "
                    + "because "
                    + "the run would do without what the file says."));
            assertTrue(result.out(), result.out().isBlank());
            assertEquals(text, Files.readString(project.resolve(".idea").resolve(name)));
            Files.delete(project.resolve(".idea").resolve(name));
        }
    }

    public void testChangesOfOnlyExcludedCodePassAndSaySo() throws Exception {
        exclude("**/Tangled.java");
        ChangedSinceCommandTest.git(project, "init", "-q", "-b", "main");
        ChangedSinceCommandTest.git(project, "add", ".");
        ChangedSinceCommandTest.git(project, "commit", "-q", "-m", "sample");
        write(TANGLED_FILE, TANGLED.replace("return 0;", "return 1;"));

        final MetricsCommandTest.Result excluded = measure("--changed-since", "main");
        assertEquals(excluded.toString(), ExitCode.OK, excluded.exitCode());
        assertTrue(excluded.out(), excluded.out().contains("There is nothing to measure among the files changed since "
                + "main, because the project excludes them from the metrics. Java and Kotlin files excluded: 1."));

        // the scope has nothing to measure whatever changed
        exclude("app");
        final MetricsCommandTest.Result all = measure("--changed-since", "main", "--scope", "module:app");
        assertEquals(all.toString(), ExitCode.ERROR, all.exitCode());
        assertTrue(all.err(), all.err().contains("Java and Kotlin files excluded: 2."));
    }

    public void testASnapshotWrittenWithAnotherListWarns() throws IOException {
        final String warning = "The snapshot was measured with another list of excluded code.";
        final Path snapshot = workDir.resolve("main.met");
        measure("--output", snapshot.toString());

        final MetricsCommandTest.Result same = measure("--compare-with", snapshot.toString());
        assertFalse(same.err(), same.err().contains(warning));

        exclude("core");
        final Path markdown = workDir.resolve("summary.md");
        final MetricsCommandTest.Result other = measure("--compare-with", snapshot.toString(),
                "--output", markdown.toString());
        assertTrue(other.err(), other.err().contains(warning));
        assertTrue(Files.readString(markdown), Files.readString(markdown).contains(
                warning + " Some values can differ, and some elements can be on only one side, although the code has "
                        + "not changed."));
    }

    // Set on another machine, or changed since the snapshot of the main branch was written
    public void testASnapshotWrittenWithOtherOptionsWarnsOnce() throws IOException {
        final Path snapshot = workDir.resolve("main.met");
        measure("--output", snapshot.toString());
        writeRunSettings("""
                    <option name="includeGeneratedCode" value="true" />
                """);

        final MetricsCommandTest.Result other = measure("--compare-with", snapshot.toString());

        assertTrue(other.err(), other.err().contains("The snapshot was measured with other measurement options "
                + "(generated code)."));
        assertEquals(other.err(), 1, other.err().split("The snapshot was measured with", -1).length - 1);
    }

    // The acceptance of an element whose code is excluded is removed as one of a missing element: the command says it
    public void testPruningSaysThatExcludedCodeCountsAsMissing() throws IOException {
        write(".idea/stau-metro-baseline.xml", """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                    <accepted element="demo.app.Tangled.knot(int, int)" metric="method.cc" value="7" />
                  </component>
                </project>
                """);
        writeRunSettings("""
                    <option name="includeGeneratedCode" value="false" />
                    <option name="measureGradleScripts" value="false" />
                    <option name="measureKotlinScripts" value="false" />
                    <option name="measureOtherKotlinPlatforms" value="false" />
                    <exclude pattern="**/Tangled.java" />
                """);

        final MetricsCommandTest.Result result = measure("--update-baseline", "--prune-baseline");

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertTrue(result.out(), result.out().contains("Acceptances of missing elements removed"));
        assertTrue(result.out(), result.out().contains("An element of the code that the project excludes from the "
                + "metrics counts as missing too. Java and Kotlin files excluded from this run: 1."));
    }

    private MetricsCommandTest.Result measure(String... more) {
        final String[] arguments = Arrays.copyOf(new String[]{project.toString(), "--profile",
                project.resolve("gate-profile.xml").toString()}, 3 + more.length);
        System.arraycopy(more, 0, arguments, 3, more.length);
        return command(arguments);
    }

    private void exclude(String... patterns) throws IOException {
        writeRunSettings(Arrays.stream(patterns).map(pattern -> "    <exclude pattern=\"" + pattern + "\" />\n")
                .collect(Collectors.joining()));
    }

    private void writeRunSettings(String content) throws IOException {
        write(".idea/stau-metro-run.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<project version=\"4\">\n"
                + "  <component name=\"StauMetroRun\">\n" + content + "  </component>\n</project>\n");
    }

    private void write(String relativePath, String text) throws IOException {
        final Path file = project.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}
