package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.panels.VerticalLayout;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.content.ContentManager;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.action.MetricsLauncher;
import stau.metro.baseline.BaselineListener;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.projectview.HotSpotMarks;
import stau.metro.run.MeasurementTexts;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeKey;
import stau.metro.scope.ScopeName;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.ProjectRunSettingsConfigurable;
import stau.metro.settings.RunSettingsListener;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.profile.ProfileListCellRenderer;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/// The results of one run in a tab of the results tool window: the tables of [MetricsDisplay] and a toolbar to update,
/// compare (with a snapshot file or with the previous run of the history), snapshot, export and edit thresholds. Above
/// the tables, a line says during a comparison what the results are compared with, and a notice says when the run, or
/// the snapshot it is compared with, covers only the files changed since a reference. The view follows its profile:
/// when it is saved or reloaded elsewhere, the thresholds, and the metrics the profile still has, are shown again.
public final class MetricsView {

    @NonNls
    public static final String TOOL_WINDOW_ID = "StauMetro";

    /// Marks the tab of the tool window that shows a view, so that the actions registered by id find it.
    static final Key<MetricsView> VIEW = Key.create("stau.metro.results.view");

    private final Project project;
    private final MetricsDisplay display;
    private final JPanel panel = new JPanel(new BorderLayout());
    @NonNls
    private static final String DESIGN_SMELLS_PROFILE = "design-smells";

    // Above the tabs of the results, whatever tab is selected: what the run and the snapshot it is compared with cover,
    // when either measured only the files changed since a reference, and whether two versions of the plugin measured
    // them
    private final NoticeStrip coverageNotice = new NoticeStrip();
    // After that notice, which says how far to trust it: what the results are compared with
    private final ComparisonNotice comparisonNotice = new ComparisonNotice(
            () -> setShowOnlyChanged(!isShowOnlyChanged()), this::removeDiffOverlay);
    // After both: what the project excludes from the metrics
    private final ExcludedCodeNotice excludedCodeNotice;
    // Before all of them: the files of the project that cannot be read
    private final DamagedFilesNotice damagedFilesNotice = new DamagedFilesNotice();
    // All of them and, while the Summary is in sight, its own
    private final NoticeStack notices = new NoticeStack();
    private ComparisonNotice.Origin comparisonOrigin = ComparisonNotice.Origin.UNKNOWN;
    private @Nullable Content content = null;
    // Lives as long as the tab; the subscriptions to the changes of the profile and of its layouts end with it
    private @Nullable Disposable lifetime = null;
    private boolean released = true;
    private MetricsRun currentRun = null;
    private AnalysisScope scope = null;
    private MetricsProfile profile = null;
    private boolean calculating = false;
    private UpdateMetricsViewAction updateAction;
    private UpdateWithDiffAction updateWithDiffAction;
    private DiffSnapshotAction diffSnapshotAction;
    private CompareWithPreviousAction compareWithPreviousAction;
    private CompareWithRunAction compareWithRunAction;
    private ExportAction exportAction;
    private ChartsAction chartsAction;

    public MetricsView(@NotNull final Project project) {
        this.project = project;
        display = new MetricsDisplay(project);
        excludedCodeNotice = new ExcludedCodeNotice(() -> ProjectRunSettingsConfigurable.show(project),
                () -> ExcludedCodeChange.recalculate(this));
        panel.add(createToolbar().getComponent(), BorderLayout.WEST);
        display.setShownListener(this::refreshComparisonNotice);
        display.setFindSmells(this::findSmells);
        final CreateBaselineAction updateBaseline = new CreateBaselineAction(this, project);
        display.setUpdateBaseline(() -> ActionManager.getInstance().tryToExecute(updateBaseline, null,
                display.getComponent(), ActionPlaces.TOOLWINDOW_CONTENT, true));
        final SummaryPanel summary = display.getSummaryPanel();
        summary.setFirstSteps(new FirstSteps(this, project));
        summary.setShowExcludedList(() -> ProjectRunSettingsConfigurable.show(project));
        summary.filters().setGroupByPackage(this::setGroupByPackage);
        final JPanel results = new JPanel(new BorderLayout());
        results.add(createNotices(), BorderLayout.NORTH);
        results.add(display.getComponent(), BorderLayout.CENTER);
        panel.add(results, BorderLayout.CENTER);
    }

    // First the ones that matter most: those that say that the results are others
    private JComponent createNotices() {
        final JPanel above = new JPanel(new VerticalLayout(0));
        final List<NoticeStrip> ofView = new ArrayList<>(damagedFilesNotice.strips());
        ofView.addAll(List.of(coverageNotice, comparisonNotice.getComponent(), excludedCodeNotice.getComponent()));
        ofView.forEach(strip -> {
            above.add(strip);
            notices.add(strip);
        });
        display.getSummaryPanel().noticeStrips().forEach(strip -> notices.add(strip, display::isSummarySelected));
        display.getTabbedPane().addChangeListener(event -> notices.arrange());
        return above;
    }

    // In the same scope, with the profile that has what tells them, in another tab. The profile selected in the IDE, of
    // which the editor shows the values, stays
    private void findSmells() {
        final MetricsProfile smells = MetricsProfileRepository.getInstance().getPrebuiltProfile(DESIGN_SMELLS_PROFILE);
        if (smells != null && scope != null) {
            // The run reads the code of now, and the changes since a reference are found on disk
            FileDocumentManager.getInstance().saveAllDocuments();
            MetricsLauncher.launch(project, scope, smells, isShowOnlyWarnings());
        }
    }

    // Nine buttons, which fit at the usual height of the tool window: what is used at every run has its own, and the
    // rest is in the popups of View Options, Compare and Project Baseline. Repeat Last Calculation stays in the Code
    // menu: from here, Recalculate does the same without another tab
    private ActionToolbar createToolbar() {
        final DefaultActionGroup group = new DefaultActionGroup();
        updateAction = withShortcutOf("StauMetro.Recalculate", new UpdateMetricsViewAction(this, project));
        updateWithDiffAction = withShortcutOf("StauMetro.RecalculateAndCompare",
                new UpdateWithDiffAction(this, project));
        diffSnapshotAction = withShortcutOf("StauMetro.CompareWithSnapshot", new DiffSnapshotAction(this, project));
        compareWithPreviousAction = withShortcutOf("StauMetro.CompareWithPrevious",
                new CompareWithPreviousAction(this, project));
        compareWithRunAction = withShortcutOf("StauMetro.CompareWithRun", new CompareWithRunAction(this, project));
        exportAction = withShortcutOf("StauMetro.ExportResults", new ExportAction(this, project));
        chartsAction = withShortcutOf("StauMetro.ShowCharts", new ChartsAction(this, project));
        group.add(updateAction);
        group.add(updateWithDiffAction);
        group.addSeparator();
        group.add(new ToggleOnlyWarningsAction(this));
        group.add(new ViewOptionsGroup(this));
        group.add(chartsAction);
        group.addSeparator();
        group.add(exportAction);
        group.add(new CompareGroup(this, project, compareWithPreviousAction, compareWithRunAction,
                diffSnapshotAction));
        group.add(new BaselineGroup(this, project));
        group.add(new EditThresholdsAction(this));
        final ActionToolbar toolbar = ActionManager.getInstance().createActionToolbar(TOOL_WINDOW_ID, group, false);
        toolbar.setTargetComponent(display.getComponent());
        return toolbar;
    }

    // The tooltip of the button tells the shortcut of the action registered by id, which runs it
    private static <T extends AnAction> T withShortcutOf(@NonNls @NotNull String id, @NotNull T action) {
        final AnAction registered = ActionManager.getInstance().getAction(id);
        if (registered != null) {
            action.copyShortcutFrom(registered);
        }
        return action;
    }

    /// Shows the results of a run in a new tab of the tool window (or in the one this view has), selecting the
    /// Summary if there is something to look at in it.
    ///
    /// @param profile the profile the run was calculated with
    /// @param showOnlyWarnings whether the tables show only the rows with a warning
    public void show(@NotNull final MetricsRun results, @NotNull final MetricsProfile profile,
                     @NotNull final AnalysisScope scope, final boolean showOnlyWarnings) {
        this.profile = profile;
        this.scope = scope;
        currentRun = results;
        // The tab first: the results are worked out within its lifetime, so closing it at once stops them
        showTab();
        display.setShowOnlyWarnings(showOnlyWarnings);
        display.setMetricsResults(StauMetroConfig.getInstance().getDisplaySpecification(profile), results, profile);
        display.selectInitialTab();
    }

    /// The view in the selected tab of the results tool window of the project, if the tab shows one.
    static @Nullable MetricsView selectedIn(@NotNull final Project project) {
        final ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID);
        final ContentManager contents = toolWindow == null ? null : toolWindow.getContentManagerIfCreated();
        final Content selected = contents == null ? null : contents.getSelectedContent();
        return selected == null ? null : selected.getUserData(VIEW);
    }

    /// The run of the selected tab of the results of the project or, if it shows none, the newest one of the others
    /// ([#newestRunIn]).
    public static @Nullable HotSpotMarks.RunToMark shownRunIn(@NotNull final Project project) {
        final MetricsView selected = selectedIn(project);
        return selected != null && selected.currentRun != null && selected.profile != null
                ? new HotSpotMarks.RunToMark(selected.currentRun, selected.profile) : newestRunIn(project);
    }

    /// The newest run among those that the results tabs of the project show, whose hot spots the Project view marks when
    /// its option goes on; `null` without results.
    public static @Nullable HotSpotMarks.RunToMark newestRunIn(@NotNull final Project project) {
        final ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID);
        final ContentManager contents = toolWindow == null ? null : toolWindow.getContentManagerIfCreated();
        if (contents == null) {
            return null;
        }
        return Arrays.stream(contents.getContents()).map(content -> content.getUserData(VIEW))
                .filter(view -> view != null && view.currentRun != null && view.currentRun.getTimestamp() != null)
                .max(Comparator.comparing(view -> view.currentRun.getTimestamp(), TimeStamp.EARLIER_FIRST))
                .map(view -> new HotSpotMarks.RunToMark(view.currentRun, view.profile)).orElse(null);
    }

    // The toolbar actions, which the actions registered by id run for the selected view
    AnAction updateAction() {
        return updateAction;
    }

    AnAction updateWithDiffAction() {
        return updateWithDiffAction;
    }

    AnAction diffSnapshotAction() {
        return diffSnapshotAction;
    }

    AnAction compareWithPreviousAction() {
        return compareWithPreviousAction;
    }

    AnAction compareWithRunAction() {
        return compareWithRunAction;
    }

    AnAction exportAction() {
        return exportAction;
    }

    AnAction chartsAction() {
        return chartsAction;
    }

    public boolean isShowOnlyWarnings() {
        return display.isShowOnlyWarnings();
    }

    /** Shows only the rows with a warning, or every row, without calculating again; the settings remember it. */
    public void setShowOnlyWarnings(final boolean showOnlyWarnings) {
        StauMetroConfig.getInstance().setShowOnlyWarnings(showOnlyWarnings);
        display.setShowOnlyWarnings(showOnlyWarnings);
        if (currentRun != null) {
            display.updateMetricsResults(currentRun);
        }
    }

    /// Whether the tables show, in a comparison, only the rows that changed.
    public boolean isShowOnlyChanged() {
        return display.isShowOnlyChanged();
    }

    /// Shows, in a comparison, only the rows that changed, or every row again, without calculating again. It is not
    /// remembered: removing the comparison turns it off.
    public void setShowOnlyChanged(final boolean showOnlyChanged) {
        display.setShowOnlyChanged(showOnlyChanged);
    }

    /// Whether the Summary and "only warnings" show the values that the acceptances of the project cover.
    public boolean isShowAccepted() {
        return display.isShowAccepted();
    }

    /// Shows or hides again what the acceptances of the project cover, without calculating again.
    public void setShowAccepted(final boolean showAccepted) {
        display.setShowAccepted(showAccepted);
        baselineChanged();
    }

    /// Whether the Summary groups its hot spots by package.
    boolean isGroupByPackage() {
        return display.isGroupByPackage();
    }

    /// Groups the hot spots of the Summary by package, or not, without calculating again; the settings remember it.
    void setGroupByPackage(final boolean groupByPackage) {
        StauMetroConfig.getInstance().setGroupByPackage(groupByPackage);
        display.setGroupByPackage(groupByPackage);
    }

    /// The acceptances of the project changed: the Summary and "only warnings" follow them.
    void baselineChanged() {
        display.baselineChanged();
    }

    /// Shows a new run in place of the one shown until now. A comparison stays, with the same results: they are not the
    /// previous run, nor those of before recalculating, any more.
    public void update(@NotNull final MetricsRun results) {
        comparisonOrigin = comparisonOrigin.afterAnotherRun();
        currentRun = results;
        display.updateMetricsResults(results);
        refreshTitle();
    }

    /// Shows the thresholds of the profile again, for instance after they were edited, with the rows they now keep.
    public void refreshThresholds() {
        if (currentRun == null) {
            return;
        }
        display.setProfile(profile);
        display.updateMetricsResults(currentRun);
    }

    /// Shows the same results with a copy of their profile. The run names the copy too, so what is saved or exported
    /// from now on says it.
    void useProfile(@NotNull final MetricsProfile copy) {
        profile = copy;
        currentRun = currentRun.withProfile(copy);
        display.setProfile(copy, StauMetroConfig.getInstance().getDisplaySpecification(copy));
        display.updateMetricsResults(currentRun);
        refreshTitle();
    }

    /// Shows a new run compared with the one shown until now.
    public void updateWithDiff(@NotNull final MetricsRun results) {
        comparisonOrigin = ComparisonNotice.Origin.RECALCULATED;
        display.updateMetricsResultsWithDiff(results);
        currentRun = results;
        refreshTitle();
    }

    /// Compares the run shown with other results, of which the view says only that they are earlier ones.
    public void reloadAsDiff(@NotNull final MetricsRun snapshot) {
        reloadAsDiff(snapshot, ComparisonNotice.Origin.UNKNOWN);
    }

    /// Compares the run shown with a snapshot read from a file, or from the history.
    ///
    /// @param origin where the snapshot comes from, which the view says while the comparison is on
    void reloadAsDiff(@NotNull final MetricsRun snapshot, @NotNull final ComparisonNotice.Origin origin) {
        comparisonOrigin = origin;
        display.overlayWithDiff(snapshot);
        refreshTitle();
    }

    public void removeDiffOverlay() {
        display.removeDiffOverlay();
        refreshTitle();
    }

    public boolean hasDiffOverlay() {
        return display.hasDiffOverlay();
    }

    /// Whether the rows of [#shown] are those of the hot spots that the filters of the Summary leave.
    boolean showsFilteredSummary() {
        return display.showsFilteredSummary();
    }

    /// What the tables show now, which an export writes: the run of their rows, the profile they were worked out with
    /// and the elements each table shows, in the order of its level. Null before the first results are shown.
    @Nullable MetricsDisplay.Shown shown() {
        return display.shown();
    }

    /// @return whether the tables show results, which they do not until the first ones are worked out
    boolean hasShownResults() {
        return display.hasShown();
    }

    // For tests: the filter field by name of the tab of a level
    @NotNull SearchTextField getFilterField(@NotNull MetricLevel level) {
        return display.getFilterField(level);
    }

    /// The whole run shown, also when the tables show only the rows with a warning.
    public MetricsRun getCurrentRun() {
        return currentRun;
    }

    /// Whether the tab of the view is open: what was worked out in the background for it is shown only then.
    boolean isOpen() {
        return !released;
    }

    /// Whether the tab of the view is open and shows that very run: what was worked out in the background for a run
    /// is shown only then, not once a Recalculate has shown another run or the tab was closed.
    boolean stillShows(@Nullable MetricsRun run) {
        return isOpen() && currentRun == run;
    }

    @NotNull Project getProject() {
        return project;
    }

    public AnalysisScope getCurrentScope() {
        return scope;
    }

    public MetricsProfile getCurrentProfile() {
        return profile;
    }

    /// The hot spots of the last runs that the Summary shows, up to those of the results; null when they are not
    /// counted.
    @Nullable HotSpotTrend shownTrend() {
        return display.getSummaryPanel().trendLine().shown();
    }

    /// The snapshot the results are compared with, or `null` when they are not.
    @Nullable MetricsRun getSnapshotRun() {
        return display.getSnapshotRun();
    }

    boolean isCalculating() {
        return calculating;
    }

    void setCalculating(final boolean calculating) {
        this.calculating = calculating;
    }

    @Nullable
    public MetricLevel getSelectedLevel() {
        return display.getSelectedLevel();
    }

    public boolean isSummarySelected() {
        return display.isSummarySelected();
    }

    /// @return whether the Summary lists hot spots, which Next Hot Spot and Previous Hot Spot go through
    boolean hasHotSpots() {
        return display.hasHotSpots();
    }

    /// Selects in the Summary, and opens, the hot spot after its selected row, or before it.
    void goToHotSpot(final boolean next) {
        display.goToHotSpot(next);
    }

    boolean isSubscribedToProfileChanges() {
        return !released;
    }

    MetricsDisplay getMetricsDisplay() {
        return display;
    }

    // Adds the tab, once, and follows the profile for as long as it lasts
    private void showTab() {
        final ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID);
        final ContentManager contents = toolWindow == null ? null : toolWindow.getContentManager();
        if (contents != null && (content == null || contents.getIndexOfContent(content) < 0)) {
            if (!released) {
                Disposer.dispose(lifetime);
            }
            content = ContentFactory.getInstance().createContent(panel, title(), false);
            content.setCloseable(true);
            content.setPreferredFocusedComponent(display::getPreferredFocus);
            content.putUserData(VIEW, this);
            content.setDisposer(newLifetime());
            contents.addContent(content);
        } else if (released) {
            Disposer.register(project, newLifetime());
        }
        refreshTitle();
        if (contents != null) {
            contents.setSelectedContent(content, true);
            toolWindow.activate(null);
        }
    }

    // Starts the lifetime of the tab, which the caller ties to what ends it, and follows the profile during it
    private Disposable newLifetime() {
        final Disposable newLifetime = Disposer.newDisposable("Stau Metro results view");
        lifetime = newLifetime;
        released = false;
        Disposer.register(newLifetime, () -> released = true);
        subscribeToProfileChanges(newLifetime);
        subscribeToBaselineChanges(newLifetime);
        subscribeToRunSettingsChanges(newLifetime);
        display.followLayouts(newLifetime);
        display.setViewLifetime(newLifetime);
        return newLifetime;
    }

    // The acceptances of the project, changed in another view or on disk
    private void subscribeToBaselineChanges(final Disposable parent) {
        project.getMessageBus().connect(parent).subscribe(BaselineListener.TOPIC, () -> inEdt(() -> {
            if (!project.isDisposed()) {
                damagedFilesNotice.refresh(project);
                baselineChanged();
            }
        }));
    }

    // The code that the project excludes, changed in the settings, by an action or on disk: the results are of before
    private void subscribeToRunSettingsChanges(final Disposable parent) {
        project.getMessageBus().connect(parent).subscribe(RunSettingsListener.TOPIC, () -> inEdt(() -> {
            if (!project.isDisposed()) {
                refreshExcludedCodeNotice();
            }
        }));
    }

    private void subscribeToProfileChanges(final Disposable parent) {
        final var connection = ApplicationManager.getApplication().getMessageBus().connect(parent);
        connection.subscribe(MetricsProfileRepository.PROFILE_CHANGED, name -> inEdt(() -> profileChanged(name)));
        // a profile created with the name of this one is selected, and the title then tells them apart
        connection.subscribe(MetricsProfileRepository.PROFILE_SELECTED, selected -> inEdt(this::refreshTitle));
    }

    /// Runs a notice of the message bus in the EDT, where the view is touched: a profile or the acceptances read
    /// again from disk may be announced from a background thread. Later if it came from another thread, and then
    /// dropped if the project closed or the view was released meanwhile.
    private void inEdt(@NotNull Runnable notice) {
        if (ApplicationManager.getApplication().isDispatchThread()) {
            notice.run();
        } else {
            ApplicationManager.getApplication().invokeLater(() -> {
                if (!released) {
                    notice.run();
                }
            }, project.getDisposed());
        }
    }

    // The profile of the results was saved or reloaded: its thresholds, and the metrics it has, are shown again
    private void profileChanged(@NotNull final String name) {
        if (project.isDisposed() || currentRun == null || profile == null || !profile.getName().equals(name)) {
            return;
        }
        if (!profile.isPrebuilt()) {
            // A reload replaces the profile by another object of the same name and origin
            final MetricsProfile stored = MetricsProfileRepository.getInstance().currentVersionOf(profile);
            if (stored != null) {
                profile = stored;
            }
        }
        final MetricsProfile shown = profile;
        final Predicate<Metric> keep = metric -> shown.getMetricInstance(metric) != null;
        final MetricsRun snapshot = display.getSnapshotRun();
        if (hasMetricsOutside(currentRun, keep) || snapshot != null && hasMetricsOutside(snapshot, keep)) {
            display.retainMetrics(keep);
            currentRun = currentRun.withMetrics(keep);
        }
        display.setProfile(profile);
        display.updateMetricsResults(currentRun);
        refreshTitle();
    }

    private static boolean hasMetricsOutside(final MetricsRun run, final Predicate<Metric> keep) {
        return run.getMetrics().stream().anyMatch(keep.negate());
    }

    // In the language of the plugin: the date, or those of the snapshot and of the run, the profile and the scope; the
    // same in full in the tooltip of the tab; and what says what they cover and what they leave out
    private void refreshTitle() {
        if (content != null) {
            content.setDisplayName(title());
            content.setDescription(description());
        }
        refreshCoverageNotice();
        refreshExcludedCodeNotice();
        if (currentRun != null) {
            display.getSummaryPanel().showExcluded(currentRun.getExcludedFiles(),
                    currentRun.getExcludedCode().patterns());
        }
    }

    private void refreshExcludedCodeNotice() {
        damagedFilesNotice.refresh(project);
        // a list that cannot be read is no other list than the one of the run
        excludedCodeNotice.refresh(DamagedFilesNotice.isListDamaged(project) ? null : currentRun,
                ExcludedCode.of(project));
    }

    // For tests
    @NotNull DamagedFilesNotice getDamagedFilesNotice() {
        return damagedFilesNotice;
    }

    // For tests
    @NotNull ExcludedCodeNotice getExcludedCodeNotice() {
        return excludedCodeNotice;
    }

    // The comparison that the tables show, once they show it
    private void refreshComparisonNotice() {
        comparisonNotice.refresh(display.getSnapshotRun(), currentRun, comparisonOrigin, display.isComparisonChanged(),
                display.isShowOnlyChanged());
    }

    // For tests
    @NotNull ComparisonNotice getComparisonNotice() {
        return comparisonNotice;
    }

    // The aggregates of a scope of changed files are partial, and so is a snapshot of changed files, and one measured in
    // another way may have other values for the same code: said above the results, where it is seen: the tooltip of the tab
    // shows only when the mouse rests on it
    private void refreshCoverageNotice() {
        final List<String> said = coverageNotices();
        if (said.isEmpty()) {
            coverageNotice.beSilent();
        } else {
            coverageNotice.say(true, said);
        }
    }

    // What the run and the snapshot it is compared with cover, in plain text, when either measured only the files
    // changed since a reference, and that they were not measured in the same way; empty when none of it is so
    private @NotNull List<String> coverageNotices() {
        final List<String> notices = new ArrayList<>(4);
        if (scope instanceof ChangedFilesScope changed) {
            notices.add(changed.getCoverageNotice());
        }
        final MetricsRun snapshot = display.getSnapshotRun();
        if (snapshot != null && snapshot.isPartial()) {
            notices.add(MetroBundle.message("snapshot.changed-files.coverage",
                    Objects.toString(snapshot.getChangedSince(), "?")));
        }
        final String measurement = snapshot == null || currentRun == null ? null
                : MeasurementTexts.ofComparison(currentRun, snapshot);
        if (measurement != null) {
            notices.add(measurement);
        }
        return notices;
    }

    // The date goes first and in short: the platform cuts the end of a long title, and the date is what tells two runs
    // of the same profile and scope apart
    private String title() {
        final TimeStamp now = currentRun.getTimestamp();
        final MetricsRun snapshot = display.getSnapshotRun();
        if (snapshot == null || snapshot.getTimestamp() == null) {
            return now == null ? profileAndScope()
                    : MetroBundle.message("ui.run.summary", profileAndScope(), now.toShortDisplayString());
        }
        return MetroBundle.message("ui.run.summary-compared", profileAndScope(),
                snapshot.getTimestamp().toShortDisplayString(now),
                now == null ? "?" : now.toShortDisplayStringAfter(snapshot.getTimestamp()));
    }

    // The scope only when it is not the whole project, which is the usual one: its name says nothing new in the window of
    // that project, and takes the room of the other tabs. The tooltip has it
    private String profileAndScope() {
        return ScopeKey.isWholeProject(ScopeKey.of(scope)) ? profileTitle()
                : MetroBundle.message("summary.joined", profileTitle(), ScopeName.of(scope));
    }

    // The name of the profile, and whether it is of the IDE or of the project only when the other has one of that name
    private String profileTitle() {
        final MetricsProfile shown = profile;
        final boolean ambiguous = Arrays.stream(MetricsProfileRepository.getInstance().getProfiles(project))
                .anyMatch(other -> other.getName().equals(shown.getName()) && !other.isPrebuilt()
                        && other.isProjectProfile() != shown.isProjectProfile());
        return ambiguous ? ProfileListCellRenderer.nameAndKind(shown) : shown.getName();
    }

    // The title in full, with its names and the whole dates
    private String description() {
        final String scopeName = ScopeName.of(scope);
        final String now = currentRun.getTimestamp() == null ? "?" : currentRun.getTimestamp().toDisplayString();
        final MetricsRun snapshot = display.getSnapshotRun();
        if (snapshot == null || snapshot.getTimestamp() == null) {
            return MetroBundle.message("ui.run.summary.long", profileTitle(), scopeName, now);
        }
        return MetroBundle.message("ui.run.summary-compared.long", profileTitle(), scopeName,
                snapshot.getTimestamp().toDisplayString(), now);
    }
}
