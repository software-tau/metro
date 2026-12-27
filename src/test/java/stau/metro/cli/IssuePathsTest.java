package stau.metro.cli;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.cli.MetricsCommandTest.Result;
import stau.metro.export.CsvOptions;
import stau.metro.export.ExportContent;
import stau.metro.export.ExportFormat;
import stau.metro.export.PsiSourceLocator;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static stau.metro.cli.MetricsCommandTest.TANGLED;
import static stau.metro.cli.MetricsCommandTest.command;

/// The hot spots as issues of one project, written by the command and by **Export Results...** of the IDE: the paths
/// are relative to the directory that was opened, or to the root of its repository in SARIF and GitLab, and the files
/// are the same. The project is a copy of the sample of [MetricsCommandTest] in a subdirectory of a repository,
/// `services/shop`, with a module more whose content root is outside it, which the platform takes for the directory of
/// the project when it guesses it from the content roots.
public class IssuePathsTest extends BasePlatformTestCase {

    private static final long TIMEOUT_MS = 180_000;
    private static final List<ExportFormat> ISSUES =
            List.of(ExportFormat.SARIF, ExportFormat.SONAR, ExportFormat.CODE_QUALITY);

    // The list of modules of a project with one, whose file is in its directory
    private static final String MODULES = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project version="4">
              <component name="ProjectModuleManager">
                <modules>
                  <module fileurl="file://$PROJECT_DIR$/%s" filepath="$PROJECT_DIR$/%s" />
                </modules>
              </component>
            </project>
            """;

    private Path workDir;
    private Path project;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        workDir = FileUtil.createTempDirectory("stau-metro-issue-paths", null, false).toPath();
        project = workDir.resolve("services/shop");
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.toFile(), project.toFile());
        Files.createDirectory(workDir.resolve(".git"));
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

    // A build that includes another one of the repository, whose directory is not as deep as that of the project
    public void testAContentRootOutsideTheProjectDoesNotMoveThePaths() throws Exception {
        addModule("libs", "libs");

        assertTheIdeWritesTheIssuesOfTheCommand(workDir.resolve("libs"));
    }

    // A module whose content root is the root of the repository, with the project in it
    public void testAContentRootAboveTheProjectDoesNotMoveThePaths() throws Exception {
        addModule("mono", "");

        assertTheIdeWritesTheIssuesOfTheCommand(workDir);
    }

    // A build without sources of its own that includes another one, whose files are not in its directory
    public void testAContentRootWithoutSourcesDoesNotMoveThePaths() throws Exception {
        addModule("libs", "libs");
        Files.writeString(project.resolve("shop.iml"), iml("$MODULE_DIR$", null));
        final Path modules = project.resolve(".idea/modules.xml");
        final String iml = "$PROJECT_DIR$/shop.iml";
        Files.writeString(modules, Files.readString(modules).lines()
                .filter(line -> !line.contains("app.iml") && !line.contains("core.iml"))
                .collect(Collectors.joining("\n")).replace("    </modules>",
                        "      <module fileurl=\"file://" + iml + "\" filepath=\"" + iml + "\" />\n    </modules>"));
        final Path byCommand = workDir.resolve("command");
        final Path byIde = workDir.resolve("ide");
        final Path profile = project.resolve("gate-profile.xml");

        final Result result = command(project.toString(), "--profile", profile.toString(),
                "--output", file(byCommand, ExportFormat.CODE_QUALITY).toString());
        exportFromTheIde(project, workDir.resolve("libs"), profile, byIde);

        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        final String expected = Files.readString(file(byCommand, ExportFormat.CODE_QUALITY));
        assertFalse(expected, expected.contains("Tangled.java"));
        assertEquals(expected, Files.readString(file(byIde, ExportFormat.CODE_QUALITY)));
    }

    // The only content root is that of the repository, and the sources are in the directory of the project
    public void testAContentRootAboveTheSourcesDoesNotMoveThePaths() throws Exception {
        Files.writeString(project.resolve("shop.iml"), iml("$MODULE_DIR$/../..", "$MODULE_DIR$/app/src"));
        Files.writeString(project.resolve(".idea/modules.xml"), MODULES.formatted("shop.iml", "shop.iml"));
        final Path byCommand = workDir.resolve("command");
        final Path byIde = workDir.resolve("ide");
        final Path profile = project.resolve("gate-profile.xml");

        final Result result = command(project.toString(), "--profile", profile.toString(),
                "--output", file(byCommand, ExportFormat.SARIF).toString(),
                "--output", file(byCommand, ExportFormat.SONAR).toString());
        exportFromTheIde(project, workDir, profile, byIde);

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        for (ExportFormat format : List.of(ExportFormat.SARIF, ExportFormat.SONAR)) {
            final String expected = Files.readString(file(byCommand, format));
            assertTrue(expected, expected.contains(format == ExportFormat.SONAR
                    ? "\"app/src/demo/app/Branchy.java\"" : "\"services/shop/app/src/demo/app/Branchy.java\""));
            assertEquals(expected, Files.readString(file(byIde, format)));
        }
    }

    // The settings in a directory of their own, with the sources beside it: a project without sources where it was
    // opened has the paths from its content root
    public void testTheSettingsInADirectoryWithoutSourcesDoNotLoseTheIssues() throws Exception {
        final Path root = workDir.resolve("ws");
        final Path settings = root.resolve(".ide");
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.resolve(".idea").toFile(), settings.resolve(".idea").toFile());
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.resolve("app/src").toFile(), root.resolve("java/src").toFile());
        Files.writeString(settings.resolve("ws.iml"), iml("$MODULE_DIR$/..", "$MODULE_DIR$/../java/src"));
        Files.writeString(settings.resolve(".idea/modules.xml"), MODULES.formatted("ws.iml", "ws.iml"));
        final Path byIde = workDir.resolve("ide");

        exportFromTheIde(settings, root, project.resolve("gate-profile.xml"), byIde);

        for (ExportFormat format : ISSUES) {
            final String written = Files.readString(file(byIde, format));
            assertTrue(written, written.contains(format != ExportFormat.SONAR
                    ? "\"ws/java/src/demo/app/Branchy.java\"" : "\"java/src/demo/app/Branchy.java\""));
        }
    }

    // A module with that content root of the repository and a method beyond the thresholds in its `src`
    private void addModule(String name, String directory) throws IOException {
        final Path root = workDir.resolve(directory);
        Files.createDirectories(root.resolve("src/demo/app"));
        Files.writeString(root.resolve("src/demo/app/Tangled.java"), TANGLED);
        Files.writeString(root.resolve(name + ".iml"), iml("$MODULE_DIR$", "$MODULE_DIR$/src"));
        final Path modules = project.resolve(".idea/modules.xml");
        final String iml = "$PROJECT_DIR$/../../" + (directory.isEmpty() ? "" : directory + "/") + name + ".iml";
        Files.writeString(modules, Files.readString(modules).replace("    </modules>",
                "      <module fileurl=\"file://" + iml + "\" filepath=\"" + iml + "\" />\n    </modules>"));
    }

    // The file of a module with that content root and source root, `null` for none
    private static String iml(String contentRoot, @Nullable String sourceRoot) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <module type="JAVA_MODULE" version="4">
                  <component name="NewModuleRootManager" inherit-compiler-output="true">
                    <exclude-output />
                    <content url="file://%s">%s</content>
                    <orderEntry type="inheritedJdk" />
                    <orderEntry type="sourceFolder" forTests="false" />
                  </component>
                </module>
                """.formatted(contentRoot, sourceRoot == null ? ""
                : "<sourceFolder url=\"file://" + sourceRoot + "\" isTestSource=\"false\" />");
    }

    private void assertTheIdeWritesTheIssuesOfTheCommand(Path guessed) throws Exception {
        final Path byCommand = workDir.resolve("command");
        final Path byIde = workDir.resolve("ide");
        final Path profile = project.resolve("gate-profile.xml");
        final Result result = command(project.toString(), "--profile", profile.toString(),
                "--output", file(byCommand, ExportFormat.SARIF).toString(),
                "--output", file(byCommand, ExportFormat.SONAR).toString(),
                "--output", file(byCommand, ExportFormat.CODE_QUALITY).toString());
        // the method outside the project is beyond an error threshold
        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        exportFromTheIde(project, guessed, profile, byIde);

        for (ExportFormat format : ISSUES) {
            final String expected = Files.readString(file(byCommand, format));
            assertTrue(expected, expected.contains(format != ExportFormat.SONAR
                    ? "\"services/shop/app/src/demo/app/Branchy.java\"" : "\"app/src/demo/app/Branchy.java\""));
            // outside the directory of the project
            assertFalse(expected, expected.contains("Tangled.java"));
            assertEquals(expected, Files.readString(file(byIde, format)));
        }
    }

    private static Path file(Path directory, ExportFormat format) {
        return directory.resolve("metrics." + format.extension());
    }

    // The project opened and measured, and its issues written with the locator of Export Results...
    private static void exportFromTheIde(Path directoryOpened, Path guessed, Path profileFile, Path directory)
            throws Exception {
        Files.createDirectories(directory);
        final MetricsProfile profile =
                MetricsProfileRepository.getInstance().readProfile(profileFile.toFile());
        assertNotNull(profile);
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final PrintStream log = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        final Future<?> future = ApplicationManager.getApplication().executeOnPooledThread(() ->
                ProgressManager.getInstance().runProcess(() -> {
                    final Project opened = HeadlessProject.open(directoryOpened, log, indicator,
                            Duration.ofMinutes(2));
                    try {
                        // the precondition of the test: the guess of the platform is not the directory opened
                        assertEquals(LocalFileSystem.getInstance().findFileByNioFile(guessed),
                                ProjectUtil.guessProjectDir(opened));
                        final AnalysisScope scope = new AnalysisScope(opened);
                        final MetricsRun run = new MetricsRun();
                        new MetricsRunner(opened, scope).calculateMetrics(MetricsRunner.enabledMetrics(profile), run);
                        run.setOrigin(profile.getName(), scope);
                        for (ExportFormat format : ISSUES) {
                            format.exporter(run, profile, ExportContent.ALL, CsvOptions.DEFAULT,
                                    ProjectBaseline.acceptancesOf(opened), PsiSourceLocator.of(opened, run))
                                    .export(file(directory, format).toString());
                        }
                    } catch (IOException e) {
                        throw new AssertionError(e);
                    } finally {
                        HeadlessProject.close(opened);
                    }
                }, indicator));
        PlatformTestUtil.waitForFuture(future, TIMEOUT_MS);
    }
}
