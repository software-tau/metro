package stau.metro.ui.charts;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.results.EvolutionData;

import java.util.List;
import java.util.Map;

/// The evolution of a column of the results: the value of an element, the total and the mean, which are of different
/// sizes, each one in its own chart.
record ColumnEvolution(@NotNull EvolutionData data) implements Evolution<EvolutionData.Series> {

    @Override
    public @NotNull @Nls String title() {
        return MetroBundle.message("evolution.dialog.title", data.metric().getDisplayName(),
                LevelNames.shortName(data.metric().getLevel()));
    }

    @Override
    public @NotNull List<EvolutionData.Series> series() {
        return data.series();
    }

    @Override
    public @NotNull @Nls String seriesTitle(EvolutionData.@NotNull Series series) {
        return EvolutionSpec.seriesTitle(data, series);
    }

    @Override
    public boolean hasValues(EvolutionData.@NotNull Series series) {
        return EvolutionSpec.hasValues(data, series);
    }

    @Override
    public @NotNull Map<String, Object> build(EvolutionData.@NotNull Series series) {
        return EvolutionSpec.build(data, series);
    }

    @Override
    public @NotNull List<@NotNull String> summary(EvolutionData.@NotNull Series series) {
        return EvolutionSpec.summary(data, series);
    }

    @Override
    public @NotNull String subject() {
        return data.metric().getAbbreviation();
    }
}
