package stau.metro.cli;

import com.intellij.ide.CommandLineInspectionProgressReporter;
import com.intellij.ide.CommandLineInspectionProjectConfigurator;
import com.intellij.ide.impl.ProjectUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.externalSystem.ExternalSystemManager;
import com.intellij.openapi.externalSystem.importing.ImportSpecBuilder;
import com.intellij.openapi.externalSystem.model.ExternalProjectInfo;
import com.intellij.openapi.externalSystem.model.ProjectSystemId;
import com.intellij.openapi.externalSystem.service.execution.ProgressExecutionMode;
import com.intellij.openapi.externalSystem.service.project.ProjectDataManager;
import com.intellij.openapi.externalSystem.settings.AbstractExternalSystemSettings;
import com.intellij.openapi.externalSystem.settings.ExternalProjectSettings;
import com.intellij.openapi.externalSystem.util.ExternalSystemApiUtil;
import com.intellij.openapi.externalSystem.util.ExternalSystemUtil;
import com.intellij.openapi.progress.CoroutinesKt;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.startup.StartupManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileVisitor;
import com.intellij.openapi.vfs.newvfs.ManagingFS;
import com.intellij.platform.backend.observation.Observation;
import com.intellij.util.TimeoutUtil;
import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/// Opens a project for the headless command and gets it ready to measure, as the inspector of the platform
/// (`idea.sh inspect`) does: the directory is refreshed from disk, the [CommandLineInspectionProjectConfigurator]s that
/// apply to it prepare the environment, the project is opened (or imported, when it has no `.idea`: a Gradle or Maven
/// build is linked), the command waits for its startup activities and for the activities that configure the project
/// ([Observation#awaitConfiguration]), the configurators configure it (Maven imports its build, and so does Gradle when
/// the link was read from `.idea`), the command waits again for those activities, imports the builds still linked but
/// not imported (Gradle in a fresh checkout) and waits for them, and then for the events all of them left in the EDT
/// and for indexing to end. The command does all of that, from the reading of the directory on, within a time limit
/// ([StartupTimeout]).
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
        return timeout.run(() -> openAndWait(directory, log, indicator, timeout));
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
            throw new CommandException(MetroBundle.message("cli.error.open-failed", directory));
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
            // The activities that still configure the project, an import among them; then the builds left unimported,
            // what all of them left for the EDT, and the indexing
            awaitConfiguration(project);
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

    // A build of the external system API (Gradle among them) that is linked to the project but was never imported is
    // imported here, and the command waits for it. That is a fresh checkout: opening it links its build with the
    // import turned off by the configurators, which then only import a build whose link the project read from `.idea`.
    // Returns whether any build was imported.
    private static boolean importLinkedBuilds(@NotNull Project project, @NotNull PrintStream log,
                                              @NotNull StartupTimeout timeout) {
        boolean imported = false;
        for (ExternalSystemManager<?, ?, ?, ?, ?> manager : ExternalSystemManager.EP_NAME.getExtensionList()) {
            final ProjectSystemId system = manager.getSystemId();
            final AbstractExternalSystemSettings<?, ?, ?> settings = ExternalSystemApiUtil.getSettings(project, system);
            for (ExternalProjectSettings linked : settings.getLinkedProjectsSettings()) {
                final String path = linked.getExternalProjectPath();
                final ExternalProjectInfo data =
                        ProjectDataManager.getInstance().getExternalProjectData(project, system, path);
                if (data == null || data.getExternalProjectStructure() == null) {
                    timeout.awaiting(MetroBundle.message("cli.timeout.awaiting.import", system.getReadableName(),
                            path));
                    importBuild(project, system, path, log);
                    imported = true;
                }
            }
        }
        return imported;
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
            throw new CommandException(MetroBundle.message("cli.error.import-failed", system.getReadableName(),
                    path, reason(e)));
        }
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
