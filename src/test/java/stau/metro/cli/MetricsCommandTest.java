package stau.metro.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.SystemInfoRt;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricProvider;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.export.CsvOptions;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.export.JsonExporter;
import stau.metro.export.SourceLocator;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.run.SnapshotFile;
import stau.metro.run.TimeStamp;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.TestMetric;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// Runs the headless command, as `idea.sh stau-metro` does, over a copy of the sample project of the test resources
/// (`cli/sample`: the modules `core` and `app`, and the profile `gate-profile.xml`, where `Branchy.grade` is a warning).
/// The command opens the copy as a project of its own, measures it, writes the outputs and closes it; the exit code,
/// the report and the files written are checked. Every argument is absolute: the command resolves relative paths
/// against the current directory of the process.
public class MetricsCommandTest extends BasePlatformTestCase {

    static final Path SAMPLE = Path.of("src/test/resources/cli/sample");
    // Opening, indexing and measuring the sample, with room for a slow machine
    private static final long TIMEOUT_MS = 180_000;
    // A method of cyclomatic complexity 7: an error in gate-profile.xml
    static final String TANGLED = """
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

    // What a first failure says, after the result
    private static final String ACCEPT_HINT = "If the code already had these values, accept them in the project "
            + "baseline, so that only new or worse values fail. On the main branch, run the command once with "
            + "--update-baseline, the same --profile and --scope and no --changed-since, then commit "
            + ".idea/stau-metro-baseline.xml.";
    private static final String SNAPSHOT_HINT = "Or compare with a snapshot. Write it on the main branch with "
            + "--output <file.met>, and give it to this run with --compare-with <file.met>.";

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

    // MTR-197: the same warning in the report of GitLab, with the file relative to the root of the repository, which is
    // above the project, as in the SARIF log; the SonarQube issues of the same run are relative to the project
    public void testWritesTheHotSpotsForGitLabAndGitHubFromTheRootOfTheRepository() throws IOException {
        Files.createDirectory(workDir.resolve(".git"));
        final Path out = workDir.resolve("reports");
        final Result result = command(project.toString(), "--profile", profile(),
                "--output", out.resolve("metrics.codequality.json").toString(),
                "--output", out.resolve("metrics.sarif").toString(),
                "--output", out.resolve("metrics.sonar.json").toString());

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        final JsonArray issues = JsonParser.parseString(Files.readString(out.resolve("metrics.codequality.json")))
                .getAsJsonArray();
        assertEquals(issues.toString(), 1, issues.size());
        final JsonObject issue = issues.get(0).getAsJsonObject();
        assertTrue(issue.toString(),
                issue.get("description").getAsString().startsWith("demo.app.Branchy.grade(int): "));
        assertEquals("method.cc", issue.get("check_name").getAsString());
        assertEquals("minor", issue.get("severity").getAsString());
        final JsonObject location = issue.getAsJsonObject("location");
        assertEquals("sample/app/src/demo/app/Branchy.java", location.get("path").getAsString());
        assertEquals(8, location.getAsJsonObject("lines").get("begin").getAsInt());
        final JsonObject sonar = JsonParser.parseString(Files.readString(out.resolve("metrics.sonar.json")))
                .getAsJsonObject().getAsJsonArray("issues").get(0).getAsJsonObject();
        assertEquals("app/src/demo/app/Branchy.java",
                sonar.getAsJsonObject("primaryLocation").get("filePath").getAsString());
        final JsonObject sarif = JsonParser.parseString(Files.readString(out.resolve("metrics.sarif")))
                .getAsJsonObject().getAsJsonArray("runs").get(0).getAsJsonObject().getAsJsonArray("results").get(0)
                .getAsJsonObject();
        assertEquals("sample/app/src/demo/app/Branchy.java",
                sarif.getAsJsonArray("locations").get(0).getAsJsonObject().getAsJsonObject("physicalLocation")
                        .getAsJsonObject("artifactLocation").get("uri").getAsString());
    }

    // MTR-163: the JSON export of the IDE, with the tables and the Summary, and the Markdown summary with the failing
    // value worst first and the place of its method relative to the project directory
    public void testWritesTheJsonAndTheMarkdownSummary() throws IOException {
        final Path out = workDir.resolve("reports");
        final Result result = command(project.toString(), "--profile", profile(), "--fail-on-warnings",
                "--output", out.resolve("metrics.json").toString(),
                "--output", out.resolve("summary.md").toString());

        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        final JsonObject json = JsonParser.parseString(Files.readString(out.resolve("metrics.json")))
                .getAsJsonObject();
        assertEquals(JsonExporter.FORMAT_NAME, json.getAsJsonObject("format").get("name").getAsString());
        assertEquals("all", json.getAsJsonObject("run").get("content").getAsString());
        assertEquals("Sample gate", json.getAsJsonObject("run").get("profile").getAsString());
        assertTrue(json.toString(), json.getAsJsonArray("levels").toString().contains("demo.app.Branchy.grade(int)"));
        assertEquals("demo.app.Branchy.grade(int)", json.getAsJsonObject("summary").getAsJsonArray("hotSpots").get(0)
                .getAsJsonObject().get("element").getAsString());

        final String summary = Files.readString(out.resolve("summary.md"));
        assertTrue(summary, summary.startsWith("## Stau Metro "));
        assertTrue(summary,
                summary.contains("**Project:** sample \u00B7 **Scope:** project \u00B7 **Profile:** Sample gate\n"));
        assertTrue(summary, summary.contains("### Values beyond a warning or an error threshold: 1\n"));
        assertTrue(summary, summary.contains(" | method | demo.app.Branchy.grade(int) | "
                + "app/src/demo/app/Branchy.java:8 | 3 | \\> 2 |\n"));
        assertTrue(result.out(), result.out().contains(out.resolve("summary.md").toString()));
    }

    // MTR-163: the command writes the JSON file that Export Results... of the IDE writes with everything for the same
    // run: the same exporter, with the Summary and the acceptances of the project
    public void testTheJsonIsTheExportOfTheIde() throws IOException {
        final Metric cyclomatic = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricInstance instance = new MetricInstance(cyclomatic);
        instance.setEnabled(true);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        final MetricsProfile profile = new MetricsProfile("Gate", List.of(instance));
        final MetricsRun run = new MetricsRun();
        run.setProfileName("Gate");
        run.setProjectName("shop");
        run.setScopeName("Whole project");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "p.Big.broken()", 31.0);
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "p.Big.slow(int)", 12.0);
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic, "p.Big.fine()", 3.0);
        final Acceptances acceptances = Acceptances.of(List.of(new Acceptance(cyclomatic, "p.Big.slow(int)", 12,
                null)));
        final JudgedRun judged = new JudgedRun(run, null, profile, acceptances,
                CommandOptions.parse(List.of("shop"), name -> null),
                HotSpotFinder.find(run, null, profile, acceptances, false),
                QualityGate.judge(run, null, profile, false, acceptances));

        final Path command = workDir.resolve("command.json");
        OutputFormat.JSON.write(judged, SourceLocator.NONE, null, command);
        final Path ide = workDir.resolve("ide.json");
        ExportFormat.JSON.exporter(run, profile, ExportContent.ALL, CsvOptions.DEFAULT, acceptances,
                SourceLocator.NONE).export(ide.toString());

        assertEquals(Files.readString(ide), Files.readString(command));
        assertTrue(Files.readString(command), Files.readString(command).contains("p.Big.broken()"));
        assertEquals(1, JsonParser.parseString(Files.readString(command)).getAsJsonObject()
                .getAsJsonObject("summary").get("acceptedCount").getAsInt());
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
        // the project accepts nothing yet and the run compares with no snapshot, so it says how to go on
        assertTrue(result.err(), result.err().endsWith(ACCEPT_HINT + System.lineSeparator() + SNAPSHOT_HINT
                + System.lineSeparator()));
    }

    // The lines that say how to go on come only after a run that fails for its values, without a snapshot, in
    // a project without acceptances whose file can be written
    public void testOnlyAFirstFailureSaysHowToGoOn() {
        final CommandOptions alone = CommandOptions.parse(List.of("p"), name -> null);
        final CommandOptions compared = CommandOptions.parse(List.of("p", "--baseline", "main.met"), name -> null);
        final Acceptances some = Acceptances.of(List.of(new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                "p.Big.slow(int)", 12, null)));

        assertTrue(HeadlessRun.suggestsAccepting(ExitCode.THRESHOLD_EXCEEDED, alone, true, Acceptances.NONE));
        for (ExitCode other : ExitCode.values()) {
            assertEquals(other.toString(), other == ExitCode.THRESHOLD_EXCEEDED,
                    HeadlessRun.suggestsAccepting(other, alone, true, Acceptances.NONE));
        }
        assertFalse(HeadlessRun.suggestsAccepting(ExitCode.THRESHOLD_EXCEEDED, compared, true, Acceptances.NONE));
        assertFalse(HeadlessRun.suggestsAccepting(ExitCode.THRESHOLD_EXCEEDED, alone, false, Acceptances.NONE));
        assertFalse(HeadlessRun.suggestsAccepting(ExitCode.THRESHOLD_EXCEEDED, alone, true, some));
    }

    // A profile whose metric has its thresholds off judges nothing, and the result says so instead of "no
    // value fails"
    public void testARunWithoutThresholdsSaysThatNothingWasJudged() throws IOException {
        final Path bare = workDir.resolve("bare-profile.xml");
        Files.writeString(bare, """
                <METRICS_PROFILE name="No thresholds">
                  <METRIC metricId="method.cc" enabled="true" warnAbove="off" errorAbove="off"
                          warnBelow="off" errorBelow="off" />
                </METRICS_PROFILE>
                """);

        final Result result = command(project.toString(), "--profile", bare.toString());

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertTrue(result.out(), result.out().endsWith("Result: nothing to judge, as no metric of the run has "
                + "thresholds (exit code 0)" + System.lineSeparator()));
        assertFalse(result.out(), result.out().contains(HeadlessRun.result(ExitCode.OK)));
        assertFalse(result.err(), result.err().contains("--update-baseline"));
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH,
                () -> command(project.toString(), "--profile", bare.toString()).out());
        assertTrue(spanish, spanish.contains("Resultado: nada que juzgar, porque ninguna métrica de la ejecución "
                + "tiene umbrales (código de salida 0)"));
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
        final Path summary = workDir.resolve("summary.md");
        final Result worse = command(project.toString(), "--profile", profile(), "--baseline", baseline.toString(),
                "--output", summary.toString());
        assertEquals(worse.toString(), ExitCode.WORSE_THAN_BASELINE, worse.exitCode());
        assertTrue(worse.out(), worse.out().contains("knot"));
        assertTrue(worse.out(), worse.out().contains(HeadlessRun.result(ExitCode.WORSE_THAN_BASELINE)));
        // the console calls the file of --baseline a snapshot
        assertTrue(worse.out(), worse.out().contains("Values beyond a threshold they were not beyond in the snapshot: 1"
                + System.lineSeparator() + "  demo.app.Tangled.knot(int, int) (method): "));
        assertTrue(worse.out(), worse.out().contains(" (in the snapshot: not measured)"));
        assertTrue(worse.out(), worse.out().endsWith("Result: worse than the snapshot (exit code 2)"
                + System.lineSeparator()));
        // what fails is new, so the run does not suggest accepting it
        assertFalse(worse.err(), worse.err().contains("--update-baseline"));
        // MTR-163: the method the baseline did not have is new
        final String markdown = Files.readString(summary);
        assertTrue(markdown, markdown.contains("### Values beyond a threshold they were not beyond in the snapshot: "
                + "1\n\n#### New: 1\n"));
        assertTrue(markdown,
                markdown.contains(" | demo.app.Tangled.knot(int, int) | app/src/demo/app/Tangled.java:3 |"));
        assertFalse(markdown, markdown.contains("Worsened"));
    }

    // --compare-with is the name of the option and --baseline its earlier one: the same run gives the same report, and
    // no message says that the earlier name is to be left
    public void testCompareWithDoesWhatBaselineDoes() throws IOException {
        final Path snapshot = workDir.resolve("main.met");
        assertEquals(ExitCode.OK, command(project.toString(), "--profile", profile(),
                "--output", snapshot.toString()).exitCode());
        Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), TANGLED);

        final Result main = command(project.toString(), "--profile", profile(), "--compare-with",
                snapshot.toString());
        final Result earlier = command(project.toString(), "--profile", profile(), "--baseline",
                snapshot.toString());

        assertEquals(main.toString(), ExitCode.WORSE_THAN_BASELINE, main.exitCode());
        assertTrue(main.out(), main.out().contains(" (in the snapshot: not measured)"));
        assertEquals(earlier.toString(), ExitCode.WORSE_THAN_BASELINE, earlier.exitCode());
        assertEquals(main.out(), earlier.out());
        for (Result result : List.of(main, earlier)) {
            assertFalse(result.err(), result.err().contains("--compare-with"));
            assertFalse(result.err(), result.err().contains("--baseline"));
        }
    }

    // Another version of the plugin may give other values to the same code: said of a snapshot written by one, whether
    // the run fails or not
    public void testWarnsOfASnapshotOfAnotherVersion() throws IOException {
        final Path snapshot = workDir.resolve("main.met");
        assertEquals(ExitCode.OK, command(project.toString(), "--profile", profile(),
                "--output", snapshot.toString()).exitCode());
        final Path summary = workDir.resolve("summary.md");
        final Result same = command(project.toString(), "--profile", profile(), "--compare-with", snapshot.toString(),
                "--output", summary.toString());
        assertFalse(same.err(), same.err().contains("The snapshot was measured with"));
        assertFalse(Files.readString(summary), Files.readString(summary).contains("The snapshot was measured with"));

        Files.writeString(snapshot, Files.readString(snapshot)
                .replace(" version=\"" + PluginVersion.get() + "\"", " version=\"0.0.1\""));
        final Result other = command(project.toString(), "--profile", profile(), "--compare-with", snapshot.toString(),
                "--output", summary.toString());

        assertEquals(other.toString(), ExitCode.OK, other.exitCode());
        assertTrue(other.err(), other.err().contains("The snapshot was measured with Stau Metro 0.0.1 (this run, "
                + "with " + PluginVersion.get() + "). Some values can differ although the code has not changed. To "
                + "compare only the code, write the snapshot again on the main branch, measured as this run."));
        assertTrue(Files.readString(summary), Files.readString(summary)
                .contains("\n\nThe snapshot was measured with Stau Metro 0.0.1 (this run, with "));
    }

    // The same of the baseline of the project, only when a value fails, as what it accepts still passes; updating the
    // baseline with this version ends it, although no accepted value changes
    public void testSaysThatAnotherVersionUpdatedTheBaselineOfTheProject() throws IOException {
        final Path file = project.resolve(".idea/stau-metro-baseline.xml");
        final Path summary = workDir.resolve("summary.md");
        for (String version : List.of("", " pluginVersion=\"0.0.1\"")) {
            Files.deleteIfExists(project.resolve("app/src/demo/app/Tangled.java"));
            Files.writeString(file, """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <project version="4">
                      <component name="StauMetroBaseline" formatVersion="1"%s>
                        <accepted element="demo.app.Branchy.grade(int)" metric="method.cc" value="3" />
                      </component>
                    </project>
                    """.formatted(version));
            final Result passes = command(project.toString(), "--profile", profile(), "--fail-on-warnings");
            assertEquals(passes.toString(), ExitCode.OK, passes.exitCode());
            assertFalse(passes.err(), passes.err().contains("was last updated with"));

            Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), TANGLED);
            final Result fails = command(project.toString(), "--profile", profile(), "--output", summary.toString());

            assertEquals(fails.toString(), ExitCode.THRESHOLD_EXCEEDED, fails.exitCode());
            final String updatedWith = "was last updated with "
                    + (version.isEmpty() ? "an earlier version of Stau Metro" : "Stau Metro 0.0.1");
            assertTrue(fails.err(), fails.err().contains("The project baseline " + updatedWith
                    + ", and this run uses Stau Metro " + PluginVersion.get() + ". "));
            assertTrue(Files.readString(summary), Files.readString(summary)
                    .contains("stau-metro-baseline.xml " + updatedWith + ". "));

            final Result updated = command(project.toString(), "--profile", profile(), "--scope", "directory:app/src",
                    "--update-baseline");
            assertEquals(updated.toString(), ExitCode.OK, updated.exitCode());
            assertTrue(Files.readString(file), Files.readString(file)
                    .contains(" pluginVersion=\"" + PluginVersion.get() + "\">"));
        }
        Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), TANGLED.replace("knot", "tie"));
        final Result fails = command(project.toString(), "--profile", profile(), "--output", summary.toString());
        assertEquals(fails.toString(), ExitCode.THRESHOLD_EXCEEDED, fails.exitCode());
        assertFalse(fails.err(), fails.err().contains("was last updated with"));
        assertFalse(Files.readString(summary), Files.readString(summary).contains("was last updated with"));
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
                  <component name="StauMetroBaseline" formatVersion="1" pluginVersion="%s">
                    <accepted element="demo.app.Branchy.grade(int)" metric="method.cc" value="3" reason="Known" />
                  </component>
                </project>
                """.formatted(PluginVersion.get()));

        final Path summary = workDir.resolve("summary.md");
        final Result accepted = command(project.toString(), "--profile", profile(), "--fail-on-warnings",
                "--output", summary.toString());
        assertEquals(accepted.toString(), ExitCode.OK, accepted.exitCode());
        assertTrue(accepted.out(), accepted.out().contains("stau-metro-baseline.xml"));
        assertFalse(accepted.out(), accepted.out().contains("grade"));
        // MTR-163: counted, not listed
        final String markdown = Files.readString(summary);
        assertTrue(markdown, markdown.contains("**No value fails.**"));
        assertTrue(markdown, markdown.contains("stau-metro-baseline.xml accepts them, not listed: 1\n"));
        assertFalse(markdown, markdown.contains("grade"));

        // a new method beyond the error threshold fails all the same
        Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), TANGLED);
        final Result worse = command(project.toString(), "--profile", profile());
        assertEquals(worse.toString(), ExitCode.THRESHOLD_EXCEEDED, worse.exitCode());
        assertTrue(worse.out(), worse.out().contains("knot"));
        // the project has acceptances, so what fails is new or worse and the run does not suggest accepting it
        assertFalse(worse.err(), worse.err().contains("--update-baseline"));
        assertFalse(worse.err(), worse.err().contains("snapshot"));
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

    // Read as the threshold of the catalog, or as a disabled metric, it would pass the gate
    public void testAProfileValueThatCannotBeReadIsAnError() throws IOException {
        final Path wrong = workDir.resolve("wrong.xml");
        Files.writeString(wrong, """
                <METRICS_PROFILE name="Wrong">
                  <METRIC metricId="method.cc" enabled="true" errorAbove="20,5" />
                  <METRIC metricId="class.wmc" enabled="True" />
                </METRICS_PROFILE>
                """);

        final Result result = command(project.toString(), "--profile", wrong.toString());

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains("Wrong"));
        assertTrue(result.err(), result.err().contains("method.cc: errorAbove=\"20,5\""));
        assertTrue(result.err(), result.err().contains("class.wmc: enabled=\"True\""));
    }

    // Also in a project profile. The rest of the profile is judged: a profile of a newer version has other metrics
    public void testWhatAProfileIgnoresIsTold() throws IOException {
        Files.writeString(project.resolve(".idea/stau-metro-profiles.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroProfiles" formatVersion="1">
                    <METRICS_PROFILE name="Team gate">
                      <METRIC metricId="method.cc" enabled="true" warnAbove="1" errorAbove="2" />
                      <METRIC metricId="method.cyclomatic" enabled="true" errorAbove="2" />
                    </METRICS_PROFILE>
                  </component>
                </project>
                """);

        final Result team = command(project.toString(), "--profile", "Team gate");

        assertEquals(team.toString(), ExitCode.THRESHOLD_EXCEEDED, team.exitCode());
        assertTrue(team.err(), team.err().contains("method.cyclomatic"));
        final Result clean = command(project.toString(), "--profile", profile());
        assertFalse(clean.err(), clean.err().contains("gnored in the profile"));
    }

    // The help and the errors list the formats by hand, in the two languages
    public void testTheHelpAndTheErrorsNameEveryFormat() {
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                final String usage = HeadlessRun.usage();
                final String badFormat = command(project.toString(), "--output", "m.csv", "--format", "pdf").err();
                final String unknownExtension = command(project.toString(), "--output", "m.pdf").err();
                for (OutputFormat format : OutputFormat.values()) {
                    assertTrue(usage, usage.contains(format.formatName()));
                    assertTrue(badFormat, badFormat.contains(format.formatName()));
                }
                for (String extension : List.of(".csv", ".xml", ".json", ".html", ".sarif", ".sonar.json",
                        ".codequality.json", ".met", ".md")) {
                    assertTrue(usage, usage.contains(extension));
                    assertTrue(unknownExtension, unknownExtension.contains(extension));
                }
                return null;
            });
        }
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

        final Path none = workDir.resolve("none.met");
        final Result baseline = command(project.toString(), "--baseline", none.toString());
        assertEquals(ExitCode.ERROR, baseline.exitCode());
        // what is missing is a snapshot, and the message says how to write one
        assertEquals("The snapshot of --baseline, " + none + ", does not exist. Write it with --output <file.met> "
                + "in a run of the main branch." + System.lineSeparator() + HeadlessRun.result(ExitCode.ERROR)
                + System.lineSeparator(), baseline.err());
    }

    // The errors about the snapshot name the option as it was given, before the project opens
    public void testTheErrorsOfTheSnapshotNameTheOptionGiven() throws IOException {
        final Path none = workDir.resolve("none.met");
        final Path broken = workDir.resolve("broken.met");
        Files.writeString(broken, "no snapshot");
        for (String option : List.of("--compare-with", "--baseline")) {
            final String other = option.equals("--baseline") ? "--compare-with" : "--baseline";
            for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
                StauLocale.withOverride(locale, () -> {
                    final boolean english = locale.equals(Locale.ENGLISH);
                    final Result missing = command(project.toString(), option, none.toString());
                    final Result unreadable = command(project.toString(), option, broken.toString());
                    final Result taken = command(project.toString(), option, broken.toString(), "--output",
                            broken.toString());
                    assertTrue(missing.err(), missing.err().startsWith((english ? "The snapshot of "
                            : "La instantánea de ") + option + ", " + none + ", "));
                    assertTrue(unreadable.err(), unreadable.err().contains(option + (english ? " takes a .met file, "
                            : " lleva un fichero .met, ")));
                    assertTrue(taken.err(), taken.err().contains((english ? " is also the file of "
                            : " es también el fichero de ") + option + ", "));
                    for (Result result : List.of(missing, unreadable, taken)) {
                        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
                        assertFalse(result.err(), result.err().contains(other));
                    }
                    return null;
                });
            }
        }
    }

    // The baseline of the project is not what --baseline takes; the error says which file each one is, before
    // the project opens
    public void testTheBaselineOfTheProjectIsNotASnapshot() throws IOException {
        final Path projectBaseline = project.resolve(".idea/stau-metro-baseline.xml");
        Files.writeString(projectBaseline, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                    <accepted element="demo.app.Branchy.grade(int)" metric="method.cc" value="3" />
                  </component>
                </project>
                """);

        final Result english = command(project.toString(), "--baseline", projectBaseline.toString());
        final Result spanish = StauLocale.withOverride(StauLocale.SPANISH,
                () -> command(project.toString(), "--baseline", projectBaseline.toString()));

        assertEquals(english.toString(), ExitCode.ERROR, english.exitCode());
        assertEquals(projectBaseline + " cannot be read as a snapshot. --baseline takes a .met file, written with "
                + "--output <file.met> or with Save Snapshot... in the IDE. The project baseline, "
                + ".idea/stau-metro-baseline.xml, needs no option, because the command always reads it."
                + System.lineSeparator() + HeadlessRun.result(ExitCode.ERROR) + System.lineSeparator(), english.err());
        assertFalse(english.err(), english.err().contains("Opening the project"));
        assertEquals(spanish.toString(), ExitCode.ERROR, spanish.exitCode());
        assertTrue(spanish.err(), spanish.err().startsWith(projectBaseline + " no se puede leer como instantánea. "
                + "--baseline lleva un fichero .met, escrito con --output <fichero.met> o con «Guardar "
                + "instantánea...» en el IDE. La línea base del proyecto, .idea/stau-metro-baseline.xml, no "
                + "necesita ninguna opción, porque el comando la lee siempre."));
    }

    // The help comes in groups, in this order, each with its options
    public void testTheHelpGroupsTheOptions() {
        final String english = StauLocale.withOverride(Locale.ENGLISH, HeadlessRun::usage);
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH, HeadlessRun::usage);

        assertEquals(List.of("<project>", "What to measure:", "--profile <profile>", "--scope <scope>",
                "--changed-since <ref>", "What fails the build:", "--fail-on-warnings", "--fail-on-incomplete",
                "Reports:", "--output <file>", "--format <format>", "--link-base <url>", "Project baseline and snapshots:",
                "--compare-with <file.met>", "--update-baseline", "--prune-baseline", "Other options:",
                "--timeout <minutes>", "-h, --help", "Examples, in the project directory:", "Exit codes:"),
                outline(english));
        // the names of the options are those of the command; what stands for a value is translated
        assertEquals(List.of("<proyecto>", "Qué se mide:", "--profile <perfil>", "--scope <ámbito>",
                "--changed-since <ref>", "Qué hace fallar la compilación:", "--fail-on-warnings",
                "--fail-on-incomplete", "Informes:", "--output <fichero>", "--format <formato>", "--link-base <url>",
                "Línea base del proyecto e instantáneas:", "--compare-with <fichero.met>", "--update-baseline",
                "--prune-baseline", "Otras opciones:", "--timeout <minutos>", "-h, --help",
                "Ejemplos, en el directorio del proyecto:", "Códigos de salida:"), outline(spanish));
        assertTrue(english, english.endsWith(
                "\n\nThe whole guide: https://metro.stau.me/en/guide/continuous-integration"));
        assertTrue(spanish, spanish.endsWith(
                "\n\nLa guía completa: https://metro.stau.me/es/guide/continuous-integration"));
    }

    // Whoever runs the command on their machine finds in its help the launcher of each system and what keeps the IDE
    // from opening windows
    public void testTheHelpSaysHowToStartTheCommand() {
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            final String usage = StauLocale.withOverride(locale, HeadlessRun::usage);
            final String start = usage.substring(0, usage.indexOf("\n  <"));
            for (String expected : List.of("idea.sh stau-metro ", "idea64.exe",
                    "\"/Applications/IntelliJ IDEA.app/Contents/MacOS/idea\"",
                    " JAVA_TOOL_OPTIONS=-Djava.awt.headless=true.")) {
                assertTrue(start, start.contains(expected));
            }
        }
    }

    // The titles of the groups and the options of a usage, in its order: the lines that end with a colon and what the
    // lines of two columns start with
    private static List<String> outline(String usage) {
        final List<String> outline = new ArrayList<>();
        for (String line : usage.lines().skip(1).toList()) {
            if (!line.startsWith(" ") && line.endsWith(":")) {
                outline.add(line);
            } else if (line.matches(" {2}[-<]\\S.*")) {
                outline.add(line.substring(2, line.indexOf("  ", 2)));
            }
        }
        return outline;
    }

    // What stands for the value of an option has one name in each language: the column of the options takes it from
    // the texts, as the synopsis, the notes, the errors and the hints write it
    public void testTheHelpNamesTheValuesAsTheOtherTextsDo() {
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH, HeadlessRun::usage);
        for (String english : List.of("<project>", "<profile>", "<scope>", "<file", "<format>", "<minutes>", "<name>",
                "<path")) {
            assertFalse(spanish, spanish.contains(english));
        }
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                final String usage = HeadlessRun.usage();
                final String project = MetroBundle.message("cli.usage.arg.project");
                final String timeout = "--timeout " + MetroBundle.message("cli.usage.arg.minutes");
                final String output = "--output " + MetroBundle.message("cli.usage.arg.file");
                final String snapshot = "--output " + MetroBundle.message("cli.usage.arg.snapshot");
                assertTrue(usage, usage.lines().findFirst().orElseThrow().contains(" " + project + " "));
                assertTrue(usage, usage.contains("\n  " + project + "  "));
                assertTrue(usage, usage.contains("\n  " + timeout + "  "));
                assertTrue(usage, usage.contains("\n  " + output + "  "));
                final String limit = MetroBundle.message("cli.error.timeout", 1, "x");
                assertTrue(limit, limit.endsWith(timeout + "."));
                for (String text : List.of(usage, MetroBundle.message("cli.error.baseline-missing", "x", "y"),
                        MetroBundle.message("cli.error.baseline-unreadable", "x", "y"),
                        MetroBundle.message("cli.hint.compare-with-snapshot"))) {
                    assertTrue(text, text.contains(snapshot));
                }
                return null;
            });
        }
    }

    // An option takes three lines at most, all the descriptions start at the same column, and no line of the help is
    // wider than a terminal of 100 columns, in both languages
    public void testTheHelpHasShortLines() {
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            final List<String> lines = StauLocale.withOverride(locale, HeadlessRun::usage).lines().toList();
            final String column = " ".repeat(32);
            int continued = 0;
            for (String line : lines) {
                assertTrue(line, line.length() <= 100);
                assertEquals(line, line.stripTrailing(), line);
                continued = line.startsWith(column) ? continued + 1 : 0;
                assertTrue(line, continued <= 2);
                // the lines of two columns and those that follow them
                if (line.matches(" {2}[-<].* {2}.*|" + column + ".*")) {
                    assertTrue(line, line.substring(30, 33).matches(" {2}\\S"));
                }
            }
        }
    }

    // The help of --compare-with says what the comparison does: only a value beyond a threshold it was not beyond
    // in the snapshot fails, not one that only got worse. --baseline is named there, once, as its earlier name
    public void testTheHelpOfCompareWithSaysWhatFails() {
        final String english = StauLocale.withOverride(Locale.ENGLISH, HeadlessRun::usage);
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH, HeadlessRun::usage);

        assertTrue(english, english.contains("""
                  --compare-with <file.met>     A snapshot to compare with. A value fails only if it is beyond an
                                                error threshold (or a warning one, with --fail-on-warnings) it was
                                                not beyond there, however much it grows. Earlier name: --baseline
                """));
        assertTrue(spanish, spanish.contains("""
                  --compare-with <fichero.met>  Una instantánea con la que comparar. Un valor solo falla si rebasa
                                                un umbral de error (o de aviso, con --fail-on-warnings) que no
                                                rebasaba en ella, por mucho que crezca. Nombre anterior: --baseline
                """));
        for (String usage : List.of(english, spanish)) {
            assertEquals(usage, 2, usage.split(" --baseline\\s", -1).length);
            assertTrue(usage, usage.contains("\n  2  " + (usage.equals(english) ? "with" : "con")
                    + " --compare-with, "));
        }
        assertFalse(english, english.contains("got worse"));
        assertFalse(spanish, spanish.contains("empeorado"));
    }

    // The examples of the help are whole commands, which the command reads as they are
    public void testTheExamplesOfTheHelpAreCommandsThatWork() {
        final String usage = StauLocale.withOverride(Locale.ENGLISH, HeadlessRun::usage);
        assertEquals(3, HeadlessRun.EXAMPLES.size());
        for (String example : HeadlessRun.EXAMPLES) {
            assertTrue(usage, usage.contains("\n  idea.sh stau-metro " + example + "\n"));
            final CommandOptions options = CommandOptions.parse(List.of(example.split(" ")), name -> null);
            assertEquals(".", options.project());
            assertFalse(options.help());
        }
        final CommandOptions changed = CommandOptions.parse(List.of(HeadlessRun.EXAMPLES.get(1).split(" ")),
                name -> null);
        assertEquals("origin/main", changed.changedSince());
        assertEquals(List.of(new CommandOptions.Output("build/metrics/summary.md", OutputFormat.MARKDOWN)),
                changed.outputs());
        assertTrue(CommandOptions.parse(List.of(HeadlessRun.EXAMPLES.get(2).split(" ")), name -> null)
                .updateBaseline());
    }

    // A failure of the command itself, here of the stream it reports to, says where the log of the IDE is
    public void testAnUnexpectedFailureSaysWhereTheLogIs() {
        final Result[] result = new Result[1];

        final List<String> errors = loggedErrors(() -> result[0] = commandIn(name -> null,
                line -> {
                    if (line.startsWith("Opening the project")) {
                        throw new IllegalStateException("Broken stream");
                    }
                }, project.toString(), "--profile", profile()));

        assertEquals(List.of("The headless metrics command failed"), errors);
        assertEquals(result[0].toString(), ExitCode.ERROR, result[0].exitCode());
        assertEquals(MetroBundle.message("metrics.run.failed", "Broken stream") + System.lineSeparator()
                + "The IDE log has the details: " + HeadlessRun.logFile() + System.lineSeparator()
                + HeadlessRun.result(ExitCode.ERROR) + System.lineSeparator(), result[0].err());
        assertEquals("idea.log", HeadlessRun.logFile().getFileName().toString());
    }

    // The time limit prints its message when it passes; what the command adds is where the log is. Any other
    // failure of the command is its message
    public void testAFailureOfTheCommandIsItsMessageOrWhereTheLogIs() {
        assertEquals("The IDE log has the details: " + HeadlessRun.logFile(),
                HeadlessRun.failureLine(new CommandException("The project was not ready", null, true)));
        assertEquals("No profile", HeadlessRun.failureLine(new CommandException("No profile")));
    }

    // The messages that send to the log of the IDE say where it is, in both languages
    public void testTheMessagesThatPointToTheLogNameIt() {
        final String log = HeadlessRun.logFile().toString();
        for (Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                for (String message : List.of(MetroBundle.message("cli.error.see-log", log),
                        MetroBundle.message("cli.error.open-failed", project, log),
                        MetroBundle.message("cli.error.update-baseline.not-written", project, log),
                        MetroBundle.message("cli.warning.run-settings.inexact", log))) {
                    assertTrue(message, message.endsWith(": " + log));
                }
                return null;
            });
        }
    }

    public void testAnOutputThatCannotBeWrittenIsAnError() throws IOException {
        // a file where the directory of the output should be
        final Path blocker = workDir.resolve("blocker");
        Files.writeString(blocker, "");

        final Result result = command(project.toString(), "--profile", profile(),
                "--output", blocker.resolve("metrics.csv").toString());

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
    }

    // MTR-164: a generated class beyond the error threshold, measured only when the settings include generated code;
    // the measurement settings of .idea/stau-metro-run.xml go before those of the IDE, which leave it out
    public void testTheMeasurementSettingsOfTheProject() throws IOException {
        final boolean savedGenerated = StauMetroConfig.getInstance().isIncludeGeneratedCode();
        StauMetroConfig.getInstance().setIncludeGeneratedCode(false);
        try {
            Files.writeString(project.resolve("app/src/demo/app/Generated.java"),
                    "package demo.app;\npublic @interface Generated {}\n");
            Files.writeString(project.resolve("app/src/demo/app/Tangled.java"),
                    TANGLED.replace("public class Tangled", "@Generated\npublic class Tangled"));

            final Result ide = command(project.toString(), "--profile", profile());
            assertEquals(ide.toString(), ExitCode.OK, ide.exitCode());
            assertTrue(ide.err(), ide.err().contains("Measurement options of the IDE, as the project shares none: "
                    + "generated code off"));

            Files.writeString(project.resolve(".idea/stau-metro-run.xml"), """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <project version="4">
                      <component name="StauMetroRun" formatVersion="1">
                        <option name="includeGeneratedCode" value="true" />
                        <option name="measureGradleScripts" value="true" />
                        <option name="measureKotlinScripts" value="false" />
                        <option name="measureOtherKotlinPlatforms" value="false" />
                      </component>
                    </project>
                    """);
            final Result shared = command(project.toString(), "--profile", profile());
            assertEquals(shared.toString(), ExitCode.THRESHOLD_EXCEEDED, shared.exitCode());
            assertTrue(shared.out(), shared.out().contains("knot"));
            // the Gradle scripts are not measured without the scripts
            assertTrue(shared.err(), shared.err().contains("Measurement options that the project shares: "
                    + "generated code on, Kotlin scripts off, Gradle scripts off, Kotlin of other platforms off"));
        } finally {
            StauMetroConfig.getInstance().setIncludeGeneratedCode(savedGenerated);
        }
    }

    // MTR-164: a run of the command leaves .idea/stau-metro-run.xml as it was written: by hand and in another order, in
    // a newer format, or with content that is not options. It shows the end result only, not why: the save path itself
    // is tested in ProjectRunSettingsFileTest. The last two files are not read exactly, which the command warns of
    public void testTheProjectFileIsKeptAsItWasWritten() throws IOException {
        final Path file = project.resolve(".idea/stau-metro-run.xml");
        final List<String> files = List.of("""
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroRun">
                    <option name="measureKotlinScripts"   value="true"/>
                    <option name="includeGeneratedCode" value="false"/>
                  </component>
                </project>
                """, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroRun" formatVersion="2">
                    <option name="includeGeneratedCode" value="true" />
                    <option name="measureEverything" value="true" />
                  </component>
                </project>
                """, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroRun">
                    <settings generated="true" />
                  </component>
                </project>
                """);
        // the warning says where the log with the details is
        final String inexact = "This version of the plugin did not read exactly the measurement options that the "
                + "project shares. They are applied as far as they could be read, and the file is left untouched. "
                + "The IDE log has the details: " + HeadlessRun.logFile();
        for (String text : files) {
            Files.writeString(file, text);
            final Result[] result = new Result[1];
            loggedErrors(() -> result[0] = command(project.toString(), "--profile", profile()), new ArrayList<>());
            assertTrue(result[0].toString(), result[0].exitCode() != ExitCode.ERROR);
            assertTrue(text, Files.exists(file));
            assertEquals(text, Files.readString(file));
            assertEquals(result[0].err(), !text.equals(files.get(0)), result[0].err().contains(inexact));
        }
    }

    // MTR-164: a profile file in the directory with a metric that fails in every run, as a provider of a newer platform
    // might, registered until the disposable is disposed
    static Path profileWithAFailingMetric(Path directory, Disposable until) throws IOException {
        MetricProvider.EXTENSION_POINT_NAME.getPoint().registerExtension(new MetricProvider() {
            @Override
            public @NotNull List<Metric> getMetrics() {
                // without a computation: creating it throws, so the metric fails in each run
                return List.of(new TestMetric("test.fails", "Always fails", "AF", MetricLevel.METHOD));
            }

            @Override
            public @NotNull List<PrebuiltMetricProfile> getPrebuiltProfiles() {
                return List.of();
            }
        }, until);
        final Path file = directory.resolve("incomplete-profile.xml");
        Files.writeString(file, """
                <METRICS_PROFILE name="Incomplete gate">
                  <METRIC metricId="method.cc" enabled="true" warnAbove="2" errorAbove="4" />
                  <METRIC metricId="test.fails" enabled="true" />
                </METRICS_PROFILE>
                """);
        return file;
    }

    // MTR-164: a metric that failed changes the exit code only with --fail-on-incomplete, and a failing value goes
    // first
    public void testFailOnIncomplete() throws IOException {
        final String failing = profileWithAFailingMetric(workDir, getTestRootDisposable()).toString();
        final Result[] results = new Result[3];

        final List<String> errors = loggedErrors(() -> {
            results[0] = command(project.toString(), "--profile", failing);
            results[1] = command(project.toString(), "--profile", failing, "--fail-on-incomplete");
            try {
                Files.writeString(project.resolve("app/src/demo/app/Tangled.java"), TANGLED);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            results[2] = command(project.toString(), "--profile", failing, "--fail-on-incomplete");
        });

        assertFalse(errors.isEmpty());
        final Result without = results[0];
        assertEquals(without.toString(), ExitCode.OK, without.exitCode());
        assertTrue(without.err(), without.err().contains("Metrics that failed in this run, without values: "
                + "Always fails"));
        final Result with = results[1];
        assertEquals(with.toString(), ExitCode.INCOMPLETE, with.exitCode());
        assertEquals(4, with.exitCode().code());
        assertTrue(with.err(), with.err().contains("Always fails"));
        assertTrue(with.out(), with.out().contains(HeadlessRun.result(ExitCode.INCOMPLETE)));
        final Result failingValue = results[2];
        assertEquals(failingValue.toString(), ExitCode.THRESHOLD_EXCEEDED, failingValue.exitCode());
        assertTrue(failingValue.out(), failingValue.out().contains("knot"));
    }

    // MTR-164: an output not written, then the values that fail, then an incomplete run with --fail-on-incomplete
    public void testTheOrderOfTheExitCodes() {
        for (ExitCode verdict : List.of(ExitCode.OK, ExitCode.THRESHOLD_EXCEEDED, ExitCode.WORSE_THAN_BASELINE)) {
            assertEquals(ExitCode.ERROR, HeadlessRun.exitCodeOf(false, verdict, true, true));
            assertEquals(ExitCode.ERROR, HeadlessRun.exitCodeOf(false, verdict, false, false));
        }
        assertEquals(ExitCode.THRESHOLD_EXCEEDED,
                HeadlessRun.exitCodeOf(true, ExitCode.THRESHOLD_EXCEEDED, true, true));
        assertEquals(ExitCode.WORSE_THAN_BASELINE,
                HeadlessRun.exitCodeOf(true, ExitCode.WORSE_THAN_BASELINE, true, true));
        assertEquals(ExitCode.INCOMPLETE, HeadlessRun.exitCodeOf(true, ExitCode.OK, true, true));
        assertEquals(ExitCode.OK, HeadlessRun.exitCodeOf(true, ExitCode.OK, true, false));
        assertEquals(ExitCode.OK, HeadlessRun.exitCodeOf(true, ExitCode.OK, false, true));
        assertTrue(HeadlessRun.usage(), HeadlessRun.usage().contains("--fail-on-incomplete"));
        assertTrue(HeadlessRun.usage(), HeadlessRun.usage().contains("  4  "));
    }

    private String profile() {
        return project.resolve("gate-profile.xml").toString();
    }

    // The command on a pooled thread, as the platform starts it off the EDT, while the EDT of the test pumps events
    // with no environment variables: whether the files of the summary link to a commit depends on the arguments alone,
    // not on the job the tests run in (GITHUB_SERVER_URL, GITHUB_REPOSITORY and GITHUB_SHA are set in GitHub Actions)
    static Result command(String... args) {
        return commandIn(name -> null, args);
    }

    static Result commandIn(UnaryOperator<String> environment, String... args) {
        return commandIn(environment, line -> {
        }, args);
    }

    // The command with an error stream that hands each line to the consumer before it prints it, which may throw
    private static Result commandIn(UnaryOperator<String> environment, Consumer<String> beforeErrorLine,
                                    String... args) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final List<String> arguments = new ArrayList<>(Arrays.asList(args));
        final Future<ExitCode> future = ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try (PrintStream outStream = new PrintStream(out, true, StandardCharsets.UTF_8);
                 PrintStream errStream = new PrintStream(err, true, StandardCharsets.UTF_8) {
                     @Override
                     public void println(String line) {
                         beforeErrorLine.accept(line);
                         super.println(line);
                     }
                 }) {
                return new HeadlessRun(outStream, errStream, environment).run(arguments);
            }
        });
        final ExitCode exitCode = PlatformTestUtil.waitForFuture(future, TIMEOUT_MS);
        return new Result(exitCode, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    record Result(ExitCode exitCode, String out, String err) {

        @Override
        public String toString() {
            return exitCode + "\n--- out\n" + out + "--- err\n" + err;
        }
    }

    // On a clean machine the IDE reads the JDK as the project opens, and tells its progress to the same indicator
    public void testTheProgressIsOfTheCalculationAndNotOfTheOpening() {
        final Result result = commandIn(name -> null, line -> {
            if (line.startsWith("Opening the project")) {
                ProgressManager.getGlobalProgressIndicator().setFraction(1);
            }
        }, project.toString(), "--profile", profile());

        final int start = result.err().indexOf("Calculating 2 metrics over");
        assertTrue(result.toString(), start > 0);
        assertFalse(result.toString(), result.err().substring(0, start).contains("Calculating: "));
        assertTrue(result.toString(), result.err().substring(start).contains("Calculating: 0%"));
        assertTrue(result.toString(), result.err().substring(start).contains("Calculating: 100%"));
    }

    // The acceptances, the profiles and the options of the project would be lost, whether the file is there or is
    // about to be written, and by any of its names
    public void testAnOutputOverAFileThatTheProjectSharesIsAnError() throws IOException {
        final Path accepted = project.resolve(".idea/stau-metro-baseline.xml");
        final Path link = Files.createSymbolicLink(workDir.resolve("link"), project);
        final List<Path> outputs = new ArrayList<>(List.of(accepted, link.resolve(".idea/stau-metro-baseline.xml"),
                project.resolve(".idea/stau-metro-profiles.xml"), project.resolve(".idea/stau-metro-run.xml")));
        if (!SystemInfoRt.isFileSystemCaseSensitive) {
            outputs.add(project.resolve(".idea/Stau-Metro-Baseline.XML"));
        }

        for (Path output : outputs) {
            final Result missing = command(project.toString(), "--profile", profile(), "--update-baseline",
                    "--output", output.toString());
            assertReplacesAShared(missing, output);
            assertFalse(Files.exists(output));
        }

        assertEquals(ExitCode.OK, command(project.toString(), "--profile", profile(), "--update-baseline").exitCode());
        final String before = Files.readString(accepted);
        assertReplacesAShared(command(project.toString(), "--profile", profile(), "--output", accepted.toString()),
                accepted);
        assertReplacesAShared(command(link.toString(), "--profile", profile(), "--output", accepted.toString()),
                accepted);
        assertEquals(before, Files.readString(accepted));
        // another file of the same directory is not one of them
        final Result other = command(project.toString(), "--profile", profile(), "--output",
                project.resolve(".idea/metrics.xml").toString());
        assertEquals(other.toString(), ExitCode.OK, other.exitCode());
    }

    // A project stored in a file has everything in it
    public void testAnOutputOverTheFileOfAProjectIsAnError() throws IOException {
        final Path file = project.resolve("sample.ipr");
        Files.writeString(file, Files.readString(project.resolve(".idea/modules.xml")));
        FileUtil.delete(project.resolve(".idea").toFile());
        final String before = Files.readString(file);

        final Result result = command(project.toString(), "--profile", profile(), "--output", file.toString(),
                "--format", "xml");

        assertReplacesAShared(result, file);
        assertEquals(before, Files.readString(file));
    }

    private static void assertReplacesAShared(Result result, Path output) {
        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.toString(), result.err().contains("The output " + output + " is also a file that the "
                + "project shares with the team, and would replace it. Give the output another file."));
        assertFalse(result.toString(), result.err().contains("Calculating: "));
    }

    // An output that replaced the baseline would make the next run pass; nothing is written
    public void testAnOutputThatIsAnotherFileOfTheCommandIsAnError() throws IOException {
        final Path baseline = workDir.resolve("same.met");
        Files.writeString(baseline, "the baseline");
        final String again = workDir.resolve("x").resolve("..").resolve("same.met").toString();
        final Path twice = workDir.resolve("twice.json");
        final String profile = profile();

        for (List<String> options : List.of(
                List.of("--profile", profile, "--baseline", baseline.toString(), "--output", again),
                List.of("--profile", baseline.toString(), "--output", again),
                List.of("--profile", profile, "--output", twice.toString(), "--output", twice.toString()))) {
            final List<String> args = new ArrayList<>(List.of(project.toString()));
            args.addAll(options);
            final Result result = command(args.toArray(String[]::new));
            assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
            assertTrue(result.err(), result.err().contains(", and would replace it. Give the output another "
                    + "file."));
        }
        assertEquals("the baseline", Files.readString(baseline));
        assertFalse(Files.exists(twice));
    }
}
