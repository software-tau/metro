package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.profile.MetricsProfile;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.testutil.FakeChangedFilesProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

// U-04: whoever waits for a run (the results window) learns that it ended however it ended
public class MetricsRunnerEndTest extends BasePlatformTestCase {

    private List<String> callbacks(Runnable calculation) {
        return callbacks(new AnalysisScope(getProject()), calculation);
    }

    private List<String> callbacks(AnalysisScope scope, @Nullable Runnable calculation) {
        return callbacks(scope, calculation, null);
    }

    // `before` runs in the task, before the calculation
    private List<String> callbacks(AnalysisScope scope, @Nullable Runnable calculation, @Nullable Runnable before) {
        final List<String> callbacks = new ArrayList<>();
        new MetricsRunner(getProject(), scope) {
            @Override
            public void calculateMetrics(List<Metric> metrics, MetricsRun run) {
                if (before != null) {
                    before.run();
                }
                if (calculation == null) {
                    super.calculateMetrics(metrics, run);
                } else {
                    calculation.run();
                }
            }

            @Override
            public void onFinish() {
                callbacks.add("finish");
            }

            @Override
            public void onCancel() {
                callbacks.add("cancel");
            }

            @Override
            public void onEnd() {
                callbacks.add("end");
            }
        }.execute(new MetricsProfile("p", List.of()), new MetricsRun());
        PlatformTestUtil.waitWithEventsDispatching("the run did not end", () -> callbacks.contains("end"), 30);
        return callbacks;
    }

    public void testASuccessfulRunEndsAfterFinishing() {
        assertEquals(List.of("finish", "end"), callbacks(() -> {
        }));
    }

    public void testACancelledRunEnds() {
        assertEquals(List.of("cancel", "end"), callbacks(() -> {
            throw new ProcessCanceledException();
        }));
    }

    public void testAFailedRunEnds() {
        final List<String> callbacks = new ArrayList<>();
        loggedErrors(() -> callbacks.addAll(callbacks(() -> {
            throw new IllegalStateException("broken run");
        })));
        assertEquals(List.of("end"), callbacks);
    }

    // R2-3: a scope no longer valid when the run starts queues no task, and the run still ends
    public void testARunOverAScopeNoLongerValidEnds() {
        final AnalysisScope invalid = new AnalysisScope(getProject()) {
            @Override
            public boolean isValid() {
                return false;
            }
        };
        assertEquals(List.of("end"), callbacks(invalid, () -> fail("the run started")));
    }

    // R2-4: a scope that stops being valid once the task runs gives no results: the run ends as cancelled
    public void testARunWhoseScopeStopsBeingValidEndsAsCancelled() {
        final AtomicInteger checks = new AtomicInteger();
        final AnalysisScope lost = new AnalysisScope(getProject()) {
            @Override
            public boolean isValid() {
                return checks.getAndIncrement() == 0;
            }
        };
        assertEquals(List.of("cancel", "end"), callbacks(lost, null));
    }

    // MTR-138: a scope is taken while its run lasts, and released however the run ends
    public void testTheScopeIsRunningUntilTheRunEnds() {
        final AnalysisScope scope = new AnalysisScope(getProject());
        final List<Boolean> runningDuringTheRun = new ArrayList<>();

        callbacks(scope, () -> runningDuringTheRun.add(running().isRunning(scope)));

        assertEquals(List.of(true), runningDuringTheRun);
        assertFalse(running().isRunning(scope));
    }

    public void testACancelledRunReleasesItsScope() {
        final AnalysisScope scope = new AnalysisScope(getProject());

        callbacks(scope, () -> {
            throw new ProcessCanceledException();
        });

        assertFalse(running().isRunning(scope));
    }

    public void testAFailedRunReleasesItsScope() {
        final AnalysisScope scope = new AnalysisScope(getProject());

        loggedErrors(() -> callbacks(scope, () -> {
            throw new IllegalStateException("broken run");
        }));

        assertFalse(running().isRunning(scope));
    }

    // The run of a scope of changed files works on the files it lists, and releases the scope it was given
    public void testARunOverChangedFilesReleasesTheScopeItWasGiven() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", null);
        final List<Boolean> runningDuringTheRun = new ArrayList<>();

        callbacks(scope, null, () -> runningDuringTheRun.add(running().isRunning(scope)));

        assertEquals(List.of(true), runningDuringTheRun);
        assertFalse(running().isRunning(scope));
    }

    // MTR-138: a second run over the same scope (the same object) while the first one lasts does not start, and ends
    public void testARunOverAScopeThatIsRunningDoesNotStartAndEnds() {
        final AnalysisScope scope = new AnalysisScope(getProject());
        assertTrue(running().claim(scope));
        try {
            assertEquals(List.of("end"), callbacks(scope, () -> fail("the run started")));
            assertTrue("the scope of the first run was released", running().isRunning(scope));
        } finally {
            running().release(scope);
        }
    }

    // Two scopes chosen apart may be calculated at once
    public void testARunOverAnotherScopeStarts() {
        final AnalysisScope other = new AnalysisScope(getProject());
        assertTrue(running().claim(other));
        try {
            assertEquals(List.of("finish", "end"), callbacks(new AnalysisScope(getProject()), () -> {
            }));
        } finally {
            running().release(other);
        }
    }

    private RunningScopes running() {
        return RunningScopes.getInstance(getProject());
    }
}
