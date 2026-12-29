package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.util.messages.MessageBusConnection;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.dependency.DependencyCouplings;
import stau.metro.metrics.dependency.DependencyCycles;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.scope.ChangedFilesException;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeKey;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.RunSettings;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/// Calculates the metrics of a profile over a scope in a cancellable background task and files the values in a
/// [MetricsRun]. Whoever needs the outcome subclasses it and overrides [#onFinish], [#onCancel] and [#onEnd].
///
/// **A run**, in the thread of the task, with the progress indicator of the task:
///
/// 1. The scope is traversed, once: its files are listed ([TraversedFiles#list]), which commits the documents, and
///    the list is kept in the [RunContext] for the rest of the run, so the inputs that need the files reuse it.
/// 2. For each enabled metric, in the order of the profile: its [MetricPass] is created and the inputs the metric
///    declares ([Metric#getInputs]) are computed ([MetricPass#prepare]). This is done outside any read action, so
///    an input may wait for indexing. A metric that fails here is left out.
/// 3. Each pass begins ([MetricPass#begin]) in its own smart-mode read action, which waits for indexing. A metric
///    that fails here is left out too. The metrics that began are the ones the run calculated
///    ([MetricsRun#getCalculatedMetrics]); if there are none, the run ends here.
/// 4. For each listed file, every pass processes it ([MetricPass#processFile]) in a smart-mode read action, once.
/// 5. Each pass ends ([MetricPass#end]) in a smart-mode read action.
///
/// **Progress.** Listing, preparing and ending show their own text and no fraction (an indeterminate bar); the
/// traversal advances the bar by the files of the list, which are the ones it visits, and the run ends at 1.0.
///
/// **The profile.** The metrics of a run are the ones the profile had enabled when [#execute] was called: it reads
/// them there, in the EDT, where profiles are edited, and hands the task an unmodifiable copy. The task never reads the
/// profile, so editing it while a run is in progress (in the profiles dialog, or when a provider of metrics comes or
/// goes) does not change what the run calculates.
///
/// **Write actions.** The run is one thread, and its read actions yield to write actions ([SmartReadAction]): a write
/// action that the user starts (typing, saving) cancels the read action in progress, runs, and the read action runs
/// again. Each step of a metric (its `begin`, one file, its `end`) is kept apart until it completes, so that a step that
/// runs again publishes nothing twice: the values it reports wait in a buffer of the metric, and what it changes in
/// the state of an accumulator is staged ([MetricPass#rollback]). When the step completes, in a section that no write
/// can interrupt, the changes are committed, the values reach the [MetricsRun] in the order they were reported and a
/// failure of the step is reported. An attempt that a write interrupts leaves nothing: the next one drops what it had
/// kept apart. Each metric commits a file as soon as it has processed it, so an interrupted file resumes with the first
/// metric that had not processed it; if the write changed the file, the metrics before it measured the old content.
/// The values reach the [MetricsRun] while the run goes on, so a run that fails or is cancelled leaves it with what
/// was posted so far.
///
/// **Cancellation.** The indicator is checked before each metric in every step (of each file, in the traversal)
/// and in the platform calls a computation makes, so a cancelled run stops at the latest after the metric in progress.
/// The user's Cancel, a scope that is no longer valid and a closing project cancel it. A cancellation reaches
/// [#onCancel]; [MetricPass#end] is not called for the metrics still pending, and the step in progress publishes
/// nothing.
///
/// **Failures.** Each step of each metric is isolated: a `RuntimeException`, a `StackOverflowError` or a `LinkageError`
/// drops only that metric, for the rest of the file or of the run; a value that the run rejects when the step publishes
/// it is a failure of the step too. What a step did before it failed stays, but not the state of the walk it cut: the
/// changes of an accumulator are committed and then rolled back ([MetricPass#rollback]), which drops its visitor. A
/// failure is reported when its step completes, so an attempt that a write action interrupts reports none. The first
/// failure of a metric in the run is logged as an error, with its stack trace and the file; the others only at debug
/// level, and one warning per metric that failed more than once closes the run. A metric that fails on a file stays in
/// the run and is reported as partial ([MetricsRun#getPartialMetrics]). One that fails in `prepare`, `begin` or `end`
/// is reported as failed ([MetricsRun#getFailedMetrics]), not partial, and has no values: those an `end` posted before
/// it failed are dropped, rather than shown as if they were all. The user is warned by a balloon, naming the failed and
/// the partial metrics, when the run completes. A `ControlFlowException` (which includes `ProcessCanceledException`) or
/// a `CancellationException` is not a failure of the metric: it is rethrown, and a `ProcessCanceledException` ends the
/// run as cancelled, or, when a write action caused it, starts the step again. A failure while the read action is being
/// cancelled is taken as that cancellation. Any other `Error` (out of memory, say) is not isolated either: it ends the
/// run, which is reported to the user as failed.
///
/// A scope that lists its files when a run starts ([ChangedFilesScope]) is listed again at the start of each run, in
/// the thread of the task. A failure to list them, a reference that does not exist, fails the run with a message.
///
/// Two runs of [#execute] over the same scope object never overlap, as an [AnalysisScope] is not thread-safe: the one
/// that starts while the other lasts calculates nothing ([RunningScopes]).
///
/// A runner serves one [#execute]: the state of the run is cleared at its end, but a scope found invalid is
/// remembered. Not thread-safe; the callbacks run in the EDT.
public class MetricsRunner {

    private static final Logger LOG = Logger.getInstance(MetricsRunner.class);

    // The id of the tool window registered in plugin.xml (MetricsView.TOOL_WINDOW_ID, which this layer does not see)
    @NonNls
    private static final String TOOL_WINDOW_ID = "StauMetro";

    private final Project project;
    // The scope given, until a run replaces it with the files it listed for a scope that lists them when it starts
    private volatile AnalysisScope scope;
    // failures of each metric in the current run, by metric id
    private final Map<String, Integer> failures = new LinkedHashMap<>();
    // the metrics that failed on some file in the current run: their values may lack that file
    private final Set<Metric> failedOnFile = new LinkedHashSet<>();
    // the metrics that failed in prepare, begin or end in the current run: they have no values
    private final Set<Metric> failedInRun = new LinkedHashSet<>();
    // set when the scope stopped being valid inside the task: the run is cancelled and the user told why
    private volatile boolean scopeLost = false;

    /// @param project the project; a closed one gets no balloons
    /// @param scope   the files to analyse; the run invalidates it first, so it finds the files created since it was
    ///                built
    public MetricsRunner(Project project, AnalysisScope scope) {
        this.project = project;
        this.scope = scope;
    }

    /// Queues the background task that calculates the metrics of the profile into `run`, and returns without
    /// waiting for it. The callbacks run when the task ends: [#onFinish] if it succeeded, followed by a warning if
    /// some metric failed or is partial, [#onCancel] if it was cancelled, a balloon with the error if it failed, and
    /// in all cases [#onEnd].
    ///
    /// If the scope is no longer valid, no task is queued: the user is warned, [#onEnd] is called at once in the
    /// calling thread and `run` is left untouched. The same if another run is calculating the same scope (the same
    /// object, [RunningScopes]): the scope is taken from here until the task ends, just before [#onEnd].
    ///
    /// To be called in the EDT, the thread of the profiles.
    ///
    /// @param profile the metrics to calculate: the ones enabled now, which the task gets as a copy
    /// @param run     where the values go; the view that shows it must wait for [#onFinish]
    public final void execute(MetricsProfile profile, MetricsRun run) {
        if (!isScopeValid()) {
            notifyUser(MessageType.WARNING, MetroBundle.message("scope.no.longer.valid"));
            // No task is queued: whoever waits for the run learns here that it ended
            onEnd();
            return;
        }
        // Read here, in the thread where the profile is edited: the task only sees this copy
        final List<Metric> metrics = enabledMetrics(profile);
        // The scope given: a run over changed files replaces the field with the files it lists
        final AnalysisScope claimed = scope;
        final RunningScopes running = RunningScopes.getInstance(project);
        if (!running.claim(claimed)) {
            notifyUser(MessageType.INFO, MetroBundle.message("scope.already.running"));
            onEnd();
            return;
        }
        // Released once, when the task is over or when it could not be queued
        final AtomicBoolean released = new AtomicBoolean();
        final Task.Backgroundable task = new Task.Backgroundable(project, MetroBundle.message("ui.progress.task-title"), true) {

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                calculateMetrics(metrics, run);
            }

            @Override
            public void onSuccess() {
                onFinish();
                final String incomplete = incompleteResultsMessage(run.getFailedMetrics(), run.getPartialMetrics());
                if (incomplete != null) {
                    notifyUser(MessageType.WARNING, incomplete);
                }
            }

            @Override
            public void onCancel() {
                if (scopeLost) {
                    notifyUser(MessageType.WARNING, MetroBundle.message("scope.no.longer.valid"));
                }
                MetricsRunner.this.onCancel();
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                // A reference that does not exist is the user's to fix, not an error of the plugin to report
                if (!(error instanceof ChangedFilesException)) {
                    super.onThrowable(error);
                }
                notifyUser(MessageType.ERROR, runFailedMessage(error));
            }

            @Override
            public void onFinished() {
                // Released first: whoever learns in onEnd that the run is over may start another over the scope
                if (released.compareAndSet(false, true)) {
                    running.release(claimed);
                }
                MetricsRunner.this.onEnd();
            }
        };
        try {
            task.queue();
        } catch (RuntimeException | Error e) {
            // A task that was never queued would leave the scope claimed, and its updates disabled, until the project
            // closes
            if (released.compareAndSet(false, true)) {
                running.release(claimed);
            }
            throw e;
        }
    }

    /// The metrics a run of the profile calculates: the enabled ones, in the order of the profile. An unmodifiable
    /// copy, which later changes of the profile do not reach; to be taken in the thread that edits the profile (the
    /// EDT), as [#execute] does.
    public static List<Metric> enabledMetrics(MetricsProfile profile) {
        return profile.getMetricInstances().stream()
                .filter(MetricInstance::isEnabled)
                .map(MetricInstance::getMetric)
                .toList();
    }

    /// The body of the task, in the current thread, which must have a progress indicator (the task has one):
    /// the steps of a run as the class describes them, with the failure summary and the failed and partial metrics
    /// set at the end even if the run is cancelled or fails. [#execute] is the entry point in the IDE; the headless
    /// command ([stau.metro.cli.HeadlessRun]) and the tests call this under a progress indicator of their own.
    ///
    /// @param metrics the metrics to calculate, in order, as [#enabledMetrics] gives them
    /// @param run     where the values go
    /// @throws com.intellij.openapi.progress.ProcessCanceledException if the run is cancelled
    public void calculateMetrics(List<Metric> metrics, MetricsRun run) {
        try {
            runSteps(List.copyOf(metrics), run);
        } finally {
            // the end of a run can post method values too
            run.forgetCurrentFile();
            // a metric that failed on a file and then in end has no values left: it is failed, not partial
            failedOnFile.removeAll(failedInRun);
            run.setPartialMetrics(failedOnFile);
            run.setFailedMetrics(failedInRun);
            failedOnFile.clear();
            failedInRun.clear();
            logFailureSummary();
        }
    }

    private void runSteps(List<Metric> metrics, MetricsRun run) {
        final ProgressIndicator indicator = ProgressManager.getInstance().getProgressIndicator();
        // the phases whose length is unknown show their text and no fraction; the traversal is the only one that
        // advances the bar
        indicator.setIndeterminate(true);
        indicator.setText(MetroBundle.message("ui.progress.listing-files"));
        if (scope instanceof ChangedFilesScope changed) {
            // the files changed now, not the ones of the previous run of this scope
            indicator.setText(MetroBundle.message("ui.progress.listing-changed-files", changed.getReference()));
            scope = changed.resolve();
            indicator.checkCanceled();
            indicator.setText(MetroBundle.message("ui.progress.listing-files"));
        }
        // an acceptance added from now on may be of an element this run does not see
        run.setStartedAt(System.nanoTime());
        // the settings TraversedFiles reads as it lists the files, below
        run.setSettingsSource(settingsSourceOf(project));
        run.setOptions(RunSettings.effective(project).measured());
        // new for each run: the inputs the computations share live as long as it
        final RunContext context = new SimpleRunContext(project, scope);
        if (!isScopeValid()) {
            // A run without results, as if cancelled: the view keeps what it shows
            scopeLost = true;
            indicator.cancel();
            indicator.checkCanceled();
        }
        // The scope keeps the files it found the first time: an update must see the files created since then
        scope.invalidate();
        final ExcludedCode excluded = ExcludedCode.of(project);
        final List<VirtualFile> files = listFiles(context, indicator);
        run.setExcluded(excluded, TraversedFiles.countExcluded(scope));
        indicator.setText(MetroBundle.message("ui.progress.preparing"));
        final List<MetricPass> prepared = preparePasses(metrics, context, indicator);
        final List<Steps> passes = beginPasses(prepared, run, context, indicator);
        run.setCalculatedMetrics(passes.stream().map(steps -> steps.pass.metric()).toList());
        if (!passes.isEmpty()) {
            traverse(passes, files, run, indicator);
            indicator.setIndeterminate(true);
            indicator.setText(MetroBundle.message("ui.progress.collecting-results"));
            endPasses(passes, run, indicator);
            keepDependencies(passes, run, context);
        }
        // what tells, at the end of the run, elements that exist but no run could measure
        run.setUnloadedModules(!ModuleManager.getInstance(project).getUnloadedModuleDescriptions().isEmpty());
        // only a run of the whole project can prune, so only it looks in the project; one of changed files looks among
        // them, to say why it measured none, and any other stays unknown. Neither prunes
        if (ScopeKey.isWholeProject(ScopeKey.of(scope))) {
            run.setUnmeasuredLanguage(SmartReadAction.compute(project, () -> UnmeasuredLanguages.inProject(project)));
        } else if (scope instanceof ChangedFilesScope changed) {
            run.setUnmeasuredLanguage(SmartReadAction.compute(project,
                    () -> UnmeasuredLanguages.among(project, changed.getFiles())));
        }
        indicator.setIndeterminate(false);
        indicator.setFraction(1.0);
    }

    // Where the measurement settings of a run of the project come from, as RunSettings#effective picks them
    static @NotNull MetricsRun.SettingsSource settingsSourceOf(@NotNull Project project) {
        if (ProjectRunSettings.isAvailable(project) && ProjectRunSettings.getInstance(project).isReadOnly()) {
            return MetricsRun.SettingsSource.SHARED_INEXACT;
        }
        return ProjectRunSettings.sharedOf(project) == null ? MetricsRun.SettingsSource.IDE
                : MetricsRun.SettingsSource.SHARED;
    }

    // The only traversal of the scope: the files that the run visits, listed once and shared with the inputs through
    // the context. The platform lists them in smart mode, so it waits for indexing first. If the IDE starts to index
    // while they are listed, it is the platform that waits, before the next file: the events say when.
    private List<VirtualFile> listFiles(RunContext context, ProgressIndicator indicator) {
        indicator.checkCanceled();
        SmartReadAction.waitForSmartMode(project);
        final MessageBusConnection connection = project.getMessageBus().connect();
        try {
            connection.subscribe(DumbService.DUMB_MODE, new DumbService.DumbModeListener() {
                @Override
                public void enteredDumbMode() {
                    indicator.setText(MetroBundle.message("ui.progress.waiting-for-indexing"));
                }

                @Override
                public void exitDumbMode() {
                    indicator.setText(MetroBundle.message("ui.progress.listing-files"));
                }
            });
            return context.getTraversedFiles();
        } finally {
            connection.disconnect();
        }
    }

    // Step 1: the passes of the metrics, with their declared inputs computed, outside any read action
    private List<MetricPass> preparePasses(List<Metric> metrics, RunContext context, ProgressIndicator indicator) {
        final List<MetricPass> prepared = new ArrayList<>(metrics.size());
        for (Metric metric : metrics) {
            indicator.checkCanceled();
            // created and prepared in the same isolation: a computation or an input that fails leaves only this
            // metric out
            final Throwable failure = attempt(() -> {
                final MetricPass pass = MetricPass.of(metric);
                pass.prepare(context);
                prepared.add(pass);
            });
            if (failure != null) {
                report(metric, null, failure);
            }
        }
        return prepared;
    }

    // Step 2: the passes that began, each in its own smart-mode read action
    private List<Steps> beginPasses(List<MetricPass> prepared, MetricsRun run, RunContext context,
                                    ProgressIndicator indicator) {
        final List<Steps> passes = new ArrayList<>(prepared.size());
        for (MetricPass pass : prepared) {
            indicator.checkCanceled();
            final Steps steps = new Steps(pass, run);
            if (SmartReadAction.compute(project, () -> step(steps, null, () -> pass.begin(steps.values, context)))) {
                passes.add(steps);
            }
        }
        return passes;
    }

    // Step 3: every pass processes each traversable file of the scope. The bar counts the listed files, which are the
    // ones that are visited, so it reaches 1.0 with the last one; a file that is no longer traversable still counts.
    private void traverse(List<Steps> passes, List<VirtualFile> files, MetricsRun run,
                          ProgressIndicator indicator) {
        indicator.setIndeterminate(false);
        indicator.setFraction(0.0);
        int visitedFiles = 0;
        int sourceFiles = 0;
        for (VirtualFile virtualFile : files) {
            indicator.checkCanceled();
            // how many passes have processed the file: an attempt that a write action interrupts resumes after them
            final int[] processed = {0};
            // set by the attempt, so that one a write action interrupts does not count the file twice
            final boolean[] source = {false};
            SmartReadAction.run(project, () -> {
                final PsiFile file = virtualFile.isValid() ? PsiManager.getInstance(project).findFile(virtualFile) : null;
                if (file != null && TraversedFiles.isTraversable(file)) {
                    source[0] = TraversedFiles.isSource(file);
                    processFile(file, passes, processed, run, indicator);
                }
            });
            if (source[0]) {
                sourceFiles++;
            }
            visitedFiles++;
            indicator.setFraction((double) visitedFiles / (double) files.size());
        }
        run.setSourceFiles(sourceFiles);
    }

    // One attempt at a file, from the first pass that has not processed it yet
    private void processFile(PsiFile file, List<Steps> passes, int[] processed, MetricsRun run,
                             ProgressIndicator indicator) {
        indicator.setText(MetroBundle.message("ui.progress.scanning-file", file.getName()));
        // enumerated once, on the first measure that asks, and shared by every pass of the file
        final FileElements elements = FileElements.of(file);
        // the signatures that an interrupted attempt kept may be of PSI that the write action changed
        run.forgetCurrentFile();
        try {
            while (processed[0] < passes.size()) {
                ProgressManager.checkCanceled();
                final Steps steps = passes.get(processed[0]);
                step(steps, file, () -> steps.pass.processFile(file, elements));
                processed[0]++;
            }
        } finally {
            run.forgetCurrentFile();
        }
    }

    // Step 4: each pass ends in a smart-mode read action; the values a pass posted before it failed are dropped, so
    // that a truncated set (some packages out of all, say) is not shown as complete
    private void endPasses(List<Steps> passes, MetricsRun run, ProgressIndicator indicator) {
        for (Steps steps : passes) {
            indicator.checkCanceled();
            final boolean ended = SmartReadAction.compute(project, () -> step(steps, null, steps.pass::end));
            if (!ended) {
                run.discardValues(steps.pass.metric());
            }
        }
    }

    // The dependency cycles and the couplings, which their metrics only count, for whoever looks at a value. Nothing else
    // depends on them: without them the results are the same
    private void keepDependencies(List<Steps> passes, MetricsRun run, RunContext context) {
        // a metric that failed may have done so for want of the dependencies, which are not to be collected again
        final List<Metric> metrics = passes.stream().map(steps -> steps.pass.metric())
                .filter(metric -> !failedInRun.contains(metric)).toList();
        final boolean ofClasses = metrics.stream().anyMatch(DependencyCycles::ofClasses);
        final boolean ofPackages = metrics.stream().anyMatch(DependencyCycles::ofPackages);
        final boolean couplings = metrics.stream().anyMatch(DependencyCouplings::areCountedBy);
        if (!ofClasses && !ofPackages && !couplings) {
            return;
        }
        final Throwable failure = attempt(() -> {
            final DependencyMap map = context.get(DependencyMap.INPUT);
            if (ofClasses || ofPackages) {
                run.setDependencyCycles(SmartReadAction.compute(project, () -> map.cycles(ofClasses, ofPackages)));
            }
            if (couplings) {
                run.setDependencyCouplings(SmartReadAction.compute(project, map::couplings));
            }
        });
        if (failure != null) {
            LOG.error("The dependencies of the run could not be kept", failure);
        }
    }

    // One step of a metric (its begin, a file, its end), in the read action of the step, which a write action may
    // interrupt and run again: what an interrupted attempt kept apart is dropped first, the work runs isolated, and
    // then, in a section that no write action interrupts, the step is published (Steps#publish). Returns whether the
    // step completed without failure.
    private boolean step(Steps steps, @Nullable PsiFile file, Runnable work) {
        steps.beginAttempt();
        final Throwable failure = attempt(work);
        return ProgressManager.getInstance().computeInNonCancelableSection(() -> steps.publish(file, failure));
    }

    // Runs the work and returns its failure, without reporting it, as isolated does; a failure while the read action
    // is being cancelled reaches the caller too, as the cancellation it most likely comes from
    private static @Nullable Throwable attempt(Runnable work) {
        final Throwable failure = isolated(work);
        if (failure != null) {
            ProgressManager.checkCanceled();
        }
        return failure;
    }

    // Runs the work and returns its failure, without reporting it: a RuntimeException, a deep recursion or a missing
    // class breaks one metric. A cancellation and any other Error (out of memory...) reach the caller
    private static @Nullable Throwable isolated(Runnable work) {
        try {
            work.run();
            return null;
        } catch (RuntimeException | StackOverflowError | LinkageError e) {
            if (e instanceof ControlFlowException || e instanceof CancellationException) {
                throw e;
            }
            return e;
        }
    }

    // A failure drops only its metric, for the rest of the file or of the run, and is logged: the first failure of a
    // metric with its stack trace in the error, the rest only at debug level and in the count
    private void report(Metric metric, @Nullable PsiFile file, Throwable failure) {
        if (file != null) {
            failedOnFile.add(metric);
        } else {
            failedInRun.add(metric);
        }
        final VirtualFile virtualFile = file == null ? null : file.getVirtualFile();
        final String message = "Metric " + metric.getId() + " failed"
                + (virtualFile == null ? "" : " on " + virtualFile.getPath());
        if (failures.merge(metric.getId(), 1, Integer::sum) == 1) {
            LOG.error(message, failure);
        } else {
            LOG.debug(message, failure);
        }
    }

    // A pass, with the values that its step in progress reports, which wait there until the step completes
    private final class Steps {

        private final MetricPass pass;
        private final PendingValues values;
        // whether an attempt at a step has begun and not been published: a write action interrupted it
        private boolean interrupted = false;

        Steps(MetricPass pass, MetricsRun run) {
            this.pass = pass;
            this.values = new PendingValues(run);
        }

        // Before an attempt at a step: what an interrupted attempt kept apart is dropped. Not before every attempt: a
        // rollback also drops the visitor of an accumulator, which a step that completes without failure leaves to
        // the next file (publish rolls back after a step that failed)
        void beginAttempt() {
            if (interrupted) {
                values.discard();
                pass.rollback();
            }
            interrupted = true;
        }

        // The step has completed: the changes of an accumulator are committed and the values posted to the run, in
        // order. A step that failed keeps what it did before the failure, but is rolled back after the commit, which
        // drops nothing of that and only what a walk the failure cut may have left (the visitor of an accumulator),
        // even if the commit throws.
        // A value that the run rejects is a failure of the step (it would have stopped the step had it been posted
        // then): the values after it are dropped, and it is the failure reported, rather than one the step met
        // later. Called where no write action can interrupt it, so the step is published whole. Returns whether the
        // step completed without failure.
        boolean publish(@Nullable PsiFile file, @Nullable Throwable stepFailure) {
            final Throwable publishFailure;
            try {
                publishFailure = isolated(() -> {
                    try {
                        pass.commit();
                    } finally {
                        if (stepFailure != null) {
                            pass.rollback();
                        }
                    }
                    values.post();
                });
            } finally {
                values.discard();
                interrupted = false;
            }
            final Throwable failure = publishFailure != null ? publishFailure : stepFailure;
            if (failure != null) {
                report(pass.metric(), file, failure);
            }
            return failure == null;
        }
    }

    private void logFailureSummary() {
        failures.forEach((id, count) -> {
            if (count > 1) {
                LOG.warn("Metric " + id + " failed " + count
                        + " times in this run; only the first failure was logged with its stack trace");
            }
        });
        failures.clear();
    }

    // The balloon reads HTML: the text of the exception is escaped. A failure to list the changed files is not in the
    // log: its text says what to do
    static @Nls String runFailedMessage(Throwable error) {
        final String message = MetroBundle.message("metrics.run.failed", StringUtil.escapeXmlEntities(
                Objects.toString(error.getMessage(), error.getClass().getSimpleName())));
        return error instanceof ChangedFilesException ? message
                : message + "<br>" + MetroBundle.message("metrics.failed.see-log");
    }

    /// The warning of a run with failed or partial metrics, a line for each kind and where the details are; `null` if
    /// it has none. The balloon reads HTML: the names of the metrics are escaped.
    static @Nullable @Nls String incompleteResultsMessage(Collection<Metric> failed, Collection<Metric> partial) {
        final List<String> lines = new ArrayList<>(3);
        if (!failed.isEmpty()) {
            lines.add(MetroBundle.message("metrics.failed.results", escapedNames(failed)));
        }
        if (!partial.isEmpty()) {
            lines.add(MetroBundle.message("metrics.partial.results", escapedNames(partial)));
        }
        if (lines.isEmpty()) {
            return null;
        }
        lines.add(MetroBundle.message("metrics.failed.see-log"));
        return String.join("<br>", lines);
    }

    private static String escapedNames(Collection<Metric> metrics) {
        return StringUtil.escapeXmlEntities(
                metrics.stream().map(Metric::getDisplayName).sorted().collect(Collectors.joining(", ")));
    }

    private boolean isScopeValid() {
        return ReadAction.computeBlocking(scope::isValid);
    }

    private void notifyUser(MessageType type, @Nls String message) {
        if (project.isDisposed()) {
            return;
        }
        ToolWindowManager.getInstance(project).notifyByBalloon(TOOL_WINDOW_ID, type, message);
    }

    /// Called in the EDT when the run completed (also with no values or with failed or partial metrics): `run` is
    /// final.
    public void onFinish() {
    }

    /// Called in the EDT when the run was cancelled: by the user, because the scope stopped being valid (the user
    /// has been warned) or because the project closed. `run` is incomplete.
    public void onCancel() {
    }

    /// Called when the task of [#execute] ends, in the EDT: after [#onFinish], after [#onCancel] or after it
    /// failed; also from [#execute] itself, in its thread, when it queues no task because the scope is no longer
    /// valid or because another run is calculating the same scope ([RunningScopes]). Whoever waits for the run learns here that it is over, whatever the outcome.
    public void onEnd() {
    }

    public final Project getProject() {
        return project;
    }

    /// The scope the runner was given; during a run over a scope of changed files, the one with the files it listed.
    public final AnalysisScope getScope() {
        return scope;
    }
}
