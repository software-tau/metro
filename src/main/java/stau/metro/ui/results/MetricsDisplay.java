package stau.metro.ui.results;

import com.intellij.ide.ui.LafManagerListener;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.IdeFocusManager;
import com.intellij.pom.Navigatable;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.TableSpeedSearch;
import com.intellij.util.Alarm;
import com.intellij.util.concurrency.ThreadingAssertions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.concurrency.CancellablePromise;
import stau.metro.breakdown.BreakdownItems;
import stau.metro.breakdown.BreakdownRequest;
import stau.metro.breakdown.CycleItems;
import stau.metro.breakdown.CycleRequest;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.frequency.ChangeFrequencyCounter;
import stau.metro.help.RowContext;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotHistory;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.MetricTableSpecification;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.help.ExplanationDialog;
import stau.metro.ui.map.MapElement;
import stau.metro.ui.map.MapHost;
import stau.metro.ui.map.MapPanel;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.table.*;
import java.awt.*;
import java.time.LocalDate;
import java.util.*;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/// The tabs of the results: the Summary, the map and a table for each level.
///
/// What they show is worked out off the EDT ([ResultsComputation]): the rows kept by "only warnings", their sort and
/// the hot spots. The methods that change the results change the state of the display at once, in the EDT, and ask
/// for an update; meanwhile the tabs show the previous results under a loading state ([UpdatingLayer]). A newer update
/// cancels the one in course, and only the last one is shown, in the EDT, where the Swing models take it.
///
/// A large table works out off the EDT, in the same way, the rows of another sort, name filter or "only changed rows"
/// (see [MetricTableModel#ROWS_OFF_EDT]), under the same loading state, which then veils only the table, not the filter
/// field above it; its name filter waits for the typing to pause. In a view the loading state shows only once the work
/// has lasted a moment, so that a short one does not flash it.
public final class MetricsDisplay {

    private static final Logger LOG = Logger.getInstance(MetricsDisplay.class);
    // How long the filter of a large table waits for the next key typed in its field
    static final int FILTER_DELAY_MILLIS = 250;
    // How long work off the EDT lasts before the loading state shows
    private static final int VEIL_DELAY_MILLIS = 150;

    private final Project project;
    private final Map<MetricLevel, ResultsTable> tables = new EnumMap<>(MetricLevel.class);
    private final Map<MetricLevel, TableColumnLayout> layouts = new EnumMap<>(MetricLevel.class);
    private final Map<MetricLevel, ResultsFooter> footers = new EnumMap<>(MetricLevel.class);
    // The field above the table of each level, whose text keeps only the rows with a name that matches it
    private final Map<MetricLevel, SearchTextField> filterFields = new EnumMap<>(MetricLevel.class);
    // What says, beside that field, that a filter hides rows of the table
    private final Map<MetricLevel, HiddenRowsNotice> hiddenRowsNotices = new EnumMap<>(MetricLevel.class);
    // What filters the table of each level by the text of its field, and what waits for the typing to pause before,
    // for a large table, while the view of the display lasts; null without one
    private final Map<MetricLevel, Runnable> filterRequests = new EnumMap<>(MetricLevel.class);
    private @Nullable Alarm filterAlarm = null;
    // What waits before the loading state shows, while the view of the display lasts; null without one
    private @Nullable Alarm veilAlarm = null;
    private final Runnable showVeil = this::showUpdatingLayer;
    // Whether the tables are taking an update, during which the loading state does not follow them
    private boolean takingUpdate = false;
    // The lifetime of the view of the display, null without one: rows worked out off the EDT after it are not shown
    private @Nullable Disposable viewLifetime = null;
    // The component of the tab of each level: the scroll pane of its table and, below it, its footer
    private final Map<MetricLevel, JComponent> tabs = new EnumMap<>(MetricLevel.class);
    // The scroll pane of the table of each level, what the loading state veils while its rows are worked out
    private final Map<MetricLevel, JScrollPane> scrollPanes = new EnumMap<>(MetricLevel.class);
    private final JTabbedPane tabbedPane = new ResultsTabs();
    private final UpdatingLayer updatingLayer = new UpdatingLayer();
    private final JLayer<JComponent> layer = new JLayer<>(tabbedPane, updatingLayer);
    // Accept... and Remove Acceptance of the Summary and of the cells
    private final AcceptanceActions acceptanceActions;
    private final SummaryPanel summaryPanel;
    private final MapPanel mapPanel;
    private final ResultsAutoscroll autoscroll = new ResultsAutoscroll();
    // "Only warnings": the tables show the rows with a warning; the runs kept here, and the Summary, are whole
    private boolean showOnlyWarnings = false;
    // "Only changed rows": in a comparison, the tables show the rows with a change; off when the comparison ends
    private boolean showOnlyChanged = false;
    // Whether the Summary and "only warnings" show what the acceptances of the project cover
    private boolean showAccepted = false;
    private @Nullable MetricsRun currentRun = null;
    private @Nullable MetricsRun snapshotRun = null;
    private @Nullable HotSpotReport summaryReport = null;
    private @Nullable MetricsProfile profile = null;
    // The specification of the layouts: the one setMetricsResults was given
    private @Nullable MetricDisplaySpecification displaySpecification = null;

    // What the update shown last was worked out from, null until one is shown. While a newer update is worked out the
    // tables still show the rows of this run, with this profile; what the fields above say may already be newer.
    private @Nullable ResultsComputation.Input shownInput = null;
    // The update being worked out off the EDT, null when the tabs show the state above
    private @Nullable CancellablePromise<ResultsComputation.Output> pending = null;
    // The commits of the hot spots shown, being counted off the EDT; null when none are
    private @Nullable CancellablePromise<ChangeFrequency> pendingFrequency = null;
    private @Nullable CancellablePromise<HotSpotTrend> pendingTrend = null;
    // Whether some value of the update shown last is another one in the snapshot; false without a comparison
    private boolean comparisonChanged = false;
    // What the Summary offers to do with results that do not have the design smells, or whose baseline is of another
    // version of the plugin; null for nothing
    private @Nullable Runnable findSmells = null;
    private @Nullable Runnable updateBaseline = null;
    // Runs in the EDT after an update is shown and after "only changed rows" is turned on or off
    private @Nullable Runnable shownListener = null;
    // The number of updates asked for: only the last one is shown
    private int requested = 0;
    // What the next update shown does besides giving the tables their rows. An update cancelled by a newer one leaves
    // it to that one: the flags add up until an update is shown.
    private boolean newModels = false;
    private TabChange tabChange = TabChange.NONE;
    private boolean selectInitialTab = false;

    /// What an update does to the level tabs; of two, the one later in this order does what the other does
    private enum TabChange {
        /// Nothing
        NONE,
        /// Retitles them and adds those of the levels that now have rows ([#insertTabsOfNewLevels])
        ADD_NEW,
        /// Shows only those with rows, in order, and keeps the tab selected ([#showLevelsWithRowsKeepingSelection])
        KEEP_SELECTION,
        /// Shows only those with rows, in order ([#showLevelsWithRows])
        RESET
    }

    // The tabs before those of the levels
    private static final int SUMMARY_TAB = 0;
    private static final int MAP_TAB = 1;
    private static final int FIRST_LEVEL_TAB = 2;

    // The order the tabs have until the first results arrive; setMetricsResults then puts them in that of MetricLevel
    private static final List<MetricLevel> INITIAL_TABS = List.of(MetricLevel.PROJECT, MetricLevel.FILE_TYPE,
            MetricLevel.MODULE, MetricLevel.PACKAGE, MetricLevel.CLASS, MetricLevel.INTERFACE, MetricLevel.METHOD);

    public MetricsDisplay(@NotNull Project project) {
        this.project = project;
        acceptanceActions = new AcceptanceActions(project, () -> currentRun);
        summaryPanel = new SummaryPanel(this::locate, this::showInTable, acceptanceActions, this::explain);
        summaryPanel.setMetricItems(this::chartItems);
        summaryPanel.setBreakdownItems(this::breakdownItems);
        summaryPanel.setCycleItems(this::cycleItems);
        summaryPanel.setPromptItems(hotSpot -> currentRun == null || profile == null ? List.of()
                : CopyPromptAction.of(project, currentRun, profile, hotSpot));
        summaryPanel.setElementItems((level, element) -> currentRun == null ? List.of()
                : ExcludePackageAction.of(project, level, currentRun.getResults(level), element));
        summaryPanel.setShowAccepted(show -> {
            setShowAccepted(show);
            baselineChanged();
        });
        summaryPanel.setShowUnchanged(() -> setShowOnlyChanged(false));
        final StauMetroConfig config = StauMetroConfig.getInstance();
        summaryPanel.setGroupByPackage(config.isGroupByPackage());
        summaryPanel.rememberSort(config.getSummarySort(), config::setSummarySort);
        mapPanel = new MapPanel(project, MetricsView.TOOL_WINDOW_ID, new Host());
        tabbedPane.add(MetroBundle.message("summary.tab"), summaryPanel.getComponent());
        tabbedPane.add(MetroBundle.message("map.tab"), mapPanel.getComponent());
        for (MetricLevel level : INITIAL_TABS) {
            final ResultsTable table = new ResultsTable();
            tables.put(level, table);
            setupTable(table, project);
            table.setRunSource(() -> currentRun);
            table.setAcceptances(acceptanceActions);
            if (ResultsMap.LEVELS.contains(level)) {
                table.setShowOnMap(this::showOnMap);
            }
            final JScrollPane scrollPane = ScrollPaneFactory.createScrollPane(table, true);
            scrollPanes.put(level, scrollPane);
            final ResultsFooter footer = new ResultsFooter(table);
            footers.put(level, footer);
            footer.follow(scrollPane);
            final HiddenRowsNotice hiddenRowsNotice = new HiddenRowsNotice(table, () -> showAllRows(level));
            hiddenRowsNotices.put(level, hiddenRowsNotice);
            final WrappingRow filters = new WrappingRow();
            filters.setBorder(SummaryFilterBar.border());
            filters.addField(createFilterField(level));
            filters.add(hiddenRowsNotice.getComponent());
            final JPanel tab = new JPanel(new BorderLayout());
            tab.add(filters, BorderLayout.NORTH);
            tab.add(scrollPane, BorderLayout.CENTER);
            tab.add(footer.getPane(), BorderLayout.SOUTH);
            tabs.put(level, tab);
            tabbedPane.add(LevelNames.tabName(level), tab);
            final TableColumnLayout layout = new TableColumnLayout(table);
            layouts.put(level, layout);
            // The table recreates its columns with default renderers whenever the model's structure changes
            table.setStructureListener(() -> {
                if (displaySpecification != null) {
                    table.installRenderers();
                    layout.rebuilt(displaySpecification.getSpecification(level));
                }
                footer.refresh();
                refreshHiddenRowsNotice(level);
            });
            table.setRowsListener(() -> {
                footer.rowsChanged();
                refreshHiddenRowsNotice(level);
            });
        }
    }

    private void refreshHiddenRowsNotice(MetricLevel level) {
        final ResultsComputation.Input shown = shownInput;
        hiddenRowsNotices.get(level).refresh(
                shown != null && !shown.showAccepted() && !shown.acceptances().isEmpty());
    }

    // The link of a table whose filters hide rows: turns them off. "Only changed rows" is of every table, and so is
    // "only warnings", which the settings remember, as when it is turned off in the toolbar.
    private void showAllRows(MetricLevel level) {
        filterFields.get(level).setText("");
        if (filterAlarm != null) {
            filterAlarm.cancelRequest(filterRequests.get(level));
        }
        filterRequests.get(level).run();
        setShowOnlyChanged(false);
        if (showOnlyWarnings) {
            StauMetroConfig.getInstance().setShowOnlyWarnings(false);
            setShowOnlyWarnings(false);
            if (currentRun != null) {
                update(TabChange.ADD_NEW);
            }
        }
    }

    // The field of the filter by name of a level: the rows follow what is typed, which is kept when new results come
    private SearchTextField createFilterField(MetricLevel level) {
        final SearchTextField field = new SearchTextField(false);
        filterRequests.put(level, () -> {
            if (tables.get(level).getModel() instanceof MetricTableModel model) {
                model.setNameFilter(field.getText());
            }
        });
        field.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent event) {
                filterChanged(level);
            }
        });
        filterFields.put(level, field);
        retextFilterField(field);
        return field;
    }

    // The text of the filter field of a level changed: a small table filters at once; a large one, which filters off
    // the EDT, once the typing pauses, so that it does not filter for every key. A newer text replaces the one waiting.
    private void filterChanged(MetricLevel level) {
        final Runnable request = filterRequests.get(level);
        final Alarm alarm = filterAlarm;
        if (alarm != null) {
            alarm.cancelRequest(request);
        }
        if (alarm != null && tables.get(level).getModel() instanceof MetricTableModel model && model.worksOffEdt()) {
            alarm.addRequest(request, FILTER_DELAY_MILLIS);
        } else {
            request.run();
        }
    }

    /// The lifetime of the view of the display, its tab. While it lasts the name filter of a large table waits for the
    /// typing in its field to pause, and the loading state for the work to last a moment (without one they filter as
    /// each key is typed and show at once), and the columns follow the scale and the font of the IDE. When it ends, the
    /// update and the rows of a table being worked out off the EDT are cancelled and not shown: give it before the first
    /// results.
    void setViewLifetime(@NotNull Disposable lifetime) {
        final Alarm alarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, lifetime);
        filterAlarm = alarm;
        veilAlarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, lifetime);
        viewLifetime = lifetime;
        summaryPanel.filters().setViewLifetime(lifetime);
        // Told before the components take the fonts that the widths are measured with, which they do in the same event
        ApplicationManager.getApplication().getMessageBus().connect(lifetime)
                .subscribe(LafManagerListener.TOPIC, lookAndFeel -> SwingUtilities.invokeLater(() -> {
                    if (viewLifetime == lifetime) {
                        followLook();
                    }
                }));
        Disposer.register(lifetime, () -> {
            if (filterAlarm == alarm) {
                filterAlarm = null;
                veilAlarm = null;
                viewLifetime = null;
            }
        });
    }

    private void followLook() {
        layouts.values().forEach(TableColumnLayout::followLook);
        summaryPanel.hotSpotTable().followLook();
    }

    // For tests: what waits for the typing to pause, null without a view
    @Nullable Alarm filterAlarm() {
        return filterAlarm;
    }

    // For tests: what waits before the loading state shows, null without a view
    @Nullable Alarm veilAlarm() {
        return veilAlarm;
    }

    // In the language of the plugin, which may change while the results are open
    private static void retextFilterField(SearchTextField field) {
        final String text = MetroBundle.message("ui.filter.placeholder");
        field.getTextEditor().getEmptyText().setText(text);
        field.getTextEditor().getAccessibleContext().setAccessibleName(text);
        field.getTextEditor().setToolTipText(MetroBundle.message("ui.filter.hint"));
    }

    private void setupTable(ResultsTable table, Project project) {
        TableSpeedSearch.installOn(table, table::speedSearchText);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.addMouseListener(new MetricTableMouseListener(project, table, acceptanceActions));
        autoscroll.install(table);   // one handler for every table: its alarm keeps only the last one
        final JTableHeader tableHeader = table.getTableHeader();
        tableHeader.addMouseListener(new MetricTableHeaderMouseListener(project, table));
    }

    /**
     * @param profile the profile the run was calculated with: its thresholds colour the tables and the Summary
     */
    public void setMetricsResults(MetricDisplaySpecification displaySpecification, MetricsRun run,
                                  @NotNull MetricsProfile profile) {
        this.profile = profile;
        this.displaySpecification = displaySpecification;
        currentRun = run;
        snapshotRun = null;
        showOnlyChanged = false;
        newModels = true;
        update(TabChange.RESET);
    }

    public void updateMetricsResults(MetricsRun run) {
        // The rows of a snapshot shown are filtered again too: the thresholds may have changed
        currentRun = run;
        update(TabChange.ADD_NEW);
    }

    public void updateMetricsResultsWithDiff(MetricsRun run) {
        if (currentRun == null) {
            return;
        }
        snapshotRun = currentRun;
        currentRun = run;
        update(TabChange.KEEP_SELECTION);
    }

    public void overlayWithDiff(MetricsRun snapshot) {
        if (currentRun == null) {
            return;
        }
        snapshotRun = snapshot;
        update(TabChange.KEEP_SELECTION);
    }

    /**
     * Drops the metrics that do not satisfy {@code keep} from the current run and the snapshot, for instance those
     * of a plugin unloaded without a restart. The column layouts follow when the update is shown (see
     * {@link ResultsTable#setStructureListener}).
     */
    public void retainMetrics(@NotNull Predicate<Metric> keep) {
        if (currentRun == null) {
            return;
        }
        currentRun = currentRun.withMetrics(keep);
        if (snapshotRun != null) {
            snapshotRun = snapshotRun.withMetrics(keep);
        }
        update(TabChange.NONE);
    }

    public void removeDiffOverlay() {
        if (currentRun == null) {
            return;
        }
        // Without the snapshot, the rows with a warning only there leave the tables, and every row is shown again
        snapshotRun = null;
        showOnlyChanged = false;
        update(TabChange.KEEP_SELECTION);
    }

    /// What the tables show now, the results an export of the view writes.
    ///
    /// @param run     the run of the rows of the tables: while an update is worked out, the run shown until now
    /// @param profile a copy of the profile the rows were worked out with
    /// @param rows    the elements each table shows, which filters of the tables ("only warnings", accepted hot spots,
    ///                name, "only changed rows") have left; while a table works out the rows of another sort or filter
    ///                off the EDT, those it shows until they are ready. While the Summary is the selected tab and its
    ///                filters hide some hot spots, the elements of those it shows
    /// @param frequency the commits of the hot spots that the Summary shows, none until they are counted
    record Shown(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                 @NotNull Map<MetricLevel, List<String>> rows, @NotNull ChangeFrequency frequency) {
    }

    /// @return what the tables show now, or null if they show nothing yet, before the first update is shown. Only in
    ///         the EDT.
    @Nullable Shown shown() {
        ThreadingAssertions.assertEventDispatchThread();
        final ResultsComputation.Input input = shownInput;
        if (input == null) {
            return null;
        }
        final Map<MetricLevel, List<String>> ofSummary =
                isSummarySelected() ? summaryPanel.filteredElements() : null;
        final Map<MetricLevel, List<String>> rows = new EnumMap<>(MetricLevel.class);
        for (MetricLevel level : MetricLevel.values()) {
            rows.put(level, ofSummary == null ? modelOf(level).rowsNow() : ofSummary.get(level));
        }
        return new Shown(input.run(), new MetricsProfile(input.profile()), rows, summaryPanel.frequency());
    }

    /// Whether the rows of [#shown] are those of the hot spots that the filters of the Summary leave.
    boolean showsFilteredSummary() {
        return isSummarySelected() && summaryPanel.filteredElements() != null;
    }

    /// @return whether the tables show the rows of an update, which they do not before the first one is shown
    boolean hasShown() {
        return shownInput != null;
    }

    private MetricTableModel modelOf(MetricLevel level) {
        return (MetricTableModel) tables.get(level).getModel();
    }

    /// Follows the layouts of the tables while the parent lasts: when a table of another view of the same profile hides
    /// or shows a column, moves one, changes a width or resets its layout, the table of the same level here shows it too.
    void followLayouts(@NotNull Disposable parent) {
        ApplicationManager.getApplication().getMessageBus().connect(parent)
                .subscribe(TableLayoutListener.TOPIC, (layout, source) -> {
                    if (ApplicationManager.getApplication().isDispatchThread()) {
                        layoutChanged(layout, source);
                    } else {
                        ApplicationManager.getApplication().invokeLater(() -> layoutChanged(layout, source),
                                ModalityState.any(), project.getDisposed());
                    }
                });
    }

    // Each level has its own layout: at most one table here shows the one that changed
    private void layoutChanged(@NotNull MetricTableSpecification layout, @NotNull Object source) {
        for (ResultsTable table : tables.values()) {
            if (table.getModel() instanceof MetricTableModel model && model != source && model.usesLayout(layout)) {
                model.layoutChangedElsewhere();
            }
        }
    }

    // Works out off the EDT what the tabs show of the state of now, cancelling the update in course, and shows it
    private void update(@NotNull TabChange change) {
        ThreadingAssertions.assertEventDispatchThread();
        if (change.compareTo(tabChange) > 0) {
            tabChange = change;
        }
        final MetricDisplaySpecification specification = displaySpecification;
        if (currentRun == null || profile == null || specification == null) {
            return;
        }
        final Map<MetricLevel, MetricTableModel.Sort> sorts = new EnumMap<>(MetricLevel.class);
        // The rows are filtered off the EDT too: by the name filter of the model, or by the text of the field for a new
        // model, which filters by it
        final Map<MetricLevel, String> nameFilters = new EnumMap<>(MetricLevel.class);
        for (MetricLevel level : MetricLevel.values()) {
            if (!newModels && tables.get(level).getModel() instanceof MetricTableModel model) {
                // its own sort: the one saved may be that of another view of the profile
                sorts.put(level, model.getSort());
                nameFilters.put(level, model.getNameFilter());
            } else {
                sorts.put(level, MetricTableModel.Sort.of(specification.getSpecification(level)));
                nameFilters.put(level, filterFields.get(level).getText().trim());
            }
        }
        // A copy of the profile: its thresholds may be edited in the EDT meanwhile
        final ResultsComputation.Input input = new ResultsComputation.Input(currentRun, snapshotRun,
                new MetricsProfile(profile), showOnlyWarnings, sorts, acceptanceActions.acceptances(), showAccepted,
                currentRun.isPartial(), snapshotRun != null && snapshotRun.isPartial(), nameFilters,
                showOnlyChanged);
        if (pending != null) {
            pending.cancel();
        }
        final int update = ++requested;
        final ModalityState modality = ModalityState.defaultModalityState();
        // Closing the tab stops the update: nothing is shown in its components once they are released
        pending = BackgroundWork.submit(project, viewLifetime, modality, () -> ResultsComputation.compute(input),
                output -> {
                    if (update == requested) {
                        show(input, output);
                    }
                });
        pending.onError(error -> ApplicationManager.getApplication().invokeLater(() -> {
            if (update == requested) {
                failed(error);
            }
        }, modality, project.getDisposed()));
        refreshUpdatingLayer();
    }

    // The update asked for last is ready: the Swing models take it
    private void show(@NotNull ResultsComputation.Input input, @NotNull ResultsComputation.Output output) {
        ThreadingAssertions.assertEventDispatchThread();
        pending = null;
        shownInput = input;
        final MetricDisplaySpecification specification = Objects.requireNonNull(displaySpecification);
        final MetricsProfile shownProfile = Objects.requireNonNull(profile);
        // The tables stop and start working out rows as they take the update: the loading state follows them once
        // they all have, so that one already shown stays on, rather than going and coming back after its delay
        takingUpdate = true;
        try {
            giveRows(output, specification, shownProfile);
        } finally {
            takingUpdate = false;
        }
        newModels = false;
        refreshUpdatingLayer();
        final List<String> titlesBefore = tabTitles();
        switch (tabChange) {
            case RESET -> showLevelsWithRows();
            case KEEP_SELECTION -> showLevelsWithRowsKeepingSelection();
            case ADD_NEW -> insertTabsOfNewLevels();
            case NONE -> {
            }
        }
        tabChange = TabChange.NONE;
        tabbedPane.setTitleAt(SUMMARY_TAB, MetroBundle.message("summary.tab"));
        tabbedPane.setTitleAt(MAP_TAB, MetroBundle.message("map.tab"));
        if (!tabTitles().equals(titlesBefore)) {
            // The tab UI of the IDE (DarculaTabbedPaneUI) keeps the bounds of the selected tab from one layout to the
            // next, so after other titles, as in another language, or other tabs it would overlap its neighbours
            // until the selection changed. A new UI lays out every tab afresh.
            tabbedPane.updateUI();
        }
        summaryReport = output.report();
        summaryPanel.filters().setFindSmells(measuresSmells(input.run()) ? null : findSmells);
        summaryPanel.setBaselineUpdate(output.staleBaseline() && !input.run().isPartial()
                && ProjectBaseline.isWritable(project) ? updateBaseline : null);
        summaryPanel.show(output.report(), output.grouped(), output.notices(), output.changedElements(),
                showOnlyChanged, output.places());
        comparisonChanged = output.changed();
        if (selectInitialTab) {
            selectInitialTab = false;
            selectInitialTab();
        }
        tellShown();
        countCommits(input, output);
        showMap(input, output, summaryPanel.frequency());
        showTrend(input, output.report());
    }

    // Whether the run has all that tells the design smells. What a run does not know that it calculated, it has or not
    private static boolean measuresSmells(@NotNull MetricsRun run) {
        final Set<Metric> calculated = run.getCalculatedMetrics();
        final Collection<Metric> metrics = calculated == null ? run.getMetrics() : calculated;
        return Arrays.stream(DesignSmell.values()).allMatch(smell -> metrics.containsAll(smell.metrics()));
    }

    /// @param find calculates the design smells of the scope of the results, which the Summary offers when they do not
    ///             have them
    void setFindSmells(@NotNull Runnable find) {
        findSmells = find;
    }

    /// @param update updates the baseline of the project with the results, which the Summary offers when another version
    ///               of the plugin updated it
    void setUpdateBaseline(@NotNull Runnable update) {
        updateBaseline = update;
    }

    // The hot spots of the last runs are counted once the results are shown, off the EDT: it reads whole snapshots. The
    // line of before stays meanwhile only if it ends at the same counts
    private void showTrend(@NotNull ResultsComputation.Input input, @NotNull HotSpotReport report) {
        if (pendingTrend != null) {
            pendingTrend.cancel();
        }
        final HotSpotTrendLine line = summaryPanel.trendLine();
        final HotSpotTrend.Point last = line.shown() == null ? null : line.shown().current();
        if (last == null || last.timestamp() != input.run().getTimestamp()
                || last.total() != report.hotSpots().size() || last.errors() != report.errorCount()) {
            line.show(null, null);
        }
        final CancellablePromise<HotSpotTrend> counting = BackgroundWork.submit(project, viewLifetime,
                ModalityState.defaultModalityState(), () -> HotSpotHistory.getInstance(project)
                        .trend(input.run(), report, input.profile(), input.acceptances()),
                trend -> line.show(trend, ChartsProvider.getInstance() == null ? null : this::showEvolution));
        counting.onError(error -> {
            if (!MetricTableModel.isCancellation(error)) {
                LOG.error("Stau Metro could not count the hot spots of the runs of the history", error);
            }
        });
        pendingTrend = counting;
    }

    // The charts are asked for at each click: their plugin may have been turned off with the results open
    private void showEvolution(@NotNull HotSpotTrend trend) {
        final ChartsProvider charts = ChartsProvider.getInstance();
        if (charts == null) {
            return;
        }
        final DialogWrapper dialog = charts.createHotSpotEvolutionDialog(project, trend);
        final Disposable lifetime = viewLifetime;
        if (lifetime != null) {
            // The dialog goes with the results tab
            final Disposable closing = () -> dialog.close(DialogWrapper.CLOSE_EXIT_CODE);
            Disposer.register(lifetime, closing);
            Disposer.register(dialog.getDisposable(), () -> Disposer.dispose(closing));
        }
        dialog.show();
    }

    // The map follows the update shown, with the commits known until now
    private void showMap(@NotNull ResultsComputation.Input input, @NotNull ResultsComputation.Output output,
                         @NotNull ChangeFrequency frequency) {
        final LocalDate since = isCountingCommits() ? commitsSince() : null;
        mapPanel.show(new ResultsMap(project, input.run(), input.profile(), output.report(), output.grouped(),
                input.acceptances(), frequency, since));
    }

    private boolean isCountingCommits() {
        return StauMetroConfig.getInstance().isCountCommits() && ChangeFrequencyCounter.isAvailable(project);
    }

    private static LocalDate commitsSince() {
        return LocalDate.now().minusMonths(StauMetroConfig.getInstance().getCommitMonths());
    }

    /// What the map needs of these results
    private final class Host implements MapHost {

        @Override
        public <T> @NotNull CancellablePromise<T> compute(@NotNull Callable<T> work, @NotNull Consumer<T> shown) {
            return BackgroundWork.submit(project, viewLifetime, ModalityState.defaultModalityState(), work, shown);
        }

        @Override
        public boolean showInTable(@NotNull MapElement element) {
            return MetricsDisplay.this.showInTable(element.level(), element.name());
        }
    }

    // Show on Map in the menu of a metric column
    private void showOnMap(@NotNull Metric metric) {
        mapPanel.colorBy(metric.getId());
        tabbedPane.setSelectedComponent(mapPanel.getComponent());
    }

    /// @param listener runs in the EDT after an update is shown, and after "only changed rows" is turned on or off
    void setShownListener(@Nullable Runnable listener) {
        shownListener = listener;
    }

    private void tellShown() {
        if (shownListener != null) {
            shownListener.run();
        }
    }

    /// @return whether some value shown, or hidden by a filter, is another one in the snapshot it is compared with
    boolean isComparisonChanged() {
        return comparisonChanged;
    }

    // How often the hot spots shown change is counted only now, off the EDT, and shown when it is ready: reading the
    // history of a large repository takes a while, and the results do not wait for it. The Summary keeps the counts it
    // had meanwhile.
    private void countCommits(@NotNull ResultsComputation.Input input, @NotNull ResultsComputation.Output output) {
        final HotSpotReport report = output.report();
        if (pendingFrequency != null) {
            pendingFrequency.cancel();
            pendingFrequency = null;
        }
        if (!isCountingCommits()) {
            summaryPanel.showFrequency(ChangeFrequency.NONE);
            return;
        }
        if (report.hotSpots().isEmpty()) {
            return;
        }
        final LocalDate since = commitsSince();
        final CancellablePromise<ChangeFrequency> counting = BackgroundWork.submit(project, viewLifetime,
                ModalityState.defaultModalityState(),
                () -> ChangeFrequencyCounter.count(project, input.run(), report.hotSpots(), since),
                frequency -> {
                    summaryPanel.showFrequency(frequency);
                    showMap(input, output, frequency);
                });
        counting.onError(error -> {
            if (!MetricTableModel.isCancellation(error)) {
                LOG.error("Stau Metro could not count the commits of the hot spots", error);
            }
        });
        pendingFrequency = counting;
    }

    // Gives each table its rows of the update, in a new model after a new calculation
    private void giveRows(@NotNull ResultsComputation.Output output, @NotNull MetricDisplaySpecification specification,
                          @NotNull MetricsProfile shownProfile) {
        for (MetricLevel level : MetricLevel.values()) {
            final MetricTableModel.Rows rows = output.rows().get(level);
            retextFilterField(filterFields.get(level));
            if (newModels) {
                // The text typed stays across a new calculation: the rows come filtered by it, and by the one typed
                // since, off the EDT, for a large table
                final MetricTableModel model = new MetricTableModel(rows, level, specification.getSpecification(level),
                        shownProfile, this::workOutRows, this::refreshUpdatingLayer);
                model.setNameFilter(filterFields.get(level).getText());
                model.setChangedOnly(showOnlyChanged);
                if (tables.get(level).getModel() instanceof MetricTableModel replaced) {
                    replaced.stopWorkingOutRows();
                }
                tables.get(level).setModel(model);
            } else {
                modelOf(level).show(rows, shownProfile);
                // After the rows: without a comparison now, turning it off filters nothing again
                modelOf(level).setChangedOnly(showOnlyChanged);
            }
            refreshHiddenRowsNotice(level);   // also in another language, with the same rows
        }
    }

    private List<String> tabTitles() {
        final List<String> titles = new ArrayList<>(tabbedPane.getTabCount());
        for (int index = 0; index < tabbedPane.getTabCount(); index++) {
            titles.add(tabbedPane.getTitleAt(index));
        }
        return titles;
    }

    // The update asked for last failed, a bug, or its project closed: the tabs keep what they show
    private void failed(@NotNull Throwable error) {
        pending = null;
        refreshUpdatingLayer();
        logFailure(error);
    }

    private static void logFailure(@NotNull Throwable error) {
        if (!MetricTableModel.isCancellation(error)) {
            LOG.error("Stau Metro could not update the results shown", error);
        }
    }

    // The RowsWorker of the tables: the rows of another sort or name filter of a large table are worked out off the EDT
    // as an update is, and shown in the EDT. Not private, for tests.
    @NotNull CancellablePromise<?> workOutRows(@NotNull Callable<@NotNull Runnable> work,
                                                       @NotNull Consumer<@NotNull Throwable> failed) {
        final ModalityState modality = ModalityState.defaultModalityState();
        final @Nullable Disposable lifetime = viewLifetime;
        final CancellablePromise<Runnable> rows =
                BackgroundWork.submit(project, lifetime, modality, work, Runnable::run);
        rows.onError(error -> {
            logFailure(error);
            // Once the view is closed even a bug only cancels them: a table there works nothing out in the EDT
            ApplicationManager.getApplication().invokeLater(() -> failed.accept(
                    lifetime != null && viewLifetime != lifetime ? new CancellationException() : error),
                    modality, project.getDisposed());
        });
        return rows;
    }

    /// The loading state follows what is worked out off the EDT: an update veils every tab, the rows of a table only
    /// its table, so that the filter field above it stays clear to type in. In a view it shows only if the work
    /// lasts a moment; it goes as soon as the work ends. Only in the EDT; also what the tables tell when they start or
    /// stop working out their rows.
    void refreshUpdatingLayer() {
        if (takingUpdate) {
            return;
        }
        final Alarm alarm = veilAlarm;
        if (pending == null && workingOutRows().isEmpty()) {
            if (alarm != null) {
                alarm.cancelRequest(showVeil);
            }
            updatingLayer.setText(layer, null, List.of());
        } else if (alarm == null || updatingLayer.getText() != null) {
            showUpdatingLayer();
        } else if (alarm.getActiveRequestCount() == 0) {
            alarm.addRequest(showVeil, VEIL_DELAY_MILLIS);
        }
    }

    // The loading state of what is worked out off the EDT now, none if nothing is
    private void showUpdatingLayer() {
        final List<JComponent> areas = workingOutRows();
        final boolean working = pending != null || !areas.isEmpty();
        updatingLayer.setText(layer, working ? MetroBundle.message("ui.results.updating") : null,
                pending != null ? List.of() : areas);
    }

    // The scroll panes of the tables whose rows are worked out off the EDT
    private List<JComponent> workingOutRows() {
        final List<JComponent> areas = new ArrayList<>();
        for (MetricLevel level : MetricLevel.values()) {
            if (tables.get(level).getModel() instanceof MetricTableModel model && model.isWorkingOutRows()) {
                areas.add(scrollPanes.get(level));
            }
        }
        return areas;
    }

    /// @return whether the tabs are waiting for an update worked out off the EDT
    boolean isUpdating() {
        return pending != null;
    }

    // For tests: the update in course, null if there is none
    @Nullable CancellablePromise<ResultsComputation.Output> pendingUpdate() {
        return pending;
    }

    // For tests
    @NotNull UpdatingLayer getUpdatingLayer() {
        return updatingLayer;
    }

    // Retitles the level tabs, as the plugin language may have changed since they were added, and adds those of the
    // levels that had no rows before
    private void insertTabsOfNewLevels() {
        int levelTabs = 0;
        for (MetricLevel level : MetricLevel.values()) {
            final Container tab = tabOf(level);
            final String name = LevelNames.tabName(level);
            final int tabIndex = tabbedPane.indexOfComponent(tab);
            if (tabIndex != -1) {
                tabbedPane.setTitleAt(tabIndex, name);
                levelTabs++;
            } else if (modelOf(level).hasRows()) {
                // A level that had no rows before: its tab goes where setMetricsResults puts it, after the map
                // and the tabs of the levels before it. A tab left empty is kept.
                tabbedPane.insertTab(name, null, tab, null, FIRST_LEVEL_TAB + levelTabs);
                levelTabs++;
            }
        }
    }

    /**
     * Whether the tables show only the rows with a warning under the thresholds of the profile; takes effect on the
     * next update.
     */
    public void setShowOnlyWarnings(boolean showOnlyWarnings) {
        this.showOnlyWarnings = showOnlyWarnings;
    }

    boolean isShowOnlyWarnings() {
        return showOnlyWarnings;
    }

    /// Whether the tables and the Summary show, in a comparison, only the rows with a change: an element in only one of
    /// the runs, or with another value of a metric. It combines with "only warnings" and with the name filter of each table, and
    /// takes effect at once, off the EDT for a large table. Without a comparison it stays off, and removing the
    /// comparison turns it off.
    void setShowOnlyChanged(boolean showOnlyChanged) {
        this.showOnlyChanged = showOnlyChanged && snapshotRun != null;
        for (ResultsTable table : tables.values()) {
            if (table.getModel() instanceof MetricTableModel model) {
                model.setChangedOnly(this.showOnlyChanged);
            }
        }
        summaryPanel.setOnlyChanged(this.showOnlyChanged);
        if (pending == null) {   // otherwise the update in course tells it
            tellShown();
        }
    }

    boolean isShowOnlyChanged() {
        return showOnlyChanged;
    }

    /**
     * Whether the Summary and "only warnings" show the values that the acceptances of the project cover; takes effect
     * on the next update.
     */
    void setShowAccepted(boolean showAccepted) {
        this.showAccepted = showAccepted;
    }

    boolean isShowAccepted() {
        return showAccepted;
    }

    /** Whether the Summary groups its hot spots by package; takes effect at once. */
    void setGroupByPackage(boolean groupByPackage) {
        summaryPanel.setGroupByPackage(groupByPackage);
    }

    boolean isGroupByPackage() {
        return summaryPanel.isGroupByPackage();
    }

    /** The acceptances of the project changed: the Summary and "only warnings" follow them */
    void baselineChanged() {
        if (currentRun != null) {
            update(TabChange.ADD_NEW);
        }
    }

    /**
     * Changes the profile whose thresholds the next update uses, for instance after it was reloaded from disk.
     */
    public void setProfile(@NotNull MetricsProfile profile) {
        this.profile = profile;
    }

    /// Changes the profile to another one with the same metrics, as a copy of it, and the layouts of the tables to
    /// those of that one; takes effect on the next update.
    void setProfile(@NotNull MetricsProfile profile, @NotNull MetricDisplaySpecification layouts) {
        setProfile(profile);
        displaySpecification = layouts;
        newModels = true;
    }

    // Gives the level tabs with rows the place and name of setMetricsResults (after the map, in the order
    // of MetricLevel) and removes the others. Adding a tab that is already there moves it, which resets the
    // selection.
    private void showLevelsWithRows() {
        for (MetricLevel level : MetricLevel.values()) {
            final Container tab = tabOf(level);
            if (!modelOf(level).hasRows()) {
                tabbedPane.remove(tab);
            } else {
                tabbedPane.add(tab, LevelNames.tabName(level));
            }
        }
    }

    /**
     * @return the component of the tab of a level, in the tabs or not: the scroll pane of its table and its footer
     */
    @NotNull JComponent tabOf(@NotNull MetricLevel level) {
        return tabs.get(level);
    }

    // The diff paths re-add tabs, which resets the selection; restore it if it is still present.
    private void showLevelsWithRowsKeepingSelection() {
        final Component selected = tabbedPane.getSelectedComponent();
        showLevelsWithRows();
        if (selected != null && tabbedPane.indexOfComponent(selected) != -1) {
            tabbedPane.setSelectedComponent(selected);
        }
    }

    // For tests
    public JTabbedPane getTabbedPane() {
        return tabbedPane;
    }

    /**
     * @return the tabs of the results, under their loading state
     */
    public @NotNull JComponent getComponent() {
        return layer;
    }

    // For tests: the table of a level, wherever its tab is
    @NotNull ResultsTable getTable(@NotNull MetricLevel level) {
        return tables.get(level);
    }

    // For tests
    @NotNull ResultsFooter getFooter(@NotNull MetricLevel level) {
        return footers.get(level);
    }

    // For tests: the filter field of the tab of a level
    @NotNull SearchTextField getFilterField(@NotNull MetricLevel level) {
        return filterFields.get(level);
    }

    // For tests
    @NotNull HiddenRowsNotice getHiddenRowsNotice(@NotNull MetricLevel level) {
        return hiddenRowsNotices.get(level);
    }

    // For tests
    @NotNull TableColumnLayout getColumnLayout(@NotNull MetricLevel level) {
        return layouts.get(level);
    }

    @Nullable MetricsRun getSnapshotRun() {
        return snapshotRun;
    }

    public boolean hasDiffOverlay() {
        return snapshotRun != null;
    }

    // Null when the Summary or the map is selected
    public @Nullable MetricLevel getSelectedLevel() {
        final Component selected = tabbedPane.getSelectedComponent();
        for (MetricLevel level : MetricLevel.values()) {
            if (tabOf(level).equals(selected)) {
                return level;
            }
        }
        return null;
    }

    /**
     * After a new calculation: the Summary if there are hot spots, otherwise the first level tab. While an update is
     * worked out, once it is shown.
     */
    void selectInitialTab() {
        if (isUpdating()) {
            selectInitialTab = true;
            return;
        }
        final boolean problems = summaryReport != null && !summaryReport.hotSpots().isEmpty();
        tabbedPane.setSelectedIndex(problems || tabbedPane.getTabCount() <= FIRST_LEVEL_TAB
                ? SUMMARY_TAB : FIRST_LEVEL_TAB);
    }

    boolean isSummarySelected() {
        return tabbedPane.getSelectedComponent() == summaryPanel.getComponent();
    }

    /// What takes the keyboard when the results come to the sight: the rows of the selected tab, or its map. Not the first
    /// component there is, which can be a link of a notice that Enter would follow.
    @NotNull JComponent getPreferredFocus() {
        final MetricLevel level = getSelectedLevel();
        return isMapSelected() ? mapPanel.getPreferredFocus()
                : level == null ? summaryPanel.getPreferredFocus() : tables.get(level);
    }

    boolean isMapSelected() {
        return tabbedPane.getSelectedComponent() == mapPanel.getComponent();
    }

    // For tests
    @NotNull MapPanel getMapPanel() {
        return mapPanel;
    }

    // For tests
    @NotNull SummaryPanel getSummaryPanel() {
        return summaryPanel;
    }

    /// @return whether the Summary lists hot spots, which Next Hot Spot and Previous Hot Spot go through
    boolean hasHotSpots() {
        return summaryPanel.hasHotSpots();
    }

    /// Next Hot Spot and Previous Hot Spot: shows the Summary, if another tab is selected, and selects and opens the
    /// hot spot after or before its selected row.
    void goToHotSpot(boolean next) {
        if (summaryPanel.hasHotSpots()) {
            tabbedPane.setSelectedComponent(summaryPanel.getComponent());
            summaryPanel.goToHotSpot(next);
        }
    }

    private @Nullable Supplier<@Nullable Navigatable> locate(@NotNull MetricLevel level, @NotNull String element) {
        final MetricsRun run = currentRun;               // read in the EDT
        return run == null ? null : NavigatableTable.elementOf(run.getResults(level), element);
    }

    // What the menu of a hot spot of the Summary explains: the metric of one of its values beyond a threshold, with the
    // thresholds of the profile of the results, as the cell of that value in its table does
    private void explain(@NotNull String element, @NotNull Crossing crossing) {
        final MetricsProfile shown = profile;
        final Function<Metric, MetricInstance> thresholds = metric -> {
            final MetricInstance instance = shown == null ? null : shown.getMetricInstance(metric);
            return instance != null ? instance : new MetricInstance(metric);
        };
        final MetricInstance instance = thresholds.apply(crossing.metric());
        new ExplanationDialog(project).show(instance, RowContext.of(instance, element, crossing.value()), thresholds);
    }

    /// A column of a table that has charts
    record ChartedColumn(@NotNull ResultsTable table, @NotNull String columnId) {
    }

    /// What the toolbar shows the charts of. In the tab of a level, its selected column or the first one with charts
    /// ([ShowChartsAction#columnWithCharts]); in the map, the metric that colors it; in the Summary, the metric of the
    /// selected hot spot.
    ///
    /// @return null when there is nothing to show the charts of
    @Nullable ChartedColumn columnToChart(@NotNull ChartsProvider charts) {
        final MetricLevel level = getSelectedLevel();
        if (level != null) {
            final String column = ShowChartsAction.columnWithCharts(charts, tables.get(level));
            return column == null ? null : new ChartedColumn(tables.get(level), column);
        }
        if (isMapSelected()) {
            return columnOfMap(charts);
        }
        final HotSpot hotSpot = summaryPanel.selectedHotSpot();
        return hotSpot == null ? null : chartedColumn(hotSpot,
                (model, column) -> ShowChartsAction.isAvailable(charts, model, column));
    }

    private @Nullable ChartedColumn columnOfMap(ChartsProvider charts) {
        final String id = mapPanel.colorId();
        for (MetricLevel level : ResultsMap.LEVELS) {
            if (id != null && tables.get(level).getModel() instanceof MetricTableModel model) {
                final int column = model.columnOf(id);
                if (column >= 0 && ShowChartsAction.isAvailable(charts, model, column)) {
                    return new ChartedColumn(tables.get(level), id);
                }
            }
        }
        return null;
    }

    // The column of the worst metric of the hot spot, in the table of its level; when it is hidden there, or cannot be
    // charted, that of the next of its metrics beyond a threshold. Null when there is none.
    private @Nullable ChartedColumn chartedColumn(HotSpot hotSpot, BiPredicate<MetricTableModel, Integer> available) {
        final ResultsTable table = tables.get(hotSpot.level());
        if (!(table.getModel() instanceof MetricTableModel model)) {
            return null;
        }
        for (Crossing crossing : hotSpot.crossings()) {
            final String id = crossing.metric().getId();
            final int column = model.columnOf(id);
            if (column >= 0 && available.test(model, column)) {
                return new ChartedColumn(table, id);
            }
        }
        return null;
    }

    // What the values of a hot spot that are beyond a threshold come from
    private @NotNull List<AnAction> breakdownItems(@NotNull HotSpot hotSpot) {
        final MetricsRun run = currentRun;
        return run == null ? List.of() : BreakdownItems.ofHotSpot(hotSpot.crossings().stream()
                .map(crossing -> BreakdownRequest.ofRow(run, crossing.metric(), hotSpot.element(),
                        detail -> explain(hotSpot.element(), crossing)))
                .filter(Objects::nonNull).toList());
    }

    // The cycle of a hot spot whose dependency cycles are beyond a threshold
    private @NotNull List<AnAction> cycleItems(@NotNull HotSpot hotSpot) {
        return hotSpot.crossings().stream().map(crossing -> CycleRequest.of(currentRun, crossing.metric(),
                        hotSpot.element(), value -> explain(hotSpot.element(), crossing)))
                .filter(Objects::nonNull).findFirst().map(CycleItems::of).orElse(List.of());
    }

    // Charts... and Evolution... in the menu of a hot spot of the Summary, of its worst metric; none in an IDE
    // without charts
    private @NotNull List<AnAction> chartItems(@NotNull HotSpot hotSpot) {
        final ChartsProvider charts = ChartsProvider.getInstance();
        if (charts == null) {
            return List.of();
        }
        final List<AnAction> items = new ArrayList<>(2);
        final ChartedColumn charted = chartedColumn(hotSpot,
                (model, column) -> ShowChartsAction.isAvailable(charts, model, column));
        if (charted != null) {
            items.add(new ShowChartsAction(project, charted.table(), charted.columnId(), charts));
        }
        final ChartedColumn followed = currentRun == null || currentRun.getTimestamp() == null ? null
                : chartedColumn(hotSpot, (model, column) -> true);
        if (followed != null) {
            items.add(new ShowEvolutionAction(project, followed.table(), followed.columnId(), charts,
                    hotSpot.element()));
        }
        return items;
    }

    private boolean showInTable(@NotNull MetricLevel level, @NotNull String element) {
        final ResultsTable table = tables.get(level);
        // The row is selected and scrolled to where it is in the rows asked for: those of a large table still being
        // worked out off the EDT, or of a text that waits for the typing to pause, are worked out now, in the EDT. The
        // text of the filter may then hide the element the Summary points at: it is cleared to show it.
        final Runnable filter = filterRequests.get(level);
        if (filterAlarm != null) {
            filterAlarm.cancelRequest(filter);
        }
        modelOf(level).setNameFilterNow(filterFields.get(level).getText());
        if (modelOf(level).isHiddenByNameFilter(element)) {
            filterFields.get(level).setText("");
            if (filterAlarm != null) {
                filterAlarm.cancelRequest(filter);
            }
            modelOf(level).setNameFilterNow("");
        }
        // Nor does "only changed rows" hide it: it is turned off, in every table
        if (modelOf(level).isHiddenByChangedFilter(element)) {
            modelOf(level).setChangedOnlyNow(false);
            setShowOnlyChanged(false);
        }
        if (!ResultsTableNavigator.selectAndReveal(table, element)) {
            return false;
        }
        IdeFocusManager.getGlobalInstance().requestFocus(table, true);   // the Summary tab is hidden now
        return true;
    }
}
