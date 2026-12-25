package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.content.ContentManager;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.BaselineListener;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeName;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.profile.ProfileListCellRenderer;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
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

    // The id of the action registered in plugin.xml
    @NonNls
    private static final String REPEAT_LAST_CALCULATION_ID = "StauMetro.RepeatLastCalculation";

    private final Project project;
    private final MetricsDisplay display;
    private final JPanel panel = new JPanel(new BorderLayout());
    // Above the tabs of the results, whatever tab is selected: what the run and the snapshot it is compared with cover,
    // when either measured only the files changed since a reference, and whether two versions of the plugin measured
    // them
    private final JBLabel coverageNotice = SummaryPanel.createNotice();
    // Above that notice: what the results are compared with
    private final ComparisonNotice comparisonNotice = new ComparisonNotice(
            () -> setShowOnlyChanged(!isShowOnlyChanged()), this::removeDiffOverlay);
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
    private ExportAction exportAction;
    private ChartsAction chartsAction;

    public MetricsView(@NotNull final Project project) {
        this.project = project;
        display = new MetricsDisplay(project);
        panel.add(createToolbar().getComponent(), BorderLayout.WEST);
        coverageNotice.setBorder(JBUI.Borders.empty(8, 8, 4, 8));
        coverageNotice.setVisible(false);
        final JPanel notices = new JPanel(new BorderLayout());
        notices.add(comparisonNotice.getComponent(), BorderLayout.NORTH);
        notices.add(coverageNotice, BorderLayout.CENTER);
        display.setShownListener(this::refreshComparisonNotice);
        final JPanel results = new JPanel(new BorderLayout());
        results.add(notices, BorderLayout.NORTH);
        results.add(display.getComponent(), BorderLayout.CENTER);
        panel.add(results, BorderLayout.CENTER);
    }

    // What reads the results goes first: at the usual height of the tool window only about eight buttons fit, and the
    // rest go behind the chevron
    private ActionToolbar createToolbar() {
        final DefaultActionGroup group = new DefaultActionGroup();
        updateAction = withShortcutOf("StauMetro.Recalculate", new UpdateMetricsViewAction(this, project));
        updateWithDiffAction = withShortcutOf("StauMetro.RecalculateAndCompare",
                new UpdateWithDiffAction(this, project));
        diffSnapshotAction = withShortcutOf("StauMetro.CompareWithSnapshot", new DiffSnapshotAction(this, project));
        compareWithPreviousAction = withShortcutOf("StauMetro.CompareWithPrevious",
                new CompareWithPreviousAction(this, project));
        exportAction = withShortcutOf("StauMetro.ExportResults", new ExportAction(this, project));
        chartsAction = withShortcutOf("StauMetro.ShowCharts", new ChartsAction(this, project));
        group.add(updateAction);
        group.add(updateWithDiffAction);
        group.addSeparator();
        group.add(new ToggleOnlyWarningsAction(this));
        group.add(new ToggleOnlyChangedAction(this));
        group.add(new ToggleShowAcceptedAction(this));
        group.add(new ToggleAutoscrollAction());
        group.add(new ColumnsAction(this));
        group.add(chartsAction);
        group.addSeparator();
        group.add(exportAction);
        group.add(new EditThresholdsAction(this));
        group.addSeparator();
        group.add(compareWithPreviousAction);
        group.add(diffSnapshotAction);
        group.add(new CreateSnapshotAction(this, project));
        group.add(new RemoveDiffAction(this));
        group.addSeparator();
        group.add(new BaselineGroup(this, project));
        // the action of the Code menu, with no dialog: it opens the results of the last calculation in a new tab
        final AnAction repeatLast = ActionManager.getInstance().getAction(REPEAT_LAST_CALCULATION_ID);
        if (repeatLast != null) {
            group.addSeparator();
            group.add(repeatLast);
        }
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

    /// The acceptances of the project changed: the Summary and "only warnings" follow them.
    void baselineChanged() {
        display.baselineChanged();
    }

    public void update(@NotNull final MetricsRun results) {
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

    public AnalysisScope getCurrentScope() {
        return scope;
    }

    public MetricsProfile getCurrentProfile() {
        return profile;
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
        display.followLayouts(newLifetime);
        display.setViewLifetime(newLifetime);
        return newLifetime;
    }

    // The acceptances of the project, changed in another view or on disk
    private void subscribeToBaselineChanges(final Disposable parent) {
        project.getMessageBus().connect(parent).subscribe(BaselineListener.TOPIC, () -> inEdt(() -> {
            if (!project.isDisposed()) {
                baselineChanged();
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
    // same in full in the tooltip of the tab; and the notice of what they cover
    private void refreshTitle() {
        if (content != null) {
            content.setDisplayName(title());
            content.setDescription(description());
        }
        refreshCoverageNotice();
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

    // The aggregates of a scope of changed files are partial, and so is a snapshot of changed files, and one of another
    // version may have other values for the same code: said above the results, where it is seen: the tooltip of the tab
    // shows only when the mouse rests on it
    private void refreshCoverageNotice() {
        final List<String> notices = coverageNotices();
        if (!notices.isEmpty()) {
            coverageNotice.setText(SummaryPanel.noticeText(notices));
        }
        coverageNotice.setVisible(!notices.isEmpty());
    }

    // What the run and the snapshot it is compared with cover, in plain text, when either measured only the files
    // changed since a reference, and that two versions of the plugin measured them; empty when none of it is so
    private @NotNull List<String> coverageNotices() {
        final List<String> notices = new ArrayList<>(3);
        if (scope instanceof ChangedFilesScope changed) {
            notices.add(changed.getCoverageNotice());
        }
        final MetricsRun snapshot = display.getSnapshotRun();
        if (snapshot != null && snapshot.isPartial()) {
            notices.add(MetroBundle.message("snapshot.changed-files.coverage",
                    Objects.toString(snapshot.getChangedSince(), "?")));
        }
        if (snapshot != null && currentRun != null && currentRun.hasOtherVersionThan(snapshot)) {
            notices.add(MetroBundle.message("snapshot.other.version", snapshot.getPluginVersion(),
                    currentRun.getPluginVersion()));
        }
        return notices;
    }

    // The date goes first and in short: the platform cuts the end of a long title, and the date is what tells two runs
    // of the same profile and scope apart
    private String title() {
        final String scopeName = ScopeName.of(scope);
        final TimeStamp now = currentRun.getTimestamp();
        final MetricsRun snapshot = display.getSnapshotRun();
        if (snapshot == null || snapshot.getTimestamp() == null) {
            return now == null ? MetroBundle.message("summary.joined", profileTitle(), scopeName)
                    : MetroBundle.message("ui.run.summary", profileTitle(), scopeName, now.toShortDisplayString());
        }
        return MetroBundle.message("ui.run.summary-compared", profileTitle(), scopeName,
                snapshot.getTimestamp().toShortDisplayString(now),
                now == null ? "?" : now.toShortDisplayStringAfter(snapshot.getTimestamp()));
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
