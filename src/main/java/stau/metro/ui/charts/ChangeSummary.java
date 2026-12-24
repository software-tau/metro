package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.Direction;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * What changed between the snapshot and the current run. Both zones use the current thresholds. An element that is
 * not compared with the snapshot ({@link ChartElement#notCompared()}) is left out of everything but its own count:
 * with its value only in the current run, the zones and the statistics of before and after would be those of
 * different elements, and tell of a change there was not.
 *
 * @param total       the elements compared, with those added and removed
 * @param notCompared the elements left out
 * @param neutral     true for metrics without a better direction: the ranking lists the biggest changes of either sign
 */
public record ChangeSummary(int total, int added, int removed, int notCompared, @NotNull ZoneCounts before,
                            @NotNull ZoneCounts after, @NotNull ZoneCounts addedZones, @Nullable Stats statsBefore,
                            @Nullable Stats statsAfter, boolean neutral, @NotNull List<Row> ranking) {

    private static final double TOLERANCE = 1e-12;

    public record Row(@NotNull String name, double before, double after, double delta,
                      @NotNull Severity zoneBefore, @NotNull Severity zoneAfter) {
    }

    /**
     * Mean, nearest-rank median and maximum.
     */
    public record Stats(double mean, double median, double max) {

        static @Nullable Stats of(@NotNull List<Double> values) {
            if (values.isEmpty()) {
                return null;
            }
            final double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
            final double mean = Arrays.stream(sorted).average().orElseThrow();
            final double median = sorted[(int) Math.ceil(0.5 * sorted.length) - 1];
            return new Stats(mean, median, sorted[sorted.length - 1]);
        }
    }

    public static @NotNull ChangeSummary of(@NotNull List<ChartElement> elements, @NotNull Direction direction) {
        int added = 0;
        int removed = 0;
        int notCompared = 0;
        final List<Severity> zonesBefore = new ArrayList<>();
        final List<Severity> zonesAfter = new ArrayList<>();
        final List<Severity> zonesAdded = new ArrayList<>();
        final List<Double> valuesBefore = new ArrayList<>();
        final List<Double> valuesAfter = new ArrayList<>();
        final List<Row> rows = new ArrayList<>();
        for (ChartElement element : elements) {
            if (element.notCompared()) {
                notCompared++;
                continue;
            }
            final Double before = element.previous();
            final Double after = element.current();
            if (before != null) {
                zonesBefore.add(element.previousZone());
                valuesBefore.add(before);
            }
            if (after != null) {
                zonesAfter.add(element.currentZone());
                valuesAfter.add(after);
            }
            if (before == null && after != null) {
                added++;
                zonesAdded.add(element.currentZone());
            } else if (before != null && after == null) {
                removed++;
            } else if (before != null) {
                final double delta = after - before;
                if (worsens(delta, direction)) {
                    rows.add(new Row(element.name(), before, after, delta, element.previousZone(),
                            element.currentZone()));
                }
            }
        }
        rows.sort(order(direction));
        return new ChangeSummary(elements.size() - notCompared, added, removed, notCompared,
                ZoneCounts.of(zonesBefore), ZoneCounts.of(zonesAfter), ZoneCounts.of(zonesAdded),
                Stats.of(valuesBefore), Stats.of(valuesAfter), direction == Direction.NEUTRAL, List.copyOf(rows));
    }

    /**
     * @return whether there are elements and none of them is compared, so that there is no change to tell of, nor the
     * lack of one: as when a filter of the table leaves only elements of files the snapshot did not measure
     */
    public boolean noneCompared() {
        return total == 0 && notCompared > 0;
    }

    private static boolean worsens(double delta, Direction direction) {
        if (Math.abs(delta) < TOLERANCE) {
            return false;
        }
        return switch (direction) {
            case HIGHER_IS_WORSE -> delta > 0;
            case HIGHER_IS_BETTER -> delta < 0;
            case NEUTRAL -> true;
        };
    }

    private static Comparator<Row> order(Direction direction) {
        final Comparator<Row> byChange = switch (direction) {
            case HIGHER_IS_WORSE -> Comparator.comparingDouble(Row::delta).reversed();
            case HIGHER_IS_BETTER -> Comparator.comparingDouble(Row::delta);
            case NEUTRAL -> Comparator.comparingDouble((Row row) -> Math.abs(row.delta())).reversed();
        };
        return byChange.thenComparing(Row::name);
    }
}
