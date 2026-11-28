package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.MethodMeasure;
import stau.metro.core.RunAccumulator;
import stau.metro.core.MetricLevel;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.core.ResultSink;
import stau.metro.profile.MetricsProfile;
import stau.metro.testutil.TestMetric;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class MetricsRunnerTest extends MetricsRunnerTestCase {

    public void testBeginAndEndRunWithReadAccessOnABackgroundThread() {
        myFixture.addClass("class A {}");
        final ProbeMetric probe = new ProbeMetric("Probe", Step.NONE);

        final MetricsRun run = calculateInBackground(profile(probe), new AnalysisScope(getProject()));

        assertFalse(probe.last.onEdt);
        assertFalse(probe.last.readAccessInPrepare);
        assertTrue(probe.last.readAccessInBegin);
        assertTrue(probe.last.readAccessInEnd);
        assertEquals(1.0, value(run, MetricLevel.PROJECT, probe, "project"));
    }

    public void testDeclaredInputsAreComputedOnceBeforeTheTraversalWithoutReadAccess() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class B {}");
        final AtomicInteger computations = new AtomicInteger();
        final AtomicBoolean readAccess = new AtomicBoolean();
        final AtomicInteger filesProcessedBefore = new AtomicInteger();
        final ProbeMetric[] probes = new ProbeMetric[2];
        final RunInput<String> input = RunInput.of("probe input", context -> {
            computations.incrementAndGet();
            readAccess.set(ApplicationManager.getApplication().isReadAccessAllowed());
            for (ProbeMetric probe : probes) {
                if (probe.last != null) {
                    filesProcessedBefore.addAndGet(probe.last.files);
                }
            }
            return "value";
        });
        probes[0] = new ProbeMetric("First", Step.NONE, input);
        probes[1] = new ProbeMetric("Second", Step.NONE, input);

        final MetricsRun run = calculateInBackground(profile(probes), new AnalysisScope(getProject()));

        assertEquals(1, computations.get());
        assertFalse(readAccess.get());
        assertEquals(0, filesProcessedBefore.get());
        assertEquals(2.0, value(run, MetricLevel.PROJECT, probes[0], "project"));
        assertEquals(2.0, value(run, MetricLevel.PROJECT, probes[1], "project"));
    }

    public void testTheDependencyMapIsSharedByTheMetricsOfARun() {
        myFixture.addClass("package p; public class A {}");
        myFixture.addClass("package p; public class B { A a; }");
        final DependentsProbe first = new DependentsProbe("First");
        final DependentsProbe second = new DependentsProbe("Second");
        final MetricsRun[] run = new MetricsRun[1];

        final List<String> errors = loggedErrors(
                () -> run[0] = calculateInBackground(profile(first, second), new AnalysisScope(getProject())));

        assertNotNull(first.map);
        assertSame(first.map, second.map);
        assertEquals(Set.of("p.A"), first.dependenciesOfB);
        assertEquals(Set.of("p.A"), second.dependenciesOfB);
        assertEquals(errors.toString(), 0, errors.size());
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, first, "project"));
    }

    public void testMeasuresAndAccumulatorsRunInProfileOrderForEachFile() {
        myFixture.addClass("class A { void a() {} }");
        myFixture.addClass("class B { void b() {} }");
        final List<String> events = java.util.Collections.synchronizedList(new ArrayList<>());
        final TestMetric methods = formProbe("Methods", MetricLevel.METHOD,
                () -> (MethodMeasure) (method, context, out) ->
                        events.add("Methods " + method.getContainingFile().getName()));
        final TestMetric files = formProbe("Files", MetricLevel.PROJECT, () -> new RunAccumulator() {
            @Override
            public void start(@NotNull RunContext context) {
            }

            @Override
            public void processFile(@NotNull PsiFile file) {
                events.add("Files " + file.getName());
            }

            @Override
            public void finish(@NotNull ResultSink sink) {
            }
        });
        final TestMetric classes = formProbe("Classes", MetricLevel.CLASS,
                () -> (ClassMeasure) (aClass, context, out) ->
                        events.add("Classes " + aClass.getContainingFile().getName()));
        final MetricsProfile profile = profile(methods, files, classes);
        // the order the runner gets: by level (project first), then by name
        final List<String> order = profile.getMetricInstances().stream()
                .map(instance -> instance.getMetric().getId()).toList();
        assertEquals(List.of("Files", "Classes", "Methods"), order);

        calculateInBackground(profile, new AnalysisScope(getProject()));

        final List<String> ofA = order.stream().map(id -> id + " A.java").toList();
        final List<String> ofB = order.stream().map(id -> id + " B.java").toList();
        final List<String> ofTheClasses = events.stream()
                .filter(e -> e.endsWith(" A.java") || e.endsWith(" B.java")).toList();
        final List<String> aThenB = new ArrayList<>(ofA);
        aThenB.addAll(ofB);
        final List<String> bThenA = new ArrayList<>(ofB);
        bThenA.addAll(ofA);
        assertTrue(ofTheClasses.toString(), ofTheClasses.equals(aThenB) || ofTheClasses.equals(bThenA));
    }
}
