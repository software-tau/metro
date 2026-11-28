package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.thresholds.Severity;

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

    public int get(@NotNull Severity zone) {
        return switch (zone) {
            case OK -> ok;
            case WARNING -> warning;
            case ERROR -> error;
            case NONE -> 0;
        };
    }
}
