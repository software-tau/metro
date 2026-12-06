package stau.metro.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Future;

/// Runs the headless command, as `idea.sh stau-metro` does, over a copy of the sample project of the test resources
/// (`cli/sample`: the modules `core` and `app`, and the profile `gate-profile.xml`, where `Branchy.grade` is a warning).
/// The command opens the copy as a project of its own, measures it, writes the outputs and closes it; the exit code,
/// the report and the files written are checked. Every argument is absolute: the command resolves relative paths
/// against the current directory of the process.
public class MetricsCommandTest extends BasePlatformTestCase {

    private static final Path SAMPLE = Path.of("src/test/resources/cli/sample");
    // Opening, indexing and measuring the sample, with room for a slow machine
    private static final long TIMEOUT_MS = 180_000;
    // A method of cyclomatic complexity 7: an error in gate-profile.xml
    private static final String TANGLED = """
            package demo.app;
            public class Tangled {
                public int knot(int a, int b) {
                    if (a > 0) { a++; }
                    if (b > 0) { b++; }
                    if (a > b) { a--; }
                    if (a == b) { b--; }
                    if (a < 0 || b < 0) { return 0; }
                    return a + b;
                }
            }
            """;

    private Path workDir;
    private Path project;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        workDir = FileUtil.createTempDirectory("stau-metro-cli", null, false).toPath();
        project = workDir.resolve("sample");
        FileUtil.copyDir(SAMPLE.toFile(), project.toFile());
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

    public void testWritesEveryFormatAndPassesWithWarningsOnly() throws IOException {
        final Path out = workDir.resolve("reports");
        final Result result = command(project.toString(), "--profile", profile(),
                "--output", out.resolve("metrics.csv").toString(),
                "--output", out.resolve("metrics.xml").toString(),
                "--output", out.resolve("metrics.html").toString(),
                "--output", out.resolve("metrics.met").toString());

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        for (String file : List.of("metrics.csv", "metrics.xml", "metrics.html", "metrics.met")) {
            final Path written = out.resolve(file);
            assertTrue(file + " not written: " + result, Files.size(written) > 0);
            assertTrue(result.out(), result.out().contains(written.toString()));
        }
        assertTrue(Files.readString(out.resolve("metrics.csv")).contains("grade"));
        assertTrue(Files.readString(out.resolve("metrics.xml")).contains("grade"));
        final MetricsRun snapshot = SnapshotFile.read(out.resolve("metrics.met").toFile()).run();
        assertNotNull(snapshot);
        assertEquals("Sample gate", snapshot.getProfileName());
        assertTrue(result.out(), result.out().contains("Sample gate"));
        assertTrue(result.out(), result.out().contains(HeadlessRun.result(ExitCode.OK)));
        // a warning alone does not fail, and is not listed as a failure
        assertFalse(result.out(), result.out().contains("grade"));
    }

    // The warning of Branchy.grade (lines 8 to 15 of app/src/demo/app/Branchy.java) as a SARIF result and a SonarQube
    // issue, with the file relative to the project directory
    public void testWritesTheHotSpotsAsSarifAndSonarQubeIssues() throws IOException {
        final Path out = workDir.resolve("reports");
        final Result result = command(project.toString(), "--profile", profile(),
                "--output", out.resolve("metrics.sarif").toString(),
                "--output", out.resolve("metrics.sonar.json").toString());

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        final JsonObject sarif = JsonParser.parseString(Files.readString(out.resolve("metrics.sarif")))
                .getAsJsonObject();
        final JsonObject run = sarif.getAsJsonArray("runs").get(0).getAsJsonObject();
        final JsonObject grade = run.getAsJsonArray("results").get(0).getAsJsonObject();
        assertEquals("method.cc", grade.get("ruleId").getAsString());
        assertEquals("warning", grade.get("level").getAsString());
        final JsonObject physical = grade.getAsJsonArray("locations").get(0).getAsJsonObject()
                .getAsJsonObject("physicalLocation");
        assertEquals("app/src/demo/app/Branchy.java",
                physical.getAsJsonObject("artifactLocation").get("uri").getAsString());
        assertEquals("%SRCROOT%", physical.getAsJsonObject("artifactLocation").get("uriBaseId").getAsString());
        assertEquals(8, physical.getAsJsonObject("region").get("startLine").getAsInt());
        assertEquals(15, physical.getAsJsonObject("region").get("endLine").getAsInt());

        final JsonObject sonar = JsonParser.parseString(Files.readString(out.resolve("metrics.sonar.json")))
                .getAsJsonObject();
        final JsonObject issue = sonar.getAsJsonArray("issues").get(0).getAsJsonObject();
        assertEquals("method.cc", issue.get("ruleId").getAsString());
        final JsonObject location = issue.getAsJsonObject("primaryLocation");
        assertEquals("app/src/demo/app/Branchy.java", location.get("filePath").getAsString());
        assertEquals(8, location.getAsJsonObject("textRange").get("startLine").getAsInt());
        assertTrue(location.get("message").getAsString(),
                location.get("message").getAsString().startsWith("demo.app.Branchy.grade(int): "));
        assertEquals("method.cc", sonar.getAsJsonArray("rules").get(0).getAsJsonObject().get("id").getAsString());
    }

    public void testWarningsFailWithTheOption() {
        final Result result = command(project.toString(), "--profile", profile(), "--fail-on-warnings");

        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        assertTrue(result.out(), result.out().contains("grade"));
        assertTrue(result.out(), result.out().contains(HeadlessRun.result(ExitCode.THRESHOLD_EXCEEDED)));
    }

    public void testAnErrorFails() throws IOException {
        Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), TANGLED);

        final Result result = command(project.toString(), "--profile", profile());

        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        assertTrue(result.out(), result.out().contains("knot"));
        // only the errors are listed without --fail-on-warnings
        assertFalse(result.out(), result.out().contains("grade"));
    }

    public void testComparesWithABaseline() throws IOException {
        final Path baseline = workDir.resolve("baseline.met");
        assertEquals(ExitCode.OK, command(project.toString(), "--profile", profile(),
                "--output", baseline.toString()).exitCode());

        // the same code: the warning was already there, so even warnings pass
        final Result same = command(project.toString(), "--profile", profile(), "--baseline", baseline.toString(),
                "--fail-on-warnings");
        assertEquals(same.toString(), ExitCode.OK, same.exitCode());

        // a new method beyond the error threshold is worse than the baseline
        Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), TANGLED);
        final Result worse = command(project.toString(), "--profile", profile(), "--baseline", baseline.toString());
        assertEquals(worse.toString(), ExitCode.WORSE_THAN_BASELINE, worse.exitCode());
        assertTrue(worse.out(), worse.out().contains("knot"));
        assertTrue(worse.out(), worse.out().contains(HeadlessRun.result(ExitCode.WORSE_THAN_BASELINE)));
    }

    // MTR-121: a snapshot of the IDE without the test sources, as a baseline of the command, which includes them, gets
    // a warning: its test methods would show as new
    public void testWarnsOfABaselineWithoutTheTestSources() throws IOException {
        final Path baseline = workDir.resolve("baseline.met");
        assertEquals(ExitCode.OK, command(project.toString(), "--profile", profile(),
                "--output", baseline.toString()).exitCode());
        final Result same = command(project.toString(), "--profile", profile(), "--baseline", baseline.toString());
        assertFalse(same.err(), same.err().contains("The snapshot measured"));

        final String snapshot = Files.readString(baseline);
        assertTrue(snapshot, snapshot.contains("scope_key=\"project\""));
        Files.writeString(baseline, snapshot.replace("scope_key=\"project\"", "scope_key=\"project;no-tests\""));
        final Result other = command(project.toString(), "--profile", profile(), "--baseline", baseline.toString());

        assertEquals(other.toString(), ExitCode.OK, other.exitCode());
        assertTrue(other.err(), other.err().contains("The snapshot measured"));
    }

    // MTR-89: the values the baseline of the project accepts (.idea/stau-metro-baseline.xml) do not fail
    public void testRespectsTheAcceptancesOfTheProject() throws IOException {
        Files.writeString(project.resolve(".idea/stau-metro-baseline.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                    <accepted element="demo.app.Branchy.grade(int)" metric="method.cc" value="3" reason="Known" />
                  </component>
                </project>
                """);

        final Result accepted = command(project.toString(), "--profile", profile(), "--fail-on-warnings");
        assertEquals(accepted.toString(), ExitCode.OK, accepted.exitCode());
        assertTrue(accepted.out(), accepted.out().contains("stau-metro-baseline.xml"));
        assertFalse(accepted.out(), accepted.out().contains("grade"));

        // a new method beyond the error threshold fails all the same
        Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), TANGLED);
        final Result worse = command(project.toString(), "--profile", profile());
        assertEquals(worse.toString(), ExitCode.THRESHOLD_EXCEEDED, worse.exitCode());
        assertTrue(worse.out(), worse.out().contains("knot"));
    }

    // MTR-117: SARIF and SonarQube leave out the value the baseline of the project accepts; a value worse than the one
    // accepted is a result and an issue
    public void testTheIssuesFollowTheAcceptancesOfTheProject() throws IOException {
        Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), TANGLED);
        Files.writeString(project.resolve(".idea/stau-metro-baseline.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                    <accepted element="demo.app.Branchy.grade(int)" metric="method.cc" value="3" reason="Known" />
                    <accepted element="demo.app.Tangled.knot(int, int)" metric="method.cc" value="5" />
                  </component>
                </project>
                """);
        final Path out = workDir.resolve("reports");

        final Result result = command(project.toString(), "--profile", profile(),
                "--output", out.resolve("metrics.sarif").toString(),
                "--output", out.resolve("metrics.sonar.json").toString());

        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        final JsonObject sarif = JsonParser.parseString(Files.readString(out.resolve("metrics.sarif")))
                .getAsJsonObject();
        final JsonArray results = sarif.getAsJsonArray("runs").get(0).getAsJsonObject().getAsJsonArray("results");
        assertEquals(results.toString(), 1, results.size());
        final JsonObject sarifResult = results.get(0).getAsJsonObject();
        final String text = sarifResult.getAsJsonObject("message").get("text").getAsString();
        assertTrue(text, text.startsWith("demo.app.Tangled.knot(int, int): "));
        assertFalse(sarifResult.toString(), sarifResult.has("suppressions"));

        final JsonObject sonar = JsonParser.parseString(Files.readString(out.resolve("metrics.sonar.json")))
                .getAsJsonObject();
        final JsonArray issues = sonar.getAsJsonArray("issues");
        assertEquals(issues.toString(), 1, issues.size());
        final String message = issues.get(0).getAsJsonObject().getAsJsonObject("primaryLocation")
                .get("message").getAsString();
        assertTrue(message, message.startsWith("demo.app.Tangled.knot(int, int): "));
    }

    public void testModuleScope() {
        final Result core = command(project.toString(), "--profile", profile(), "--scope", "module:core",
                "--fail-on-warnings");
        assertEquals(core.toString(), ExitCode.OK, core.exitCode());

        final Result app = command(project.toString(), "--profile", profile(), "--scope", "module:app",
                "--fail-on-warnings");
        assertEquals(app.toString(), ExitCode.THRESHOLD_EXCEEDED, app.exitCode());

        final Result unknown = command(project.toString(), "--profile", profile(), "--scope", "module:nothing");
        assertEquals(unknown.toString(), ExitCode.ERROR, unknown.exitCode());
        assertTrue(unknown.err(), unknown.err().contains("app, core"));
    }

    public void testDirectoryScope() {
        final Result app = command(project.toString(), "--profile", profile(), "--scope", "directory:app/src",
                "--fail-on-warnings");
        assertEquals(app.toString(), ExitCode.THRESHOLD_EXCEEDED, app.exitCode());

        final Result core = command(project.toString(), "--profile", profile(), "--scope=directory:core",
                "--fail-on-warnings");
        assertEquals(core.toString(), ExitCode.OK, core.exitCode());

        final Result missing = command(project.toString(), "--profile", profile(), "--scope", "directory:nothing");
        assertEquals(missing.toString(), ExitCode.ERROR, missing.exitCode());
    }

    // MTR-119: a directory without Java or Kotlin files measures nothing, although the project row of a project metric
    // is there (0 files): an error, not "0 elements" and success
    public void testAScopeWithoutSourceFilesIsAnError() throws IOException {
        Files.createDirectories(project.resolve("app/docs"));
        Files.writeString(project.resolve("app/docs/notes.md"), "# Notes");
        final Path withProjectMetric = workDir.resolve("project-files.xml");
        Files.writeString(withProjectMetric, """
                <METRICS_PROFILE name="Project files">
                  <METRIC metricId="project.files" enabled="true" />
                  <METRIC metricId="method.cc" enabled="true" warnAbove="2" errorAbove="4" />
                </METRICS_PROFILE>
                """);

        final Result docs = command(project.toString(), "--profile", withProjectMetric.toString(),
                "--scope", "directory:app/docs");
        assertEquals(docs.toString(), ExitCode.ERROR, docs.exitCode());
        assertTrue(docs.err(), docs.err().contains("Project files"));

        final Result sources = command(project.toString(), "--profile", withProjectMetric.toString(),
                "--scope", "directory:app/src");
        assertEquals(sources.toString(), ExitCode.OK, sources.exitCode());
    }

    public void testIncludedProfile() throws IOException {
        final Path csv = workDir.resolve("quick.csv");
        final Result result = command(project.toString(), "--output", csv.toString());

        assertTrue(result.toString(), result.exitCode() != ExitCode.ERROR);
        assertTrue(result.toString(), Files.size(csv) > 0);
    }

    // MTR-118: a project profile of .idea/stau-metro-profiles.xml, shared with the CI, where Branchy.grade (3) is an
    // error; it goes before an IDE profile of the same name
    public void testAProjectProfile() throws IOException {
        Files.writeString(project.resolve(".idea/stau-metro-profiles.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroProfiles" formatVersion="1">
                    <METRICS_PROFILE name="Team gate">
                      <METRIC metricId="method.cc" enabled="true" warnAbove="1" errorAbove="2" />
                    </METRICS_PROFILE>
                  </component>
                </project>
                """);

        final Result team = command(project.toString(), "--profile", "Team gate");
        assertEquals(team.toString(), ExitCode.THRESHOLD_EXCEEDED, team.exitCode());
        assertTrue(team.out(), team.out().contains("Team gate"));
        assertTrue(team.out(), team.out().contains("grade"));

        // an included profile by id does not need the project profiles
        final Result included = command(project.toString(), "--profile", "complexity");
        assertTrue(included.toString(), included.exitCode() != ExitCode.ERROR);

        final Result unknown = command(project.toString(), "--profile", "no such profile");
        assertEquals(unknown.toString(), ExitCode.ERROR, unknown.exitCode());
        assertTrue(unknown.err(), unknown.err().contains("Team gate"));
        assertTrue(unknown.err(), unknown.err().contains("quick-health-check"));
    }

    public void testUsageAndErrorsBeforeOpening() {
        final Result help = command("--help");
        assertEquals(ExitCode.OK, help.exitCode());
        assertEquals(HeadlessRun.usage(), help.out().strip());

        assertEquals(ExitCode.ERROR, command().exitCode());
        assertEquals(ExitCode.ERROR, command(project.toString(), "--unknown").exitCode());
        assertEquals(ExitCode.ERROR, command(workDir.resolve("nothing").toString()).exitCode());

        final Result profile = command(project.toString(), "--profile", "no such profile");
        assertEquals(ExitCode.ERROR, profile.exitCode());
        assertTrue(profile.err(), profile.err().contains("quick-health-check"));

        final Result baseline = command(project.toString(), "--baseline", workDir.resolve("none.met").toString());
        assertEquals(ExitCode.ERROR, baseline.exitCode());
        assertTrue(baseline.err(), baseline.err().contains("none.met"));
    }

    public void testAnOutputThatCannotBeWrittenIsAnError() throws IOException {
        // a file where the directory of the output should be
        final Path blocker = workDir.resolve("blocker");
        Files.writeString(blocker, "");

        final Result result = command(project.toString(), "--profile", profile(),
                "--output", blocker.resolve("metrics.csv").toString());

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
    }

    private String profile() {
        return project.resolve("gate-profile.xml").toString();
    }

    // The command on a pooled thread, as the platform starts it off the EDT, while the EDT of the test pumps events
    private static Result command(String... args) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final List<String> arguments = new ArrayList<>(Arrays.asList(args));
        final Future<ExitCode> future = ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try (PrintStream outStream = new PrintStream(out, true, StandardCharsets.UTF_8);
                 PrintStream errStream = new PrintStream(err, true, StandardCharsets.UTF_8)) {
                return new HeadlessRun(outStream, errStream).run(arguments);
            }
        });
        final ExitCode exitCode = PlatformTestUtil.waitForFuture(future, TIMEOUT_MS);
        return new Result(exitCode, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private record Result(ExitCode exitCode, String out, String err) {

        @Override
        public String toString() {
            return exitCode + "\n--- out\n" + out + "--- err\n" + err;
        }
    }
}
