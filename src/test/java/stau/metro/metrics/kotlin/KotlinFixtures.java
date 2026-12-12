package stau.metro.metrics.kotlin;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.PsiTestUtil;
import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import stau.metro.settings.StauMetroConfig;

import java.io.File;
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
    static <T> T inBackground(@NotNull Supplier<T> work) {
        final CompletableFuture<T> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                future.complete(ProgressManager.getInstance().runProcess(
                        () -> ReadAction.computeBlocking(work::get), new EmptyProgressIndicator()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }
}
