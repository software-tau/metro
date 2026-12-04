package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Which elements add up to most of the total of a count metric.
 */
public record Concentration(@NotNull List<Row> rows, double total, int zeroCount, int valuedCount) {

    private static final double TOLERANCE = 1e-12;

    /**
     * @param share      fraction (0–1) of the total
     * @param cumulative fraction (0–1) of the total up to and including this row
     */
    public record Row(@NotNull String name, double value, double share, double cumulative, @NotNull Severity zone) {
    }

    public static @NotNull Concentration of(@NotNull List<ChartElement> elements) {
        final List<ChartElement> positive = new ArrayList<>();
        int valued = 0;
        for (ChartElement element : elements) {
            final Double value = element.current();
            if (value != null) {
                valued++;
                if (value > 0) {
                    positive.add(element);
                }
            }
        }
        positive.sort(Comparator.comparingDouble((ChartElement element) -> element.current()).reversed()
                .thenComparing(ChartElement::name));
        final double total = positive.stream().mapToDouble(ChartElement::current).sum();
        final List<Row> rows = new ArrayList<>(positive.size());
        double running = 0;
        for (ChartElement element : positive) {
            final double value = element.current();
            running += value;
            rows.add(new Row(element.name(), value, value / total, running / total, element.currentZone()));
        }
        return new Concentration(List.copyOf(rows), total, valued - positive.size(), valued);
    }

    /**
     * @return the fewest elements whose values add up to at least {@code fraction} of the total; 0 when it is 0
     */
    public int elementsFor(double fraction) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).cumulative() >= fraction - TOLERANCE) {
                return i + 1;
            }
        }
        return rows.size();
    }
}
