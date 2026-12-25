package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.util.ExceptionUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MethodMeasure;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.core.RunAccumulator;
import stau.metro.core.RunContext;
import stau.metro.core.MetricLevel;
import stau.metro.core.RunInput;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.profile.MetricsProfile;
import stau.metro.scope.ChangedFilesException;
import stau.metro.testutil.LoggedErrors;
import stau.metro.testutil.TestMetric;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MetricsRunnerFailureTest extends MetricsRunnerTestCase {

    public void testAMetricThatFailsDoesNotStopTheOthers() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class Bad {}");
        final ProbeMetric counter = new ProbeMetric("Counter", Step.NONE);
        final ProbeMetric onFile = new ProbeMetric("FailsOnFile", Step.FILE);
        final ProbeMetric inBegin = new ProbeMetric("FailsInBegin", Step.BEGIN);
        final ProbeMetric inEnd = new ProbeMetric("FailsInEnd", Step.END);
        final MetricsProfile profile = profile(counter, onFile, inBegin, inEnd);
        final MetricsRun[] run = new MetricsRun[1];

        final List<String> errors = loggedErrors(
                () -> run[0] = calculateInBackground(profile, new AnalysisScope(getProject())));

        assertEquals(2.0, value(run[0], MetricLevel.PROJECT, counter, "project"));
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, onFile, "project"));
        assertNull(value(run[0], MetricLevel.PROJECT, inBegin, "project"));
        assertNull(value(run[0], MetricLevel.PROJECT, inEnd, "project"));
        assertEquals(0, inBegin.last.files);
        assertEquals(errors.toString(), 3, errors.size());
        assertEquals(1, errors.stream().filter(e -> e.contains("FailsOnFile") && e.contains("Bad.java")).count());
        assertEquals(1, errors.stream().filter(e -> e.contains("FailsInBegin")).count());
        assertEquals(1, errors.stream().filter(e -> e.contains("FailsInEnd")).count());
    }

    public void testAStackOverflowOrLinkageErrorOnlyDropsThatMetric() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class Bad {}");
        final ProbeMetric counter = new ProbeMetric("Counter", Step.NONE);
        final ProbeMetric overflows = new ProbeMetric("Overflows", Step.STACK_OVERFLOW);
        final ProbeMetric linkage = new ProbeMetric("Linkage", Step.LINKAGE);
        final MetricsRun[] run = new MetricsRun[1];

        final List<String> errors = loggedErrors(() ->
                run[0] = calculateInBackground(profile(counter, overflows, linkage), new AnalysisScope(getProject())));

        assertEquals(2.0, value(run[0], MetricLevel.PROJECT, counter, "project"));
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, overflows, "project"));
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, linkage, "project"));
        assertEquals(errors.toString(), 2, errors.size());
        assertEquals(1, errors.stream().filter(e -> e.contains("Overflows") && e.contains("Bad.java")).count());
        assertEquals(1, errors.stream().filter(e -> e.contains("Linkage") && e.contains("Bad.java")).count());
    }

    public void testAnOutOfMemoryErrorStopsTheRun() {
        myFixture.addClass("class Bad {}");
        final MetricsProfile profile = profile(new ProbeMetric("OutOfMemory", Step.OUT_OF_MEMORY));

        try {
            calculateInBackground(profile, new AnalysisScope(getProject()));
            fail("The error must reach the caller");
        } catch (AssertionError error) {
            assertNotNull(error.toString(), ExceptionUtil.findCause(error, OutOfMemoryError.class));
        }
    }

    public void testTheRunRecordsTheMetricsThatFailedOnAFile() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class Bad {}");
        final ProbeMetric counter = new ProbeMetric("Counter", Step.NONE);
        final ProbeMetric onFile = new ProbeMetric("FailsOnFile", Step.FILE);
        final ProbeMetric overflows = new ProbeMetric("Overflows", Step.STACK_OVERFLOW);
        final ProbeMetric inBegin = new ProbeMetric("FailsInBegin", Step.BEGIN);
        final ProbeMetric inEnd = new ProbeMetric("FailsInEnd", Step.END);
        final MetricsRun[] run = new MetricsRun[1];

        loggedErrors(() -> run[0] = calculateInBackground(profile(counter, onFile, overflows, inBegin, inEnd),
                new AnalysisScope(getProject())));

        assertEquals(Set.of(onFile, overflows), run[0].getPartialMetrics());
        assertEquals("Some metrics failed on some files, so their values may be partial: FailsOnFile, Overflows<br>"
                        + "The IDE log has the details.",
                StauLocale.withOverride(Locale.ENGLISH,
                        () -> MetricsRunner.incompleteResultsMessage(List.of(), List.of(overflows, onFile))));
    }

    // R-01: a metric that fails in end after posting some of its values is failed, and those values are dropped
    public void testAMetricThatFailsInEndIsFailedAndLosesTheValuesItPosted() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class B {}");
        myFixture.addClass("class C {}");
        final TestMetric postsThenFails = postsThenFails("PostsThenFails", 2);
        final TestMetric postsAll = postsThenFails("PostsAll", -1);
        final ProbeMetric onFile = new ProbeMetric("FailsOnFile", Step.FILE);
        myFixture.addClass("class Bad {}");
        final MetricsRun[] run = new MetricsRun[1];

        final List<String> errors = loggedErrors(() -> run[0] =
                calculateInBackground(profile(postsThenFails, postsAll, onFile), new AnalysisScope(getProject())));

        assertEquals(Set.of(postsThenFails), run[0].getFailedMetrics());
        assertEquals(Set.of(onFile), run[0].getPartialMetrics());
        for (String measured : List.of("A", "B", "C", "Bad")) {
            assertNull(measured, value(run[0], MetricLevel.CLASS, postsThenFails, measured));
            assertEquals(measured, 1.0, value(run[0], MetricLevel.CLASS, postsAll, measured));
        }
        assertFalse(List.of(run[0].getResults(MetricLevel.CLASS).getMetrics()).contains(postsThenFails));
        assertTrue(run[0].getCalculatedMetrics().contains(postsThenFails));
        assertEquals(errors.toString(), 2, errors.size());
        assertEquals(1, errors.stream().filter(e -> e.contains("PostsThenFails")).count());
    }

    public void testAMetricThatFailsInPrepareOrBeginIsFailed() {
        myFixture.addClass("class A {}");
        final ProbeMetric counter = new ProbeMetric("Counter", Step.NONE);
        final ProbeMetric inPrepare = new ProbeMetric("FailsInPrepare", Step.PREPARE);
        final ProbeMetric inBegin = new ProbeMetric("FailsInBegin", Step.BEGIN);
        final ProbeMetric inEnd = new ProbeMetric("FailsInEnd", Step.END);
        final MetricsRun[] run = new MetricsRun[1];

        loggedErrors(() -> run[0] = calculateInBackground(profile(counter, inPrepare, inBegin, inEnd),
                new AnalysisScope(getProject())));

        assertEquals(Set.of(inPrepare, inBegin, inEnd), run[0].getFailedMetrics());
        assertEquals(Set.of(), run[0].getPartialMetrics());
    }

    // A metric that fails on a file and then in end is failed, not partial: it has no values left
    public void testAMetricThatFailsOnAFileAndInEndIsOnlyFailed() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class B {}");
        myFixture.addClass("class Bad {}");
        final TestMetric both = new TestMetric("FailsOnFileAndInEnd", "FailsOnFileAndInEnd", "FailsOnFileAndInEnd",
                MetricLevel.CLASS);
        both.computation(() -> new PostsThenFails(both, 1) {
            @Override
            public void processFile(@NotNull PsiFile file) {
                if (file.getName().startsWith("Bad")) {
                    throw new IllegalStateException("probe");
                }
                super.processFile(file);
            }
        });
        final MetricsRun[] run = new MetricsRun[1];

        loggedErrors(() -> run[0] = calculateInBackground(profile(both), new AnalysisScope(getProject())));

        assertEquals(Set.of(both), run[0].getFailedMetrics());
        assertEquals(Set.of(), run[0].getPartialMetrics());
    }

    public void testTheMessageOfAnIncompleteRunNamesTheFailedAndThePartialMetrics() {
        final TestMetric failed = new TestMetric("Failed", "Lines <of> code", "LOC", MetricLevel.CLASS);
        final TestMetric partial = new TestMetric("Partial", "Partial & more", "P", MetricLevel.CLASS);
        final TestMetric other = new TestMetric("Other", "Another", "O", MetricLevel.CLASS);
        assertEquals("Some metrics failed, so they have no values: Another, Lines &lt;of&gt; code<br>"
                        + "The IDE log has the details.",
                StauLocale.withOverride(Locale.ENGLISH,
                        () -> MetricsRunner.incompleteResultsMessage(List.of(failed, other), List.of())));
        assertEquals("Some metrics failed, so they have no values: Lines &lt;of&gt; code<br>"
                        + "Some metrics failed on some files, so their values may be partial: Partial &amp; more<br>"
                        + "The IDE log has the details.",
                StauLocale.withOverride(Locale.ENGLISH,
                        () -> MetricsRunner.incompleteResultsMessage(List.of(failed), List.of(partial))));
        assertEquals("Algunas métricas fallaron, así que no tienen valores: Lines &lt;of&gt; code<br>"
                        + "El log del IDE tiene los detalles.",
                StauLocale.withOverride(StauLocale.SPANISH,
                        () -> MetricsRunner.incompleteResultsMessage(List.of(failed), List.of())));
        assertNull(MetricsRunner.incompleteResultsMessage(List.of(), List.of()));
    }

    private static TestMetric postsThenFails(String id, int posted) {
        final TestMetric metric = new TestMetric(id, id, id, MetricLevel.CLASS);
        return metric.computation(() -> new PostsThenFails(metric, posted));
    }

    // A class accumulator that, in finish, posts 1 for the first `posted` classes it saw and then throws; with a
    // negative count it posts them all and does not throw
    private static class PostsThenFails implements RunAccumulator {

        private final Metric metric;
        private final int posted;
        private final List<PsiClass> classes = new ArrayList<>();

        PostsThenFails(Metric metric, int posted) {
            this.metric = metric;
            this.posted = posted;
        }

        @Override
        public void start(@NotNull RunContext context) {
        }

        @Override
        public void processFile(@NotNull PsiFile file) {
            if (file instanceof PsiJavaFile javaFile) {
                classes.addAll(List.of(javaFile.getClasses()));
            }
        }

        @Override
        public void finish(@NotNull ResultSink sink) {
            for (int i = 0; i < classes.size(); i++) {
                if (i == posted) {
                    throw new IllegalStateException("probe");
                }
                sink.record(metric, classes.get(i), 1);
            }
        }
    }

    // R2-5: the balloon reads HTML, so the text of the exception is escaped
    public void testTheFailureMessageEscapesTheTextOfTheException() {
        assertEquals("The metrics could not be calculated: &lt;b&gt;x &amp; y&lt;/b&gt;<br>"
                        + "The IDE log has the details.",
                StauLocale.withOverride(Locale.ENGLISH,
                        () -> MetricsRunner.runFailedMessage(new IllegalStateException("<b>x & y</b>"))));
        assertEquals("The metrics could not be calculated: IllegalStateException<br>The IDE log has the details.",
                StauLocale.withOverride(Locale.ENGLISH,
                        () -> MetricsRunner.runFailedMessage(new IllegalStateException())));
    }

    // A failure to list the changed files is not logged: its text already says what to do
    public void testTheFailureToListTheChangedFilesDoesNotSendToTheLog() {
        assertEquals("The metrics could not be calculated: No such branch.",
                StauLocale.withOverride(Locale.ENGLISH,
                        () -> MetricsRunner.runFailedMessage(new ChangedFilesException("No such branch."))));
    }

    public void testRepeatedFailuresOfAMetricLogOneErrorAndOneSummary() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class Bad1 {}");
        myFixture.addClass("class Bad2 {}");
        myFixture.addClass("class Bad3 {}");
        final ProbeMetric onFile = new ProbeMetric("FailsOnFile", Step.FILE);
        final MetricsRun[] run = new MetricsRun[1];
        final List<String> warnings = new ArrayList<>();
        final List<Throwable> causes = new ArrayList<>();

        final List<String> errors = loggedErrors(() -> run[0] =
                calculateInBackground(profile(onFile), new AnalysisScope(getProject())), warnings, causes);

        assertEquals(errors.toString(), 1, errors.size());
        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.toString(), warnings.getFirst().contains("FailsOnFile")
                && warnings.getFirst().contains("3 times"));
        assertNull(causes.getFirst());
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, onFile, "project"));
    }

    public void testAMetricWhoseDeclaredInputFailsIsLeftOut() {
        myFixture.addClass("class A {}");
        final RunInput<String> failing = RunInput.of("failing input", context -> {
            throw new IllegalStateException("probe");
        });
        final ProbeMetric counter = new ProbeMetric("Counter", Step.NONE);
        final ProbeMetric needsIt = new ProbeMetric("NeedsTheInput", Step.NONE, failing);
        final MetricsRun[] run = new MetricsRun[1];

        final List<String> errors = loggedErrors(() -> run[0] =
                calculateInBackground(profile(needsIt, counter), new AnalysisScope(getProject())));

        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.toString(), errors.getFirst().contains("NeedsTheInput"));
        assertNull(value(run[0], MetricLevel.PROJECT, needsIt, "project"));
        assertEquals(0, needsIt.last.files);
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, counter, "project"));
    }

    public void testAMetricThatFailsToCreateItsComputationIsLeftOut() {
        myFixture.addClass("class A {}");
        final ProbeMetric counter = new ProbeMetric("Counter", Step.NONE);
        final ProbeMetric inCreate = new ProbeMetric("FailsInCreate", Step.CREATE);
        final MetricsRun[] run = new MetricsRun[1];

        final List<String> errors = loggedErrors(() -> run[0] =
                calculateInBackground(profile(inCreate, counter), new AnalysisScope(getProject())));

        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.toString(), errors.getFirst().contains("FailsInCreate"));
        assertNull(value(run[0], MetricLevel.PROJECT, inCreate, "project"));
        assertEquals(1.0, value(run[0], MetricLevel.PROJECT, counter, "project"));
    }

    public void testTheRunRecordsTheMetricsThatBegan() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class Bad {}");
        final ProbeMetric counter = new ProbeMetric("Counter", Step.NONE);
        final ProbeMetric noValues = new ProbeMetric("NoValues", Step.NO_VALUES);
        final ProbeMetric inCreate = new ProbeMetric("FailsInCreate", Step.CREATE);
        final ProbeMetric inPrepare = new ProbeMetric("FailsInPrepare", Step.PREPARE);
        final ProbeMetric inBegin = new ProbeMetric("FailsInBegin", Step.BEGIN);
        final ProbeMetric onFile = new ProbeMetric("FailsOnFile", Step.FILE);
        final ProbeMetric inEnd = new ProbeMetric("FailsInEnd", Step.END);
        final ProbeMetric disabled = new ProbeMetric("Disabled", Step.NONE);
        final MetricsProfile profile = profile(counter, noValues, inCreate, inPrepare, inBegin, onFile, inEnd,
                disabled);
        profile.getMetricInstances().stream().filter(i -> i.getMetric() == disabled)
                .forEach(i -> i.setEnabled(false));
        final MetricsRun[] run = new MetricsRun[1];

        loggedErrors(() -> run[0] = calculateInBackground(profile, new AnalysisScope(getProject())));

        assertEquals(Set.of(counter, noValues, onFile, inEnd), run[0].getCalculatedMetrics());
    }

    public void testARunWithoutComputationsRecordsAnEmptySet() {
        myFixture.addClass("class A {}");
        final MetricsProfile profile = profile(new ProbeMetric("FailsInBegin", Step.BEGIN));
        final MetricsRun[] run = new MetricsRun[1];

        loggedErrors(() -> run[0] = calculateInBackground(profile, new AnalysisScope(getProject())));

        assertEquals(Set.of(), run[0].getCalculatedMetrics());
    }

    // A walk that a failure cuts in the middle may leave its visitor in a bad state: the next file gets a new visitor,
    // as after a walk that a write action interrupts
    public void testAWalkCutByAFailureLeavesNoStateToTheNextFile() {
        myFixture.addClass("class A {}");
        myFixture.addClass("class B {}");
        myFixture.addClass("class C {}");
        final List<String> visited = new ArrayList<>();
        final List<String> dirty = new ArrayList<>();
        final TestMetric walks = new TestMetric("Walks", "Walks", "Walks", MetricLevel.PROJECT);
        walks.computation(() -> new VisitingAccumulator(walks) {
            @Override
            protected PsiElementVisitor createVisitor() {
                return new JavaRecursiveElementVisitor() {
                    // the class being visited, left set by a walk that throws in it
                    private String inClass = null;

                    @Override
                    public void visitClass(@NotNull PsiClass aClass) {
                        if (inClass != null) {
                            dirty.add(aClass.getName() + " in " + inClass);
                        }
                        inClass = aClass.getName();
                        visited.add(inClass);
                        // the walk of the first file, whichever the traversal visits first, fails in its class
                        if (visited.size() == 1) {
                            throw new IllegalStateException("probe");
                        }
                        super.visitClass(aClass);
                        inClass = null;
                    }
                };
            }

            @Override
            public void finish(@NotNull ResultSink sink) {
            }
        });
        final MetricsRun[] run = new MetricsRun[1];

        final List<String> errors = loggedErrors(
                () -> run[0] = calculateInBackground(profile(walks), new AnalysisScope(getProject())));

        assertEquals(errors.toString(), 1, errors.size());
        assertEquals(Set.of(walks), run[0].getPartialMetrics());
        // the files after the one that failed were walked, by a clean visitor
        assertEquals(visited.toString(), 3, visited.size());
        assertEquals(List.of(), dirty);
    }

    public void testAMeasureThatFailsOnAMethodLosesOnlyTheRestOfThatFile() {
        myFixture.addClass("class A { void a() {} void bad() {} void c() {} }");
        myFixture.addClass("class B { void d() {} }");
        final TestMetric failing = formProbe("FailsOnBad", MetricLevel.METHOD,
                () -> (MethodMeasure) (method, context, out) -> {
                    if (method.getName().equals("bad")) {
                        throw new IllegalStateException("probe");
                    }
                    out.value(1);
                });
        final TestMetric counter = formProbe("CountsMethods", MetricLevel.METHOD,
                () -> (MethodMeasure) (method, context, out) -> out.value(1));
        final MetricsRun[] run = new MetricsRun[1];

        final LoggedErrors.Logged logged = LoggedErrors.capture(
                () -> run[0] = calculateInBackground(profile(failing, counter), new AnalysisScope(getProject())));
        final List<String> errors = logged.errors();
        final List<Throwable> traces = logged.errorCauses();

        assertEquals(1.0, value(run[0], MetricLevel.METHOD, failing, "A.a()"));
        assertEquals(1.0, value(run[0], MetricLevel.METHOD, failing, "B.d()"));
        assertNull(value(run[0], MetricLevel.METHOD, failing, "A.bad()"));
        assertNull(value(run[0], MetricLevel.METHOD, failing, "A.c()"));
        for (String method : List.of("A.a()", "A.bad()", "A.c()", "B.d()")) {
            assertEquals(method, 1.0, value(run[0], MetricLevel.METHOD, counter, method));
        }
        assertEquals(Set.of(failing), run[0].getPartialMetrics());
        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.toString(), errors.getFirst().contains("FailsOnBad") && errors.getFirst().contains("A.java"));
        assertEquals("probe", traces.getFirst().getMessage());
    }
}
