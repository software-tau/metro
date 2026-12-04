package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.profile.MetricsProfile;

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
        final List<String> callbacks = new ArrayList<>();
        new MetricsRunner(getProject(), scope) {
            @Override
            public void calculateMetrics(List<Metric> metrics, MetricsRun run) {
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
}
