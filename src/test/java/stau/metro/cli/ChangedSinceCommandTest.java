package stau.metro.cli;

import com.google.gson.JsonParser;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.cli.MetricsCommandTest.Result;
import stau.metro.core.LanguageSupport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static stau.metro.cli.MetricsCommandTest.TANGLED;
import static stau.metro.cli.MetricsCommandTest.command;
import static stau.metro.cli.MetricsCommandTest.commandIn;
import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;
import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// The headless command with `--changed-since`, over a copy of the sample project of [MetricsCommandTest] made a Git
/// repository with the `git` command: `main` has the sample as it is, and `feature`, which leaves it and is checked
/// out, changes it. The command finds the repository from the project directory, whether or not the IDE registered it.
public class ChangedSinceCommandTest extends BasePlatformTestCase {

    // Straight-line code, within every threshold of gate-profile.xml
    private static final String FRESH = """
            package demo.core;
            public class Fresh {
                public String hello() {
                    return "hello";
                }
            }
            """;

    private Path workDir;
    private Path project;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        workDir = FileUtil.createTempDirectory("stau-metro-changed-since", null, false).toPath();
        project = workDir.resolve("sample");
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.toFile(), project.toFile());
        git(project, "init", "-q", "-b", "main");
        git(project, "add", ".");
        git(project, "commit", "-q", "-m", "sample");
        git(project, "checkout", "-q", "-b", "feature");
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

    // Tangled.java committed on the branch, Fresh.java created and not committed: Branchy and Simple, unchanged, are
    // not measured
    public void testMeasuresOnlyTheFilesChangedSinceTheReference() throws Exception {
        commit("app/src/demo/app/Tangled.java", TANGLED);
        write("core/src/demo/core/Fresh.java", FRESH);
        final Path csv = workDir.resolve("changed.csv");
        final Path summary = workDir.resolve("summary.md");

        final Result result = command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--output", csv.toString(), "--output", summary.toString(), "--link-base", LINK_BASE);

        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        final String values = Files.readString(csv);
        assertTrue(values, values.contains("demo.app.Tangled.knot"));
        assertTrue(values, values.contains("demo.core.Fresh.hello"));
        assertFalse(values, values.contains("demo.app.Branchy"));
        assertFalse(values, values.contains("demo.core.Simple"));
        assertTrue(result.out(), result.out().contains("Only files changed since main"));
        assertTrue(result.out(), result.out().contains("knot"));
        // MTR-163: the Markdown summary says the run is partial, with the files it measured
        final String markdown = Files.readString(summary);
        assertTrue(markdown, markdown.contains("\nOnly the files changed since main, and those not committed, were "
                + "measured: 2 files. "));
        // MTR-184: the project is a Git repository of its own, so the path is the one of the file in it
        assertTrue(markdown, markdown.contains(" | demo.app.Tangled.knot(int, int) | [app/src/demo/app/Tangled.java:3]("
                + LINK_BASE + "/app/src/demo/app/Tangled.java#L3) |"));
    }

    private static final String LINK_BASE = "https://example.com/blob/abc";

    // MTR-184: without a link base, or with none, the file is plain text, wherever the command runs; and the variables
    // of GitHub Actions make the base unless none is given
    public void testTheLinksDependOnTheLinkBaseAndTheEnvironment() throws Exception {
        commit("app/src/demo/app/Tangled.java", TANGLED);
        final String plain = " | demo.app.Tangled.knot(int, int) | app/src/demo/app/Tangled.java:3 |";
        final String link = " | demo.app.Tangled.knot(int, int) | [app/src/demo/app/Tangled.java:3]("
                + "https://git.example.com/acme/shop/blob/0123abc/app/src/demo/app/Tangled.java#L3) |";
        final Map<String, String> github = Map.of("GITHUB_SERVER_URL", "https://git.example.com",
                "GITHUB_REPOSITORY", "acme/shop", "GITHUB_SHA", "0123abc");
        final Path none = workDir.resolve("none.md");
        final Path environment = workDir.resolve("environment.md");
        final Path neither = workDir.resolve("neither.md");
        final Path override = workDir.resolve("override.md");

        final Result withNone = commandIn(github::get, project.toString(), "--profile", profile(),
                "--changed-since", "main", "--link-base", "none", "--output", none.toString());
        final Result fromEnvironment = commandIn(github::get, project.toString(), "--profile", profile(),
                "--changed-since", "main", "--output", environment.toString());
        final Result withoutAny = command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--output", neither.toString());
        final Result explicit = commandIn(github::get, project.toString(), "--profile", profile(),
                "--changed-since", "main", "--link-base", LINK_BASE, "--output", override.toString());

        for (Result result : List.of(withNone, fromEnvironment, withoutAny, explicit)) {
            assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        }
        assertTrue(Files.readString(none), Files.readString(none).contains(plain));
        assertTrue(Files.readString(environment), Files.readString(environment).contains(link));
        assertTrue(Files.readString(neither), Files.readString(neither).contains(plain));
        assertTrue(Files.readString(override), Files.readString(override).contains(
                "[app/src/demo/app/Tangled.java:3](" + LINK_BASE + "/app/src/demo/app/Tangled.java#L3)"));
        assertFalse(withNone.err(), withNone.err().contains("--link-base is not applied"));
        assertFalse(fromEnvironment.err(), fromEnvironment.err().contains("--link-base is not applied"));
    }

    // MTR-184: a --link-base outside a Git working tree is told; the variables of the environment are not
    public void testALinkBaseOutsideAGitWorkingTreeIsTold() throws Exception {
        final Path plain = workDir.resolve("plain");
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.toFile(), plain.toFile());
        // precondition: a directory outside any Git working tree, which the temp directory of the machine must be
        for (Path up = plain.toRealPath(); up != null; up = up.getParent()) {
            assertFalse(up + " is in a Git working tree", Files.exists(up.resolve(".git")));
        }
        final Path summary = workDir.resolve("outside.md");
        final Map<String, String> github = Map.of("GITHUB_SERVER_URL", "https://git.example.com",
                "GITHUB_REPOSITORY", "acme/shop", "GITHUB_SHA", "0123abc");

        final Result given = command(plain.toString(), "--profile", plain.resolve("gate-profile.xml").toString(),
                "--link-base", LINK_BASE, "--output", summary.toString());
        final Result inferred = commandIn(github::get, plain.toString(), "--profile",
                plain.resolve("gate-profile.xml").toString(), "--output", summary.toString());

        assertEquals(given.toString(), ExitCode.OK, given.exitCode());
        assertEquals(inferred.toString(), ExitCode.OK, inferred.exitCode());
        assertTrue(given.toString(), given.err().contains("--link-base is not applied, because "));
        assertTrue(given.toString(), given.err().contains(" is not in a Git working tree. The files of the Markdown "
                + "summary are written as plain text."));
        assertFalse(Files.readString(summary), Files.readString(summary).contains("]("));
        assertFalse(inferred.toString(), inferred.err().contains("--link-base is not applied"));
    }

    // MTR-163: the Markdown summary is the same file in every language of the plugin: an included profile by its
    // English name, the scope as the command line gives it, and the run of the changed files said in English
    public void testTheSummaryDoesNotDependOnTheLanguage() throws Exception {
        commit("app/src/demo/app/Tangled.java", TANGLED);
        final Path inEnglish = workDir.resolve("en.md");
        final Path inSpanish = workDir.resolve("es.md");

        final Result english = english(() -> command(project.toString(), "--profile", "complexity",
                "--changed-since", "main", "--scope", "module:app", "--output", inEnglish.toString()));
        final Result spanish = spanish(() -> command(project.toString(), "--profile", "complexity",
                "--changed-since", "main", "--scope", "module:app", "--output", inSpanish.toString()));

        assertTrue(english.toString(), english.exitCode() != ExitCode.ERROR);
        assertEquals(spanish.toString(), english.exitCode(), spanish.exitCode());
        final String summary = Files.readString(inSpanish);
        assertEquals(Files.readString(inEnglish), summary);
        assertTrue(summary, summary.contains("**Scope:** module:app \u00B7 **Profile:** Complexity metrics\n"));
        assertTrue(summary, summary.contains("\nOnly the files changed since main, "));
    }

    public void testOnlyTheChangedFilesOfTheScope() throws Exception {
        commit("app/src/demo/app/Tangled.java", TANGLED);
        write("core/src/demo/core/Fresh.java", FRESH);
        final Path csv = workDir.resolve("core.csv");

        final Result result = command(project.toString(), "--profile", profile(), "--changed-since=main",
                "--scope", "module:core", "--fail-on-warnings", "--output", csv.toString());

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        final String values = Files.readString(csv);
        assertTrue(values, values.contains("demo.core.Fresh.hello"));
        assertFalse(values, values.contains("demo.app.Tangled"));
        assertFalse(values, values.contains("demo.core.Simple"));
    }

    // A pull request that changes no Java or Kotlin file has nothing to fail on; its outputs are still written, for the
    // steps that upload them
    public void testAChangeWithoutSourceFilesPasses() throws Exception {
        commit("README.md", "The sample, changed.\n");
        final Path reports = workDir.resolve("reports");
        final List<String> files = List.of("metrics.sarif", "metrics.sonar.json", "metrics.codequality.json",
                "metrics.csv", "metrics.xml", "metrics.html", "metrics.met", "metrics.json", "summary.md");
        final List<String> args = new ArrayList<>(List.of(project.toString(), "--profile", profile(),
                "--changed-since", "main"));
        for (String file : files) {
            args.add("--output");
            args.add(reports.resolve(file).toString());
        }

        final Result result = command(args.toArray(String[]::new));

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertTrue(result.out(), result.out().contains("No Java or Kotlin file to measure has changed since 'main'"));
        assertTrue(result.out(), result.out().contains(HeadlessRun.result(ExitCode.OK)));
        for (String file : files) {
            assertTrue(result.out(), result.out().contains(reports.resolve(file).toString()));
        }
        assertEquals(0, JsonParser.parseString(Files.readString(reports.resolve("metrics.sarif"))).getAsJsonObject()
                .getAsJsonArray("runs").get(0).getAsJsonObject().getAsJsonArray("results").size());
        assertEquals(0, JsonParser.parseString(Files.readString(reports.resolve("metrics.json"))).getAsJsonObject()
                .getAsJsonObject("summary").getAsJsonArray("hotSpots").size());
        assertEquals("[]\n", Files.readString(reports.resolve("metrics.codequality.json")));
        // MTR-163: the Markdown summary says only that nothing was measured
        final String markdown = Files.readString(reports.resolve("summary.md"));
        assertTrue(markdown, markdown.endsWith("\n\nNo Java or Kotlin file to measure has changed since main.\n"));
        assertFalse(markdown, markdown.contains("|"));
    }

    // The files of a pull request that are no source need not have an extension either
    public void testAChangedFileWithoutExtensionIsNotMeasured() throws Exception {
        commit("LICENSE", "Do as you like.\n");

        final Result alone = command(project.toString(), "--profile", profile(), "--changed-since", "main");
        assertEquals(alone.toString(), ExitCode.OK, alone.exitCode());
        assertTrue(alone.out(), alone.out().contains("No Java or Kotlin file to measure has changed since 'main'"));

        commit("app/src/demo/app/Tangled.java", TANGLED);
        final Result withSource = command(project.toString(), "--profile", profile(), "--changed-since", "main");
        assertEquals(withSource.toString(), ExitCode.THRESHOLD_EXCEEDED, withSource.exitCode());
        assertTrue(withSource.out(), withSource.out().contains("knot"));
    }

    // A pull request of Kotlin files only passes with the Kotlin plugin disabled, which the output has to say
    public void testAChangeOfKotlinFilesWithoutTheKotlinPluginSaysThatTheyAreNotMeasured() throws Exception {
        commit("app/src/demo/app/Extra.kt", "package demo.app\n\nclass Extra\n");
        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(), getTestRootDisposable());

        final Result result = command(project.toString(), "--profile", profile(), "--changed-since", "main");

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertTrue(result.out(), result.out().contains("No Java file to measure has changed since 'main', and the "
                + "Kotlin files that changed are not measured while the Kotlin plugin is disabled."));
    }

    // MTR-164: measuring nothing is no failed metric, so --fail-on-incomplete still passes; a metric that failed even so,
    // in the steps that run without files, makes it 4
    public void testNothingToMeasureWithFailOnIncomplete() throws Exception {
        commit("README.md", "The sample, changed.\n");

        final Result nothing = command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--fail-on-incomplete");
        assertEquals(nothing.toString(), ExitCode.OK, nothing.exitCode());

        final String failing = MetricsCommandTest.profileWithAFailingMetric(workDir, getTestRootDisposable())
                .toString();
        final Result[] incomplete = new Result[1];
        loggedErrors(() -> incomplete[0] = command(project.toString(), "--profile", failing, "--changed-since",
                "main", "--fail-on-incomplete"));
        assertEquals(incomplete[0].toString(), ExitCode.INCOMPLETE, incomplete[0].exitCode());
        assertTrue(incomplete[0].out(),
                incomplete[0].out().contains("No Java or Kotlin file to measure has changed since 'main'"));
        assertTrue(incomplete[0].err(), incomplete[0].err().contains("Always fails"));
    }

    // A gate over a directory without a file to measure would pass whatever changed: an error, as without
    // --changed-since. A scope with sources of which none changed has nothing to fail on
    public void testADirectoryWithoutSourceFilesIsAnError() throws Exception {
        commit("app/docs/notes.md", "# Notes");
        commit("app/src/demo/app/Tangled.java", TANGLED);
        final Path summary = workDir.resolve("summary.md");

        final Result docs = command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--scope", "directory:app/docs", "--output", summary.toString());
        final Result core = command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--scope", "directory:core");

        assertEquals(docs.toString(), ExitCode.ERROR, docs.exitCode());
        assertTrue(docs.err(), docs.err().contains(
                "The scope directory:app/docs has no Java or Kotlin file to measure."));
        assertFalse(docs.out(), docs.out().contains("No Java or Kotlin file to measure has changed"));
        assertFalse(Files.exists(summary));
        assertEquals(core.toString(), ExitCode.OK, core.exitCode());
        assertTrue(core.out(), core.out().contains("No Java or Kotlin file to measure has changed since 'main'"));
    }

    // The modules of a Gradle build: app has the directory of the project, and the sources are in the modules of its
    // source sets, app.main and app.test, in directories inside it. app.docs is inside it too, without sources
    public void testAModuleWhoseSourcesAreInTheModulesOfItsSourceSetsIsAnError() throws Exception {
        git(project, "checkout", "-q", "main");
        Files.createDirectories(project.resolve("app/src/main/java"));
        Files.move(project.resolve("app/src/demo"), project.resolve("app/src/main/java/demo"));
        write("app/src/test/java/demo/app/FreshTest.java", FRESH.replace("demo.core", "demo.app")
                .replace("class Fresh", "class FreshTest"));
        write("app/docs/notes.md", "# Notes");
        writeModule("app", "app", "");
        writeModule("app.main", "app/src/main", SOURCE_FOLDER.formatted("java", false));
        writeModule("app.test", "app/src/test", SOURCE_FOLDER.formatted("java", true));
        writeModule("app.docs", "app/docs", "");
        write(".idea/modules.xml", Files.readString(project.resolve(".idea/modules.xml")).replace("</modules>",
                module("app.main", "app/src/main") + module("app.test", "app/src/test") + module("app.docs", "app/docs")
                        + "</modules>"));
        git(project, "add", "-A");
        git(project, "commit", "-q", "-m", "a module for each source set");
        git(project, "checkout", "-q", "-B", "feature");
        commit("app/src/main/java/demo/app/Tangled.java", TANGLED);

        final Result app = changedIn("module:app");
        final Result main = changedIn("module:app.main");
        final Result test = changedIn("module:app.test");
        final Result directory = changedIn("directory:app");
        final Result docs = changedIn("module:app.docs");

        assertEquals(app.toString(), ExitCode.ERROR, app.exitCode());
        assertTrue(app.err(), app.err().contains("The scope module:app has no Java or Kotlin file to measure. "
                + "These modules inside it have some: app.main, app.test\n"));
        assertEquals(main.toString(), ExitCode.THRESHOLD_EXCEEDED, main.exitCode());
        // the tests are sources, and none has changed
        assertEquals(test.toString(), ExitCode.OK, test.exitCode());
        // the directory has the files of every module in it
        assertEquals(directory.toString(), ExitCode.THRESHOLD_EXCEEDED, directory.exitCode());
        assertEquals(docs.toString(), ExitCode.ERROR, docs.exitCode());
        assertTrue(docs.err(), docs.err().contains(
                "The scope module:app.docs has no Java or Kotlin file to measure.\n"));
    }

    // Without source roots only the script can be measured, and it has not changed: the change of the code would pass
    public void testAChangeInAProjectWithoutSourceRootsIsAnError() throws Exception {
        git(project, "checkout", "-q", "main");
        writeModule("app", "app", "");
        writeModule("core", "core", "");
        write("app/release.kts", "fun name(): String = \"sample\"\n");
        write(".idea/stau-metro-run.xml", UnlinkedBuildCommandTest.MEASURED_SCRIPTS);
        git(project, "add", "-A");
        git(project, "commit", "-q", "-m", "no source roots");
        git(project, "checkout", "-q", "-B", "feature");
        commit("app/src/demo/app/Tangled.java", TANGLED);

        final Result result = command(project.toString(), "--profile", profile(), "--changed-since", "main");

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains("has no source roots, so its code, such as "));
    }

    // The project is given by a symbolic link, and its modules have the real path of their directories, as those of a
    // build tool: the same is measured, and has the same place in the reports, by either path
    public void testAProjectGivenByALinkIsMeasuredAsByItsRealPath() throws Exception {
        final Path real = project.toRealPath();
        for (String module : List.of("app", "core")) {
            final Path file = project.resolve(module).resolve(module + ".iml");
            Files.writeString(file, Files.readString(file).replace("$MODULE_DIR$",
                    FileUtil.toSystemIndependentName(real.resolve(module).toString())));
        }
        commit("app/src/demo/app/Tangled.java", TANGLED);
        final Path link = Files.createSymbolicLink(workDir.resolve("link"), project);

        final List<String> places = List.of(placesOf(real), placesOf(link));
        assertTrue(places.getFirst(), places.getFirst().contains("app/src/demo/app/Tangled.java"));
        assertEquals(places.getFirst(), places.getLast());

        for (String scope : List.of("project", "module:app", "directory:app", "directory:" + link.resolve("app"),
                "directory:" + real.resolve("app"))) {
            final Result changed = command(link.toString(), "--profile", profile(), "--changed-since", "main",
                    "--scope", scope);
            assertEquals(scope + changed, ExitCode.THRESHOLD_EXCEEDED, changed.exitCode());
            assertTrue(scope + changed, changed.out().contains("knot"));
        }
        // the real one, given through another path of the same directory
        final Result byReal = command(real.toString(), "--profile", link.resolve("gate-profile.xml").toString(),
                "--scope", "directory:" + link.resolve("app"));
        assertEquals(byReal.toString(), ExitCode.THRESHOLD_EXCEEDED, byReal.exitCode());
    }

    // The lines of the reports of the whole project that say where an element is
    private String placesOf(Path directory) throws IOException {
        final StringBuilder places = new StringBuilder();
        final List<String> files = List.of("metrics.sarif", "metrics.codequality.json", "metrics.sonar.json",
                "summary.md");
        final List<String> args = new ArrayList<>(List.of(directory.toString(), "--profile", profile(),
                "--link-base", LINK_BASE));
        for (String file : files) {
            args.add("--output");
            args.add(workDir.resolve(file).toString());
        }
        final Result result = command(args.toArray(String[]::new));
        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        for (String file : files) {
            final List<String> lines = Files.readAllLines(workDir.resolve(file)).stream()
                    .filter(line -> line.contains(".java")).toList();
            assertFalse(file, lines.isEmpty());
            places.append(file).append(lines);
        }
        return places.toString();
    }

    // A directory of the project that is a link to another place is one more of its directories
    public void testALinkInsideTheProjectIsADirectoryOfTheProject() throws Exception {
        final Path elsewhere = Files.createDirectories(workDir.resolve("elsewhere"));
        Files.move(project.resolve("app/src/demo"), elsewhere.resolve("demo"));
        Files.writeString(elsewhere.resolve("demo/app/Tangled.java"), TANGLED);
        Files.delete(project.resolve("app/src"));
        Files.createSymbolicLink(project.resolve("app/src"), elsewhere);
        final Path link = Files.createSymbolicLink(workDir.resolve("link"), project);

        for (Path directory : List.of(project, link)) {
            for (String scope : List.of("project", "directory:app/src", "directory:" + directory.resolve("app/src"))) {
                final Path sarif = workDir.resolve("inside.sarif");
                final Result result = command(directory.toString(), "--profile", profile(), "--scope", scope,
                        "--output", sarif.toString());
                assertEquals(scope + result, ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
                assertTrue(scope + result, result.out().contains("knot"));
                assertTrue(scope, Files.readString(sarif).contains("\"app/src/demo/app/Tangled.java\""));
            }
        }
    }

    // A gate that leaves out by mistake the code that changed must not look as one with no change. A script is not
    // code that is left out by mistake: the options of the run do not measure them
    public void testTheCodeThatChangedAndIsNotMeasuredIsTold() throws Exception {
        commit("README.md", "The sample, changed.\n");
        commit("app/release.kts", "fun name(): String = \"sample\"\n");
        final Result none = command(project.toString(), "--profile", profile(), "--changed-since", "main");
        assertEquals(none.toString(), ExitCode.OK, none.exitCode());
        assertFalse(none.toString(), none.err().contains(NOT_MEASURED));

        commit("app/src/demo/app/Tangled.java", TANGLED);
        final Result otherModule = changedIn("module:core");
        assertEquals(otherModule.toString(), ExitCode.OK, otherModule.exitCode());
        assertTrue(otherModule.toString(), otherModule.err().contains(NOT_MEASURED + "1, such as "));
        assertTrue(otherModule.toString(), otherModule.err().contains("Tangled.java. They are outside the scope"));

        git(project, "rm", "-q", "app/src/demo/app/Tangled.java");
        commit("tools/Tool.java", "class Tool {}\n");
        final Result noModule = command(project.toString(), "--profile", profile(), "--changed-since", "main");
        assertEquals(noModule.toString(), ExitCode.OK, noModule.exitCode());
        assertTrue(noModule.toString(), noModule.err().contains("Tool.java. They are outside the scope"));
    }

    private static final String NOT_MEASURED = "Java or Kotlin files that changed and this run does not measure: ";

    private Result changedIn(String scope) {
        return command(project.toString(), "--profile", profile(), "--changed-since", "main", "--scope", scope);
    }

    private static final String SOURCE_FOLDER =
            "<sourceFolder url=\"file://$MODULE_DIR$/%s\" isTestSource=\"%s\" />";

    // The file of a module whose content root is the directory it is in, with those source folders
    private void writeModule(String name, String directory, String sourceFolders) throws IOException {
        write(directory + "/" + name + ".iml", """
                <?xml version="1.0" encoding="UTF-8"?>
                <module type="JAVA_MODULE" version="4">
                  <component name="NewModuleRootManager" inherit-compiler-output="true">
                    <exclude-output />
                    <content url="file://$MODULE_DIR$">%s</content>
                    <orderEntry type="inheritedJdk" />
                    <orderEntry type="sourceFolder" forTests="false" />
                  </component>
                </module>
                """.formatted(sourceFolders));
    }

    // Its entry in .idea/modules.xml
    private static String module(String name, String directory) {
        final String file = "$PROJECT_DIR$/" + directory + "/" + name + ".iml";
        return "<module fileurl=\"file://" + file + "\" filepath=\"" + file + "\" />\n";
    }

    public void testAReferenceThatDoesNotExistIsAnError() {
        final Result result = command(project.toString(), "--profile", profile(), "--changed-since", "no-such-branch");

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(),
                result.err().contains("'no-such-branch' is not a branch, tag or commit of the repository"));
    }

    public void testAProjectOutsideAGitRepositoryIsAnError() throws IOException {
        final Path plain = workDir.resolve("plain");
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.toFile(), plain.toFile());

        final Result result = command(plain.toString(), "--profile", plain.resolve("gate-profile.xml").toString(),
                "--changed-since", "main");

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains("is not in a Git repository"));
    }

    // A CI checkout of depth 1 has the tip of each branch and nothing before it: main, one commit ahead of where
    // feature left it, has no commit in common with feature that the clone knows
    public void testAShallowCloneWithoutTheForkPointAsksForTheWholeHistory() throws Exception {
        commit("app/src/demo/app/Tangled.java", TANGLED);
        git(project, "checkout", "-q", "main");
        commit("README.md", "The sample, changed on main.\n");
        final Path clone = workDir.resolve("clone");
        // file://: a clone of a plain path ignores --depth
        git(workDir, "clone", "-q", "--depth", "1", "--no-single-branch", "file://" + project.toAbsolutePath(),
                clone.toString());
        git(clone, "checkout", "-q", "feature");

        final Result result = command(clone.toString(), "--profile", clone.resolve("gate-profile.xml").toString(),
                "--changed-since", "origin/main");

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains("shallow clone"));
        assertTrue(result.err(), result.err().contains("fetch-depth: 0"));
        assertTrue(result.err(), result.err().contains("git fetch --unshallow"));
    }

    // The default checkout of a CI service: one branch at depth 1, without the one to compare with
    public void testAShallowCloneWithoutTheReferenceAsksToFetchIt() throws Exception {
        commit("app/src/demo/app/Tangled.java", TANGLED);
        final Path clone = workDir.resolve("clone");
        git(workDir, "clone", "-q", "--depth", "1", "--single-branch", "-b", "feature",
                "file://" + project.toAbsolutePath(), clone.toString());

        final Result result = command(clone.toString(), "--profile", clone.resolve("gate-profile.xml").toString(),
                "--changed-since", "origin/main");

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains("'origin/main' is not a branch, tag or commit"));
        assertTrue(result.err(), result.err().contains("shallow clone"));
        assertTrue(result.err(), result.err().contains("fetch-depth: 0"));
        assertTrue(result.err(), result.err().contains("git fetch --unshallow"));
    }

    // The average cyclomatic complexity of demo.core is 5/3 over its three methods, below the error threshold of 2, but
    // 3 over the one method of the only changed file: a value of the changed files, not of the package, which a run of
    // changed files does not judge
    public void testThePackagesOfAPartialRunDoNotFail() throws Exception {
        write("core/src/demo/core/Knotty.java", KNOTTY);
        final Path packages = packagesProfile();

        final Result whole = command(project.toString(), "--profile", packages.toString(), "--scope", "module:core");
        assertEquals(whole.toString(), ExitCode.OK, whole.exitCode());

        final Result changed = command(project.toString(), "--profile", packages.toString(), "--scope", "module:core",
                "--changed-since", "main", "--fail-on-warnings");
        assertEquals(changed.toString(), ExitCode.OK, changed.exitCode());
    }

    // The baseline measured the whole project, where Branchy.grade is a warning; the run measures only Fresh.java and
    // then Tangled.java. Branchy is not gone, only not measured, and the baseline is not one of another scope.
    public void testABaselineIsComparedOnlyWithWhatTheRunMeasured() throws Exception {
        final Path baseline = workDir.resolve("baseline.met");
        assertEquals(ExitCode.OK, command(project.toString(), "--profile", profile(),
                "--output", baseline.toString()).exitCode());
        write("core/src/demo/core/Fresh.java", FRESH);

        final Result same = command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--baseline", baseline.toString(), "--fail-on-warnings");

        assertEquals(same.toString(), ExitCode.OK, same.exitCode());
        assertFalse(same.out(), same.out().contains("no longer hot spots"));
        assertFalse(same.err(), warnsOfAnotherOrigin(same.err()));

        // a new method beyond the error threshold is worse than the baseline
        write("app/src/demo/app/Tangled.java", TANGLED);
        final Result worse = command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--baseline", baseline.toString());
        assertEquals(worse.toString(), ExitCode.WORSE_THAN_BASELINE, worse.exitCode());
        assertTrue(worse.out(), worse.out().contains("knot"));
    }

    // The run of the whole project measures demo.shared.Tangled in app and in core, and tells them apart by their module;
    // the one of the changed files measures only that of app, which must still match the baseline and the acceptances
    public void testAnElementWithTheNameOfOneOfAnotherModuleMatchesTheReferences() throws Exception {
        final String shared = TANGLED.replace("package demo.app;", "package demo.shared;");
        commit("app/src/demo/shared/Tangled.java", shared);
        commit("core/src/demo/shared/Tangled.java", shared);
        final Path baseline = workDir.resolve("baseline.met");
        assertEquals(ExitCode.THRESHOLD_EXCEEDED, command(project.toString(), "--profile", profile(),
                "--output", baseline.toString()).exitCode());
        write("app/src/demo/shared/Tangled.java", shared + "// changed\n");

        final Result compared = command(project.toString(), "--profile", profile(), "--changed-since", "HEAD",
                "--baseline", baseline.toString());
        assertEquals(compared.toString(), ExitCode.OK, compared.exitCode());

        assertEquals(ExitCode.THRESHOLD_EXCEEDED, command(project.toString(), "--profile", profile(),
                "--changed-since", "HEAD").exitCode());
        assertEquals(ExitCode.OK, command(project.toString(), "--profile", profile(),
                "--update-baseline").exitCode());
        final Result accepted = command(project.toString(), "--profile", profile(), "--changed-since", "HEAD");
        assertEquals(accepted.toString(), ExitCode.OK, accepted.exitCode());
    }

    // MTR-190: a baseline of a run of changed files, a .met of --changed-since: the average complexity of demo.core in
    // it is 3, that of the one changed file, Knotty.java, beyond the error threshold of 2. The whole run of the module
    // has 8/4 = 2 for the package, within the threshold, but it did not resolve a hot spot of the package
    public void testABaselineOfChangedFilesResolvesNoPackage() throws Exception {
        write("core/src/demo/core/Knotty.java", KNOTTY);
        final Path packages = packagesProfile();
        final Path baseline = workDir.resolve("changed.met");
        final Result changed = command(project.toString(), "--profile", packages.toString(), "--scope", "module:core",
                "--changed-since", "main", "--output", baseline.toString());
        assertEquals(changed.toString(), ExitCode.OK, changed.exitCode());
        assertTrue(Files.readString(baseline), Files.readString(baseline).contains("demo.core"));

        final Result whole = command(project.toString(), "--profile", packages.toString(), "--scope", "module:core",
                "--baseline", baseline.toString());

        assertEquals(whole.toString(), ExitCode.OK, whole.exitCode());
        assertFalse(whole.out(), whole.out().contains("no longer hot spots"));
    }

    // Cyclomatic complexity 3
    private static final String KNOTTY = """
            package demo.core;
            public class Knotty {
                public int knot(int a) {
                    if (a > 0) { a++; }
                    if (a > 9) { a--; }
                    return a;
                }
            }
            """;

    private Path packagesProfile() throws IOException {
        final Path packages = workDir.resolve("packages.xml");
        Files.writeString(packages, """
                <METRICS_PROFILE name="Packages">
                  <METRIC metricId="method.cc" enabled="true" warnAbove="4" errorAbove="6" />
                  <METRIC metricId="package.cc-avg" enabled="true" warnAbove="2" errorAbove="2" />
                </METRICS_PROFILE>
                """);
        return packages;
    }

    // MTR-190: Heavy.java, of cyclomatic complexity 6, is in main; Fresh.java, of 1, is the only change. The baseline
    // of the changed files has 1 for demo.core, within the error threshold of 2; the whole run of the module has
    // (1 + 1 + 6 + 1) / 4 = 2.25, beyond it, but a value of some files is no baseline of the package, which does not
    // fail. A run of the same changed files compared with that baseline is not of another origin, and both are told
    // that the baseline measured only those files
    public void testABaselineOfChangedFilesJudgesNoPackage() throws Exception {
        git(project, "checkout", "-q", "main");
        commit("core/src/demo/core/Heavy.java", """
                package demo.core;
                public class Heavy {
                    public int weigh(int a) {
                        if (a > 1) { a++; }
                        if (a > 2) { a++; }
                        if (a > 3) { a++; }
                        if (a > 4) { a++; }
                        if (a > 5) { a++; }
                        return a;
                    }
                }
                """);
        git(project, "checkout", "-q", "-B", "feature");
        write("core/src/demo/core/Fresh.java", FRESH);
        final Path packages = packagesProfile();
        final Path baseline = workDir.resolve("changed.met");
        assertEquals(ExitCode.OK, command(project.toString(), "--profile", packages.toString(), "--scope",
                "module:core", "--changed-since", "main", "--output", baseline.toString()).exitCode());

        final Result changed = command(project.toString(), "--profile", packages.toString(), "--scope", "module:core",
                "--changed-since", "main", "--baseline", baseline.toString());
        final Result whole = command(project.toString(), "--profile", packages.toString(), "--scope", "module:core",
                "--baseline", baseline.toString());
        final Result unjudged = command(project.toString(), "--profile", packages.toString(), "--scope",
                "module:core");

        assertEquals(changed.toString(), ExitCode.OK, changed.exitCode());
        assertFalse(changed.err(), warnsOfAnotherOrigin(changed.err()));
        assertTrue(changed.err(), changed.err().contains("The snapshot measured only the files changed since main. "
                + "Its packages"));
        assertEquals(whole.toString(), ExitCode.OK, whole.exitCode());
        assertTrue(whole.err(), whole.err().contains("The snapshot measured only the files changed since main. "
                + "Its packages"));
        assertEquals(unjudged.toString(), ExitCode.THRESHOLD_EXCEEDED, unjudged.exitCode());
    }

    // MTR-192: a baseline of a run of changed files, a .met of --changed-since, measured only Fresh.java. Tangled.java,
    // committed since, is a file it did not measure: its method beyond the error threshold is judged by the thresholds
    // alone, as without a baseline, and fails as a value beyond them (1), not as one worse than the baseline (2),
    // whether the run is of changed files, as the next push of a pull request, or of the whole project, which the
    // baseline is no snapshot of another scope for. A method beyond the error threshold added to Fresh, which the
    // baseline measured, is new code and fails as worse than the baseline
    public void testABaselineOfChangedFilesJudgesTheFilesItDidNotMeasureByTheThresholdsAlone() throws Exception {
        write("core/src/demo/core/Fresh.java", FRESH);
        final Path baseline = workDir.resolve("changed.met");
        assertEquals(ExitCode.OK, command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--output", baseline.toString()).exitCode());
        commit("app/src/demo/app/Tangled.java", TANGLED);
        final Path summary = workDir.resolve("summary.md");

        final Result unmeasured = command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--baseline", baseline.toString(), "--output", summary.toString());
        final Result whole = command(project.toString(), "--profile", profile(), "--baseline", baseline.toString());

        assertEquals(unmeasured.toString(), ExitCode.THRESHOLD_EXCEEDED, unmeasured.exitCode());
        assertTrue(unmeasured.out(), listed(unmeasured.out(),
                "Values beyond an error threshold in files the snapshot did not measure: 1", "knot"));
        assertFalse(unmeasured.out(), unmeasured.out().contains("they were not beyond in the snapshot"));
        assertFalse(unmeasured.out(), unmeasured.out().contains("in the snapshot: not measured"));
        assertTrue(unmeasured.err(), unmeasured.err().contains("The snapshot measured only the files changed since "
                + "main. Its packages, modules, file types and project are not compared. The methods, classes and "
                + "interfaces of the files it did not measure are judged by the thresholds alone, as without a "
                + "snapshot."));
        final String markdown = Files.readString(summary);
        assertFalse(markdown, markdown.contains("#### New: "));
        assertFalse(markdown, markdown.contains("they were not beyond in the snapshot"));
        assertTrue(markdown, markdown.contains(
                "### Values beyond an error threshold in files the snapshot did not measure: 1\n"));
        assertTrue(markdown, markdown.contains(" | demo.app.Tangled.knot(int, int) | "));
        assertEquals(whole.toString(), ExitCode.THRESHOLD_EXCEEDED, whole.exitCode());
        assertFalse(whole.err(), warnsOfAnotherOrigin(whole.err()));
        assertTrue(whole.err(), whole.err().contains("The snapshot measured only the files changed since main. "));

        write("core/src/demo/core/Fresh.java", """
                package demo.core;
                public class Fresh {
                    public String hello() {
                        return "hello";
                    }
                    public int tangle(int a, int b) {
                        if (a > 0) { a++; }
                        if (b > 0) { b++; }
                        if (a > b) { a--; }
                        if (a == b) { b--; }
                        if (a < 0 || b < 0) { return 0; }
                        return a + b;
                    }
                }
                """);
        final Result added = command(project.toString(), "--profile", profile(), "--changed-since", "main",
                "--baseline", baseline.toString());

        assertEquals(added.toString(), ExitCode.WORSE_THAN_BASELINE, added.exitCode());
        assertTrue(added.out(), listed(added.out(), "Values beyond a threshold they were not beyond in the snapshot: 1",
                "tangle"));
        assertTrue(added.out(), added.out().contains("in the snapshot: not measured"));
        assertTrue(added.out(), listed(added.out(),
                "Values beyond an error threshold in files the snapshot did not measure: 1", "knot"));
    }

    // Whether the error output has the warning of a snapshot of another scope or project, which starts as the one of
    // a snapshot of changed files does
    private static boolean warnsOfAnotherOrigin(String err) {
        return err.lines().anyMatch(line -> line.contains("The snapshot measured")
                && !line.contains("The snapshot measured only the files changed since"));
    }

    // Whether the output has the heading followed by a line of the element
    private static boolean listed(String out, String heading, String element) {
        final List<String> lines = out.lines().toList();
        final int at = lines.indexOf(heading);
        return at >= 0 && at + 1 < lines.size() && lines.get(at + 1).startsWith("  ")
                && lines.get(at + 1).contains(element);
    }

    private String profile() {
        return project.resolve("gate-profile.xml").toString();
    }

    private void write(String relativePath, String text) throws IOException {
        final Path file = project.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private void commit(String relativePath, String text) throws Exception {
        write(relativePath, text);
        git(project, "add", relativePath);
        git(project, "commit", "-q", "-m", "change " + relativePath);
    }

    // Git with no configuration of the machine, as GitChangedFilesProviderTest runs it
    static void git(Path directory, String... arguments) throws Exception {
        final List<String> command = new ArrayList<>(List.of("git", "-c", "user.name=Test", "-c",
                "user.email=test@example.com", "-c", "commit.gpgsign=false", "-c", "core.autocrlf=false"));
        command.addAll(List.of(arguments));
        final ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile())
                .redirectErrorStream(true);
        final Map<String, String> environment = builder.environment();
        environment.put("GIT_CONFIG_NOSYSTEM", "1");
        environment.put("GIT_CONFIG_GLOBAL", "/dev/null");
        final Process process = builder.start();
        final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue("git " + List.of(arguments) + " timed out", process.waitFor(60, TimeUnit.SECONDS));
        assertEquals("git " + List.of(arguments) + ": " + output, 0, process.exitValue());
    }
}
