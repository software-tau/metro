package stau.metro.breakdown;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.help.RowContext;
import stau.metro.metrics.dependency.DependencyCouplings;
import stau.metro.metrics.dependency.DependencyCouplings.Coupling;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.RowKeys;
import stau.metro.ui.help.ExplanationDialog;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/// What [BreakdownPopup] is asked to show.
///
/// @param metric   a metric whose values have a detail ([ValueDetail#supports]) or that counts the coupling
/// @param element  finds the PSI element whose value it is, or gives `null` if it is gone; called in a background
///                 thread, inside a read action
/// @param coupling gives what the value counts, for a metric of the coupling; `null` for any other, which is read from the code
/// @param shown    the value that the user sees where the popup is asked for, if it may be older than the code: the
///                 popup says when it is not the value of now; `null` if it cannot be
/// @param about    opens the help of the metric (Explain This Metric); called in the EDT
public record BreakdownRequest(@NotNull Metric metric, @NotNull Supplier<?> element, @Nullable Supplier<Coupling> coupling,
                               @Nullable Double shown, @NotNull Consumer<ValueDetail> about) {

    /// The value of now, whose help is that of the metric with the element and the thresholds given.
    ///
    /// @param thresholds gives a metric as the profile that judges the value has it
    public static @NotNull BreakdownRequest of(@NotNull Project project, @NotNull Metric metric,
                                               @NotNull Supplier<?> element,
                                               @NotNull Function<Metric, MetricInstance> thresholds) {
        return new BreakdownRequest(metric, element, null, null, detail -> {
            final MetricInstance instance = thresholds.apply(metric);
            new ExplanationDialog(project).show(instance,
                    RowContext.of(instance, detail.name(), detail.value()), thresholds);
        });
    }

    /// The value of a row of the results. Only looks in what the run keeps, so it can be asked in the EDT for a cell under
    /// the mouse.
    ///
    /// @param element the key of the row
    /// @param about   opens the help of the metric
    /// @return `null` if there is nothing to show: a metric without a detail, a value of 0, or results whose code or
    ///         whose couplings are not known, as those read from a file
    public static @Nullable BreakdownRequest ofRow(@NotNull MetricsRun run, @NotNull Metric metric,
                                                   @NotNull String element, @NotNull Consumer<ValueDetail> about) {
        final MetricsResult results = run.getResults(metric.getLevel());
        final Double value = results.getValueForMetric(metric, element);
        final SmartPsiElementPointer<?> pointer = results.getElementPointerForMeasuredObject(element);
        if (value == null || value <= 0 || pointer == null) {
            return null;
        }
        final Supplier<Coupling> coupling = couplingOf(run, metric, element, value, pointer);
        return coupling == null && !ValueDetail.supports(metric) ? null
                : new BreakdownRequest(metric, () -> results.getElementForMeasuredObject(element), coupling, value, about);
    }

    // What the value counts, and nothing if it is not as many: the value would be of another class
    private static @Nullable Supplier<Coupling> couplingOf(MetricsRun run, Metric metric, String element, double value,
                                                           SmartPsiElementPointer<?> pointer) {
        final DependencyCouplings couplings =
                DependencyCouplings.areCountedBy(metric) ? run.getDependencyCouplings() : null;
        if (couplings == null) {
            return null;
        }
        final String name = RowKeys.plain(element);
        final VirtualFile file = pointer.getVirtualFile();
        final Integer size = couplings.size(metric, name, file);
        return size == null || size != value ? null : () -> couplings.of(metric, name, file);
    }

    /// The same request from a place that shows this value.
    public @NotNull BreakdownRequest showing(@Nullable Double value) {
        return new BreakdownRequest(metric, element, coupling, value, about);
    }

    /// The detail of the value. To be called as [ValueDetail#of].
    ///
    /// @return `null` if the element has no value now
    @Nullable ValueDetail detailOf(@NotNull PsiElement found) {
        return coupling == null ? ValueDetail.of(metric, found) : MetricGroups.ofCoupling(metric, found, coupling.get());
    }
}
