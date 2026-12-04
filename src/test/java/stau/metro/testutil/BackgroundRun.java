package stau.metro.testutil;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.core.Metric;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/// Runs a [MetricsRunner] on a pooled thread under a progress indicator, as the background task of the plugin does.
public final class BackgroundRun {

    private BackgroundRun() {
    }

    /// A profile with every given metric enabled.
    public static MetricsProfile enabledProfile(String name, List<Metric> metrics) {
        final List<MetricInstance> instances = new ArrayList<>();
        for (Metric metric : metrics) {
            final MetricInstance instance = new MetricInstance(metric);
            instance.setEnabled(true);
            instances.add(instance);
        }
        return new MetricsProfile(name, instances);
    }

    public static MetricsProfile enabledProfile(String name, Metric... metrics) {
        return enabledProfile(name, Arrays.asList(metrics));
    }

    /// Starts the run and returns at once; the future carries the exception of the run, which the pooled thread
    /// would otherwise drop.
    ///
    /// @param indicator receives the indicator of the run, in the pooled thread, before the run starts
    public static Future<?> start(Project project, AnalysisScope scope, MetricsProfile profile, MetricsRun run,
                                  Consumer<ProgressIndicator> indicator) {
        return start(project, scope, profile, run, new EmptyProgressIndicator(), indicator);
    }

    /// Like [#start(Project, AnalysisScope, MetricsProfile, MetricsRun, Consumer)], under the given indicator, so that
    /// a test can observe the progress of the run.
    public static Future<?> start(Project project, AnalysisScope scope, MetricsProfile profile, MetricsRun run,
                                  ProgressIndicator progress, Consumer<ProgressIndicator> indicator) {
        final CompletableFuture<Object> future = new CompletableFuture<>();
        // read in the calling thread, as MetricsRunner.execute does in the EDT
        final List<Metric> metrics = MetricsRunner.enabledMetrics(profile);
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                indicator.accept(progress);
                ProgressManager.getInstance().runProcess(
                        () -> new MetricsRunner(project, scope).calculateMetrics(metrics, run),
                        progress);
                future.complete(null);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    /// Runs the profile over the scope and waits for it, at most `timeoutMs`.
    public static MetricsRun calculate(Project project, AnalysisScope scope, MetricsProfile profile, long timeoutMs) {
        final MetricsRun run = new MetricsRun();
        PlatformTestUtil.waitForFuture(start(project, scope, profile, run, indicator -> { }), timeoutMs);
        return run;
    }
}
