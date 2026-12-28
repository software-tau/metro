package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PsiTestUtil;
import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.PartsCheckingResultSink;
import stau.metro.testutil.RecordingResultSink;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/// Test helpers for the Kotlin tests that need the project to resolve the Kotlin standard library, or the Analysis API
/// (which refuses the EDT, where the tests run).
public final class KotlinFixtures {

    private KotlinFixtures() {
    }

    /// Adds the jar that holds `kotlin.Unit` (`PathManager.getJarPathForClass`) as a library of the module, until
    /// the disposable is disposed (the test's `getTestRootDisposable()`).
    public static void addStdlib(@NotNull Module module, @NotNull Disposable until) {
        final File jar = new File(PathManager.getJarPathForClass(Unit.class));
        PsiTestUtil.addLibrary(until, module, "kotlin-stdlib", jar.getParent(), jar.getName());
    }

    /// Sets the Kotlin options of the settings (**Measure Kotlin scripts**, **Include Gradle scripts**, **Measure
    /// Kotlin of other platforms**) until the disposable is disposed (the test's `getTestRootDisposable()`), when they
    /// are back as they were.
    static void measure(@NotNull Disposable until, boolean scripts, boolean gradleScripts, boolean otherPlatforms) {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean savedScripts = config.isMeasureKotlinScripts();
        final boolean savedGradleScripts = config.isMeasureGradleScripts();
        final boolean savedOtherPlatforms = config.isMeasureOtherKotlinPlatforms();
        config.setMeasureKotlinScripts(scripts);
        config.setMeasureGradleScripts(gradleScripts);
        config.setMeasureOtherKotlinPlatforms(otherPlatforms);
        Disposer.register(until, () -> {
            config.setMeasureKotlinScripts(savedScripts);
            config.setMeasureGradleScripts(savedGradleScripts);
            config.setMeasureOtherKotlinPlatforms(savedOtherPlatforms);
        });
    }

    /// Computes the work in a thread of the pool, in a plain read action and with a progress indicator, off the EDT
    /// as a run of the plugin is, and waits for it on the EDT; what the work throws is thrown here.
    public static <T> T inBackground(@NotNull Supplier<T> work) {
        return inBackground(() -> { }, work);
    }

    /// The values of the metrics in one run over the files, as the runner computes them, off the EDT: one context,
    /// whose run inputs are built first outside any read action, as the runner builds them before the traversal (an
    /// input that asks the Analysis API cannot be built on the EDT, nor in the read action of [#inBackground]), and
    /// then each file measured by every metric in order, in a read action.
    static @NotNull Map<Metric, Map<String, Double>> calculateInBackground(
            @NotNull Project project, @NotNull AnalysisScope scope, @NotNull List<? extends Metric> metrics,
            @NotNull List<PsiFile> files) {
        final RunContext context = new SimpleRunContext(project, scope);
        final Map<Metric, MetricPass> passes = new LinkedHashMap<>();
        for (final Metric metric : metrics) {
            passes.put(metric, MetricPass.of(metric));
        }
        return inBackground(() -> passes.values().forEach(pass -> pass.prepare(context)), () -> {
            final Map<Metric, RecordingResultSink> sinks = new LinkedHashMap<>();
            for (final Map.Entry<Metric, MetricPass> pass : passes.entrySet()) {
                final RecordingResultSink sink = new PartsCheckingResultSink();
                pass.getValue().begin(sink, context);
                sinks.put(pass.getKey(), sink);
            }
            for (final PsiFile file : files) {
                for (final MetricPass pass : passes.values()) {
                    pass.processFile(file, FileElements.of(file));
                }
            }
            final Map<Metric, Map<String, Double>> values = new LinkedHashMap<>();
            for (final Map.Entry<Metric, MetricPass> pass : passes.entrySet()) {
                pass.getValue().end();
                values.put(pass.getKey(), sinks.get(pass.getKey()).getValues());
            }
            return values;
        });
    }

    // Runs `before` in a thread of the pool, outside any read action, and then the work in a read action, both with a
    // progress indicator, and waits for them on the EDT; what they throw is thrown here
    private static <T> T inBackground(@NotNull Runnable before, @NotNull Supplier<T> work) {
        final CompletableFuture<T> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                future.complete(ProgressManager.getInstance().runProcess(() -> {
                    before.run();
                    return ReadAction.computeBlocking(work::get);
                }, new EmptyProgressIndicator()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }
}
