package stau.metro.ci;

import com.intellij.openapi.util.io.NioFiles;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import stau.metro.cli.CommandOptions;
import stau.metro.testutil.PlainTestCase;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static stau.metro.ci.CiProvider.GITHUB;
import static stau.metro.ci.CiProvider.GITLAB;

/// The files that Set Up Continuous Integration... writes: that every combination of choices is a file that its service
/// can read, that they say the same as the jobs of the README, which were tried, and what their scripts do.
public class CiJobTest extends PlainTestCase {

    private static final String PLUGIN = "9.8.7";
    // A name that the shell, YAML and the expressions of GitHub would all read as something else
    private static final String NASTY = "R&D: \"strict\" $HOME `id` ${{ secrets.KEY }} \\ #1 'x' ñ";
    private static final List<GitLabPipeline> PIPELINES = Arrays.asList(null,
            new GitLabPipeline("build:\n  script: make\n"),
            new GitLabPipeline("stages: [build, deploy]\nbuild:\n  rules:\n    - if: $CI_COMMIT_BRANCH\n"));

    private Path temp;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        temp = Files.createTempDirectory("ci-job");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            NioFiles.deleteRecursively(temp);
        } finally {
            super.tearDown();
        }
    }

    // -------- every combination --------

    public void testEveryCombinationIsAFileOfItsService() {
        final List<String> texts = new ArrayList<>();
        forEveryCombination(job -> (job.provider() == GITHUB ? PIPELINES.subList(0, 1) : PIPELINES).forEach(joins -> {
            final String text = job.text(joins);
            final String which = job + " " + joins + "\n" + text;
            final Map<String, Object> file = parse(text);
            final Map<String, Object> main = job.provider() == GITHUB ? map(map(file, "jobs"), "metrics")
                    : map(file, file.keySet().iterator().next());
            assertEquals(which, 1, job.provider() == GITHUB ? map(file, "jobs").size() : file.size());
            assertFalse(which, text.contains("#if") || text.contains("#end"));
            assertFalse(which, Pattern.compile("@[A-Z_]+@").matcher(text).find());
            assertTrue(which, text.endsWith("\n") && !text.endsWith("\n\n") && !text.contains("\n\n\n"));
            for (final String line : text.split("\n")) {
                assertEquals(which, line.stripTrailing(), line);
                assertTrue(line, line.length() <= 95 || !line.contains("# "));
            }
            assertTrue(which, text.contains("version=" + PLUGIN));
            assertEquals(which, "2026.2.6",
                    map(main, job.provider() == GITHUB ? "env" : "variables").get("IDEA_VERSION"));
            assertEquals(which, job.publishHotSpots(), text.contains(
                    job.provider() == GITHUB ? "metrics.sarif" : "metrics.codequality.json"));
            assertEquals(which, job.changedFilesOnly(), text.contains("--changed-since"));
            assertEquals("in every call of the command", job.failOnWarnings()
                    ? occurrences(text, "stau-metro \"$") : 0, occurrences(text, " --fail-on-warnings \\"));
            texts.add(text);
        }));
        assertEquals("two choices give the same file", texts.size(), texts.stream().distinct().count());
    }

    private static long occurrences(String text, String of) {
        return text.lines().filter(line -> line.contains(of)).count();
    }

    private static void forEveryCombination(Consumer<CiJob> consumer) {
        for (final CiProvider provider : CiProvider.values()) {
            for (final String profile : Arrays.asList(null, "complexity", NASTY)) {
                for (int choices = 0; choices < 32; choices++) {
                    consumer.accept(new CiJob(provider, profile, (choices & 1) != 0, (choices & 2) != 0,
                            (choices & 4) != 0, "2026.2.6", PLUGIN, (choices & 8) != 0 ? "back end/shop" : "",
                            (choices & 16) != 0 ? "Maven" : null));
                }
            }
        }
    }

    // -------- the README --------

    // The whole file, but for the comments and the version of the plugin, which is the one installed
    public void testTheJobOfGitHubIsTheOneOfTheReadme() throws IOException {
        final String readme = yamlOf("README.md", "name: Code metrics\n");

        assertEquals(parse(readme.replaceAll("version=[0-9.]+", "version=" + PLUGIN)),
                parse(job(GITHUB, null, false, false).text(null)));
        assertTrue(readme, readme.contains("IDEA_VERSION: \"" + CiJob.TRIED_IDE_VERSION + "\""));
    }

    public void testThePullRequestsAreMeasuredAsInTheReadme() throws IOException {
        final List<Map<String, Object>> readme = steps(parse(yamlOf("README.md", "on: pull_request\n")));
        final List<Map<String, Object>> steps = steps(parse(job(GITHUB, null, true, false).text(null)));

        assertEquals(readme.getFirst(), steps.getFirst());
        assertEquals(readme.getLast(), named(steps, "Calculate the metrics of the changed files"));
        final Map<String, Object> whole = new TreeMap<>(named(steps, "Calculate the metrics"));
        assertEquals("github.event_name != 'pull_request'", whole.remove("if"));
        assertEquals(named(steps(parse(job(GITHUB, null, false, false).text(null))), "Calculate the metrics"), whole);
    }

    public void testTheHotSpotsAreUploadedAsInTheDocumentOfTheExport() throws IOException {
        final String document = Files.readString(Path.of("docs/issues-export.md"));
        final Matcher upload = Pattern.compile("uses: (github/codeql-action/upload-sarif@v\\d+)").matcher(document);
        assertTrue(upload.find());
        final Map<String, Object> file = parse(job(GITHUB, null, false, true).text(null));
        final Map<String, Object> step = named(steps(file), "Upload the hot spots to code scanning");

        assertEquals(upload.group(1), step.get("uses"));
        assertEquals("always() && hashFiles('build/metrics/metrics.sarif') != ''", step.get("if"));
        assertEquals(Map.of("sarif_file", "build/metrics/metrics.sarif", "category", "stau-metro"), step.get("with"));
        assertEquals(Map.of("contents", "read", "security-events", "write", "actions", "read"),
                map(map(file, "jobs"), "metrics").get("permissions"));
    }

    // The same commands in the image of GitLab, which runs them as root and has no directory for the job
    public void testGitLabInstallsTheSameAsTheReadme() throws IOException {
        final String readme = String.valueOf(named(steps(parse(yamlOf("README.md", "name: Code metrics\n"))),
                "Install IntelliJ IDEA and Stau Metro").get("run"))
                .replace("\"$RUNNER_TEMP/idea.tar.gz\"", "/tmp/idea.tar.gz")
                .replace("\"$RUNNER_TEMP/stau-metro.zip\"", "/tmp/stau-metro.zip")
                .replace("> \"$RUNNER_TEMP/idea.properties\"", "> \"$IDEA_PROPERTIES\"")
                .replaceAll("\"\\$RUNNER_TEMP/(ide(?:a|/plugins))\"", "/opt/$1")
                .replace("$RUNNER_TEMP/ide/", "/opt/ide/");
        final Map<String, Object> job = map(parse(job(GITLAB, null, false, true).text(null)), "code_metrics");
        final List<String> before = strings(job, "before_script");

        assertEquals("apt-get update && apt-get install -y curl unzip", before.getFirst());
        assertEquals(sorted(readme), sorted(String.join("\n", before.subList(1, before.size()))));
        assertEquals("-Djava.awt.headless=true", map(job, "variables").get("JAVA_TOOL_OPTIONS"));
        assertEquals("/opt/ide/idea.properties", map(job, "variables").get("IDEA_PROPERTIES"));
        assertEquals("build/metrics/metrics.codequality.json",
                map(map(job, "artifacts"), "reports").get("codequality"));
    }

    // Downloading and unpacking go in another order
    private static List<String> sorted(String script) {
        return script.lines().map(String::strip).sorted().toList();
    }

    // -------- what the scripts do --------

    public void testTheCommandGetsWhatWasChosen() throws Exception {
        final Run whole = github(new CiJob(GITHUB, NASTY, false, false, true, "2026.2.6", PLUGIN, "back end/$x",
                null), "push", 0);
        assertEquals(0, whole.exitCode());
        final CommandOptions options = whole.commands().getFirst();
        assertEquals(temp + "/back end/$x", options.project());
        assertEquals(NASTY, options.profile());
        assertNull(options.changedSince());
        assertEquals(List.of(temp + "/build/metrics/metrics.sarif", temp + "/build/metrics/metrics.html"),
                options.outputs().stream().map(CommandOptions.Output::file).toList());
    }

    public void testWithoutAProfileTheCommandUsesItsOwn() throws Exception {
        final CommandOptions options = github(job(GITHUB, null, false, false), "push", 0).commands().getFirst();

        assertEquals("quick-health-check", options.profile());
        assertFalse(options.failOnWarnings());
        assertEquals(CommandOptions.Scope.PROJECT, options.scope());
    }

    public void testTheWarningsFailToo() throws Exception {
        for (final boolean changed : new boolean[]{false, true}) {
            for (final boolean publish : new boolean[]{false, true}) {
                final CiJob github = new CiJob(GITHUB, "complexity", changed, true, publish, "2026.2.6", PLUGIN, "",
                        null);
                final CiJob gitlab = new CiJob(GITLAB, "complexity", changed, true, publish, "2026.2.6", PLUGIN, "",
                        null);
                final List<CommandOptions> commands = new ArrayList<>(github(github, "push", 0).commands());
                commands.addAll(github(github, "pull_request", 0).commands());
                commands.addAll(gitlab(gitlab, null, true, 0, 0).commands());
                commands.addAll(gitlab(gitlab, null, false, 0, 0).commands());
                for (final CommandOptions options : commands) {
                    assertTrue(github + " " + gitlab, options.failOnWarnings());
                    assertEquals("complexity", options.profile());
                }
                assertTrue(github.text(null).startsWith("# Measures the code with Stau Metro. The job fails when a "
                        + "value is beyond a threshold, also a\n# warning one, and the project does not accept it.\n"));
            }
        }
    }

    public void testGitHubJudgesAPullRequestByItsFilesAndABranchWhole() throws Exception {
        final CiJob job = job(GITHUB, "complexity", true, true);

        final List<CommandOptions> request = github(job, "pull_request", 0).commands();
        assertEquals(1, request.size());
        assertEquals("origin/main", request.getFirst().changedSince());
        assertEquals("complexity", request.getFirst().profile());
        final List<CommandOptions> push = github(job, "push", 0).commands();
        assertEquals(1, push.size());
        assertNull(push.getFirst().changedSince());
        assertEquals(1, github(job, "pull_request", 1).exitCode());
    }

    public void testGitLabMeasuresOnce() throws Exception {
        final Run run = gitlab(job(GITLAB, NASTY, false, true), null, true, 0, 0);

        assertEquals(0, run.exitCode());
        assertEquals(1, run.commands().size());
        assertEquals(NASTY, run.commands().getFirst().profile());
        assertEquals(List.of(temp + "/build/metrics/metrics.codequality.json", temp + "/build/metrics/metrics.html"),
                run.commands().getFirst().outputs().stream().map(CommandOptions.Output::file).toList());
        assertEquals(1, gitlab(job(GITLAB, null, false, true), null, true, 1, 0).exitCode());
    }

    // The report is of the whole project, as GitLab compares it with that of the target branch, but the values of files
    // that the request does not touch do not make it fail. An error of the command always does.
    public void testGitLabJudgesAMergeRequestByItsFiles() throws Exception {
        final CiJob job = job(GITLAB, null, true, true);
        for (final GitLabPipeline joins : PIPELINES) {
            final Run request = gitlab(job, joins, true, 1, 0);
            assertEquals(0, request.exitCode());
            assertEquals(Arrays.asList(null, "origin/main"),
                    request.commands().stream().map(CommandOptions::changedSince).toList());
            assertEquals(1, gitlab(job, joins, true, 1, 1).exitCode());
            assertEquals(3, gitlab(job, joins, true, 3, 0).exitCode());

            final Run branch = gitlab(job, joins, false, 1, 0);
            assertEquals(1, branch.exitCode());
            assertEquals(1, branch.commands().size());
            assertNull(branch.commands().getFirst().changedSince());
            assertEquals(1, gitlab(job, joins, false, 0, 0).commands().size());
        }
    }

    public void testGitLabMeasuresOnlyTheFilesOfAMergeRequestWithoutItsReport() throws Exception {
        final CiJob job = job(GITLAB, "complexity", true, false);

        final Run request = gitlab(job, null, true, 1, 0);
        assertEquals(0, request.exitCode());
        assertEquals(List.of("origin/main"), request.commands().stream().map(CommandOptions::changedSince).toList());
        assertEquals(1, gitlab(job, null, true, 0, 1).exitCode());
        final Run branch = gitlab(job, null, false, 1, 0);
        assertEquals(1, branch.exitCode());
        assertNull(branch.commands().getFirst().changedSince());
    }

    // -------- joining the pipeline of the user --------

    public void testTheJobOfGitLabFitsInThePipelineThatIsThere() {
        final CiJob job = job(GITLAB, null, true, true);
        final Map<String, Object> alone = map(parse(job.text(null)), "code_metrics");
        assertFalse(alone.containsKey("stage"));
        assertEquals(List.of(Map.of("if", "$CI_PIPELINE_SOURCE == \"merge_request_event\""),
                Map.of("if", "$CI_COMMIT_BRANCH == $CI_DEFAULT_BRANCH")), alone.get("rules"));

        final Map<String, Object> branches = map(parse(job.text(PIPELINES.get(1))), "code_metrics");
        assertEquals(List.of(Map.of("if", "$CI_COMMIT_BRANCH")), branches.get("rules"));
        assertFalse(branches.containsKey("stage"));

        final Map<String, Object> stages = map(parse(job.text(PIPELINES.get(2))), "code_metrics");
        assertEquals("build", stages.get("stage"));
        assertEquals(alone.get("rules"), stages.get("rules"));
    }

    // -------- a project in a directory --------

    public void testAProjectInADirectoryHasAJobOfItsOwn() {
        final CiJob github = new CiJob(GITHUB, null, true, false, true, "2026.2.6", PLUGIN, "back end/shop",
                "Gradle");
        final Map<String, Object> file = parse(github.text(null));
        assertEquals("Code metrics of back-end-shop", file.get("name"));
        final Map<String, Object> with = map(named(steps(file), "Upload the hot spots to code scanning"), "with");
        // the paths of the report start at the root of the repository, which is where GitHub looks for them
        assertFalse(with.containsKey("checkout_path"));
        assertEquals("${{ github.event_name == 'pull_request' && 'stau-metro-back-end-shop-changed-files' "
                + "|| 'stau-metro-back-end-shop' }}", with.get("category"));
        assertEquals("-Djava.awt.headless=true -Dproject.open.type=Gradle",
                map(named(steps(file), "Calculate the metrics"), "env").get("JAVA_TOOL_OPTIONS"));

        final CiJob gitlab = new CiJob(GITLAB, null, false, false, true, "2026.2.6", PLUGIN, "shop", null);
        assertEquals("code_metrics-shop", parse(gitlab.text(null)).keySet().iterator().next());
    }

    // -------- helpers --------

    private static CiJob job(CiProvider provider, @Nullable String profile, boolean changed, boolean publish) {
        return new CiJob(provider, profile, changed, false, publish, "2026.2.6", PLUGIN, "", null);
    }

    // The block of YAML that starts so
    private static String yamlOf(String file, String start) throws IOException {
        final String text = Files.readString(Path.of(file));
        final int from = text.indexOf("```yaml\n" + start);
        assertTrue(file + " has no block that starts with " + start, from >= 0);
        return text.substring(from + "```yaml\n".length(), text.indexOf("\n```", from + 1) + 1);
    }

    private static Map<String, Object> parse(String yaml) {
        final LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        final Map<String, Object> parsed = new TreeMap<>();
        // YAML 1.1 reads the key "on" as true, which GitHub does not
        new Yaml(new SafeConstructor(options)).<Map<Object, Object>>load(yaml)
                .forEach((key, value) -> parsed.put(String.valueOf(key), value));
        return parsed;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> of, String key) {
        return (Map<String, Object>) Objects.requireNonNull(of.get(key), key);
    }

    @SuppressWarnings("unchecked")
    private static List<String> strings(Map<String, Object> of, String key) {
        return (List<String>) Objects.requireNonNull(of.get(key), key);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> steps(Map<String, Object> workflow) {
        return (List<Map<String, Object>>) map(map(workflow, "jobs"), "metrics").get("steps");
    }

    private static Map<String, Object> named(List<Map<String, Object>> steps, String name) {
        return steps.stream().filter(step -> name.equals(step.get("name"))).findFirst().orElseThrow();
    }

    // -------- running the scripts, with a command that only writes its arguments --------

    private record Run(int exitCode, List<CommandOptions> commands) {
    }

    private Run github(CiJob job, String event, int exitCode) throws Exception {
        final StringBuilder script = new StringBuilder();
        for (final Map<String, Object> step : steps(parse(job.text(null)))) {
            final Object condition = step.get("if");
            final boolean runs = condition == null
                    || condition.equals("github.event_name " + (event.equals("push") ? "!=" : "==") + " 'pull_request'");
            if (runs && String.valueOf(step.get("name")).startsWith("Calculate")) {
                script.append(step.get("run")).append('\n');
            }
        }
        command(temp.resolve("idea/bin/idea.sh"));
        return run(script.toString(), Map.of("RUNNER_TEMP", temp.toString(), "GITHUB_WORKSPACE", temp.toString(),
                "BASE_REF", "main", "WHOLE", "" + exitCode, "CHANGED", "" + exitCode));
    }

    private Run gitlab(CiJob job, @Nullable GitLabPipeline joins, boolean review, int whole, int changed)
            throws Exception {
        final Path command = command(temp.resolve("idea.sh"));
        final String script = String.join("\n", strings(map(parse(job.text(joins)), "code_metrics"), "script"))
                .replace("/opt/idea/bin/idea.sh", "'" + command + "'");
        final Map<String, String> environment = new TreeMap<>(Map.of("CI_PROJECT_DIR", temp.toString(),
                "CI_DEFAULT_BRANCH", "main", "WHOLE", "" + whole, "CHANGED", "" + changed));
        if (joins != null && joins.hasBranchPipelines()) {
            environment.put("CI_COMMIT_BRANCH", review ? "feature" : "main");
        } else if (review) {
            environment.put("CI_MERGE_REQUEST_TARGET_BRANCH_NAME", "main");
        }
        return run(script, environment);
    }

    private static @NotNull Path command(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                #!/bin/bash
                exit_code=$WHOLE
                for argument in "$@"; do
                  printf '%s\\n' "$argument" >> "$CALLS"
                  if [ "$argument" = --changed-since ]; then exit_code=$CHANGED; fi
                done
                echo end-of-call >> "$CALLS"
                exit "$exit_code"
                """);
        assertTrue(file.toFile().setExecutable(true));
        return file;
    }

    // With the options that both services give to the shell
    private Run run(String script, Map<String, String> environment) throws Exception {
        final Path calls = temp.resolve("calls.txt");
        Files.writeString(calls, "");
        final ProcessBuilder builder = new ProcessBuilder("bash", "-eo", "pipefail", "-c", script)
                .redirectErrorStream(true);
        builder.environment().putAll(environment);
        builder.environment().put("CALLS", calls.toString());
        final Process process = builder.start();
        final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS));
        assertEquals(script, "", output);
        final List<CommandOptions> commands = Stream.of(Files.readString(calls).split("end-of-call\n"))
                .filter(call -> !call.isEmpty()).map(call -> {
                    final List<String> arguments = call.lines().toList();
                    assertEquals("stau-metro", arguments.getFirst());
                    return CommandOptions.parse(arguments.subList(1, arguments.size()), name -> null);
                }).toList();
        return new Run(process.exitValue(), commands);
    }
}
