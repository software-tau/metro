package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.application.ex.ApplicationManagerEx;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.ExceptionUtil;
import com.intellij.util.TimeoutUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunAccumulator;
import stau.metro.core.MetricLevel;
import stau.metro.core.RunContext;
import stau.metro.core.ResultSink;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.testutil.TestMetric;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class MetricsRunnerCancellationTest extends MetricsRunnerTestCase {

    public void testCancellationThrownByAMetricIsNotLoggedAsAFailure() {
        myFixture.addClass("class A {}");
        for (Step step : List.of(Step.THROW_PCE, Step.THROW_PCE_IN_PREPARE)) {
            final MetricsProfile profile = profile(new ProbeMetric("Cancels", step));

            final List<String> errors = loggedErrors(() -> {
                try {
                    calculateInBackground(profile, new AnalysisScope(getProject()));
                    fail("The cancellation must reach the caller");
                } catch (AssertionError error) {
                    assertNotNull(error.toString(), ExceptionUtil.findCause(error, ProcessCanceledException.class));
                }
            });

            assertTrue(step + ": " + errors, errors.isEmpty());
        }
    }

    public void testCancelledRunStopsBeforeEndingTheMetrics() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class B {}");
        final ProbeMetric cancels = new ProbeMetric("Cancels", Step.CANCEL);
        final ProbeMetric counter = new ProbeMetric("Counter", Step.NONE);
        final MetricsProfile profile = profile(cancels, counter);

        try {
            calculateInBackground(profile, new AnalysisScope(getProject()));
            fail("The cancellation must reach the caller");
        } catch (AssertionError error) {
            assertNotNull(error.toString(), ExceptionUtil.findCause(error, ProcessCanceledException.class));
        }

        assertFalse(cancels.last.ended);
        assertFalse(counter.last.ended);
    }

    // Characterization: the write action waits for the file in progress, not for the whole run
    public void testAWriteActionWaitsOnlyForTheFileInProgress() throws InterruptedException {
        myFixture.addClass("class A {}");
        myFixture.addClass("class B {}");
        final List<String> events = java.util.Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final ProbeMetric blocks = new ProbeMetric("Blocks", Step.BLOCK);
        blocks.events = events;
        blocks.entered = entered;
        blocks.release = release;

        final Future<?> future = startInBackground(profile(blocks), new AnalysisScope(getProject()),
                new MetricsRun());
        assertTrue("The first file was never reached", entered.await(30, TimeUnit.SECONDS));
        // released only once the write action is waiting for the file in progress, so the order does not depend on time
        final AtomicBoolean sawPendingWrite = new AtomicBoolean();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!sawPendingWrite.get() && System.nanoTime() < deadline) {
                sawPendingWrite.set(ApplicationManagerEx.getApplicationEx().isWriteActionPending());
                TimeoutUtil.sleep(10);
            }
            release.countDown();
        });
        WriteAction.run(() -> events.add("write"));
        PlatformTestUtil.waitForFuture(future, 60_000);

        assertTrue("The write action never showed as pending", sawPendingWrite.get());
        // the project has one more file than the two classes, so later "start" events may follow
        assertEquals(List.of("start 1", "end 1", "write", "start 2"), new ArrayList<>(events).subList(0, 4));
    }

    // A write action that arrives during a file does not make the traversal visit the file again: the metrics that
    // had processed it would count it twice
    public void testAWriteActionDuringAFileDoesNotVisitItAgain() throws InterruptedException {
        myFixture.addClass("class A {}");
        myFixture.addClass("class B {}");
        // the profile orders its metrics by name: the one that waits goes first, so that another follows it in the file
        final ProbeMetric waits = new ProbeMetric("A waits", Step.WAIT_FOR_WRITE);
        waits.entered = new CountDownLatch(1);
        final ProbeMetric counter = new ProbeMetric("B counts", Step.NONE);

        final Future<?> future = startInBackground(profile(waits, counter), new AnalysisScope(getProject()),
                new MetricsRun());
        assertTrue("The first file was never reached", waits.entered.await(30, TimeUnit.SECONDS));
        WriteAction.run(() -> {
        });
        PlatformTestUtil.waitForFuture(future, 60_000);

        for (ProbeMetric probe : List.of(waits, counter)) {
            final List<String> names = probe.last.fileNames;
            assertTrue(probe + ": " + names, names.containsAll(List.of("A.java", "B.java")));
            assertEquals(probe + ": " + names, new HashSet<>(names).size(), names.size());
        }
    }

    public void testCancelInAFileSkipsTheRemainingMetricsOfThatFile() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class B {}");
        final ProbeMetric cancels = new ProbeMetric("Cancels", Step.CANCEL);
        final ProbeMetric counter = new ProbeMetric("Counter", Step.NONE);
        final MetricsProfile profile = profile(cancels, counter);

        try {
            calculateInBackground(profile, new AnalysisScope(getProject()));
            fail("The cancellation must reach the caller");
        } catch (AssertionError error) {
            assertNotNull(error.toString(), ExceptionUtil.findCause(error, ProcessCanceledException.class));
        }

        assertEquals(1, cancels.last.files);
        assertEquals(0, counter.last.files);
    }

    public void testCancelInAMeasureSkipsTheRemainingMetricsOfThatFile() {
        myFixture.addClass("class A { void a() {} void b() {} }");
        final AtomicInteger measured = new AtomicInteger();
        final TestMetric cancels = formProbe("Cancels", MetricLevel.METHOD,
                () -> (MethodMeasure) (method, context, out) -> {
                    measured.incrementAndGet();
                    runIndicator.cancel();
                });
        final List<String> seen = java.util.Collections.synchronizedList(new ArrayList<>());
        final AtomicBoolean finished = new AtomicBoolean();
        // after Cancels in the profile, which orders by level and then by name
        final TestMetric next = formProbe("Next", MetricLevel.METHOD, () -> new RunAccumulator() {
            @Override
            public void start(@NotNull RunContext context) {
            }

            @Override
            public void processFile(@NotNull PsiFile file) {
                seen.add(file.getName());
            }

            @Override
            public void finish(@NotNull ResultSink sink) {
                finished.set(true);
            }
        });
        final MetricsProfile profile = profile(cancels, next);
        assertEquals(List.of(cancels, next),
                profile.getMetricInstances().stream().map(MetricInstance::getMetric).toList());

        final List<String> errors = loggedErrors(() -> {
            try {
                calculateInBackground(profile, new AnalysisScope(getProject()));
                fail("The cancellation must reach the caller");
            } catch (AssertionError error) {
                assertNotNull(error.toString(), ExceptionUtil.findCause(error, ProcessCanceledException.class));
            }
        });

        // the measure is not interrupted between the methods of the file: Cancel stops after the metric in progress
        assertEquals(2, measured.get());
        assertFalse(seen.toString(), seen.contains("A.java"));
        assertFalse(finished.get());
        assertTrue(errors.toString(), errors.isEmpty());
    }
}
