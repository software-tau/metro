package stau.metro.changes;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;

import java.util.List;

/// What the changes did to the metrics ([ChangesCheck]).
///
/// @param elements      the methods whose values got worse and the new ones beyond a threshold, then the classes and the
///                      interfaces likewise, and at the end those that got better; among those alike, what changed most
///                      goes first
/// @param files         how many files were compared
/// @param accepted      how many values would count as worse, or as new and beyond a threshold, if the project did not
///                      accept them
/// @param profileName   the name of the profile whose thresholds judge the values, or `null` if there is none
/// @param hasThresholds whether the profile judges some metric that can be compared
/// @param leftOut       the metrics that the profile judges and that are not compared ([ComparableMetrics])
/// @param conflicts     the names of the files that were not compared, as they have conflicts that are not resolved
/// @param failed        the metrics that could not be computed for some version of a file, as an error of the IDE makes
///                      them, so that what they would tell is not known
public record ChangesReport(@NotNull List<ElementChange> elements, int files, int accepted,
                            @Nullable @Nls String profileName, boolean hasThresholds, @NotNull List<Metric> leftOut,
                            @NotNull List<String> conflicts, @NotNull List<Metric> failed) {

    /// The elements of a kind.
    public @NotNull List<ElementChange> of(@NotNull ElementChange.Kind kind) {
        return elements.stream().filter(element -> element.kind() == kind).toList();
    }

    /// Whether some element got worse, or is new and beyond a threshold.
    public boolean isWorse() {
        return elements.stream().anyMatch(element -> element.kind() != ElementChange.Kind.BETTER);
    }

    /// Whether to tell it before a commit: if something got worse, unless it is only the totals of classes that were as
    /// far beyond their thresholds before ([ComparableMetrics#isTotal]). They grow with any new method, also when a long
    /// one is split as the help of the metrics recommends, and no method is worse for it.
    public boolean isWorthTellingBeforeCommit() {
        return elements.stream().anyMatch(ChangesReport::isMoreThanTotals);
    }

    private static boolean isMoreThanTotals(ElementChange element) {
        return element.kind() == ElementChange.Kind.NEW || element.kind() == ElementChange.Kind.WORSE
                && element.values().stream().anyMatch(value -> value.worse() && !isGrownTotal(value));
    }

    private static boolean isGrownTotal(ValueChange value) {
        return ComparableMetrics.isTotal(value.after().metric()) && value.before() != null
                && value.before().assessment().severity() == value.after().assessment().severity();
    }
}
