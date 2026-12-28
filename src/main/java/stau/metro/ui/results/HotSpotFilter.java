package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.thresholds.Severity;

import java.util.List;
import java.util.function.Predicate;

/// The filters of the Summary, which judge each hot spot on its own: a class is not what its methods are, nor they what
/// it is.
///
/// @param name     what the names of the elements match ([NameFilter]), without spaces at the ends; empty for any name
/// @param severity the severity shown, or only the worst hot spots
/// @param metricId the metric that the hot spots have beyond a threshold; `null` for any
/// @param smell    the design smell that they have; `null` for any or none
record HotSpotFilter(@NotNull String name, @NotNull SeverityChoice severity, @Nullable String metricId,
                     @Nullable DesignSmell smell) {

    /// How many hot spots the choice of the worst ones leaves: what can be looked at in one sitting.
    static final int WORST_COUNT = 10;

    static final HotSpotFilter NONE = new HotSpotFilter("", SeverityChoice.ALL, null, null);

    /// What the drop-down link of the severity chooses. The worst ones are there, and not in a filter of their own, as
    /// they are the errors that matter most: choosing both would say nothing more.
    enum SeverityChoice {
        ALL, ERRORS, WARNINGS, WORST;

        private boolean matches(HotSpot hotSpot) {
            return switch (this) {
                case ALL, WORST -> true;
                case ERRORS -> hotSpot.severity() == Severity.ERROR;
                case WARNINGS -> hotSpot.severity() != Severity.ERROR;
            };
        }
    }

    boolean isActive() {
        return !equals(NONE);
    }

    /// Whether it leaves only the worst ones of those that pass the other filters.
    boolean isOfTheWorst() {
        return severity == SeverityChoice.WORST;
    }

    @NotNull HotSpotFilter withName(@NotNull String newName) {
        return new HotSpotFilter(newName, severity, metricId, smell);
    }

    @NotNull HotSpotFilter withSeverity(@NotNull SeverityChoice newSeverity) {
        return new HotSpotFilter(name, newSeverity, metricId, smell);
    }

    @NotNull HotSpotFilter withMetric(@Nullable String newMetricId) {
        return new HotSpotFilter(name, severity, newMetricId, smell);
    }

    @NotNull HotSpotFilter withSmell(@Nullable DesignSmell newSmell) {
        return new HotSpotFilter(name, severity, metricId, newSmell);
    }

    /// What tells whether a hot spot passes, but for the count of the worst ones, which depends on the others.
    @NotNull Predicate<HotSpot> predicate() {
        final Predicate<String> matchesName = name.isEmpty() ? element -> true : NameFilter.of(name);
        return hotSpot -> severity.matches(hotSpot)
                && (metricId == null || hotSpot.crossings().stream()
                .anyMatch(crossing -> crossing.metric().getId().equals(metricId)))
                && (smell == null || hotSpot.smells().stream().anyMatch(detected -> detected.smell() == smell))
                && isNamed(hotSpot, matchesName);
    }

    // By the name that its row shows or by its key, which is another one for the project and for the default package
    private static boolean isNamed(HotSpot hotSpot, Predicate<String> matchesName) {
        final String shown = HotSpotTableModel.name(hotSpot.level(), hotSpot.element());
        return matchesName.test(shown) || !shown.equals(hotSpot.element()) && matchesName.test(hotSpot.element());
    }

    /// @param hotSpots worst first
    /// @return those that pass, in the same order
    @NotNull List<HotSpot> apply(@NotNull List<HotSpot> hotSpots) {
        return hotSpots.stream().filter(predicate())
                .limit(isOfTheWorst() ? WORST_COUNT : Long.MAX_VALUE).toList();
    }
}
