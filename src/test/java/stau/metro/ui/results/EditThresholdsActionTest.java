package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.io.NioFiles;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.UiInterceptors;
import stau.metro.action.LastCalculation;
import stau.metro.core.MetricLevel;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.TimeStamp;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Profiles;
import stau.metro.ui.thresholds.ThresholdDialog;
import stau.metro.ui.thresholds.ThresholdEditorAccess;

import javax.swing.JTable;
import javax.swing.table.TableModel;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public class EditThresholdsActionTest extends BasePlatformTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile originalSelection;
    private MetricsProfile profile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ResultsToolWindow.register(getProject());
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
        profile = repository.createEmptyProfile(repository.generateNewProfileName("edit thresholds"));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID).getContentManager()
                    .removeAllContents(true);
        } finally {
            try {
                repository.deleteProfile(profile);
                repository.setSelectedProfile(originalSelection);
            } finally {
                super.tearDown();
            }
        }
    }

    /// On the Summary, the tab the results open with, the dialog lists the metrics of the level of the selected hot
    /// spot, or of the first one, and opens with the worst metric of it
    public void testOnTheSummaryItOpensWithTheMetricOfTheHotSpot() {
        final MetricInstance length = profile.getMetricInstance("class.loc");
        length.setEnabled(true);
        length.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));
        for (final String id : List.of("method.cc", "method.loc")) {
            profile.getMetricInstance(id).setEnabled(true);
        }
        profile.getMetricInstance("method.cc").setThreshold(Side.ABOVE, ThresholdLevel.ERROR,
                new ThresholdSetting.Custom(10));
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 3);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", 90);
        run.getResults(MetricLevel.CLASS).postValue(ClassMetrics.LINES_OF_CODE, "B", 11);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        assertTrue(view.isSummarySelected());
        final JTable hotSpots = view.getMetricsDisplay().getSummaryPanel().hotSpotTable();
        final HotSpotTableModel rows = (HotSpotTableModel) hotSpots.getModel();
        assertTrue(updated(new EditThresholdsAction(view)).isEnabled());

        // nothing selected: the first hot spot is the method, or its class, listed for it
        hotSpots.clearSelection();
        assertEquals("method.cc", metricShownBy(view));

        hotSpots.changeSelection(rows.rowOf(MetricLevel.CLASS, "B"), 0, false, false);
        assertEquals("class.loc", metricShownBy(view));
    }

    public void testWithoutHotSpotsTheSummaryOpensTheFirstTableWithMetrics() {
        final MetricsView view = showResultsOf(profile, 1);
        view.getMetricsDisplay().getTabbedPane().setSelectedIndex(0);
        assertTrue(view.isSummarySelected());
        assertFalse(view.hasHotSpots());

        assertTrue(updated(new EditThresholdsAction(view)).isEnabled());
        assertEquals("method.cc", metricShownBy(view));
    }

    public void testDisabledForResultsWithoutMetrics() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final MetricsView view = new MetricsView(getProject());
            final Presentation beforeTheResults = updated(new EditThresholdsAction(view));
            assertFalse(beforeTheResults.isEnabled());

            final MetricsRun run = new MetricsRun();
            run.setProfileName(profile.getName());
            run.setTimestamp(new TimeStamp());
            view.show(run, profile, new AnalysisScope(getProject()), false);
            ResultsUpdates.waitForShown();
            final Presentation presentation = updated(new EditThresholdsAction(view));
            assertFalse(presentation.isEnabled());
            assertEquals("These results have no metrics, so there are no thresholds to edit",
                    presentation.getDescription());
            return null;
        });
    }

    /// A built-in profile is not a dead end: its thresholds are edited in a copy, and the results, the editor and
    /// Repeat Last Calculation pass to it, without calculating again
    public void testTheThresholdsOfABuiltInProfileAreEditedInACopy() throws IOException {
        final MetricsProfile prebuilt = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        repository.setSelectedProfile(prebuilt);
        final MetricsView view = showResultsOf(prebuilt);
        view.getMetricsDisplay().getTabbedPane().setSelectedIndex(1);
        final AnalysisScope scope = view.getCurrentScope();
        LastCalculation.getInstance(getProject()).remember(scope, prebuilt);
        StauMetroConfig.getInstance().getDisplaySpecification(prebuilt).getSpecification(MetricLevel.METHOD)
                .setSortColumn(1);
        final MetricsRun before = view.getCurrentRun();
        final String name = repository.generateNewProfileName("copy to edit");
        final List<String> asked = new ArrayList<>();
        TestDialogManager.setTestInputDialog(message -> {
            asked.add(message);
            return name;
        });
        final List<String> titles = new ArrayList<>();
        onThresholdDialog(dialog -> {
            titles.add(dialog.getTitle());
            // not saved before its thresholds are accepted
            assertNull(repository.getProfileByName(name));
            dialog.editedMetrics().stream().filter(each -> each.getMetric().getId().equals("method.cc")).findFirst()
                    .orElseThrow().setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(77));
            dialog.close(DialogWrapper.OK_EXIT_CODE);
        });
        try {
            StauLocale.withOverride(Locale.ENGLISH, () -> {
                final EditThresholdsAction action = new EditThresholdsAction(view);
                final Presentation presentation = updated(action);
                assertTrue(presentation.isEnabled());
                assertEquals("Edit the thresholds in a copy of the profile, as built-in profiles are read-only",
                        presentation.getDescription());
                action.actionPerformed(TestActionEvent.createTestEvent(action));
                return null;
            });
            ResultsUpdates.waitForShown();

            assertEquals(1, asked.size());
            assertTrue(asked.get(0), asked.get(0).startsWith("'Quick health check' is a built-in profile and cannot "
                    + "be changed.\nStau Metro saves a copy as an IDE profile."));
            assertTrue(asked.get(0), asked.get(0).contains("The history of the copy starts with these results. The "
                    + "earlier runs stay with 'Quick health check'."));
            assertEquals(List.of("Thresholds for Profile " + name + " (IDE)"), titles);
            final MetricsProfile copy = repository.getProfileByName(name);
            assertNotNull(copy);
            assertFalse(copy.isPrebuilt());
            assertEquals(new ThresholdSetting.Custom(77),
                    copy.getMetricInstance("method.cc").getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            assertEquals(ThresholdSetting.INHERIT,
                    prebuilt.getMetricInstance("method.cc").getThreshold(Side.ABOVE, ThresholdLevel.WARNING));

            assertSame(copy, repository.getSelectedProfile(getProject()));
            assertSame(copy, view.getCurrentProfile());
            assertEquals(name, view.getCurrentRun().getProfileName());
            assertEquals("user:" + name, view.getCurrentRun().getProfileKey());
            assertEquals(before.getTimestamp(), view.getCurrentRun().getTimestamp());
            assertEquals("the run that others may be reading does not change", prebuilt.getName(),
                    before.getProfileName());
            assertFalse(view.isSummarySelected());
            assertEquals(1, view.getMetricsDisplay().getTable(MetricLevel.METHOD).getModel().getRowCount());
            assertEquals(1, StauMetroConfig.getInstance().getDisplaySpecification(copy)
                    .getSpecification(MetricLevel.METHOD).getSortColumn());
            final LastCalculation.Request last = LastCalculation.getInstance(getProject()).get();
            assertSame(scope, last.scope());
            assertSame(copy, last.profile());
            assertTrue(updated(new EditThresholdsAction(view)).isEnabled());
        } finally {
            TestDialogManager.setTestInputDialog(null);
            LastCalculation.getInstance(getProject()).clear();
            StauMetroConfig.getInstance().removeDisplaySpecification(prebuilt);
            final MetricsProfile copy = repository.getProfileByName(name);
            if (copy != null) {
                repository.deleteProfile(copy);
            }
        }
    }

    /// The dialog does not wrap its text, and was as wide as the screen: 1920 points in Spanish
    public void testTheQuestionOfTheCopyHasNoLongLine() {
        for (final Locale locale : List.of(Locale.ENGLISH, StauLocale.SPANISH)) {
            StauLocale.withOverride(locale, () -> {
                final String message = MetroBundle.message("edit.thresholds.copy.message",
                        Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK).getName());
                message.lines().forEach(line -> assertTrue(line, line.length() <= 120));
                return null;
            });
        }
    }

    /// The run shown is the first one of the history of the copy: the next run is compared with it, and Evolution has it
    /// once. The earlier runs stay with the built-in profile
    public void testTheHistoryOfTheCopyStartsWithTheRunShown() throws IOException {
        final MetricsProfile prebuilt = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean saveHistory = config.isSaveHistory();
        final RunHistory history = RunHistory.getInstance(getProject());
        final MetricsProfile copy = new MetricsProfile(prebuilt);
        copy.setPrebuiltId(null);
        copy.setName(repository.generateNewProfileName("copy with history"));
        try {
            config.setSaveHistory(true);
            NioFiles.deleteRecursively(history.getDirectory());
            final AnalysisScope scope = new AnalysisScope(getProject());
            final Path earlier = history.save(runOf(prebuilt, scope, "10:00"));
            final MetricsRun shown = runOf(prebuilt, scope, "10:01");
            final Path file = history.save(shown);
            final MetricsView view = new MetricsView(getProject());
            view.show(shown, prebuilt, scope, false);
            ResultsUpdates.waitForShown();

            new EditThresholdsAction(view).saveCopy(getProject(), prebuilt, copy, List.of());
            ResultsUpdates.waitForShown();
            final MetricsRun next = runOf(view.getCurrentProfile(), scope, "10:02");
            PlatformTestUtil.waitWithEventsDispatching("the run shown did not pass to the copy",
                    () -> history.previousOf(next) != null, 30);

            assertEquals(file, history.previousOf(next).file());
            assertEquals(earlier, history.previousOf(shown).file());
            assertEquals(2, history.entries().size());
            final EvolutionData evolution = EvolutionCollector.collect(history, view.getCurrentRun(),
                    MethodMetrics.CYCLOMATIC_COMPLEXITY, null);
            assertEquals(1, evolution.points().size());
        } finally {
            NioFiles.deleteRecursively(history.getDirectory());
            config.setSaveHistory(saveHistory);
            final MetricsProfile saved = repository.getProfileByName(copy.getName());
            if (saved != null) {
                repository.deleteProfile(saved);
            }
        }
    }

    private static MetricsRun runOf(MetricsProfile profile, AnalysisScope scope, String time) {
        final MetricsRun run = new MetricsRun();
        run.setOrigin(profile, scope);
        run.setTimestamp(new TimeStamp("Fri, 4 Dec 2026 " + time + ":00 +01:00 [Europe/Madrid]"));
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", 25);
        return run;
    }

    // Neither without a name nor without accepting the thresholds is there a copy
    public void testCancellingTheCopyOfABuiltInProfileLeavesEverythingAsItWas() {
        final MetricsProfile prebuilt = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        repository.setSelectedProfile(prebuilt);
        final MetricsView view = showResultsOf(prebuilt);
        final MetricsRun run = view.getCurrentRun();
        final int profiles = repository.getProfiles(getProject()).length;
        final EditThresholdsAction action = new EditThresholdsAction(view);
        try {
            TestDialogManager.setTestInputDialog(message -> null);
            action.actionPerformed(TestActionEvent.createTestEvent(action));

            TestDialogManager.setTestInputDialog(message -> "never saved");
            final List<String> shown = new ArrayList<>();
            onThresholdDialog(dialog -> {
                shown.add(dialog.getTitle());
                dialog.close(DialogWrapper.CANCEL_EXIT_CODE);
            });
            action.actionPerformed(TestActionEvent.createTestEvent(action));
            assertEquals(1, shown.size());
        } finally {
            TestDialogManager.setTestInputDialog(null);
        }

        assertEquals(profiles, repository.getProfiles(getProject()).length);
        assertSame(prebuilt, repository.getSelectedProfile(getProject()));
        assertSame(prebuilt, view.getCurrentProfile());
        assertSame(run, view.getCurrentRun());
    }

    private void onThresholdDialog(Consumer<ThresholdDialog> user) {
        UiInterceptors.registerPossible(getTestRootDisposable(),
                new UiInterceptors.UiInterceptor<>(ThresholdDialog.class) {
                    @Override
                    protected void doIntercept(ThresholdDialog dialog) {
                        user.accept(dialog);
                    }
                });
    }

    // The metric that the dialog opened from the view has selected; the dialog is cancelled
    private String metricShownBy(MetricsView view) {
        final List<String> shown = new ArrayList<>();
        onThresholdDialog(dialog -> {
            final MetricInstance metric = dialog.shownMetric();
            shown.add(metric == null ? null : metric.getMetric().getId());
            dialog.close(DialogWrapper.CANCEL_EXIT_CODE);
        });
        final EditThresholdsAction action = new EditThresholdsAction(view);
        action.actionPerformed(TestActionEvent.createTestEvent(action));
        assertEquals(1, shown.size());
        return shown.get(0);
    }

    private static Presentation updated(EditThresholdsAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event.getPresentation();
    }

    public void testDisabledOnceTheProfileOfTheResultsIsDeleted() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final MetricsView view = showResultsOf(profile);
            final EditThresholdsAction action = new EditThresholdsAction(view);
            view.getMetricsDisplay().getTabbedPane().setSelectedIndex(1);
            final AnActionEvent before = TestActionEvent.createTestEvent(action);
            action.update(before);
            assertTrue(before.getPresentation().isEnabled());

            try {
                repository.deleteProfile(profile);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            final AnActionEvent after = TestActionEvent.createTestEvent(action);
            action.update(after);
            assertFalse(after.getPresentation().isEnabled());
            assertEquals("The profile '" + profile.getName() + "' of these results has been deleted. To edit "
                            + "thresholds, calculate the metrics with another profile.",
                    after.getPresentation().getDescription());
            return null;
        });
    }

    // The tooltip of the button reads its description as HTML. The dialogs do not take such a name, but the file of the
    // project profiles may have been edited by hand
    public void testTheNameOfADeletedProfileIsNotReadAsHtml() {
        final MetricsProfile deleted = new MetricsProfile("a <b> c", profile.getMetricInstances());
        final MetricsView view = showResultsOf(deleted);

        final Presentation presentation = StauLocale.withOverride(Locale.ENGLISH,
                () -> updated(new EditThresholdsAction(view)));

        assertFalse(presentation.isEnabled());
        assertEquals("The profile 'a &lt;b&gt; c' of these results has been deleted. To edit thresholds, calculate the "
                + "metrics with another profile.", presentation.getDescription());
    }

    public void testAFailedSaveLeavesTheProfileAsItWas() throws IOException {
        final File blocker = MetricsProfileRepository.profileFile(profile.getName());
        try {
            final MetricInstance live = profile.getMetricInstance("method.cc");
            live.setEnabled(true);
            MetricsProfileRepository.persistProfile(profile);
            ResultsUpdates.waitForShown();
            final MetricsView view = showResultsOf(profile);
            final EditThresholdsAction action = new EditThresholdsAction(view);
            final MetricInstance edited = new MetricInstance(live);
            edited.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(15));
            FileUtil.delete(blocker);
            Files.createDirectories(blocker.toPath());
            Files.writeString(blocker.toPath().resolve("inside.txt"), "x");
            final List<String> shown = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                shown.add(message);
                return Messages.OK;
            }, getTestRootDisposable());

            action.applyEdits(getProject(), profile, List.of(edited));
            ResultsUpdates.waitForShown();

            assertTrue(shown.toString(), shown.stream().anyMatch(message -> message.contains(profile.getName())));
            assertEquals(ThresholdSetting.INHERIT,
                    profile.getMetricInstance("method.cc").getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            assertSame(profile, repository.getProfileByName(profile.getName()));
        } finally {
            FileUtil.delete(blocker);
        }
    }

    // MTR-40: the Minimum and the Maximum of the dialog are those of the whole run, not of the rows with a warning
    public void testTheDialogOffersTheMinimumAndTheMaximumOfTheWholeRunWithTheFilterOn() {
        final MetricInstance live = profile.getMetricInstance("method.cc");
        live.setEnabled(true);
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.bad()", 25);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.ok()", 1);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        final MetricTableModel model =
                (MetricTableModel) view.getMetricsDisplay().getTable(MetricLevel.METHOD).getModel();
        assertEquals(1, model.getRowCount());   // only the method over the threshold is shown

        final EditThresholdsAction action = new EditThresholdsAction(view);
        final List<MetricInstance> edited = new ArrayList<>();
        for (MetricInstance instance : model.getMetricInstances()) {
            edited.add(new MetricInstance(instance));
        }
        final ThresholdDialog dialog = action.createDialog(getProject(), profile, edited, model);
        try {
            final TableModel thresholds = dialog.metricsModel();
            assertEquals(1, thresholds.getRowCount());
            assertEquals(MetricValueFormat.format(MethodMetrics.CYCLOMATIC_COMPLEXITY, 1.0), thresholds.getValueAt(0, 2));
            assertEquals(MetricValueFormat.format(MethodMetrics.CYCLOMATIC_COMPLEXITY, 25.0), thresholds.getValueAt(0, 3));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // MTR-92: what the thresholds would flag is counted on the whole run too, whatever rows the table shows
    public void testThePreviewCountsOnTheWholeRunWithTheFilterOn() {
        final MetricInstance live = profile.getMetricInstance("method.cc");
        live.setEnabled(true);
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.bad()", 25);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.ok()", 1);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.fine()", 2);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        final MetricTableModel model =
                (MetricTableModel) view.getMetricsDisplay().getTable(MetricLevel.METHOD).getModel();
        assertEquals(1, model.getRowCount());

        final EditThresholdsAction action = new EditThresholdsAction(view);
        final ThresholdDialog dialog = action.createDialog(getProject(), profile,
                List.of(new MetricInstance(live)), model);
        try {
            StauLocale.withOverride(Locale.ENGLISH, () -> {
                assertEquals("1 of 3 elements is beyond the warning threshold",
                        ThresholdEditorAccess.warningCountText(dialog));
                return null;
            });
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // MTR-92: Reset All reaches every metric of the profile, and what is accepted is saved in it
    public void testResetAllReturnsTheWholeProfileToTheCatalogOnceAccepted() throws IOException {
        final MetricInstance cc = profile.getMetricInstance("method.cc");
        cc.setEnabled(true);
        cc.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        final MetricInstance loc = profile.getMetricInstance("class.loc");
        loc.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(900));
        MetricsProfileRepository.persistProfile(profile);
        ResultsUpdates.waitForShown();
        final MetricsView view = showResultsOf(profile);
        final MetricTableModel model =
                (MetricTableModel) view.getMetricsDisplay().getTable(MetricLevel.METHOD).getModel();
        final EditThresholdsAction action = new EditThresholdsAction(view);
        final List<MetricInstance> shown = new ArrayList<>();
        for (MetricInstance instance : model.getMetricInstances()) {
            shown.add(new MetricInstance(instance));
        }
        final ThresholdDialog dialog = action.createDialog(getProject(), profile, shown, model);
        try {
            TestDialogManager.setTestDialog(message -> Messages.YES, getTestRootDisposable());
            assertTrue(dialog.resetAll());
            // Nothing happens to the profile until the dialog is accepted
            assertEquals(new ThresholdSetting.Custom(12), cc.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));

            action.applyEdits(getProject(), profile, dialog.editedMetrics());
            ResultsUpdates.waitForShown();

            assertEquals(ThresholdSetting.INHERIT, cc.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            assertEquals(ThresholdSetting.INHERIT, loc.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
            assertTrue(cc.isEnabled());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    private MetricsView showResultsOf(MetricsProfile profile) {
        return showResultsOf(profile, 25);
    }

    private MetricsView showResultsOf(MetricsProfile profile, int complexity) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", complexity);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return view;
    }
}
