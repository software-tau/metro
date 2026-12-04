package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RunAccumulator;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.testutil.TestMetric;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

// MTR-32: a run calculates the metrics that were enabled when it was launched, whatever the user does to the profile
// while it runs
public class MetricsRunnerProfileTest extends MetricsRunnerTestCase {

    public void testARunCalculatesTheMetricsEnabledWhenItWasLaunched() {
        myFixture.addClass("class A {}");
        final AtomicBoolean edited = new AtomicBoolean();
        final MetricInstance[] instances = new MetricInstance[3];
        // the first metric of the profile edits it, in the EDT as the profiles dialog would, while the run prepares
        final TestMetric first = counter("First", RunInput.of("edits the profile", context -> {
            ApplicationManager.getApplication().invokeAndWait(() -> {
                instances[1].setEnabled(false);
                instances[2].setEnabled(true);
                edited.set(true);
            });
            return "edited";
        }));
        final TestMetric second = counter("Second");
        final TestMetric third = counter("Third");
        instances[0] = instance(first, true);
        instances[1] = instance(second, true);
        instances[2] = instance(third, false);
        final MetricsProfile profile = new MetricsProfile("live", List.of(instances));
        final MetricsRun run = new MetricsRun();
        final AtomicBoolean ended = new AtomicBoolean();

        new MetricsRunner(getProject(), new AnalysisScope(getProject())) {
            @Override
            public void onEnd() {
                ended.set(true);
            }
        }.execute(profile, run);
        PlatformTestUtil.waitWithEventsDispatching("the run did not end", ended::get, 60);

        assertTrue(edited.get());
        assertNotNull(run.getCalculatedMetrics());
        assertEquals(Set.of("First", "Second"),
                run.getCalculatedMetrics().stream().map(Metric::getId).collect(Collectors.toSet()));
        assertEquals(1.0, value(run, MetricLevel.PROJECT, second, "project"));
        assertNull(value(run, MetricLevel.PROJECT, third, "project"));
    }

    private static MetricInstance instance(TestMetric metric, boolean enabled) {
        final MetricInstance instance = new MetricInstance(metric);
        instance.setEnabled(enabled);
        return instance;
    }

    // A project metric that counts the files it processes, after computing the given inputs
    private static TestMetric counter(String id, RunInput<?>... inputs) {
        final TestMetric metric = formProbe(id, MetricLevel.PROJECT, null);
        return metric.inputs(inputs).computation(() -> new RunAccumulator() {
            private RunContext context;
            private int files;

            @Override
            public void start(@NotNull RunContext context) {
                this.context = context;
            }

            @Override
            public void processFile(@NotNull PsiFile file) {
                files++;
            }

            @Override
            public void finish(@NotNull ResultSink sink) {
                sink.record(metric, context.getProject(), files);
            }
        });
    }
}
