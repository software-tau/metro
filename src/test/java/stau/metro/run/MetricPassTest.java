package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.ClassMeasure;
import stau.metro.core.MethodMeasure;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricDefinition;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RunAccumulator;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.RecordingResultSink;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public class MetricPassTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String SOURCE = """
            class A {
                void a() {}
                static class N {
                    void n() { new Object() { void inner() {} }; }
                }
                A() {}
            }
            """;

    private RunContext context() {
        return new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
    }

    private static MetricDefinition metric(MetricLevel level, Function<? super Metric, ? extends MetricComputation> factory) {
        return MetricDefinition.define("PassProbe", level, Aggregation.SUM, factory);
    }

    // a whole run of the pass over the files, as MetricTestCase does it
    private void run(MetricPass pass, ResultSink sink, PsiFile... files) {
        final RunContext context = context();
        pass.prepare(context);
        pass.begin(sink, context);
        for (PsiFile file : files) {
            pass.processFile(file, FileElements.of(file));
        }
        pass.end();
    }

    public void testAMethodMeasureMeasuresEveryMethodInOrder() {
        final PsiFile file = myFixture.addFileToProject("A.java", SOURCE);
        final List<String> measured = new ArrayList<>();
        final MethodMeasure measure = (method, context, out) -> {
            measured.add(method.getName());
            out.value(1.0);
        };
        final RecordingResultSink sink = new RecordingResultSink();
        run(MetricPass.of(metric(MetricLevel.METHOD, m -> measure)), sink, file);
        assertEquals(List.of("a", "n", "A"), measured);
        assertEquals(List.of("A.a", "A.N.n", "A.A"), List.copyOf(sink.getValues().keySet()));
    }

    public void testAClassMeasureMeasuresEveryClassNestedFirst() {
        final PsiFile file = myFixture.addFileToProject("A.java", SOURCE);
        final List<String> measured = new ArrayList<>();
        final ClassMeasure measure = (aClass, context, out) -> {
            measured.add(aClass.getQualifiedName());
            out.value(1.0);
        };
        final RecordingResultSink sink = new RecordingResultSink();
        run(MetricPass.of(metric(MetricLevel.CLASS, m -> measure)), sink, file);
        assertEquals(List.of("A.N", "A"), measured);
        assertEquals(List.of("A.N", "A"), List.copyOf(sink.getValues().keySet()));
    }

    public void testAMeasureThatReportsNothingLeavesNoValue() {
        final PsiFile file = myFixture.addFileToProject("A.java", SOURCE);
        final MethodMeasure measure = (method, context, out) -> {
        };
        final RecordingResultSink sink = new RecordingResultSink();
        run(MetricPass.of(metric(MetricLevel.METHOD, m -> measure)), sink, file);
        assertTrue(sink.getValues().toString(), sink.getValues().isEmpty());
    }

    public void testARatioKeepsNumeratorAndDenominator() {
        final PsiFile file = myFixture.addFileToProject("A.java", "class A { void a() {} }");
        final MethodMeasure measure = (method, context, out) -> out.ratio(3.0, 4.0);
        final Metric metric = metric(MetricLevel.METHOD, m -> measure);
        final List<Object> calls = new ArrayList<>();
        final ResultSink sink = new ResultSink() {
            @Override
            public void record(@NotNull Metric metric, @NotNull Object element, double value) {
                calls.add(List.of(metric, element, value));
            }

            @Override
            public void record(@NotNull Metric metric, @NotNull Object element, double numerator, double denominator) {
                calls.add(List.of(metric, element, numerator, denominator));
            }

            @Override
            public void record(@NotNull Metric metric, @NotNull String key, @NotNull PsiElement element,
                               double numerator, double denominator) {
                calls.add(List.of(metric, key, element, numerator, denominator));
            }
        };
        run(MetricPass.of(metric), sink, file);
        final PsiMethod a = FileElements.of(file).methods().getFirst();
        assertEquals(List.of(List.of(metric, a, 3.0, 4.0)), calls);
    }

    public void testAnAccumulatorIsStartedFedEveryFileAndFinished() {
        final PsiFile java = myFixture.addFileToProject("A.java", "class A {}");
        final PsiFile xml = myFixture.addFileToProject("notes.xml", "<notes/>");
        final List<String> calls = new ArrayList<>();
        final RunAccumulator accumulator = new RunAccumulator() {
            @Override
            public void start(@NotNull RunContext context) {
                calls.add("start");
            }

            @Override
            public void processFile(@NotNull PsiFile file) {
                calls.add("file:" + file.getName());
            }

            @Override
            public void finish(@NotNull ResultSink sink) {
                calls.add("finish");
            }
        };
        run(MetricPass.of(metric(MetricLevel.PROJECT, m -> accumulator)), new RecordingResultSink(), java, xml);
        assertEquals(List.of("start", "file:A.java", "file:notes.xml", "finish"), calls);
    }

    public void testPrepareComputesTheDeclaredInputs() {
        final int[] computed = {0};
        final RunInput<Object> input = RunInput.of("counted", context -> {
            computed[0]++;
            return new Object();
        });
        final RunAccumulator accumulator = new RunAccumulator() {
            @Override
            public void start(@NotNull RunContext context) {
                assertEquals("computed before begin", 1, computed[0]);
            }

            @Override
            public void processFile(@NotNull PsiFile file) {
            }

            @Override
            public void finish(@NotNull ResultSink sink) {
            }
        };
        final MetricPass pass = MetricPass.of(metric(MetricLevel.PROJECT, m -> accumulator).requiring(input));
        final RunContext context = context();
        pass.prepare(context);
        assertEquals(1, computed[0]);
        pass.begin(new RecordingResultSink(), context);
        pass.end();
        assertEquals(1, computed[0]);
    }
}
