package stau.metro.ui.results;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.util.concurrency.ThreadingAssertions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.hotspots.HotSpotGroup;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/// What the results window shows of a run, worked out off the EDT, as it takes a while on a large project: the rows
/// of each table, only those with a warning if so asked, sorted and filtered, and the hot spots of the Summary.
/// [MetricsDisplay] then gives them to its Swing models in the EDT.
final class ResultsComputation {

    private ResultsComputation() {
    }

    /// What the display shows, taken in the EDT.
    ///
    /// @param snapshot     the run it is compared with, or null
    /// @param profile      a copy of the profile of the results, which the EDT may change meanwhile
    /// @param onlyWarnings whether the tables keep only the rows with a warning in either run
    /// @param sorts        the sort of the table of each level
    /// @param acceptances  the acceptances of the project, which the Summary and "only warnings" leave out
    /// @param showAccepted whether they show what is accepted all the same, the Summary marking it
    /// @param partial      whether the run measured only some of the files ([MetricsRun#isPartial]): the Summary then
    ///                     resolves only the elements it measured, and no aggregate
    /// @param nameFilters  the name filter of the table of each level, none for a level without one
    /// @param onlyChanged  whether the tables keep, in a comparison, only the rows with a change
    record Input(@NotNull MetricsRun run, @Nullable MetricsRun snapshot, @NotNull MetricsProfile profile,
                 boolean onlyWarnings, @NotNull Map<MetricLevel, MetricTableModel.Sort> sorts,
                 @NotNull Acceptances acceptances, boolean showAccepted, boolean partial,
                 @NotNull Map<MetricLevel, String> nameFilters, boolean onlyChanged) {

        /// Without name filters nor "only changed rows"
        Input(@NotNull MetricsRun run, @Nullable MetricsRun snapshot, @NotNull MetricsProfile profile,
              boolean onlyWarnings, @NotNull Map<MetricLevel, MetricTableModel.Sort> sorts,
              @NotNull Acceptances acceptances, boolean showAccepted, boolean partial) {
            this(run, snapshot, profile, onlyWarnings, sorts, acceptances, showAccepted, partial, Map.of(), false);
        }

        /// Without acceptances
        Input(@NotNull MetricsRun run, @Nullable MetricsRun snapshot, @NotNull MetricsProfile profile,
              boolean onlyWarnings, @NotNull Map<MetricLevel, MetricTableModel.Sort> sorts) {
            this(run, snapshot, profile, onlyWarnings, sorts, Acceptances.NONE, false, false);
        }
    }

    /// @param rows    the rows of the table of each level
    /// @param report  the hot spots of the run, compared with the snapshot
    /// @param grouped the hot spots of the report with the methods under their class
    /// @param notices the lines that name the failed and partial metrics, in plain text
    record Output(@NotNull Map<MetricLevel, MetricTableModel.Rows> rows, @NotNull HotSpotReport report,
                  @NotNull List<HotSpotGroup> grouped, @NotNull List<String> notices) {
    }

    /// Works out what the display shows. Never in the EDT; it stops with a [com.intellij.openapi.progress.ProcessCanceledException]
    /// when its progress is cancelled, for instance by a newer update of the display.
    static @NotNull Output compute(@NotNull Input input) {
        ThreadingAssertions.assertBackgroundThread();
        final MetricsRun run = input.run();
        final MetricsRun snapshot = input.snapshot();
        // With "only warnings" both sides keep the rows with a warning in either run that is not accepted
        final Acceptances hidden = input.showAccepted() ? Acceptances.NONE : input.acceptances();
        final MetricsRun shownRun = input.onlyWarnings()
                ? run.filterRowsWithoutWarnings(input.profile(), snapshot, hidden) : run;
        ProgressManager.checkCanceled();
        final MetricsRun shownSnapshot = snapshot == null ? null
                : input.onlyWarnings() ? snapshot.filterRowsWithoutWarnings(input.profile(), run, hidden) : snapshot;
        final Map<MetricLevel, MetricTableModel.Rows> rows = new EnumMap<>(MetricLevel.class);
        for (MetricLevel level : MetricLevel.values()) {
            ProgressManager.checkCanceled();
            // The footer and the thresholds dialog read the whole runs, not the rows with a warning
            rows.put(level, MetricTableModel.rows(shownRun.getResults(level),
                    shownSnapshot == null ? null : shownSnapshot.getResults(level), run.getResults(level),
                    snapshot == null ? null : snapshot.getResults(level), input.profile(),
                    input.sorts().getOrDefault(level, MetricTableModel.Sort.WORST_FIRST))
                    .filtered(level, input.nameFilters().getOrDefault(level, ""), input.onlyChanged()));
        }
        // The Summary looks at the whole runs
        final HotSpotReport report = HotSpotFinder.find(run, snapshot, input.profile(), input.acceptances(),
                input.showAccepted(), input.partial());
        ProgressManager.checkCanceled();
        return new Output(rows, report, HotSpotGroups.group(report.hotSpots(), HotSpotGroups.typesOf(run)),
                HotSpotTexts.incompleteMetrics(run, snapshot));
    }
}
