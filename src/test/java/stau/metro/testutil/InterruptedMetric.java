package stau.metro.testutil;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.util.PsiModificationTracker;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Aggregation;
import stau.metro.core.ClassMeasure;
import stau.metro.core.LanguageSupport;
import stau.metro.core.MethodMeasure;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RunAccumulator;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/// A metric that computes what another computes, under the same id and with the same inputs, but whose steps real
/// write actions interrupt, for the tests that check that a run with writes gives the same values as one without.
///
/// At each of these points of a computation, the first attempt is interrupted before its work, the second right
/// after it (once it has reported its values and changed its state) and the third completes: the start of an
/// accumulator, the first file it processes that no [LanguageSupport] handles, the first one that a support handles,
/// and its finish; the first element of a measure (for a measure that a language support applies to its files too, the first element of
/// each). The write action ([WriteInterruption]) drops the PSI caches, which counts as a PSI change (see
/// [PsiModificationTracker]).
public final class InterruptedMetric implements Metric {

    /// The points of a computation where a step is interrupted. The two first files are told apart by whether a
    /// language support handles them, so that both are interrupted whatever the order of the traversal.
    public enum Point { START, FIRST_FILE, FIRST_LANGUAGE_FILE, FIRST_ELEMENT, FINISH }

    private final Metric metric;
    private final Project project;
    private final Map<Point, AtomicInteger> interruptions;

    /// @param interruptions where to count the interruptions at each point, shared by the metrics of a run
    public InterruptedMetric(@NotNull Metric metric, @NotNull Project project,
                             @NotNull Map<Point, AtomicInteger> interruptions) {
        this.metric = metric;
        this.project = project;
        this.interruptions = interruptions;
    }

    /// A map to count the interruptions of a run in.
    public static Map<Point, AtomicInteger> newCounts() {
        final Map<Point, AtomicInteger> counts = new ConcurrentHashMap<>();
        for (Point point : Point.values()) {
            counts.put(point, new AtomicInteger());
        }
        return counts;
    }

    @Override
    public @NotNull String getId() {
        return metric.getId();
    }

    @Override
    public @NotNull String getDisplayName() {
        return metric.getDisplayName();
    }

    @Override
    public @NotNull String getAbbreviation() {
        return metric.getAbbreviation();
    }

    @Override
    public @NotNull MetricLevel getLevel() {
        return metric.getLevel();
    }

    @Override
    public @NotNull Aggregation getAggregation() {
        return metric.getAggregation();
    }

    @Override
    public boolean isRecursive() {
        return metric.isRecursive();
    }

    @Override
    public @NotNull List<RunInput<?>> getInputs() {
        return metric.getInputs();
    }

    @Override
    public @NotNull MetricComputation createComputation() {
        return switch (metric.createComputation()) {
            case MethodMeasure measure -> {
                final Interrupted first = new Interrupted(Point.FIRST_ELEMENT);
                yield (MethodMeasure) (method, context, out) -> first.run(() -> measure.measure(method, context, out));
            }
            case ClassMeasure measure -> {
                final Interrupted first = new Interrupted(Point.FIRST_ELEMENT);
                yield (ClassMeasure) (aClass, context, out) -> first.run(() -> measure.measure(aClass, context, out));
            }
            case RunAccumulator accumulator -> new InterruptedAccumulator(accumulator);
        };
    }

    // The steps of an accumulator, interrupted at each point
    private final class InterruptedAccumulator implements RunAccumulator {

        private final RunAccumulator accumulator;
        private final Interrupted start = new Interrupted(Point.START);
        private final Interrupted firstFile = new Interrupted(Point.FIRST_FILE);
        private final Interrupted firstLanguageFile = new Interrupted(Point.FIRST_LANGUAGE_FILE);
        private final Interrupted finish = new Interrupted(Point.FINISH);
        private VirtualFile first = null;
        private VirtualFile firstOfLanguage = null;

        InterruptedAccumulator(RunAccumulator accumulator) {
            this.accumulator = accumulator;
        }

        @Override
        public void start(@NotNull RunContext context) {
            start.run(() -> accumulator.start(context));
        }

        @Override
        public void processFile(@NotNull PsiFile file) {
            final VirtualFile virtualFile = file.getVirtualFile();
            final boolean ofLanguage = LanguageSupport.forFile(file) != null;
            if (ofLanguage && firstOfLanguage == null) {
                firstOfLanguage = virtualFile;
            } else if (!ofLanguage && first == null) {
                first = virtualFile;
            }
            final Interrupted point = Objects.equals(virtualFile, first) ? firstFile
                    : Objects.equals(virtualFile, firstOfLanguage) ? firstLanguageFile : null;
            if (point == null) {
                accumulator.processFile(file);
            } else {
                point.run(() -> accumulator.processFile(file));
            }
        }

        @Override
        public void finish(@NotNull ResultSink sink) {
            finish.run(() -> accumulator.finish(sink));
        }

        @Override
        public void commit() {
            accumulator.commit();
        }

        @Override
        public void rollback() {
            accumulator.rollback();
        }
    }

    // One point: the first attempt is interrupted before the work, the second after it, and the rest run the work
    private final class Interrupted {

        private final Point point;
        private int attempts = 0;

        Interrupted(Point point) {
            this.point = point;
        }

        void run(Runnable work) {
            if (attempts == 0) {
                attempts++;
                interrupt();
            }
            work.run();
            if (attempts == 1) {
                attempts++;
                interrupt();
            }
        }

        private void interrupt() {
            interruptions.get(point).incrementAndGet();
            WriteInterruption.interrupt(project, () -> PsiManager.getInstance(project).dropPsiCaches());
        }
    }
}
