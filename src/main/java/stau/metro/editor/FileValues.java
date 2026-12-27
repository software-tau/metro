package stau.metro.editor;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.util.Key;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.run.FileElements;
import stau.metro.run.FileRowKeys;
import stau.metro.run.MetricPass;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;

/// The values of the [LocalMetrics] for the rows of one version of a file: the methods and classes a run gives a
/// value (Java), or the declarations of the rows of a [stau.metro.core.LanguageSupport] (Kotlin).
///
/// The values come from the computations of the metrics through a [MetricPass], as in a run, over the file alone:
/// the editor shows the value a run gives. They are kept in the user data of the file with its modification stamp,
/// so an edit of the file drops them and an edit elsewhere does not. Each metric is computed once per version of the
/// file, the first time it is asked for; the hints and the inspection share it. A computation that fails is not kept:
/// the metric has no value for that call, and the next one tries again, so a failure that passes (the IDE going dumb
/// in the middle of a pass, a transient error of the Kotlin Analysis API) does not hide the metric until the next edit.
///
/// Thread-safe: the passes of the daemon ask from their own threads, each inside a read action. Two threads asking
/// for the same metric at once may both compute it; the first result is kept.
final class FileValues {

    private static final Logger LOG = Logger.getInstance(FileValues.class);
    private static final Key<FileValues> KEY = Key.create("stau.metro.editor.values");

    private final PsiFile file;
    private final long stamp;
    // by metric id; each map has the value of each element, in document order for methods and with nested classes
    // first for classes, and is unmodifiable
    private final Map<String, Map<PsiElement, Double>> values = new ConcurrentHashMap<>();
    // the key of the row of each element, by level; each map is unmodifiable
    private final Map<MetricLevel, Map<PsiElement, String>> keys = new ConcurrentHashMap<>();
    // the metrics whose failure is already in the log for this version of the file, so that the retries of the daemon
    // do not repeat it
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    private FileValues(PsiFile file, long stamp) {
        this.file = file;
        this.stamp = stamp;
    }

    /// The values of the current version of the file.
    static @NotNull FileValues of(@NotNull PsiFile file) {
        final long stamp = file.getModificationStamp();
        final FileValues known = file.getUserData(KEY);
        if (known != null && known.stamp == stamp) {
            return known;
        }
        final FileValues fresh = new FileValues(file, stamp);
        file.putUserData(KEY, fresh);
        return fresh;
    }

    /// The key of the row of an element in the level, as a run of the file alone gives it ([FileRowKeys]); the keys of
    /// a level are computed once per version of the file, the first time that one is asked for. `null` if the element
    /// has no row of the level, or while the IDE is indexing.
    @Nullable String keyOf(@NotNull MetricLevel level, @NotNull PsiElement element) {
        return keys(level).get(element);
    }

    /// The keys of [#keyOf] for every element of the file with a row of the level; none while the IDE is indexing.
    @NotNull Map<PsiElement, String> keys(@NotNull MetricLevel level) {
        Map<PsiElement, String> known = keys.get(level);
        if (known == null) {
            try {
                known = FileRowKeys.of(file, level);
            } catch (IndexNotReadyException e) {
                return Map.of();
            }
            keys.putIfAbsent(level, known);
        }
        return known;
    }

    /// Forgets the values of the file, so that the next call to [#of] computes them again.
    @TestOnly
    static void drop(@NotNull PsiFile file) {
        file.putUserData(KEY, null);
    }

    /// The value of each element for each of the metrics, computing those not computed yet for this version of the
    /// file. A metric that is not local, that has no value in the file or whose computation failed maps to an empty
    /// map.
    ///
    /// @return by metric, in the order of the collection; unmodifiable
    @NotNull Map<Metric, Map<PsiElement, Double>> of(@NotNull Collection<? extends Metric> metrics) {
        final List<Metric> missing = new ArrayList<>();
        for (final Metric metric : metrics) {
            if (LocalMetrics.isLocal(metric) && !values.containsKey(metric.getId()) && !missing.contains(metric)) {
                missing.add(metric);
            }
        }
        if (!missing.isEmpty()) {
            compute(missing);
        }
        final Map<Metric, Map<PsiElement, Double>> result = new LinkedHashMap<>();
        for (final Metric metric : metrics) {
            result.put(metric, values.getOrDefault(metric.getId(), Map.of()));
        }
        return Collections.unmodifiableMap(result);
    }

    /// Whether the values of the metric are known for this version of the file, also when no element has one: not if it
    /// has not been asked for, nor if its computation failed.
    boolean isComputed(@NotNull Metric metric) {
        return values.containsKey(metric.getId());
    }

    // The metrics of one batch share a context and the elements of the file, as the metrics of a run share them for
    // a file; both are dropped with the batch
    private void compute(List<Metric> metrics) {
        try {
            final RunContext context = new SimpleRunContext(file.getProject(), new AnalysisScope(file));
            final FileElements elements = FileElements.of(file);
            for (final Metric metric : metrics) {
                ProgressManager.checkCanceled();
                final Map<PsiElement, Double> measured = measure(metric, context, elements);
                if (measured != null) {
                    values.putIfAbsent(metric.getId(), measured);
                }
            }
        } catch (IndexNotReadyException e) {
            // The IDE went dumb in the middle of the pass, so the metrics left have no value for now and nothing is
            // kept. We assume that the daemon passes again when the indexes are ready, as it does for its own passes
            // (not checked in a running IDE); the rest of the metrics would fail the same way
        }
    }

    // null if the computation failed, which is not kept
    private @Nullable Map<PsiElement, Double> measure(Metric metric, RunContext context, FileElements elements) {
        final Sink sink = new Sink();
        try {
            final MetricPass pass = MetricPass.of(metric);
            pass.prepare(context);
            pass.begin(sink, context);
            pass.processFile(file, elements);
            pass.end();
        } catch (RuntimeException | StackOverflowError | LinkageError e) {
            if (e instanceof ControlFlowException || e instanceof CancellationException
                    || e instanceof IndexNotReadyException) {
                throw e;
            }
            // the editor goes on without the metric for now and tries again in the next pass; a run reports the
            // failure
            if (reported.add(metric.getId())) {
                LOG.warn("Stau Metro could not compute " + metric.getId() + " for " + file.getName(), e);
            }
            return null;
        }
        return Collections.unmodifiableMap(sink.values);
    }

    // The value of each element: a ratio of nothing has none, as in the results of a run
    private static final class Sink implements ResultSink {

        private final Map<PsiElement, Double> values = new LinkedHashMap<>();

        @Override
        public void record(@NotNull Metric metric, @NotNull Object element, double value) {
            if (element instanceof PsiElement psi) {
                values.put(psi, value);
            }
        }

        @Override
        public void record(@NotNull Metric metric, @NotNull Object element, double numerator, double denominator) {
            if (denominator != 0.0) {
                record(metric, element, numerator / denominator);
            }
        }

        @Override
        public void record(@NotNull Metric metric, @NotNull String key, @NotNull PsiElement element,
                           double numerator, double denominator) {
            if (denominator != 0.0) {
                values.put(element, numerator / denominator);
            }
        }
    }

    /// Whether the element has a declaration to hang a hint or a problem from. The class that Java sees in a Kotlin
    /// file for its top-level functions and properties has none: its element is the file.
    static boolean isDeclared(@NotNull PsiElement element) {
        return !(element instanceof PsiFile);
    }

    /// The declarations ([#isDeclared]) that have a value for at least one of the metrics, in the order of their
    /// offsets in the file.
    static @NotNull List<PsiElement> rows(@NotNull Map<Metric, Map<PsiElement, Double>> values) {
        final Map<PsiElement, Integer> offsets = new IdentityHashMap<>();
        for (final Map<PsiElement, Double> byElement : values.values()) {
            for (final PsiElement element : byElement.keySet()) {
                if (isDeclared(element)) {
                    offsets.computeIfAbsent(element, each -> each.getTextRange().getStartOffset());
                }
            }
        }
        final List<PsiElement> rows = new ArrayList<>(offsets.keySet());
        rows.sort(Comparator.comparingInt(offsets::get));
        return rows;
    }
}
