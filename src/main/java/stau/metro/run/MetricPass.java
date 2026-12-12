package stau.metro.run;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.KeyedMeasurement;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Measurement;
import stau.metro.core.MethodMeasure;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.ResultSink;
import stau.metro.core.RunAccumulator;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/// One metric through one run, from its [MetricComputation] to its values: [#prepare], [#begin], [#processFile] for
/// every traversed file, then [#end], each once (`processFile` once per file) and in this order, all on the thread
/// of the run. A pass serves one run: the computation it holds lives for it. The only place that tells the three
/// forms of computation apart.
///
/// A measure gets the methods or classes of each file from [FileElements] and reports each value to the sink of the
/// run, filed under the element it measured; an accumulator gets the files and reports itself. A file of a
/// [LanguageSupport] ([FileElements#support]) is measured, for a method, class or interface metric, by the
/// [LanguageMeasure] that the support gives for the metric (one per run), which reports each value with its key.
///
/// **Steps that run again.** `MetricsRunner` makes `begin`, each `processFile` and `end` a step that a write action may
/// interrupt and run again: once a step has completed it calls [#commit], and before it runs an interrupted step
/// again, [#rollback]; a step that failed is committed and then rolled back. The pass does not hold back the values a
/// step reports: the runner gives [#begin] a sink that keeps them until the step completes.
///
/// The pass does not isolate failures: an exception of the computation (or of the computation of a declared input)
/// reaches the caller unchanged. `MetricsRunner` isolates each call, so that a failure drops only this metric, for
/// the rest of the file or of the run (and stops using a pass whose `prepare` or `begin` failed); `MetricTestCase`
/// lets it fail the test. The calls must come in the order above: the pass keeps the sink and the context from
/// [#begin]. Not thread-safe.
public final class MetricPass {

    private final Metric metric;
    private final MetricComputation computation;
    private final ElementMeasurement measurement = new ElementMeasurement();
    private final KeyedMeasurement keyedMeasurement = new KeyedSinkMeasurement();
    // the measure of each language support met in the run, or null if it does not cover the metric
    private final Map<LanguageSupport, LanguageMeasure> languageMeasures = new HashMap<>();
    private RunContext context = null;

    private MetricPass(Metric metric, MetricComputation computation) {
        this.metric = metric;
        this.computation = computation;
    }

    /// A pass of the metric with a new computation, from [Metric#createComputation].
    public static @NotNull MetricPass of(@NotNull Metric metric) {
        return new MetricPass(metric, metric.createComputation());
    }

    /// The metric this pass calculates: what the runner names when it reports a failure, and what it records as
    /// calculated once the pass has begun. Never `null`.
    public @NotNull Metric metric() {
        return metric;
    }

    /// Computes the inputs the metric declares ([Metric#getInputs]), in order, in the context, which keeps them for
    /// the other metrics of the run. Called without a read action, before the traversal: an input may wait for
    /// indexing and takes its own read actions. An input that throws reaches the caller, and no later input is
    /// computed.
    ///
    /// @param context the context of the run
    public void prepare(@NotNull RunContext context) {
        for (final RunInput<?> input : metric.getInputs()) {
            context.get(input);
        }
    }

    /// Begins the run, inside a smart-mode read action: starts an accumulator ([RunAccumulator#start]); for a
    /// measure it only keeps the sink and the context.
    ///
    /// @param sink    where the values go until [#end] returns; the pass keeps it for the whole run
    /// @param context the same context as in [#prepare]
    public void begin(@NotNull ResultSink sink, @NotNull RunContext context) {
        this.context = context;
        measurement.sink = sink;
        switch (computation) {
            case MethodMeasure ignored -> {
            }
            case ClassMeasure ignored -> {
            }
            case RunAccumulator accumulator -> accumulator.start(context);
        }
    }

    /// Processes one traversed file, inside the read action of the traversal and under its progress indicator: a
    /// measure measures each of its elements in order, an accumulator gets the file. If the computation throws, the
    /// rest of the file goes unmeasured for this metric. If a write action interrupts it, the runner calls
    /// [#rollback] and then this again for the same file.
    ///
    /// @param elements the elements of `file`, shared by every pass of the file
    public void processFile(@NotNull PsiFile file, @NotNull FileElements elements) {
        switch (computation) {
            case MethodMeasure measure -> {
                final LanguageSupport support = elements.support();
                if (support != null) {
                    measureInLanguage(support, file);
                } else {
                    measureEach(elements.methods(), method -> measure.measure(method, context, measurement));
                }
            }
            case ClassMeasure measure -> {
                final LanguageSupport support = elements.support();
                if (support != null) {
                    measureInLanguage(support, file);
                } else {
                    measureEach(elements.classes(), aClass -> measure.measure(aClass, context, measurement));
                }
            }
            case RunAccumulator accumulator -> accumulator.processFile(file);
        }
    }

    // A file of a language support: the measure of that support for the metric, created the first time the run meets
    // the support; without one, the file gives no values
    private void measureInLanguage(LanguageSupport support, PsiFile file) {
        if (!languageMeasures.containsKey(support)) {
            languageMeasures.put(support, support.measure(metric));
        }
        final LanguageMeasure measure = languageMeasures.get(support);
        if (measure != null) {
            measure.measure(file, context, keyedMeasurement);
        }
    }

    // Measures each element in order, the measurement holding it only while it is measured; an exception ends the
    // loop and reaches the caller
    private <E> void measureEach(List<E> elements, Consumer<E> measure) {
        try {
            for (final E element : elements) {
                measurement.element = element;
                measure.accept(element);
            }
        } finally {
            measurement.element = null;
        }
    }

    /// Ends the run, inside a smart-mode read action: an accumulator reports its values ([RunAccumulator#finish]); a
    /// measure has nothing to do. Not called if the run is cancelled, or for a pass whose `begin` failed. If it
    /// throws, the values reported before the failure stay. It changes no state, so it may run again.
    public void end() {
        switch (computation) {
            case MethodMeasure ignored -> {
            }
            case ClassMeasure ignored -> {
            }
            case RunAccumulator accumulator -> accumulator.finish(measurement.sink);
        }
    }

    /// Keeps, as part of the run, what the step that has just completed ([#begin] or [#processFile]) changed in the
    /// state of an accumulator ([RunAccumulator#commit]); a measure keeps no state between steps.
    public void commit() {
        if (computation instanceof RunAccumulator accumulator) {
            accumulator.commit();
        }
    }

    /// Drops what the last step changed in the state of an accumulator since the last [#commit]
    /// ([RunAccumulator#rollback]): that step was interrupted, and the next one is about to run. Right after the
    /// commit of a step that failed, it drops only what a walk that the failure cut may have left.
    public void rollback() {
        if (computation instanceof RunAccumulator accumulator) {
            accumulator.rollback();
        }
    }

    // One per pass: a language measure gives the key with each value
    private final class KeyedSinkMeasurement implements KeyedMeasurement {

        @Override
        public void value(@NotNull String key, @NotNull PsiElement element, double value) {
            measurement.sink.record(metric, key, element, value, 1.0);
        }

        @Override
        public void ratio(@NotNull String key, @NotNull PsiElement element, double numerator, double denominator) {
            measurement.sink.record(metric, key, element, numerator, denominator);
        }
    }

    // One per pass, reused for every element; it holds the element only while it is being measured
    private final class ElementMeasurement implements Measurement {

        private ResultSink sink = null;
        private Object element = null;

        @Override
        public void value(double value) {
            sink.record(metric, element, value);
        }

        @Override
        public void ratio(double numerator, double denominator) {
            sink.record(metric, element, numerator, denominator);
        }
    }
}
