package stau.metro.cli;

import com.intellij.analysis.AnalysisScope;
import com.intellij.ide.CommandLineInspectionProgressReporter;
import com.intellij.ide.CommandLineInspectionProjectConfigurator;
import com.intellij.ide.environment.EnvironmentKey;
import com.intellij.ide.environment.EnvironmentService;
import com.intellij.ide.impl.ProjectUtil;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.externalSystem.ExternalSystemManager;
import com.intellij.openapi.externalSystem.autolink.ExternalSystemUnlinkedProjectAware;
import com.intellij.openapi.externalSystem.importing.ImportSpecBuilder;
import com.intellij.openapi.externalSystem.model.ExternalProjectInfo;
import com.intellij.openapi.externalSystem.model.ProjectSystemId;
import com.intellij.openapi.externalSystem.service.execution.ProgressExecutionMode;
import com.intellij.openapi.externalSystem.service.project.ProjectDataManager;
import com.intellij.openapi.externalSystem.settings.AbstractExternalSystemSettings;
import com.intellij.openapi.externalSystem.settings.ExternalProjectSettings;
import com.intellij.openapi.externalSystem.util.ExternalSystemApiUtil;
import com.intellij.openapi.externalSystem.util.ExternalSystemUtil;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.progress.CoroutinesKt;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.startup.StartupManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.openapi.util.registry.Registry;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileVisitor;
import com.intellij.openapi.vfs.newvfs.ManagingFS;
import com.intellij.platform.backend.observation.Observation;
import com.intellij.util.TimeoutUtil;
import kotlin.Unit;
import org.jdom.Element;
import org.jdom.JDOMException;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.ExcludedCode;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/// Opens a project for the headless command and gets it ready to measure, as the inspector of the platform
/// (`idea.sh inspect`) does: the directory is refreshed from disk, the [CommandLineInspectionProjectConfigurator]s that
/// apply to it prepare the environment, the project is opened (or imported, when it has no `.idea`: a Gradle or Maven
/// build is linked), the command waits for its startup activities and for the activities that configure the project
/// ([Observation#awaitConfiguration]), the configurators configure it (Maven imports its build, and so does Gradle when
/// the link was read from `.idea`), the command waits again for those activities, links the build of a project whose
/// `.idea` says nothing of any build nor of any source root, or the one chosen on the command line ([#unlinkedBuild]),
/// imports the builds still linked but not imported (Gradle in a fresh checkout), or whose modules are gone, and waits
/// for them, and then for the events all of them left in the EDT and for indexing to end. The command does all of that,
/// from the reading of the directory on, within a time limit ([StartupTimeout]).
///
/// To be called outside the EDT and outside any read action, under a progress indicator.
final class HeadlessProject {

    private static final Logger LOG = Logger.getInstance(HeadlessProject.class);

    // The verbosity of the messages of the configurators that are printed: the inspector's default
    private static final int VERBOSITY = 1;
    // How often the end of the startup activities, of an import or of the events left in the EDT is checked
    private static final long POLL_MS = 100;
    // How long the command waits for the project to close
    private static final Duration CLOSE_LIMIT = Duration.ofSeconds(60);
    // The directories whose children are never loaded, wherever they are: version control metadata, the Gradle cache
    // of a build and the packages of Node.js, which hold no sources to measure
    private static final Set<String> NOT_LOADED = Set.of(".git", ".gradle", "node_modules");
    // The extensions of the code that is measured only under a source root: a Kotlin script needs none
    private static final @NonNls Set<String> CODE_EXTENSIONS = Set.of("java", "kt");
    // The key of the IDE that chooses the build tool of a directory with builds of several, as the JVM option
    // -Dproject.open.type=Gradle does. Its own constant is internal
    private static final EnvironmentKey BUILD_TOOL = EnvironmentKey.create("project.open.type");

    // The key of the registry of the IDE that lets the opening of a project skip the scan of all its files
    static final @NonNls String SKIPS_FULL_SCAN = "full.scanning.on.startup.can.be.skipped";

    private HeadlessProject() {
    }

    /// @param directory the project directory, absolute
    /// @param log       where the messages of the configurators go
    /// @param timeLimit how long the command waits at most for the project, from the reading of the directory to the end
    ///                  of indexing
    /// @throws CommandException if the directory cannot be found, the project does not open, or it is not ready
    ///                          within the time limit
    static @NotNull Project open(@NotNull Path directory, @NotNull PrintStream log,
                                 @NotNull ProgressIndicator indicator, @NotNull Duration timeLimit) {
        final StartupTimeout timeout = new StartupTimeout(timeLimit, indicator, log);
        final Disposable opening = Disposer.newDisposable("Stau Metro: opening of a project");
        try {
            scanAllFiles(opening);
            return timeout.run(() -> openAndWait(directory, log, indicator, timeout));
        } finally {
            Disposer.dispose(opening);
        }
    }

    /// Makes the IDE scan all the files of the projects that it opens before the end of the disposable, to index those
    /// that changed. With the directories of an earlier start, it scans only the files that it was told changed, and it
    /// is not told of those of a directory created since: the refresh finds the directory before the project opens,
    /// when it is of no project. They would be measured without being in the indexes, so nothing else would find their
    /// classes, their subclasses or their calls.
    static void scanAllFiles(@NotNull Disposable opening) {
        Registry.get(SKIPS_FULL_SCAN).setValue(false, opening);
    }

    private static @NotNull Project openAndWait(@NotNull Path directory, @NotNull PrintStream log,
                                                @NotNull ProgressIndicator indicator,
                                                @NotNull StartupTimeout timeout) {
        timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.reading"));
        final VirtualFile root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory);
        if (root == null) {
            throw new CommandException(MetroBundle.message("cli.error.not-a-directory", directory));
        }
        // The checkout as it is on disk now, not as the file caches of an earlier start of the IDE saw it. Marking
        // dirty reaches only the directories already loaded, so the tree is loaded first: a directory left out
        // would keep the children it had when the IDE last saw it, and a file created since would not be measured
        loadTree(root);
        VfsUtil.markDirtyAndRefresh(false, true, true, root);
        final List<CommandLineInspectionProjectConfigurator> configurators =
                CommandLineInspectionProjectConfigurator.EP_NAME.getExtensionList();
        final Context context = new Context(directory, indicator, new Reporter(log));
        for (CommandLineInspectionProjectConfigurator configurator : configurators) {
            if (configurator.isApplicable(context)) {
                configurator.configureEnvironment(context);
            }
        }
        timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.opening"));
        // In a frame of its own: the command never closes a project it did not open
        final Project project = ProjectUtil.openOrImport(directory, null, true);
        if (project == null) {
            throw new CommandException(MetroBundle.message("cli.error.open-failed", directory,
                    HeadlessRun.logFile()));
        }
        try {
            log.println(MetroBundle.message("cli.progress.waiting"));
            // As in the inspector, the configurators get a project whose startup activities have run, those they
            // started in the background too
            timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.startup"));
            awaitStartupActivities(project);
            timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.configuration"));
            awaitConfiguration(project);
            timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.edt"));
            flushEdt();
            timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.configuration"));
            for (CommandLineInspectionProjectConfigurator configurator : configurators) {
                configurator.preConfigureProject(project, context);
            }
            for (CommandLineInspectionProjectConfigurator configurator : configurators) {
                if (configurator.isApplicable(context)) {
                    configurator.configureProject(project, context);
                }
            }
            // The activities that still configure the project, an import among them; then the build left unlinked, the
            // builds left unimported, what all of them left for the EDT, and the indexing
            awaitConfiguration(project);
            final ExternalSystemUnlinkedProjectAware unlinked = unlinkedBuild(project, root);
            if (unlinked != null) {
                linkBuild(project, root, unlinked, timeout);
                timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.configuration"));
                awaitConfiguration(project);
            }
            if (importLinkedBuilds(project, log, timeout)) {
                timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.configuration"));
                awaitConfiguration(project);
            }
            timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.edt"));
            flushEdt();
            timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.indexing"));
            DumbService.getInstance(project).waitForSmartMode();
            // Here, so that a limit that passed just now still closes the project
            timeout.disarm();
            return project;
        } catch (RuntimeException | Error e) {
            // A failure of its own is the one reported, not the limit passing while the project closes
            timeout.stop();
            // Also when the command was cancelled, by its time limit among others
            close(project);
            throw e;
        }
    }

    // Loads the children of the directories under the root that the file caches of an earlier start of the IDE know,
    // so that marking them dirty reaches them (isSkipped tells the others). Which directories the project excludes is
    // not known yet: it is not open. The output directories of Gradle and Maven (build, target) are walked too: the
    // generated sources in them (build/generated, target/generated-sources) are source roots
    static void loadTree(@NotNull VirtualFile root) {
        VfsUtilCore.visitChildrenRecursively(root, new VirtualFileVisitor<Void>() {
            @Override
            public boolean visitFile(@NotNull VirtualFile file) {
                ProgressManager.checkCanceled();
                return !file.isDirectory() || file.equals(root) || !isSkipped(file);
            }
        });
    }

    /// Whether the children of the directory are not loaded before the project opens: those of version control
    /// metadata, of the Gradle cache (`.gradle`) and of the packages of Node.js (`node_modules`), and those that the
    /// file caches never had. What the caches never had is read from disk when it is first needed, so it cannot be
    /// out of date; what they had is kept as it was until it is refreshed, and only a loaded directory is.
    static boolean isSkipped(@NotNull VirtualFile directory) {
        return NOT_LOADED.contains(directory.getName()) || !ManagingFS.getInstance().wereChildrenAccessed(directory);
    }

    // The future the inspector waits on is internal to the platform; the public flag it completes with is polled
    private static void awaitStartupActivities(@NotNull Project project) {
        await(StartupManager.getInstance(project)::postStartupActivityPassed);
    }

    /// Waits until the condition holds, checking it now and then, as long as the command is not cancelled.
    static void await(@NotNull BooleanSupplier condition) {
        while (!condition.getAsBoolean()) {
            ProgressManager.checkCanceled();
            TimeoutUtil.sleep(POLL_MS);
        }
    }

    // Waits for the future as long as the command is not cancelled
    private static void await(@NotNull Future<?> future) throws ExecutionException {
        while (true) {
            ProgressManager.checkCanceled();
            try {
                future.get(POLL_MS, TimeUnit.MILLISECONDS);
                return;
            } catch (TimeoutException e) {
                // Not yet
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ProcessCanceledException(e);
            }
        }
    }

    /// The build tool of the build that the project directory has and the project knows nothing of; `null` if there is
    /// none, or if there are several and nobody chose one.
    ///
    /// That is a checkout whose `.idea` has only files such as those of Stau Metro. The project is then opened, not
    /// imported; the startup activity of the IDE that would link its build is turned off by the configurators; and the
    /// configurator of Gradle links it only if the directory has a `build.gradle` or a `build.gradle.kts`, not with the
    /// settings file alone.
    ///
    /// A project that was configured another way is left as it is: one with a build linked, wherever that build is, or
    /// with a module that declares a source root, even one that is not on disk. The module that the IDE makes for a
    /// directory without any, and stores in `.idea`, declares none.
    ///
    /// The build tool chosen on the command line ([#BUILD_TOOL]) goes before all that, as in the IDE, which links a
    /// `build.gradle` to a project that has other builds or modules. It leaves out the builds of the other tools too.
    ///
    /// Only a tool whose builds [#importLinkedBuilds] imports: linking alone gives no source roots. Maven is not one,
    /// and its own configurator imports the `pom.xml` of the directory, unless another tool was chosen.
    static @Nullable ExternalSystemUnlinkedProjectAware unlinkedBuild(@NotNull Project project,
                                                                      @NotNull VirtualFile root) {
        final String chosen = chosenBuildTool();
        final Set<String> linked = linkedBuildTools(project);
        if (chosen.isEmpty() ? declaresSourceRoots(project) || !linked.isEmpty() || linksMavenBuild(root)
                : linked.contains(chosen)) {
            return null;
        }
        final List<ExternalSystemUnlinkedProjectAware> tools = ReadAction.computeBlocking(() -> {
            final VirtualFile[] files = root.getChildren();
            return ExternalSystemUnlinkedProjectAware.Companion.getEP_NAME().getExtensionList().stream()
                    .filter(tool -> Arrays.stream(files)
                            .anyMatch(file -> !file.isDirectory() && tool.isBuildFile(project, file)))
                    .filter(tool -> chosen.isEmpty() || chosen.equals(tool.getSystemId().getReadableName()))
                    .toList();
        });
        return tools.size() == 1 && ExternalSystemApiUtil.getManager(tools.getFirst().getSystemId()) != null
                ? tools.getFirst() : null;
    }

    // The build tool that the command line, or the configuration file of the environment of the IDE, chooses, by the
    // name the IDE gives it; empty if none does
    private static @NotNull String chosenBuildTool() {
        final EnvironmentService environment = ApplicationManager.getApplication().getService(EnvironmentService.class);
        return CoroutinesKt.<String>runBlockingCancellable((scope, continuation) ->
                environment.getEnvironmentValue(BUILD_TOOL, "", continuation));
    }

    /// Whether `.idea` links a Maven build, in the project directory or in another one. The Maven support of the IDE
    /// tells only whether the build of a given directory is linked ([#linkedBuildTools]), and nothing when its plugin
    /// is disabled, so it is read from the file where that support keeps it.
    static boolean linksMavenBuild(@NotNull VirtualFile root) {
        final Path file = root.toNioPath().resolve(Project.DIRECTORY_STORE_FOLDER).resolve("misc.xml");
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try {
            for (Element component : JDOMUtil.load(file).getChildren("component")) {
                if ("MavenProjectsManager".equals(component.getAttributeValue("name"))) {
                    return component.getChildren("option").stream()
                            .filter(option -> "originalFiles".equals(option.getAttributeValue("name")))
                            .map(option -> option.getChild("list"))
                            .anyMatch(files -> files != null && !files.getChildren("option").isEmpty());
                }
            }
        } catch (IOException | JDOMException e) {
            // The IDE does not follow it either
            LOG.warn("The Maven builds that " + file + " links cannot be read", e);
        }
        return false;
    }

    /// Whether some module of the project declares a source root, on disk or not.
    static boolean declaresSourceRoots(@NotNull Project project) {
        return !sourceRootUrls(project).isEmpty();
    }

    /// The URLs of the source roots that the modules of the project declare, on disk or not.
    static @NotNull List<String> sourceRootUrls(@NotNull Project project) {
        return ReadAction.computeBlocking(() -> Arrays.stream(ModuleManager.getInstance(project).getModules())
                .flatMap(module -> Arrays.stream(ModuleRootManager.getInstance(module).getSourceRootUrls()))
                .toList());
    }

    /// Whether some source root of the project is on disk: without any there is no code to measure but scripts.
    static boolean hasSourceRoots(@NotNull Project project) {
        return ReadAction.computeBlocking(() -> Arrays.stream(ModuleManager.getInstance(project).getModules())
                .anyMatch(module -> ModuleRootManager.getInstance(module).getSourceRoots().length > 0));
    }

    /// A Java or Kotlin file of the scope that only a source root would get measured: any but the scripts, by its
    /// extension, so that it is found with the Kotlin plugin disabled too; not one that the project excludes from the
    /// metrics ([ExcludedCode]). `null` if there is none. A project without a build does not exclude the directories
    /// of [#NOT_LOADED], where Gradle and Node.js keep files of others.
    ///
    /// @param root the project directory
    static @Nullable VirtualFile codeIn(@NotNull AnalysisScope scope, @NotNull VirtualFile root) {
        final AtomicReference<VirtualFile> code = new AtomicReference<>();
        scope.accept((VirtualFile file) -> {
            ProgressManager.checkCanceled();
            final String extension = file.getExtension();
            if (!file.isDirectory() && extension != null && CODE_EXTENSIONS.contains(extension)
                    && !isInNotLoaded(file, root) && !ExcludedCode.contains(scope.getProject(), file)) {
                code.set(file);
            }
            return code.get() == null;
        });
        return code.get();
    }

    private static boolean isInNotLoaded(@NotNull VirtualFile file, @NotNull VirtualFile root) {
        for (VirtualFile parent = file.getParent(); parent != null && !parent.equals(root);
             parent = parent.getParent()) {
            if (NOT_LOADED.contains(parent.getName())) {
                return true;
            }
        }
        return false;
    }

    /// The names of the build tools with a build linked to the project, sorted.
    static @NotNull Set<String> linkedBuildTools(@NotNull Project project) {
        final Set<String> names = new TreeSet<>();
        for (ExternalSystemManager<?, ?, ?, ?, ?> manager : ExternalSystemManager.EP_NAME.getExtensionList()) {
            final ProjectSystemId system = manager.getSystemId();
            if (!ExternalSystemApiUtil.getSettings(project, system).getLinkedProjectsSettings().isEmpty()) {
                names.add(system.getReadableName());
            }
        }
        // Maven is not one of those systems, and only tells whether the build of a directory is linked: linksMavenBuild
        // tells of the others
        final String path = project.getBasePath();
        for (ExternalSystemUnlinkedProjectAware tool :
                ExternalSystemUnlinkedProjectAware.Companion.getEP_NAME().getExtensionList()) {
            if (path != null && tool.isLinkedProject(project, path)) {
                names.add(tool.getSystemId().getReadableName());
            }
        }
        return names;
    }

    // Links the build of the project directory. With the import turned off by the configurators, Gradle only links it,
    // and importLinkedBuilds imports it
    private static void linkBuild(@NotNull Project project, @NotNull VirtualFile root,
                                  @NotNull ExternalSystemUnlinkedProjectAware tool, @NotNull StartupTimeout timeout) {
        final ProjectSystemId system = tool.getSystemId();
        final String path = root.getPath();
        timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.import", system.getReadableName(), path));
        try {
            CoroutinesKt.<Unit>runBlockingCancellable((scope, continuation) ->
                    tool.linkAndLoadProjectAsync(project, path, continuation));
        } catch (CancellationException e) {
            throw e;
        } catch (Exception e) {
            throw importFailed(system, path, new ExecutionException(e));
        }
    }

    // A build of the external system API (Gradle among them) that is linked to the project but was never imported is
    // imported here, and the command waits for it. That is a fresh checkout: opening it links its build with the
    // import turned off by the configurators, which then only import a build whose link the project read from `.idea`.
    // So is one imported before whose result the project lost ([#isToImport]). Returns whether any build was imported.
    private static boolean importLinkedBuilds(@NotNull Project project, @NotNull PrintStream log,
                                              @NotNull StartupTimeout timeout) {
        boolean imported = false;
        // Asked before the first import, which gives source roots to the project but not those of the other builds
        final boolean hasModel = declaresSourceRoots(project);
        for (ExternalSystemManager<?, ?, ?, ?, ?> manager : ExternalSystemManager.EP_NAME.getExtensionList()) {
            final ProjectSystemId system = manager.getSystemId();
            final AbstractExternalSystemSettings<?, ?, ?> settings = ExternalSystemApiUtil.getSettings(project, system);
            for (ExternalProjectSettings linked : settings.getLinkedProjectsSettings()) {
                final String path = linked.getExternalProjectPath();
                final ExternalProjectInfo data =
                        ProjectDataManager.getInstance().getExternalProjectData(project, system, path);
                if (isToImport(data, hasModel)) {
                    timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.import", system.getReadableName(),
                            path));
                    importBuild(project, system, path, log);
                    imported = true;
                }
            }
        }
        return imported;
    }

    /// Whether a linked build has to be imported: it never was, or the project declares no source root although the IDE
    /// has the data of an import. Those data are in the system directory of the IDE, and the modules that the import
    /// made went away with `.idea`: a clean checkout, in the same directory, on a machine that keeps the directories of
    /// the IDE from one run to the next.
    ///
    /// @param data     what the IDE keeps of the last import of the build, `null` if nothing
    /// @param hasModel whether some module of the project declares a source root
    static boolean isToImport(@Nullable ExternalProjectInfo data, boolean hasModel) {
        return !hasModel || data == null || data.getExternalProjectStructure() == null;
    }

    private static void importBuild(@NotNull Project project, @NotNull ProjectSystemId system, @NotNull String path,
                                    @NotNull PrintStream log) {
        log.println(MetroBundle.message("cli.progress.importing", system.getReadableName(), path));
        final CompletableFuture<Void> done = new CompletableFuture<>();
        ExternalSystemUtil.refreshProject(path, new ImportSpecBuilder(project, system)
                .use(ProgressExecutionMode.IN_BACKGROUND_ASYNC)
                .withCallback(done));
        try {
            await(done);
        } catch (ExecutionException e) {
            throw importFailed(system, path, e);
        }
    }

    private static @NotNull CommandException importFailed(@NotNull ProjectSystemId system, @NotNull String path,
                                                          @NotNull ExecutionException e) {
        return new CommandException(MetroBundle.message("cli.error.import-failed", system.getReadableName(), path,
                reason(e)), e);
    }

    /// Why an import failed: the message of the cause if it has one, else that of the exception, else the class of
    /// the cause (or of the exception, without a cause).
    static @NotNull String reason(@NotNull ExecutionException e) {
        final Throwable cause = e.getCause();
        if (cause != null && cause.getMessage() != null) {
            return cause.getMessage();
        }
        if (e.getMessage() != null) {
            return e.getMessage();
        }
        return (cause != null ? cause : e).getClass().getSimpleName();
    }

    // What is queued for the EDT so far runs before the command goes on. Waited for as a future, not with
    // invokeAndWait, so that an EDT that does not get to it does not hold the command past its time limit
    private static void flushEdt() {
        final CompletableFuture<Void> done = new CompletableFuture<>();
        ApplicationManager.getApplication().invokeLater(() -> done.complete(null), ModalityState.nonModal());
        try {
            await(done);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    // Observation.awaitConfiguration is a suspending function: it is run blocking, under the indicator of the command.
    // Its messages (what is still awaited) only go to the log, as the inspector does in a headless IDE.
    private static void awaitConfiguration(@NotNull Project project) {
        CoroutinesKt.<Boolean>runBlockingCancellable((scope, continuation) ->
                Observation.INSTANCE.awaitConfiguration(project, message -> {
                    LOG.debug(message);
                    return Unit.INSTANCE;
                }, continuation));
    }

    /// Closes the project, in the EDT, after the run or after the opening failed, cancelled or not. A project already
    /// closed is left alone. Never throws nor waits for long, and only logs a project that does not close: the EDT may
    /// be what does not respond, and the command still has to end with its message and exit code. What it writes is
    /// saved before: the outputs, and the acceptances of `--update-baseline` ([BaselineUpdate#apply]).
    static void close(@NotNull Project project) {
        close(project, CLOSE_LIMIT);
    }

    /// @param limit how long to wait at most for the project to close
    static void close(@NotNull Project project, @NotNull Duration limit) {
        final CompletableFuture<Void> closed = new CompletableFuture<>();
        ApplicationManager.getApplication().invokeLater(() -> {
            try {
                if (!project.isDisposed()) {
                    ProjectManager.getInstance().closeAndDispose(project);
                }
                closed.complete(null);
            } catch (Throwable t) {
                closed.completeExceptionally(t);
            }
        }, ModalityState.nonModal());
        try {
            closed.get(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            LOG.warn("The project " + project.getName() + " did not close in " + limit.toSeconds() + " s");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            LOG.warn("The project " + project.getName() + " could not be closed", e.getCause());
        }
    }

    // What the configurators see of the command: the project directory, every file of it, and where to report
    private record Context(@NotNull Path projectPath, @NotNull ProgressIndicator progressIndicator,
                           @NotNull CommandLineInspectionProgressReporter logger)
            implements CommandLineInspectionProjectConfigurator.ConfiguratorContext {

        @Override
        public @NotNull CommandLineInspectionProgressReporter getLogger() {
            return logger;
        }

        @Override
        public @NotNull ProgressIndicator getProgressIndicator() {
            return progressIndicator;
        }

        @Override
        public @NotNull Path getProjectPath() {
            return projectPath;
        }

        @Override
        public @NotNull Predicate<Path> getFilesFilter() {
            return path -> true;
        }
    }

    // The messages of the configurators, on the log of the command: errors always, the rest up to the default verbosity
    private record Reporter(@NotNull PrintStream log) implements CommandLineInspectionProgressReporter {

        @Override
        public void reportError(String message) {
            log.println(message);
        }

        @Override
        public void reportMessage(int minVerboseLevel, String message) {
            if (minVerboseLevel <= VERBOSITY) {
                log.println(message);
            }
        }
    }
}
