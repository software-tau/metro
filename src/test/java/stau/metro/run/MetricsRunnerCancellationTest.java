package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.ExceptionUtil;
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

    // A write action does not wait for the file in progress: it interrupts the read action, runs, and the file is
    // processed again from the metric it interrupted; the metrics before it are not called again for the file
    public void testAWriteActionInterruptsTheFileInProgress() throws InterruptedException {
        myFixture.addClass("class A {}");
        myFixture.addClass("class B {}");
        final List<String> events = java.util.Collections.synchronizedList(new ArrayList<>());
        // the profile orders its metrics by name: one before the metric that yields and one after it
        final ProbeMetric before = new ProbeMetric("A counts", Step.NONE);
        final ProbeMetric yields = new ProbeMetric("B yields", Step.YIELD);
        yields.events = events;
        yields.entered = new CountDownLatch(1);
        final ProbeMetric after = new ProbeMetric("C counts", Step.NONE);

        final Future<?> future = startInBackground(profile(before, yields, after), new AnalysisScope(getProject()),
                new MetricsRun());
        assertTrue("The first file was never reached", yields.entered.await(30, TimeUnit.SECONDS));
        WriteAction.run(() -> events.add("write"));
        PlatformTestUtil.waitForFuture(future, 60_000);

        final String first = events.getFirst().substring("start ".length());
        assertEquals(List.of("start " + first, "write", "start " + first, "end " + first),
                new ArrayList<>(events).subList(0, 4));
        for (ProbeMetric probe : List.of(before, yields, after)) {
            final List<String> names = probe.last.fileNames;
            assertTrue(probe + ": " + names, names.containsAll(List.of("A.java", "B.java")));
            assertEquals(probe + ": " + names, new HashSet<>(names).size(), names.size());
        }
    }

    // A write action that arrives while a metric that does not check for cancellation processes a file waits for that
    // metric, and the file then goes on with the next metric: no metric processes the file twice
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
