package stau.metro.breakdown;

import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;

import java.util.List;
import java.util.stream.Stream;

/// What the value of a metric for an element comes from, which [BreakdownPopup] shows: the parts of its code that add up
/// to it ([MetricBreakdown]) or, for a metric of the relations of a class, what it counts in groups ([MetricGroups]).
///
/// Immutable, and safe to keep: it holds no PSI but smart pointers.
public sealed interface ValueDetail permits MetricBreakdown, MetricGroups {

    /// The metrics whose detail is read from the code of the element: first those of a method and then those of a class.
    /// That of the coupling is not, as it needs the code of the whole project: it is in the results
    /// ([MetricGroups#ofCoupling]).
    List<Metric> METRICS = Stream.concat(MetricBreakdown.METRICS.stream(), MetricGroups.METRICS.stream()).toList();

    /// Whether the detail of the values of the metric is read from the code of the element ([#METRICS]).
    static boolean supports(@NotNull Metric metric) {
        return MetricBreakdown.supports(metric) || MetricGroups.supports(metric);
    }

    /// The detail of the value of the metric for the element that has the row, as its code is now.
    ///
    /// To be called inside a read action, off the EDT and with the indexes ready: it may resolve names.
    ///
    /// @return `null` if the metric has no detail or the element has no value for it
    static @Nullable ValueDetail of(@NotNull Metric metric, @NotNull PsiElement element) {
        return MetricGroups.supports(metric) ? MetricGroups.of(metric, element) : MetricBreakdown.of(metric, element);
    }

    @NotNull Metric metric();

    /// The element whose value it is; it may be gone when the code changes.
    @NotNull SmartPsiElementPointer<PsiElement> element();

    /// The name of the element, as the results show it: `p.Shop.total(int)`.
    @NotNull String name();

    /// The value of the metric.
    int value();
}
