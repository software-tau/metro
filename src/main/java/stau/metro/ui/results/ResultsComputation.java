package stau.metro.ui.results;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.util.concurrency.ThreadingAssertions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
/// of each table, only those with a warning if so asked and sorted, and the hot spots of the Summary.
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
    record Input(@NotNull MetricsRun run, @Nullable MetricsRun snapshot, @NotNull MetricsProfile profile,
                 boolean onlyWarnings, @NotNull Map<MetricLevel, MetricTableModel.Sort> sorts) {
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
        // With "only warnings" both sides keep the rows with a warning in either run
        final MetricsRun shownRun = input.onlyWarnings() ? run.filterRowsWithoutWarnings(input.profile(), snapshot) : run;
        ProgressManager.checkCanceled();
        final MetricsRun shownSnapshot = snapshot == null ? null
                : input.onlyWarnings() ? snapshot.filterRowsWithoutWarnings(input.profile(), run) : snapshot;
        final Map<MetricLevel, MetricTableModel.Rows> rows = new EnumMap<>(MetricLevel.class);
        for (MetricLevel level : MetricLevel.values()) {
            ProgressManager.checkCanceled();
            // The footer and the thresholds dialog read the whole runs, not the rows with a warning
            rows.put(level, MetricTableModel.rows(shownRun.getResults(level),
                    shownSnapshot == null ? null : shownSnapshot.getResults(level), run.getResults(level),
                    snapshot == null ? null : snapshot.getResults(level), input.profile(),
                    input.sorts().getOrDefault(level, MetricTableModel.Sort.WORST_FIRST)));
        }
        // The Summary looks at the whole runs
        final HotSpotReport report = HotSpotFinder.find(run, snapshot, input.profile());
        ProgressManager.checkCanceled();
        return new Output(rows, report, HotSpotGroups.group(report.hotSpots(), HotSpotGroups.typesOf(run)),
                HotSpotTexts.incompleteMetrics(run, snapshot));
    }
}
