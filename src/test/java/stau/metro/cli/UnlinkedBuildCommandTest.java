package stau.metro.cli;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.externalSystem.ExternalSystemManager;
import com.intellij.openapi.externalSystem.autolink.ExternalSystemProjectLinkListener;
import com.intellij.openapi.externalSystem.autolink.ExternalSystemUnlinkedProjectAware;
import com.intellij.openapi.externalSystem.model.ProjectSystemId;
import com.intellij.openapi.externalSystem.settings.AbstractExternalSystemLocalSettings;
import com.intellij.openapi.externalSystem.settings.AbstractExternalSystemSettings;
import com.intellij.openapi.externalSystem.settings.ExternalProjectSettings;
import com.intellij.openapi.externalSystem.settings.ExternalSystemSettingsListener;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.registry.Registry;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.Function;
import com.intellij.util.messages.Topic;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.cli.MetricsCommandTest.Result;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static stau.metro.cli.MetricsCommandTest.command;

/// The headless command over a checkout that commits files of Stau Metro in `.idea`, and nothing else there: which
/// build it links ([HeadlessProject#unlinkedBuild]) and what it says when there is nothing to measure. Over a copy of
/// the sample of [MetricsCommandTest], without its modules, with a build tool of the test, whose import adds the source
/// roots. The startup activity that links a build is off, as the Gradle support of the IDE leaves it for the command.
public class UnlinkedBuildCommandTest extends BasePlatformTestCase {

    private static final String GRADE = "demo.app.Branchy.grade(int)";
    private static final String BUILD_FILE = "settings.box";
    // The option of the IDE that chooses the build tool of a directory
    private static final String BUILD_TOOL_OPTION = "project.open.type";
    static final String MEASURED_SCRIPTS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project version="4">
              <component name="StauMetroRun" formatVersion="1">
                <option name="measureKotlinScripts" value="true" />
                <option name="measureGradleScripts" value="true" />
              </component>
            </project>
            """;

    private Path workDir;
    private Path project;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        Registry.get("external.system.auto.import.disabled").setValue(true, getTestRootDisposable());
        workDir = FileUtil.createTempDirectory("stau-metro-unlinked-build", null, false).toPath();
        project = workDir.resolve("sample");
        FileUtil.copyDir(MetricsCommandTest.SAMPLE.toFile(), project.toFile());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            System.clearProperty(BUILD_TOOL_OPTION);
            FileUtil.delete(workDir.toFile());
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    // The baseline of the project, which made the command open the project instead of importing it, is followed too
    public void testLinksTheBuildOfACheckoutWithOnlyTheBaselineInIdea() throws IOException {
        final BuildTool box = register(new BuildTool("Box", BUILD_FILE)).getFirst();
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");

        final Result accepted = measure();

        assertEquals(accepted.toString(), ExitCode.OK, accepted.exitCode());
        assertEquals(List.of(FileUtil.toSystemIndependentName(project.toString())), box.linked);

        onlyTheBaselineInIdea(2);
        final Result worse = measure();
        assertEquals(worse.toString(), ExitCode.THRESHOLD_EXCEEDED, worse.exitCode());
        assertEquals(2, box.linked.size());
    }

    // The scripts are measured without any source root, so that a run without the build would have values, and pass
    public void testLinksTheBuildAlthoughItsScriptsAreMeasuredWithoutIt() throws IOException {
        final BuildTool box = register(new BuildTool("Box", "settings.box.kts")).getFirst();
        onlyTheBaselineInIdea(2);
        Files.writeString(project.resolve("settings.box.kts"), "fun name(): String = \"sample\"\n");
        Files.writeString(project.resolve(".idea/stau-metro-run.xml"), MEASURED_SCRIPTS);

        final Result result = measure();

        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        assertTrue(result.out(), result.out().contains(GRADE));
        assertEquals(1, box.linked.size());
    }

    // No build is imported, and the scripts have values: neither the gate passes nor the baseline is written with them
    public void testTheScriptsDoNotPassForTheCodeThatIsNotMeasured() throws IOException {
        register();
        onlyTheBaselineInIdea(2);
        Files.writeString(project.resolve(".idea/stau-metro-run.xml"), MEASURED_SCRIPTS);
        Files.createDirectories(project.resolve("scripts"));
        Files.writeString(project.resolve("scripts/release.kts"), "fun name(): String = \"sample\"\n");
        final Path baseline = project.resolve(".idea/stau-metro-baseline.xml");
        final String before = Files.readString(baseline);

        final Result judged = measure();
        assertNoSourceRoots(judged, "The command imported no build");
        assertTrue(judged.err(), Stream.of("app", "core").anyMatch(module -> judged.err().contains(
                "its code, such as " + project.resolve(module))));
        assertNoSourceRoots(measure("--update-baseline"), "The command imported no build");
        assertEquals(before, Files.readString(baseline));

        // the scripts alone, which need no source root
        final Result scripts = measure("--scope", "directory:scripts");
        assertEquals(scripts.toString(), ExitCode.OK, scripts.exitCode());
    }

    // Gradle writes Java files in its cache, which a project without a build does not exclude
    public void testAProjectOfScriptsIsMeasuredWithoutSourceRoots() throws IOException {
        register();
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(".idea/stau-metro-run.xml"), MEASURED_SCRIPTS);
        FileUtil.delete(project.resolve("app").toFile());
        FileUtil.delete(project.resolve("core").toFile());
        Files.writeString(project.resolve("release.kts"), "fun name(): String = \"sample\"\n");
        Files.createDirectories(project.resolve(".gradle/accessors"));
        Files.writeString(project.resolve(".gradle/accessors/Libraries.java"), "class Libraries {}\n");

        final Result result = measure();

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
    }

    public void testAProjectWithoutCodeHasNothingToMeasure() throws IOException {
        register();
        onlyTheBaselineInIdea(3);
        FileUtil.delete(project.resolve("app").toFile());
        FileUtil.delete(project.resolve("core").toFile());

        assertNoSourceRoots(measure(), "so there is nothing to measure");
    }

    // What an earlier run without the build left in a directory that the CI keeps: the IDE makes a module for a
    // directory without any, and stores it in .idea
    public void testAModuleWithoutSourceRootsIsNoConfiguration() throws IOException {
        final BuildTool box = register(new BuildTool("Box", BUILD_FILE)).getFirst();
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");
        storeModule("");

        final Result result = measure();

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertEquals(1, box.linked.size());
    }

    public void testAProjectWithModulesOfItsOwnIsNotImported() throws IOException {
        final BuildTool box = register(new BuildTool("Box", BUILD_FILE)).getFirst();
        Files.writeString(project.resolve(BUILD_FILE), "");

        final Result result = measure();

        assertEquals(result.toString(), ExitCode.THRESHOLD_EXCEEDED, result.exitCode());
        assertEquals(List.of(), box.linked);
    }

    // The project says where its sources are, and the checkout lacks them: another set of modules would hide it
    public void testASourceRootThatIsNotOnDiskIsAConfigurationToo() throws IOException {
        final BuildTool box = register(new BuildTool("Box", BUILD_FILE)).getFirst();
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");
        storeModule("<sourceFolder url=\"file://$MODULE_DIR$/generated\" isTestSource=\"false\" />");

        assertSourceRootsMissing(measure());
        assertEquals(List.of(), box.linked);

        // the scripts have values, which do not pass for those of the code
        Files.writeString(project.resolve(".idea/stau-metro-run.xml"), MEASURED_SCRIPTS);
        Files.createDirectories(project.resolve("scripts"));
        Files.writeString(project.resolve("scripts/release.kts"), "fun name(): String = \"sample\"\n");
        assertSourceRootsMissing(measure());
        assertSourceRootsMissing(measure("--update-baseline"));
        final Result scripts = measure("--scope", "directory:scripts");
        assertEquals(scripts.toString(), ExitCode.OK, scripts.exitCode());
    }

    public void testWithoutABuildFileItSaysWhatToDo() throws IOException {
        final BuildTool box = register(new BuildTool("Box", BUILD_FILE)).getFirst();
        onlyTheBaselineInIdea(3);
        // of a build in another directory, which is the one to give
        Files.writeString(project.resolve("app").resolve(BUILD_FILE), "");

        assertNoSourceRoots(measure(), "The command imported no build");
        // a module of the build that was not imported: the ones there are do not help
        assertNoSourceRoots(measure("--scope", "module:app"), "The command imported no build");
        assertEquals(List.of(), box.linked);
    }

    // The IDE does not choose either
    public void testDoesNotChooseAmongTheBuildsOfSeveralTools() throws IOException {
        final List<BuildTool> tools = register(new BuildTool("Box", BUILD_FILE), new BuildTool("Crate", "crate.toml"));
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");
        Files.writeString(project.resolve("crate.toml"), "");

        assertNoSourceRoots(measure(), "-Dproject.open.type=Gradle");
        tools.forEach(tool -> assertEquals(List.of(), tool.linked));
    }

    // Without .idea the IDE asks for that option, so a checkout with the baseline follows it too
    public void testTheOptionOfTheIdeChoosesTheBuildTool() throws IOException {
        final List<BuildTool> tools = register(new BuildTool("Box", BUILD_FILE), new BuildTool("Crate", "crate.toml"));
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");
        Files.writeString(project.resolve("crate.toml"), "");
        System.setProperty(BUILD_TOOL_OPTION, "Crate");

        final Result result = measure();

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertEquals(List.of(), tools.getFirst().linked);
        assertEquals(1, tools.getLast().linked.size());
    }

    // As its support in the IDE does with an option that names another tool, also when its build is the only one
    public void testTheOptionOfTheIdeLeavesOutTheOtherTools() throws IOException {
        final BuildTool box = register(new BuildTool("Box", BUILD_FILE)).getFirst();
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");
        System.setProperty(BUILD_TOOL_OPTION, "Crate");

        assertNoSourceRoots(measure(), "which leaves out the others");
        assertEquals(List.of(), box.linked);
    }

    // What an earlier run without the option left in .idea does not hold it back
    public void testTheOptionOfTheIdeGoesBeforeTheConfigurationOfTheProject() throws IOException {
        final BuildTool box = register(new BuildTool("Box", BUILD_FILE)).getFirst();
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");
        linkMavenBuild("$PROJECT_DIR$/pom.xml");
        System.setProperty(BUILD_TOOL_OPTION, "Box");

        final Result result = measure();

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertEquals(1, box.linked.size());
    }

    // Importing another build into the project would pass without measuring the one that .idea says
    public void testAMavenBuildLinkedInAnotherDirectoryIsAConfiguration() throws IOException {
        final BuildTool box = register(new BuildTool("Box", BUILD_FILE)).getFirst();
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");
        linkMavenBuild("$PROJECT_DIR$/backend/pom.xml");

        assertNoSourceRoots(measure(), "The command imported no build");
        assertEquals(List.of(), box.linked);
    }

    // The settings of Maven that the IDE writes there without any build
    public void testAMiscFileWithoutMavenBuildsIsNoConfiguration() throws IOException {
        final BuildTool box = register(new BuildTool("Box", BUILD_FILE)).getFirst();
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");
        linkMavenBuild();

        final Result result = measure();

        assertEquals(result.toString(), ExitCode.OK, result.exitCode());
        assertEquals(1, box.linked.size());
    }

    // Linked without importing it, it would be told as a build without sources
    public void testTheBuildOfAToolThatTheCommandCannotImportIsNotLinked() throws IOException {
        final BuildTool box = new BuildTool("Box", BUILD_FILE);
        maskTools(box);
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");

        assertNoSourceRoots(measure(), "The command imported no build");
        assertEquals(List.of(), box.linked);
    }

    public void testABuildWithoutSourcesIsToldApart() throws IOException {
        register(new BuildTool("Box", BUILD_FILE) {
            @Override
            void load(@NotNull Project project) {
            }
        });
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");

        assertNoSourceRoots(measure(), "Its Box build is imported");
    }

    // Also a failure of a class that Java would have to declare
    public void testABuildThatCannotBeLinkedIsAFailedImport() throws IOException {
        register(new BuildTool("Box", BUILD_FILE) {
            @Override
            public Object linkAndLoadProjectAsync(@NotNull Project project, @NotNull String externalProjectPath,
                                                  @NotNull Continuation<? super Unit> continuation) {
                throw BuildTool.<RuntimeException>unchecked(new IOException("the box is locked"));
            }
        });
        onlyTheBaselineInIdea(3);
        Files.writeString(project.resolve(BUILD_FILE), "");

        final Result result = measure();

        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains("The Box build "
                + FileUtil.toSystemIndependentName(project.toString())
                + " could not be imported: the box is locked"));
    }

    // One that .idea links in a subdirectory is not linked in the project directory either
    public void testABuildLinkedInAnotherDirectoryCounts() {
        final LinkedBuilds settings = new LinkedBuilds(getProject());
        maskTools(new BuildTool("Box", BUILD_FILE));
        addManager(new ProjectSystemId("CRATE", "Crate"), project -> settings);
        assertEquals(Set.of(), HeadlessProject.linkedBuildTools(getProject()));

        final LinkedBuild backend = new LinkedBuild();
        backend.setExternalProjectPath(project.resolve("backend").toString());
        settings.setLinkedProjectsSettings(List.of(backend));

        assertEquals(Set.of("Crate"), HeadlessProject.linkedBuildTools(getProject()));
    }

    private void assertSourceRootsMissing(Result result) {
        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains("such as " + project.resolve("generated") + ", are not on disk"));
    }

    private static void assertNoSourceRoots(Result result, String detail) {
        assertEquals(result.toString(), ExitCode.ERROR, result.exitCode());
        assertTrue(result.err(), result.err().contains("has no source roots, so "));
        assertTrue(result.err(), result.err().contains(detail));
    }

    private Result measure(String... options) {
        final List<String> arguments = new ArrayList<>(List.of(project.toString(), "--profile",
                MetricsCommandTest.SAMPLE.resolve("gate-profile.xml").toAbsolutePath().toString(),
                "--fail-on-warnings"));
        arguments.addAll(List.of(options));
        return command(arguments.toArray(String[]::new));
    }

    // As Git leaves it: .idea with the baseline alone, which accepts Branchy.grade up to a value, and no module file
    private void onlyTheBaselineInIdea(int accepted) throws IOException {
        FileUtil.delete(project.resolve(".idea").toFile());
        Files.deleteIfExists(project.resolve("app/app.iml"));
        Files.deleteIfExists(project.resolve("core/core.iml"));
        Files.createDirectories(project.resolve(".idea"));
        Files.writeString(project.resolve(".idea/stau-metro-baseline.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                    <accepted element="%s" metric="method.cc" value="%d" />
                  </component>
                </project>
                """.formatted(GRADE, accepted));
    }

    // A module over the whole directory, with the given source folder
    private void storeModule(String sourceFolder) throws IOException {
        Files.writeString(project.resolve(".idea/modules.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="ProjectModuleManager">
                    <modules>
                      <module fileurl="file://$PROJECT_DIR$/.idea/sample.iml" filepath="$PROJECT_DIR$/.idea/sample.iml" />
                    </modules>
                  </component>
                </project>
                """);
        Files.writeString(project.resolve(".idea/sample.iml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <module type="JAVA_MODULE" version="4">
                  <component name="NewModuleRootManager" inherit-compiler-output="true">
                    <exclude-output />
                    <content url="file://$MODULE_DIR$">%s</content>
                    <orderEntry type="inheritedJdk" />
                    <orderEntry type="sourceFolder" forTests="false" />
                  </component>
                </module>
                """.formatted(sourceFolder));
    }

    // As the IDE stores the Maven builds linked to a project
    private void linkMavenBuild(String... files) throws IOException {
        Files.writeString(project.resolve(".idea/misc.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="MavenProjectsManager">
                    <option name="originalFiles">
                      <list>%s</list>
                    </option>
                  </component>
                </project>
                """.formatted(Stream.of(files).map("<option value=\"%s\" />"::formatted)
                .collect(Collectors.joining())));
    }

    // The only build tools of the IDE, whose builds the command can import
    private List<BuildTool> register(BuildTool... tools) {
        maskTools(tools);
        Stream.of(tools).forEach(tool -> addManager(tool.system, LinkedBuilds::new));
        return List.of(tools);
    }

    private void maskTools(BuildTool... tools) {
        ExtensionTestUtil.maskExtensions(ExternalSystemUnlinkedProjectAware.Companion.getEP_NAME(), List.of(tools),
                getTestRootDisposable());
    }

    // The external system of a build tool, with the builds it has linked to each project. Next to those of the IDE: the
    // startup activities of its Gradle support fail without their own
    private void addManager(ProjectSystemId system, Function<Project, LinkedBuilds> settings) {
        final Function<Project, LocalSettings> local = project -> new LocalSettings(system, project);
        final ExternalSystemManager<?, ?, ?, ?, ?> manager = (ExternalSystemManager<?, ?, ?, ?, ?>)
                Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ExternalSystemManager.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "getSystemId" -> system;
                            case "getSettingsProvider" -> settings;
                            case "getLocalSettingsProvider" -> local;
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            case "toString" -> "the manager of " + system;
                            default -> throw new UnsupportedOperationException(method.getName());
                        });
        ExternalSystemManager.EP_NAME.getPoint().registerExtension(manager, getTestRootDisposable());
    }

    // Takes the files of a name as its builds. Linking one imports it: every src directory becomes a source root
    private static class BuildTool implements ExternalSystemUnlinkedProjectAware {

        private final ProjectSystemId system;
        private final String buildFile;
        final List<String> linked = new ArrayList<>();
        private @Nullable Project project;

        BuildTool(String name, String buildFile) {
            system = new ProjectSystemId(name.toUpperCase(Locale.ROOT), name);
            this.buildFile = buildFile;
        }

        @Override
        public @NotNull ProjectSystemId getSystemId() {
            return system;
        }

        @Override
        public boolean isBuildFile(@NotNull Project project, @NotNull VirtualFile file) {
            return file.getName().equals(buildFile);
        }

        @Override
        public boolean isLinkedProject(@NotNull Project project, @NotNull String externalProjectPath) {
            return project.equals(this.project);
        }

        @Override
        public Object linkAndLoadProjectAsync(@NotNull Project project, @NotNull String externalProjectPath,
                                              @NotNull Continuation<? super Unit> continuation) {
            this.project = project;
            linked.add(externalProjectPath);
            load(project);
            return Unit.INSTANCE;
        }

        void load(@NotNull Project project) {
            final Module module = ModuleManager.getInstance(project).getModules()[0];
            final VirtualFile root = ModuleRootManager.getInstance(module).getContentRoots()[0];
            ModuleRootModificationUtil.updateModel(module, model -> Stream.of("app/src", "core/src")
                    .forEach(source -> model.getContentEntries()[0]
                            .addSourceFolder(VfsUtilCore.pathToUrl(root.getPath() + "/" + source), false)));
        }

        @Override
        public Object unlinkProject(@NotNull Project project, @NotNull String externalProjectPath,
                                    @NotNull Continuation<? super Unit> continuation) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void subscribe(@NotNull Project project, @NotNull ExternalSystemProjectLinkListener listener,
                              @NotNull Disposable parentDisposable) {
        }

        // A checked exception thrown as Kotlin throws it, without declaring it
        @SuppressWarnings("unchecked")
        static <T extends Throwable> T unchecked(Throwable failure) throws T {
            throw (T) failure;
        }
    }

    // The builds that an external system has linked to a project, as .idea/gradle.xml has them for Gradle
    private static class LinkedBuilds extends AbstractExternalSystemSettings<LinkedBuilds, LinkedBuild, Listener> {

        LinkedBuilds(Project project) {
            super(Topic.create("the builds of a test", Listener.class), project);
        }

        @Override
        public void subscribe(@NotNull ExternalSystemSettingsListener<LinkedBuild> listener,
                              @NotNull Disposable parentDisposable) {
        }

        @Override
        protected void copyExtraSettingsFrom(@NotNull LinkedBuilds settings) {
        }

        @Override
        protected void checkSettings(@NotNull LinkedBuild old, @NotNull LinkedBuild current) {
        }
    }

    // Asked for when a project opens
    private static class LocalSettings
            extends AbstractExternalSystemLocalSettings<AbstractExternalSystemLocalSettings.State> {

        LocalSettings(ProjectSystemId system, Project project) {
            super(system, project, new State());
        }
    }

    private static class LinkedBuild extends ExternalProjectSettings {

        @Override
        public @NotNull ExternalProjectSettings clone() {
            final LinkedBuild copy = new LinkedBuild();
            copyTo(copy);
            return copy;
        }
    }

    private interface Listener extends ExternalSystemSettingsListener<LinkedBuild> {
    }
}
