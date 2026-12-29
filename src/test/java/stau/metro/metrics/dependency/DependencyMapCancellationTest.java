package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/// The construction of the map stops inside the file of a language support when the run is cancelled: a Kotlin
/// file of 2,000 calls does not go on to the end once its first use has cancelled the indicator.
public class DependencyMapCancellationTest extends MetricTestCase {

    public void testTheConstructionStopsWhenTheRunIsCancelled() {
        myFixture.addFileToProject("p/K.kt",
                "package p\nfun top() {}\nclass K { fun m() {\n" + "top()\n".repeat(2000) + "} }\n");
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final AtomicInteger uses = new AtomicInteger();
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));

        final Throwable thrown = buildInBackground(context, indicator, () -> new DependencyMap() {
            @Override
            public void addUse(@NotNull PsiClass dependent, @NotNull PsiClass used, @NotNull PsiElement place) {
                uses.incrementAndGet();
                indicator.cancel();
                super.addUse(dependent, used, place);
            }
        });

        assertTrue(String.valueOf(thrown), thrown instanceof ProcessCanceledException);
        assertTrue(String.valueOf(uses.get()), uses.get() < 2000);
    }

    /// Builds in a pooled thread under the indicator, as the task of a run does, and gives what the build threw.
    private Throwable buildInBackground(RunContext context, ProgressIndicator indicator,
                                        Supplier<DependencyMap> newMap) {
        final CompletableFuture<Throwable> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                ProgressManager.getInstance().runProcess(() -> DependencyMap.build(context, newMap), indicator);
                future.complete(null);
            } catch (Throwable t) {
                future.complete(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }
}
