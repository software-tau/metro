package stau.metro.mcp;

import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunStart;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/// What the tools keep of a run: its hot spots, accepted or not, with what it takes to say where they are. The run
/// itself, which has the values of every element, is not kept: it goes when its tab is closed. Immutable.
///
/// @param measuredAt when it was measured, as ISO 8601
/// @param limits     the thresholds of the metrics of the hot spots
/// @param failed     the metrics without values, as they failed ([MetricsRun#getFailedMetrics])
/// @param partial    those that lack the values of some elements ([MetricsRun#getPartialMetrics])
record RunHotSpots(@NonNls @NotNull String measuredAt, @Nullable String scope, @Nullable String profile,
                   @NotNull RunStart start, @NotNull List<Place> places, @NotNull Map<Metric, List<Limit>> limits,
                   @NotNull Set<Metric> failed, @NotNull Set<Metric> partial) {

    /// A hot spot and where it is.
    ///
    /// @param keys    those that its element can have in the acceptances ([MetricsRun#possibleKeys])
    /// @param pointer its element, or `null` for one that is not a declaration, as a package
    record Place(@NotNull HotSpot hotSpot, @NotNull List<String> keys, @Nullable SmartPsiElementPointer<?> pointer) {

        // Without the values that the project accepts; null if it accepts them all
        private @Nullable Place without(Acceptances acceptances) {
            final List<Crossing> kept = hotSpot.crossings().stream().filter(crossing -> keys.stream().noneMatch(
                    key -> acceptances.covers(crossing.metric(), key, crossing.value(), crossing.limit()))).toList();
            return kept.isEmpty() ? null : new Place(
                    new HotSpot(hotSpot.level(), hotSpot.element(), kept, Change.NONE), keys, pointer);
        }
    }

    /// Finds the hot spots of a run that has finished; off the EDT, as they may be many. Reads no PSI.
    ///
    /// @param profile the profile whose thresholds make the hot spots
    static @NotNull RunHotSpots of(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        final List<Place> places = HotSpotFinder.find(run, null, profile).hotSpots().stream()
                .map(hotSpot -> new Place(hotSpot, run.possibleKeys(hotSpot.level(), hotSpot.element()),
                        isDeclaration(hotSpot.level()) ? run.getResults(hotSpot.level())
                                .getElementPointerForMeasuredObject(hotSpot.element()) : null)).toList();
        final Map<Metric, List<Limit>> limits = new HashMap<>();
        places.forEach(place -> place.hotSpot().crossings().forEach(crossing -> limits.computeIfAbsent(
                crossing.metric(), metric -> ThresholdResolver.warningLimits(profile.getMetricInstance(metric)))));
        return new RunHotSpots(run.getTimestamp().toIsoString(), run.getScopeName(), run.getProfileName(),
                RunStart.of(run), places, limits, run.getFailedMetrics(), run.getPartialMetrics());
    }

    private static boolean isDeclaration(MetricLevel level) {
        return level == MetricLevel.METHOD || level == MetricLevel.CLASS || level == MetricLevel.INTERFACE;
    }

    /// The hot spots without what the project accepts, the worst first.
    @NotNull List<Place> notAccepted(@NotNull Acceptances acceptances) {
        return places.stream().map(place -> place.without(acceptances)).filter(Objects::nonNull)
                .sorted((one, other) -> HotSpot.WORST_FIRST.compare(one.hotSpot(), other.hotSpot())).toList();
    }
}
