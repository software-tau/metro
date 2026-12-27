package stau.metro.ui.charts;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/// What [EvolutionDialog] shows over the runs of the history: a column of the results ([ColumnEvolution]) or their hot
/// spots ([HotSpotEvolution]).
///
/// @param <S> the series, of which the dialog draws one at a time
interface Evolution<S> {

    /// @return the title of the dialog
    @NotNull @Nls String title();

    /// @return the series to choose from, the one shown first at the start
    @NotNull List<S> series();

    /// @return the name of the series in the selector
    @NotNull @Nls String seriesTitle(@NotNull S series);

    /// @return whether the series has something to draw
    boolean hasValues(@NotNull S series);

    /// @return the lets-plot specification of the chart of the series
    @NotNull Map<String, Object> build(@NotNull S series);

    /// @return the sentences under the chart
    @NotNull List<@NotNull String> summary(@NotNull S series);

    /// @return what the name of the file of the chart begins with
    @NotNull String subject();
}
