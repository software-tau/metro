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
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.ElementPlaces;
import stau.metro.run.MeasuredFiles;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// What the results window shows of a run, worked out off the EDT, as it takes a while on a large project: the rows
/// of each table, only those with a warning if so asked, sorted and filtered, and the hot spots of the Summary.
/// [MetricsDisplay] then gives them to its Swing models in the EDT.
final class ResultsComputation {

    private ResultsComputation() {
    }

    /// What the display shows, taken in the EDT.
    ///
    /// @param snapshot        the run it is compared with, or null
    /// @param profile         a copy of the profile of the results, which the EDT may change meanwhile
    /// @param onlyWarnings    whether the tables keep only the rows with a warning in either run
    /// @param sorts           the sort of the table of each level
    /// @param acceptances     the acceptances of the project, which the Summary and "only warnings" leave out
    /// @param showAccepted    whether they show what is accepted all the same, the Summary marking it
    /// @param partial         whether the run measured only some of the files ([MetricsRun#isPartial]): the Summary
    ///                        then resolves only the elements whose file it measured, and no aggregate, and the tables
    ///                        leave out the methods, classes and interfaces of the other files of the snapshot, and
    ///                        compare no aggregate
    /// @param snapshotPartial whether the snapshot did: the Summary then resolves no aggregate, and neither it nor the
    ///                        tables compare with the snapshot an element of the run that the snapshot does not have,
    ///                        unless it measured its file, nor do the tables compare any aggregate
    /// @param nameFilters     the name filter of the table of each level, none for a level without one
    /// @param onlyChanged     whether the tables keep, in a comparison, only the rows with a change
    record Input(@NotNull MetricsRun run, @Nullable MetricsRun snapshot, @NotNull MetricsProfile profile,
                 boolean onlyWarnings, @NotNull Map<MetricLevel, MetricTableModel.Sort> sorts,
                 @NotNull Acceptances acceptances, boolean showAccepted, boolean partial, boolean snapshotPartial,
                 @NotNull Map<MetricLevel, String> nameFilters, boolean onlyChanged) {

        /// Without name filters nor "only changed rows"
        Input(@NotNull MetricsRun run, @Nullable MetricsRun snapshot, @NotNull MetricsProfile profile,
              boolean onlyWarnings, @NotNull Map<MetricLevel, MetricTableModel.Sort> sorts,
              @NotNull Acceptances acceptances, boolean showAccepted, boolean partial, boolean snapshotPartial) {
            this(run, snapshot, profile, onlyWarnings, sorts, acceptances, showAccepted, partial, snapshotPartial,
                    Map.of(), false);
        }

        /// Without acceptances
        Input(@NotNull MetricsRun run, @Nullable MetricsRun snapshot, @NotNull MetricsProfile profile,
              boolean onlyWarnings, @NotNull Map<MetricLevel, MetricTableModel.Sort> sorts) {
            this(run, snapshot, profile, onlyWarnings, sorts, Acceptances.NONE, false, false, false);
        }
    }

    /// @param rows    the rows of the table of each level
    /// @param report  the hot spots of the run, compared with the snapshot
    /// @param grouped the hot spots of the report with the methods under their class
    /// @param notices the lines that name the failed and partial metrics, and the one that says that another version of
    ///                the plugin updated the baseline of the project, in plain text
    /// @param changed whether some element compared with the snapshot changed, also one that "only warnings" leaves
    ///                out of the tables; false without a snapshot
    /// @param places  where the elements of the run are, by which the Summary groups its hot spots
    /// @param staleBaseline whether one of the notices is that one of the baseline
    record Output(@NotNull Map<MetricLevel, MetricTableModel.Rows> rows, @NotNull HotSpotReport report,
                  @NotNull List<HotSpotGroup> grouped, @NotNull List<String> notices, boolean changed,
                  @NotNull ElementPlaces places, boolean staleBaseline) {

        /// The elements of each level that changed, those of the rows of its table: with "only warnings" every hot spot
        /// has a row too.
        @NotNull Map<MetricLevel, Set<String>> changedElements() {
            final Map<MetricLevel, Set<String>> elements = new EnumMap<>(MetricLevel.class);
            rows.forEach((level, ofLevel) -> elements.put(level, ofLevel.changed()));
            return elements;
        }
    }

    /// Works out what the display shows. Never in the EDT; it stops with a [com.intellij.openapi.progress.ProcessCanceledException]
    /// when its progress is cancelled, for instance by a newer update of the display.
    static @NotNull Output compute(@NotNull Input input) {
        ThreadingAssertions.assertBackgroundThread();
        final MetricsRun run = input.run();
        // The run and its view keep their keys; the snapshot and the acceptances are read with them
        final MetricsRun snapshot = input.snapshot() == null ? null : input.snapshot().withKeysOf(run);
        final Acceptances acceptances = input.acceptances().withKeysOf(run, input.profile());
        // A run of changed files did not measure the other files: the tables compare it with what it measured. Either
        // run of changed files makes the aggregates of one side cover only some files: the tables compare none
        final boolean partialComparison = snapshot != null && (input.partial() || input.snapshotPartial());
        final MetricsRun compared = !partialComparison ? snapshot : measuredOnly(snapshot, run, input.partial());
        // With "only warnings" both sides keep the rows with a warning in either run that is not accepted
        final Acceptances hidden = input.showAccepted() ? Acceptances.NONE : acceptances;
        final MetricsRun shownRun = input.onlyWarnings()
                ? run.filterRowsWithoutWarnings(input.profile(), compared, hidden) : run;
        ProgressManager.checkCanceled();
        final MetricsRun shownSnapshot = compared == null ? null
                : input.onlyWarnings() ? compared.filterRowsWithoutWarnings(input.profile(), run, hidden) : compared;
        // A snapshot of changed files did not measure the other files: their elements are not compared with it
        final MeasuredFiles measuredBefore =
                snapshot == null || !input.snapshotPartial() ? null : new MeasuredFiles(snapshot, run);
        final Map<MetricLevel, MetricTableModel.Rows> rows = new EnumMap<>(MetricLevel.class);
        boolean changed = false;
        for (MetricLevel level : MetricLevel.values()) {
            ProgressManager.checkCanceled();
            final MetricTableModel.Sort sort = input.sorts().getOrDefault(level, MetricTableModel.Sort.WORST_FIRST);
            final MetricTableModel.Rows levelRows;
            if (partialComparison && level.isAggregate()) {
                // Not compared at all: the rows of the run, "only warnings" by its own warnings, all of them not
                // compared, and the footer with the values of the run alone. The snapshot keeps only the same
                // elements, so that none is a removed row, while the table is still that of a comparison
                final MetricsResult results = run.getResults(level);
                final MetricsResult shownResults = input.onlyWarnings()
                        ? results.filterRowsWithoutWarnings(input.profile(), null, hidden) : results;
                final List<String> shownElements = List.of(shownResults.getMeasuredObjects());
                levelRows = MetricTableModel.rows(shownResults, compared.getResults(level).withRows(shownElements),
                        results, compared.getResults(level), input.profile(), sort, Set.copyOf(shownElements), true);
            } else {
                // The footer and the thresholds dialog read the whole runs, not the rows with a warning; of the
                // snapshot, what a run of changed files is compared with
                levelRows = MetricTableModel.rows(shownRun.getResults(level),
                        shownSnapshot == null ? null : shownSnapshot.getResults(level), run.getResults(level),
                        compared == null ? null : compared.getResults(level), input.profile(), sort,
                        measuredBefore == null ? Set.of() : notCompared(run, level, measuredBefore),
                        measuredBefore != null);
            }
            rows.put(level, levelRows.filtered(level, input.nameFilters().getOrDefault(level, ""),
                    input.onlyChanged()));
            // The elements not compared, all those of an aggregate level of a partial comparison, did not change
            changed = changed || !levelRows.changed().isEmpty()
                    || compared != null && input.onlyWarnings() && !(partialComparison && level.isAggregate())
                    && !MetricTableModel.changedElements(run.getResults(level), compared.getResults(level),
                    input.profile(), measuredBefore == null ? Set.of() : notCompared(run, level, measuredBefore))
                    .isEmpty();
        }
        // The Summary looks at the whole runs
        final HotSpotReport report = HotSpotFinder.find(run, snapshot, input.profile(), acceptances,
                input.showAccepted(), input.partial(), input.snapshotPartial());
        ProgressManager.checkCanceled();
        final boolean staleBaseline = hasStaleBaseline(input, report);
        return new Output(rows, report, HotSpotGroups.group(report.hotSpots(), HotSpotGroups.typesOf(run)),
                notices(input, snapshot, staleBaseline), changed, ElementPlaces.of(run), staleBaseline);
    }

    // With a hot spot that is not accepted, a baseline of another version is told: the value may be there, or be worse
    // than the accepted one, only for the version
    private static boolean hasStaleBaseline(@NotNull Input input, @NotNull HotSpotReport report) {
        return input.acceptances().isOfOtherVersion()
                && report.hotSpots().stream().anyMatch(hotSpot -> !hotSpot.isAccepted());
    }

    private static @NotNull List<String> notices(@NotNull Input input, @Nullable MetricsRun snapshot,
                                                 boolean staleBaseline) {
        final List<String> notices = new ArrayList<>(HotSpotTexts.incompleteMetrics(input.run(), snapshot));
        if (staleBaseline) {
            notices.add(MetroBundle.message("summary.baseline.other.version", input.acceptances().versionText(),
                    input.run().getPluginVersion(), MetroBundle.message("baseline.update.action")));
        }
        return notices;
    }

    /// The methods, classes or interfaces of the run whose file a snapshot of changed files did not measure
    /// ([MeasuredFiles]): the snapshot does not have them, and they are not new, only not compared with it.
    private static @NotNull Set<String> notCompared(@NotNull MetricsRun run, @NotNull MetricLevel level,
                                                    @NotNull MeasuredFiles measuredBefore) {
        final Set<String> notCompared = new HashSet<>();
        for (String element : run.getResults(level).getMeasuredObjects()) {
            if (!measuredBefore.measuredFileOf(level, element)) {
                notCompared.add(element);
            }
        }
        return Collections.unmodifiableSet(notCompared);
    }

    /// The snapshot as the tables compare a run with it when either is of the files changed since a reference: its
    /// packages, modules, file types and project only if the run has them, as neither those of a partial run nor those
    /// of a partial snapshot cover the files of the other, so that none is a removed row; and, for a partial run, its
    /// methods, classes and interfaces only if the run measured their file ([MeasuredFiles]): the others are not gone,
    /// so they are neither removed rows nor changed ones, nor part of the Total, the Average and the count of the
    /// footer. One gone from a class the run measured is still a removed row.
    ///
    /// @param partial whether the run is of changed files; otherwise the snapshot is
    private static @NotNull MetricsRun measuredOnly(@NotNull MetricsRun snapshot, @NotNull MetricsRun run,
                                                    boolean partial) {
        final MeasuredFiles measured = partial ? new MeasuredFiles(run, snapshot) : null;
        final Map<MetricLevel, List<String>> kept = new EnumMap<>(MetricLevel.class);
        for (MetricLevel level : MetricLevel.values()) {
            final List<String> elements = Arrays.asList(snapshot.getResults(level).getMeasuredObjects());
            if (level.isAggregate()) {
                final Set<String> ofRun = Set.copyOf(Arrays.asList(run.getResults(level).getMeasuredObjects()));
                kept.put(level, elements.stream().filter(ofRun::contains).toList());
            } else {
                kept.put(level, measured == null ? elements
                        : elements.stream().filter(element -> measured.covers(level, element)).toList());
            }
        }
        return snapshot.withRows(kept);
    }
}
