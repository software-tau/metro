package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import java.util.Collection;
import java.util.List;

/**
 * How many values are inside the thresholds, in warning and in error.
 */
public record ZoneCounts(int ok, int warning, int error) {

    static final List<Severity> ZONES = List.of(Severity.OK, Severity.WARNING, Severity.ERROR);

    public static @NotNull ZoneCounts of(@NotNull Collection<Severity> zones) {
        int ok = 0;
        int warning = 0;
        int error = 0;
        for (Severity zone : zones) {
            switch (zone) {
                case OK -> ok++;
                case WARNING -> warning++;
                case ERROR -> error++;
                case NONE -> {
                }
            }
        }
        return new ZoneCounts(ok, warning, error);
    }

    /**
     * @return the zones of the current values of the elements that have one
     */
    public static @NotNull ZoneCounts current(@NotNull ChartData data) {
        return of(data.valued().stream().map(ChartElement::currentZone).toList());
    }

    public int get(@NotNull Severity zone) {
        return switch (zone) {
            case OK -> ok;
            case WARNING -> warning;
            case ERROR -> error;
            case NONE -> 0;
        };
    }
}
