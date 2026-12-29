package stau.metro.breakdown;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.metrics.dependency.DependencyCycles;
import stau.metro.metrics.dependency.DependencyCycles.Place;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.RowKeys;

import java.util.function.DoubleConsumer;

/// What [CyclePopup] is asked to show: the dependency cycles of an element, those that a value of the metric Cyclic
/// Dependencies counts.
///
/// @param element the name of the element, as the results show it
/// @param value   the value of the metric for the element
/// @param place   where the element is in the cycles of the run
/// @param about   opens the help of the metric (Explain This Metric); called in the EDT
public record CycleRequest(@NotNull Metric metric, @NotNull String element, double value, @NotNull Place place,
                           @NotNull Runnable about) {

    /// The cycles of the element of a row of the results. Only looks in what the run keeps, so it can be asked in the EDT
    /// for a cell under the mouse.
    ///
    /// @param element the key of the row
    /// @param about   opens the help of the metric with the value given
    /// @return `null` if there is nothing to show: another metric, an element in no cycle, or results that keep none, as
    ///         those read from a file
    public static @Nullable CycleRequest of(@Nullable MetricsRun run, @NotNull Metric metric, @NotNull String element,
                                            @NotNull DoubleConsumer about) {
        final DependencyCycles cycles = run == null || !DependencyCycles.areCountedBy(metric)
                ? null : run.getDependencyCycles();
        if (cycles == null) {
            return null;
        }
        final MetricsResult results = run.getResults(metric.getLevel());
        final Double value = results.getValueForMetric(metric, element);
        if (value == null || value <= 0) {
            return null;
        }
        final Place place = DependencyCycles.ofPackages(metric) ? cycles.ofPackage(element)
                : cycles.ofClass(RowKeys.plain(element), fileOf(results, element));
        return place == null ? null : new CycleRequest(metric, element, value, place, () -> about.accept(value));
    }

    private static @Nullable VirtualFile fileOf(MetricsResult results, String element) {
        final SmartPsiElementPointer<?> pointer = results.getElementPointerForMeasuredObject(element);
        return pointer == null ? null : pointer.getVirtualFile();
    }

    /// Whether the cycles are between packages, and not between classes.
    boolean ofPackages() {
        return DependencyCycles.ofPackages(metric);
    }
}
