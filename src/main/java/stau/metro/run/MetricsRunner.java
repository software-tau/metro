package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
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
/// 4. For each listed file, every pass processes it ([MetricPass#processFile]) in a blocking smart-mode read
///    action, once.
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
/// The run is one thread and none of its read actions yields to a write action: a write action that is waiting
/// starts when the file, `begin` or `end` in progress is done. The values reach the [MetricsRun] while the run goes
/// on, so a run that fails or is cancelled leaves it with what was posted so far.
///
/// **Cancellation.** The indicator is checked before each metric in every step (of each file, in the traversal)
/// and in the platform calls a computation makes, so a cancelled run stops at the latest after the metric in progress.
/// The user's Cancel, a scope that is no longer valid and a closing project cancel it. A cancellation reaches
/// [#onCancel]; [MetricPass#end] is not called for the metrics still pending.
///
/// **Failures.** Each step of each metric is isolated: a `RuntimeException`, a `StackOverflowError` or a
/// `LinkageError` drops only that metric, for the rest of the file or of the run. The first failure of a metric in
/// the run is logged as an error, with its stack trace and the file; the others only at debug level, and one warning
/// per metric that failed more than once closes the run. A metric that fails on a file stays in the run and is
/// reported as partial ([MetricsRun#getPartialMetrics]). One that fails in `prepare`, `begin` or `end` is reported as
/// failed ([MetricsRun#getFailedMetrics]), not partial, and has no values: those an `end` posted before it failed are
/// dropped, rather than shown as if they were all. The user is warned by a balloon, naming the failed and the partial
/// metrics, when the run completes. A `ControlFlowException` (which includes
/// `ProcessCanceledException`) or a `CancellationException` is not a failure of the metric: it is rethrown, and a
/// `ProcessCanceledException` ends the run as cancelled. Any other `Error` (out of memory, say) is not isolated
/// either: it ends the run, which is reported to the user as failed.
///
/// A runner serves one [#execute]: the state of the run is cleared at its end, but a scope found invalid is
/// remembered. Not thread-safe; the callbacks run in the EDT.
public class MetricsRunner {

    private static final Logger LOG = Logger.getInstance(MetricsRunner.class);

    // The id of the tool window registered in plugin.xml (MetricsView.TOOL_WINDOW_ID, which this layer does not see)
    @NonNls
    private static final String TOOL_WINDOW_ID = "StauMetro";

    private final Project project;
    private final AnalysisScope scope;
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
    /// calling thread and `run` is left untouched.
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
                super.onThrowable(error);
                notifyUser(MessageType.ERROR, runFailedMessage(error));
            }

            @Override
            public void onFinished() {
                MetricsRunner.this.onEnd();
            }
        };
        task.queue();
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
    /// set at the end even if the run is cancelled or fails. Public for the tests; [#execute] is the entry point.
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
        // new for each run: the inputs the computations share live as long as it
        final RunContext context = new SimpleRunContext(project, scope);
        // the phases whose length is unknown show their text and no fraction; the traversal is the only one that
        // advances the bar
        indicator.setIndeterminate(true);
        indicator.setText(MetroBundle.message("ui.progress.listing-files"));
        if (!isScopeValid()) {
            // A run without results, as if cancelled: the view keeps what it shows
            scopeLost = true;
            indicator.cancel();
            indicator.checkCanceled();
        }
        // The scope keeps the files it found the first time: an update must see the files created since then
        scope.invalidate();
        final List<VirtualFile> files = listFiles(context, indicator);
        indicator.setText(MetroBundle.message("ui.progress.preparing"));
        final List<MetricPass> prepared = preparePasses(metrics, context, indicator);
        final List<MetricPass> passes = beginPasses(prepared, run, context, indicator);
        run.setCalculatedMetrics(passes.stream().map(MetricPass::metric).toList());
        if (!passes.isEmpty()) {
            traverse(passes, files, run, indicator);
            indicator.setIndeterminate(true);
            indicator.setText(MetroBundle.message("ui.progress.collecting-results"));
            endPasses(passes, run, indicator);
        }
        indicator.setIndeterminate(false);
        indicator.setFraction(1.0);
    }

    // The only traversal of the scope: the files that the run visits, listed once and shared with the inputs through
    // the context. The platform lists them in smart mode, so it waits for indexing first.
    private List<VirtualFile> listFiles(RunContext context, ProgressIndicator indicator) {
        indicator.checkCanceled();
        DumbService.getInstance(project).waitForSmartMode();
        return context.getTraversedFiles();
    }

    // Step 1: the passes of the metrics, with their declared inputs computed, outside any read action
    private List<MetricPass> preparePasses(List<Metric> metrics, RunContext context, ProgressIndicator indicator) {
        final List<MetricPass> prepared = new ArrayList<>(metrics.size());
        for (Metric metric : metrics) {
            indicator.checkCanceled();
            // created and prepared in the same isolation: a computation or an input that fails leaves only this
            // metric out
            runIsolated(metric, null, () -> {
                final MetricPass pass = MetricPass.of(metric);
                pass.prepare(context);
                prepared.add(pass);
            });
        }
        return prepared;
    }

    // Step 2: the passes that began, each in its own smart-mode read action
    private List<MetricPass> beginPasses(List<MetricPass> prepared, MetricsRun run, RunContext context,
                                         ProgressIndicator indicator) {
        final List<MetricPass> passes = new ArrayList<>(prepared.size());
        for (MetricPass pass : prepared) {
            indicator.checkCanceled();
            final boolean begun = SmartReadAction.compute(project,
                    () -> runIsolated(pass, null, () -> pass.begin(run, context)));
            if (begun) {
                passes.add(pass);
            }
        }
        return passes;
    }

    // Step 3: every pass processes each traversable file of the scope. The bar counts the listed files, which are the
    // ones that are visited, so it reaches 1.0 with the last one; a file that is no longer traversable still counts.
    private void traverse(List<MetricPass> passes, List<VirtualFile> files, MetricsRun run,
                          ProgressIndicator indicator) {
        indicator.setIndeterminate(false);
        indicator.setFraction(0.0);
        int visitedFiles = 0;
        for (VirtualFile virtualFile : files) {
            indicator.checkCanceled();
            SmartReadAction.run(project, () -> {
                final PsiFile file = virtualFile.isValid() ? PsiManager.getInstance(project).findFile(virtualFile) : null;
                if (file != null && TraversedFiles.isTraversable(file)) {
                    processFile(file, passes, run, indicator);
                }
            });
            visitedFiles++;
            indicator.setFraction((double) visitedFiles / (double) files.size());
        }
    }

    private void processFile(PsiFile file, List<MetricPass> passes, MetricsRun run, ProgressIndicator indicator) {
        indicator.setText(MetroBundle.message("ui.progress.scanning-file", file.getName()));
        // enumerated once, on the first measure that asks, and shared by every pass of the file
        final FileElements elements = FileElements.of(file);
        try {
            for (MetricPass pass : passes) {
                ProgressManager.checkCanceled();
                runIsolated(pass, file, () -> pass.processFile(file, elements));
            }
        } finally {
            run.forgetCurrentFile();
        }
    }

    // Step 4: each pass ends in a smart-mode read action; the values a pass posted before it failed are dropped, so
    // that a truncated set (some packages out of all, say) is not shown as complete
    private void endPasses(List<MetricPass> passes, MetricsRun run, ProgressIndicator indicator) {
        for (MetricPass pass : passes) {
            indicator.checkCanceled();
            final boolean ended = SmartReadAction.compute(project, () -> runIsolated(pass, null, pass::end));
            if (!ended) {
                run.discardValues(pass.metric());
            }
        }
    }

    private boolean runIsolated(MetricPass pass, @Nullable PsiFile file, Runnable step) {
        return runIsolated(pass.metric(), file, step);
    }

    // Runs one step of a metric: a failure drops only that metric (for the rest of the file, or of the run) and is
    // logged; a cancellation or an Error other than a deep recursion or a missing class reaches the caller.
    // Returns whether the step completed.
    private boolean runIsolated(Metric metric, @Nullable PsiFile file, Runnable step) {
        try {
            step.run();
            return true;
        } catch (RuntimeException | StackOverflowError | LinkageError e) {
            // a deep recursion or a missing class breaks one metric; any other Error (out of memory...) stops the run
            if (e instanceof ControlFlowException || e instanceof CancellationException) {
                throw e;
            }
            if (file != null) {
                failedOnFile.add(metric);
            } else {
                failedInRun.add(metric);
            }
            final VirtualFile virtualFile = file == null ? null : file.getVirtualFile();
            final String message = "Metric " + metric.getId() + " failed"
                    + (virtualFile == null ? "" : " on " + virtualFile.getPath());
            // the first failure of a metric has its stack trace in the error; the rest only go to debug and the count
            if (failures.merge(metric.getId(), 1, Integer::sum) == 1) {
                LOG.error(message, e);
            } else {
                LOG.debug(message, e);
            }
            return false;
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

    // The balloon reads HTML: the text of the exception is escaped
    static @Nls String runFailedMessage(Throwable error) {
        return MetroBundle.message("metrics.run.failed", StringUtil.escapeXmlEntities(
                Objects.toString(error.getMessage(), error.getClass().getSimpleName())));
    }

    /// The warning of a run with failed or partial metrics, a line for each kind; `null` if it has none. The balloon
    /// reads HTML: the names of the metrics are escaped.
    static @Nullable @Nls String incompleteResultsMessage(Collection<Metric> failed, Collection<Metric> partial) {
        final List<String> lines = new ArrayList<>(2);
        if (!failed.isEmpty()) {
            lines.add(MetroBundle.message("metrics.failed.results", escapedNames(failed)));
        }
        if (!partial.isEmpty()) {
            lines.add(MetroBundle.message("metrics.partial.results", escapedNames(partial)));
        }
        return lines.isEmpty() ? null : String.join("<br>", lines);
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
    /// valid. Whoever waits for the run learns here that it is over, whatever the outcome.
    public void onEnd() {
    }

    public final Project getProject() {
        return project;
    }

    public final AnalysisScope getScope() {
        return scope;
    }
}
