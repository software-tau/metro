package stau.metro.ui.charts;

import org.jetbrains.annotations.NotNull;
import stau.metro.thresholds.Severity;

import java.util.List;

/**
 * One row of a {@link RankingTable}: the element, its bar (drawn by magnitude, in the colour of its zone) and the
 * texts of the remaining columns.
 *
 * @param name    what finds the element in the results table
 * @param display what the first column shows
 */
public record RankingRow(@NotNull String name, @NotNull String display, double bar, @NotNull Severity zone,
                         @NotNull List<String> texts) {

    public RankingRow(@NotNull String name, double bar, @NotNull Severity zone, @NotNull List<String> texts) {
        this(name, name, bar, zone, texts);
    }
}
